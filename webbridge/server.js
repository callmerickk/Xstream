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

app.get('/sites.json', (_req, res) => res.json(sites.map(({ id, name }) => ({ id, name }))));

app.get('/api/accounts', async (_req, res) => {
  const out = [];
  for (const e of await readdir(PROFILES, { withFileTypes: true })) {
    const p = e.isDirectory() && parseId(e.name);
    if (!p) continue;
    out.push({ id: e.name, site: p.siteId, name: `${siteById[p.siteId].name} · ${e.name}`, status: drivers.get(e.name)?.context ? 'open' : 'closed' });
  }
  out.sort((a, b) => a.id.localeCompare(b.id, undefined, { numeric: true }));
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
  const d = driverFor(String(req.query.account || ''));
  if (!d) return res.status(404).json({ error: 'account not found' });
  try { res.json({ models: await d.listModels() }); }
  catch (e) { res.status(500).json({ error: String(e?.message || e).slice(0, 200) }); }
});

app.post('/api/chat', async (req, res) => {
  const { account, messages, model, chatUrl, newChat, attachments } = req.body || {};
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
  } catch (e) {
    const msg = String(e?.message || e);
    send({ type: 'error', reason: msg === 'check' ? 'check' : msg === 'timeout' ? 'timeout' : 'other', detail: msg.slice(0, 300) });
  }
  res.end();
});

process.on('SIGINT', async () => { for (const d of drivers.values()) await d.close(); process.exit(0); });
process.on('SIGTERM', async () => { for (const d of drivers.values()) await d.close(); process.exit(0); });

app.listen(PORT, HOST, () => console.log(`webbridge on http://${HOST}:${PORT}`));
