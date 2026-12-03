// webbridge: chat websites (arena.ai, duck.ai, freebuff.com ...) as one local Claude-style chat.
import express from 'express';
import { readFile, mkdir, readdir } from 'node:fs/promises';
import { existsSync, mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { SiteDriver } from './driver.js';

const __dirname = dirname(fileURLToPath(import.meta.url));
const PORT = Number(process.env.WB_PORT || 4545);
const HOST = '127.0.0.1';
const PROFILES = join(__dirname, 'profiles');
await mkdir(PROFILES, { recursive: true });

const sites = JSON.parse(await readFile(join(__dirname, 'sites.json'), 'utf8'));
const siteById = Object.fromEntries(sites.map((s) => [s.id, s]));
const drivers = new Map(); // accountId -> SiteDriver

// --- Phone/PC browser accounts (Xcoder Web Worker extension) through the hub ---
const HUB = process.env.HUB_LOCAL || 'http://127.0.0.1:8787';
let WORKER_TOKEN = process.env.WORKER_TOKEN || '';
try {
  for (const line of (await readFile(join(__dirname, '..', '.env'), 'utf8')).split('\n')) {
    const m = line.match(/^WORKER_TOKEN=(.*)$/); if (m && !WORKER_TOKEN) WORKER_TOKEN = m[1].replace(/^['"]|['"]$/g, '');
  }
} catch {}
const REMOTE_SITES = { arena: { id: 'arena-phone', name: 'Arena (your browser)' }, freebuffweb: { id: 'freebuff-phone', name: 'Freebuff (your browser)' } };
async function hubCall(path, body) {
  const r = await fetch(HUB + path, { method: body ? 'POST' : 'GET', headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${WORKER_TOKEN}` }, body: body ? JSON.stringify(body) : undefined });
  const j = await r.json().catch(() => ({})); if (!r.ok) throw new Error(j.error || `hub HTTP ${r.status}`); return j;
}

function parseId(name) {
  const i = name.lastIndexOf('-');
  if (i <= 0) return null;
  const siteId = name.slice(0, i);
  const n = name.slice(i + 1);
  return siteById[siteId] && /^\d+$/.test(n) ? { siteId, n: Number(n) } : null;
}

function driverFor(accountId) {
  if (drivers.has(accountId)) return drivers.get(accountId);
  const p = parseId(accountId);
  const dir = join(PROFILES, accountId);
  if (!p || !existsSync(dir)) return null;
  const d = new SiteDriver({ site: siteById[p.siteId], profileDir: dir });
  drivers.set(accountId, d);
  return d;
}

const app = express();
app.use(express.json({ limit: '60mb' }));
app.use(express.static(join(__dirname, 'public')));

app.get('/sites.json', (_req, res) => res.json([...sites.map(({ id, name }) => ({ id, name })), ...Object.values(REMOTE_SITES).map(({ id, name }) => ({ id, name, remote: true }))]));

app.get('/api/accounts', async (_req, res) => {
  const out = [];
  for (const e of await readdir(PROFILES, { withFileTypes: true })) {
    const p = e.isDirectory() && parseId(e.name);
    if (!p) continue;
    out.push({ id: e.name, site: p.siteId, name: `${siteById[p.siteId].name} · ${e.name}`, status: drivers.get(e.name)?.context ? 'open' : 'closed' });
  }
  out.sort((a, b) => a.id.localeCompare(b.id, undefined, { numeric: true }));
  try {
    for (const r of await hubCall('/api/direct-accounts')) {
      const site = REMOTE_SITES[r.provider]; if (!site) continue;
      out.push({ id: `hub:${r.alias}`, site: site.id, name: `${site.name} · ${r.alias}${r.alive ? '' : ' (offline)'}`, status: r.alive ? 'open' : 'closed', remote: true });
    }
  } catch {}
  res.json(out);
});

app.post('/api/accounts', async (req, res) => {
  const site = req.body?.site;
  if (!siteById[site]) return res.status(400).json({ error: 'unknown site' });
  let max = 0;
  for (const e of await readdir(PROFILES, { withFileTypes: true })) {
    const p = e.isDirectory() && parseId(e.name);
    if (p && p.siteId === site) max = Math.max(max, p.n);
  }
  const id = `${site}-${max + 1}`;
  await mkdir(join(PROFILES, id), { recursive: true });
  const d = driverFor(id);
  try {
    await d.open(); // the user logs in by hand in this window
    res.json({ id, site, name: `${siteById[site].name} · ${id}`, status: 'open' });
  } catch (e) {
    res.status(500).json({ error: 'could not open the browser', detail: String(e.message || e).slice(0, 200) });
  }
});

app.post('/api/accounts/:id/cookies', async (req, res) => {
  const d = driverFor(req.params.id);
  if (!d) return res.status(404).json({ error: 'account not found' });
  try { res.json({ imported: await d.importCookies(req.body?.cookies) }); }
  catch (e) { res.status(400).json({ error: String(e?.message || e).slice(0, 200) }); }
});

app.get('/api/models', async (req, res) => {
  if (String(req.query.account || '').startsWith('hub:')) return res.json({ models: [] });
  const d = driverFor(String(req.query.account || ''));
  if (!d) return res.status(404).json({ error: 'account not found' });
  try { res.json({ models: await d.listModels() }); }
  catch (e) { res.status(500).json({ error: String(e?.message || e).slice(0, 200) }); }
});

app.post('/api/chat', async (req, res) => {
  const { account, messages, model, chatUrl, newChat, attachments } = req.body || {};
  if (String(account || '').startsWith('hub:')) return remoteChat(req, res);
  const d = account && driverFor(account);
  if (!d) return res.status(404).json({ error: 'account not found' });
  if (!Array.isArray(messages) || !messages.length) return res.status(400).json({ error: 'messages required' });
  const users = messages.filter((m) => m.role === 'user');
  if (!users.length) return res.status(400).json({ error: 'no user message' });

  // Same site chat: the site remembers the conversation, send only the newest message.
  // New site chat (switched model/account/site): carry the whole conversation forward.
  const last = String(users[users.length - 1].content || '');
  const max = Number(d.site?.maxChars) || 24000; // per-site message limit (duck.ai ~16,000)
  const notes = [];
  let prompt = last, overflow = null, fallbackPrompt = null;
  const lines = messages.slice(0, -1).map((m) => `${m.role === 'user' ? 'User' : 'Assistant'}: ${String(m.content || '')}`);
  if (newChat && lines.length) {
    const full = `Here is our conversation so far (continue it naturally, do not repeat it):\n\n${lines.join('\n\n')}\n\nUser: ${last}`;
    if (full.length <= max) prompt = full;
    else {
      // Too long to type: send the complete conversation (all text and code) as a file.
      overflow = `Full conversation so far, oldest first (all messages and code):\n\n${lines.join('\n\n')}\n`;
      prompt = `Our earlier conversation (every message and all code) is in the attached conversation.txt. Read it fully, then continue from it.\n\nUser: ${last}`;
      // If the site refuses the file: newest messages that fit.
      const head = 'Here is the latest part of our conversation (continue it naturally, do not repeat it):\n\n';
      let history = '';
      for (let i = lines.length - 1; i >= 0; i--) {
        if (head.length + history.length + lines[i].length + last.length + 30 > max) break;
        history = lines[i] + (history ? '\n\n' + history : '');
      }
      fallbackPrompt = history ? `${head}${history}\n\nUser: ${last}` : last.slice(0, max);
    }
  } else if (last.length > max) { // one message longer than the site allows
    overflow = last;
    prompt = 'My full message is in the attached conversation.txt. Read all of it and reply to it.';
    fallbackPrompt = last.slice(0, max);
  }
  console.log(`[chat] ${account} "${prompt.slice(0, 80).replace(/\s+/g, ' ')}${prompt.length > 80 ? '…' : ''}"`);

  // Attachments arrive as data URLs; write them to temp files for the site's upload box.
  const files = [];
  if (overflow) { const dir0 = mkdtempSync(join(tmpdir(), 'wb-')); const f = join(dir0, 'conversation.txt'); writeFileSync(f, overflow); files.push(f); }
  if (Array.isArray(attachments) && attachments.length) {
    const dir = mkdtempSync(join(tmpdir(), 'wb-'));
    attachments.slice(0, 10).forEach((a, i) => {
      const m = /^data:[^;]+;base64,(.*)$/.exec(String(a.dataUrl || ''));
      if (!m) return;
      const name = String(a.name || `file-${i + 1}`).replace(/[^\w.-]+/g, '_').slice(0, 80);
      const f = join(dir, name); writeFileSync(f, Buffer.from(m[1], 'base64')); files.push(f);
    });
  }
  res.setHeader('Content-Type', 'application/x-ndjson');
  res.setHeader('Cache-Control', 'no-cache');
  res.setHeader('X-Accel-Buffering', 'no');
  res.flushHeaders();
  const send = (o) => res.write(`${JSON.stringify(o)}\n`);
  notes.forEach((text) => send({ type: 'note', text }));

  let sent = '';
  try {
    const final = await d.ask(prompt, (full) => {
      // Send only the new part when the text grew; resend in full if the site rewrote it.
      if (full.startsWith(sent)) send({ type: 'delta', text: full.slice(sent.length) });
      else send({ type: 'replace', text: full });
      sent = full;
    }, {
      model: model || null, chatUrl: chatUrl || null, newChat: !!newChat, files, fallbackPrompt,
      onImages: (imgs) => imgs.forEach((src) => send({ type: 'image', src })),
      onChatUrl: (url) => send({ type: 'meta', chatUrl: url }),
      onNote: (text) => send({ type: 'note', text }),
    });
    send({ type: 'done', text: final });
    dumpDebug(d, account, `done (${String(final).length} chars): ${String(final).slice(0, 400)}`);
  } catch (e) {
    const msg = String(e?.message || e);
    send({ type: 'error', reason: msg === 'check' ? 'check' : msg === 'timeout' ? 'timeout' : 'other', detail: msg.slice(0, 300) });
    dumpDebug(d, account, `error: ${msg.slice(0, 300)}`);
  }
  res.end();
});

// After each cloud-browser reply: page URL + outline + result, saved for the manager
// (memory_read name=debug-wb-<account>). No input values are saved.
async function dumpDebug(d, account, result) {
  try {
    const page = d.page;
    const outline = page ? await page.evaluate(() => {
      const root = document.querySelector('main') || document.body; const lines = [];
      const walk = (el, depth) => {
        if (lines.length > 500 || depth > 14 || ['SCRIPT', 'STYLE', 'svg', 'SVG', 'PATH', 'INPUT'].includes(el.tagName)) return;
        const own = [...el.childNodes].filter((n) => n.nodeType === 3).map((n) => n.textContent.trim()).join(' ').slice(0, 70);
        const cls = (typeof el.className === 'string' ? el.className : '').split(/\s+/).filter(Boolean).slice(0, 3).join('.');
        lines.push(`${'  '.repeat(Math.min(depth, 10))}${el.tagName.toLowerCase()}${cls ? '.' + cls : ''}${el.getAttribute('role') ? '[' + el.getAttribute('role') + ']' : ''}${el.tagName === 'TEXTAREA' ? ' <textarea>' : ''}${own ? ' "' + own + '"' : ''}`);
        [...el.children].forEach((k) => walk(k, depth + 1));
      };
      walk(root, 0);
      return `${location.href}\n${lines.slice(-350).join('\n')}`;
    }).catch((e) => 'outline failed: ' + e.message) : 'no page';
    const dir = join(__dirname, '..', 'mem', 'debug');
    await mkdir(dir, { recursive: true });
    writeFileSync(join(dir, `wb-${String(account).replace(/[^\w-]/g, '')}.txt`), `${new Date().toISOString()}\n${result}\n\n${outline}`.slice(0, 40000));
  } catch {}
}

process.on('SIGINT', async () => { for (const d of drivers.values()) await d.close(); process.exit(0); });
process.on('SIGTERM', async () => { for (const d of drivers.values()) await d.close(); process.exit(0); });

app.listen(PORT, HOST, () => console.log(`webbridge on http://${HOST}:${PORT}`));

// The extension opens a fresh site chat per job, so the whole conversation is sent each time.
async function remoteChat(req, res) {
  const alias = String(req.body.account).slice(4);
  const msgs = Array.isArray(req.body.messages) ? req.body.messages : [];
  const last = String(msgs.filter((m) => m.role === 'user').pop()?.content || '');
  const hist = msgs.slice(0, -1).map((m) => `${m.role === 'user' ? 'User' : 'Assistant'}: ${String(m.content || '')}`).join('\n\n');
  const prompt = hist ? `Here is our conversation so far (continue it naturally, do not repeat it):\n\n${hist.slice(-60000)}\n\nUser: ${last}` : last;
  res.setHeader('Content-Type', 'application/x-ndjson'); res.setHeader('Cache-Control', 'no-cache'); res.setHeader('X-Accel-Buffering', 'no'); res.flushHeaders();
  const send = (o) => res.write(`${JSON.stringify(o)}\n`);
  let closed = false; res.on('close', () => { closed = true; });
  try {
    const { id } = await hubCall('/api/direct', { alias, prompt });
    send({ type: 'note', text: 'Sent to your browser. It starts within 30 seconds if the browser is open.' });
    let shown = '', started = Date.now();
    while (!closed && Date.now() - started < 8 * 60 * 1000) {
      await new Promise((r) => setTimeout(r, 1200));
      const j = await hubCall(`/api/direct/${id}`);
      if (j.text && j.text !== shown) { send(j.text.startsWith(shown) ? { type: 'delta', text: j.text.slice(shown.length) } : { type: 'replace', text: j.text }); shown = j.text; }
      if (j.status === 'done') { send({ type: 'done', text: j.text }); break; }
      if (j.status === 'failed') { send({ type: 'error', reason: j.error === 'check' ? 'check' : 'other', detail: j.error === 'check' ? 'Security check: solve it in your browser tab, then Retry.' : 'The browser job failed (' + j.error + ')' }); break; }
      if (j.status === 'queued' && Date.now() - started > 150000) { send({ type: 'error', reason: 'other', detail: 'Your browser did not pick this up. Is Quetta/Chrome open with the extension?' }); break; }
    }
  } catch (e) { send({ type: 'error', reason: 'other', detail: e.message }); }
  res.end();
}
