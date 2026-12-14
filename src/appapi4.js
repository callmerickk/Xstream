// Xcoder AI app API part 4 (0.4.0). Mounted after appapi.js (which puts the owner check on /api/app):
//  - in-app update: /api/app/update (version + notes) and /api/app/update/apk (the APK, served by the hub so the
//    private repo and any GitHub token never reach the phone). The APK reaches the hub two ways: the CI build
//    uploads it (authenticated with GitHub's own OIDC token: no shared secret), or the hub downloads the newest
//    xcoder-ai-* release itself when it has a GitHub token (env GITHUB_TOKEN / GH_TOKEN or set from the app).
//  - chat jobs that run on the hub (appjobs.js): start, stream, poll, stop, continue, reattach
//  - Gemini key: save as a hub gemini account, test chat / image / video / voice separately
//  - CLI accounts: status, sign-in from the app (link + code), check
//  - role tree: lists per role and who is active

import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import express from 'express';

import { all, get, run, db, logEvent, insertAccount, randomAlias, setting, setSetting, DATA_DIR } from './db.js';
import { encrypt, decrypt, mask } from './secrets.js';
import { getProvider } from './providers/index.js';
import { addDiscoveredModels } from './models.js';
import { keyHash, rebalanceReserves } from './scale.js';
import { createChatJob, cancelChatJob, continueChatJob, subscribe, isLive, jobOut } from './appjobs.js';
import { cliStatus, startCliLogin, cliLoginInput, cliLoginSession, cancelCliLogin, checkCliAccount, agyUseGeminiKey, CLI_KINDS } from './clis.js';
import { rolesView, options as roleOptions, setRoleList, setOff, isOff, roleList, WEB_CLAUDE, planRoles, setLocked, plannedAt } from './roles.js';
import { parseKaggleSecret } from './providers/kaggle.js';
import { buildPreview, getPreview, chatPreviews, chatName } from './preview.js';
import { handoffText, takeWebReply, updateChatState } from './fastchat.js';
import { runCheap } from './appjobs.js';
import { scrubSecrets } from './kb.js';
import { slotStats } from './slots.js';
import { keyAllowed } from './keymodels.js';
import { approve, revoke, approvedList } from './gate.js';
import { scanAccount, testModel, testAll, askModel, accountModels, autoTestStatus, setAutoTestPaused } from './acctmodels.js';
import { createHandoff, currentHandoff, handOver, closeHandoff, handoffOut } from './claude.js';

const REPO = 'callmerickk/Xcoder-AI';
const UPD = path.join(DATA_DIR, 'app-update');
fs.mkdirSync(UPD, { recursive: true });
const META = path.join(UPD, 'meta.json');
const APK = path.join(UPD, 'XcoderAI.apk');
const safeId = (s) => String(s || '').replace(/[^A-Za-z0-9_-]/g, '').slice(0, 64);

// ---------------- update ----------------
function readMeta() { try { return JSON.parse(fs.readFileSync(META, 'utf8')); } catch { return null; } }
function writeMeta(m) { fs.writeFileSync(META, JSON.stringify(m, null, 2)); }
export function cmpVersion(a, b) {
  const pa = String(a || '0').split(/[.-]/).map((x) => Number.parseInt(x, 10) || 0);
  const pb = String(b || '0').split(/[.-]/).map((x) => Number.parseInt(x, 10) || 0);
  for (let i = 0; i < Math.max(pa.length, pb.length); i += 1) { const d = (pa[i] || 0) - (pb[i] || 0); if (d) return d > 0 ? 1 : -1; }
  return 0;
}
function cleanNotes(s) {
  return String(s || '').split('\n').filter((l) => !/^(Co-Authored-By|Claude-Session):/i.test(l.trim())).join('\n').trim().slice(0, 4000);
}

export function ghToken() {
  const env = process.env.GITHUB_TOKEN || process.env.GH_TOKEN || process.env.XCODER_GH_TOKEN || '';
  if (env) return env;
  const enc = setting('github_token_enc', '');
  if (!enc) return '';
  try { return decrypt(enc); } catch { return ''; }
}

let ghChecked = 0; let ghBusy = null;
/** With a token: fetch the newest xcoder-ai-* release and cache its APK if it's newer than what the hub has. */
async function syncFromGitHub(force = false) {
  const token = ghToken();
  if (!token) return;
  if (!force && Date.now() - ghChecked < 10 * 60_000) return;
  if (ghBusy) return ghBusy;
  ghBusy = (async () => {
    ghChecked = Date.now();
    const h = { authorization: `Bearer ${token}`, accept: 'application/vnd.github+json', 'user-agent': 'xcoder-hub' };
    const r = await fetch(`https://api.github.com/repos/${REPO}/releases?per_page=10`, { headers: h, signal: AbortSignal.timeout(30_000) });
    if (!r.ok) { logEvent('warn', `app update: GitHub answered ${r.status}`); return; }
    const rel = (await r.json()).filter((x) => /^xcoder-ai-\d+$/.test(x.tag_name) && !x.draft)
      .sort((a, b) => Number(b.tag_name.split('-').pop()) - Number(a.tag_name.split('-').pop()))[0];
    const asset = rel?.assets?.find((a) => /\.apk$/i.test(a.name));
    if (!rel || !asset) return;
    const version = String(rel.name || '').replace(/^Xcoder AI\s*/i, '').trim() || rel.tag_name;
    const cur = readMeta();
    if (cur && cur.tag === rel.tag_name && fs.existsSync(APK)) return;
    if (cur && cmpVersion(cur.version, version) > 0 && fs.existsSync(APK)) return;
    const d = await fetch(`https://api.github.com/repos/${REPO}/releases/assets/${asset.id}`, {
      headers: { ...h, accept: 'application/octet-stream' }, redirect: 'follow', signal: AbortSignal.timeout(300_000) });
    if (!d.ok) { logEvent('warn', `app update: APK download ${d.status}`); return; }
    const buf = Buffer.from(await d.arrayBuffer());
    fs.writeFileSync(`${APK}.tmp`, buf); fs.renameSync(`${APK}.tmp`, APK);
    writeMeta({ version, tag: rel.tag_name, notes: cleanNotes(rel.body), size: buf.length, sha256: crypto.createHash('sha256').update(buf).digest('hex'), at: Date.now(), from: 'github' });
    logEvent('info', `app update: cached Xcoder AI ${version} (${rel.tag_name}) from GitHub`);
  })().catch((e) => logEvent('warn', `app update: ${e.message}`)).finally(() => { ghBusy = null; });
  return ghBusy;
}

// GitHub Actions OIDC: the build proves who it is with a token GitHub signs; the hub checks it against GitHub's keys.
let jwks = { at: 0, keys: [] };
async function verifyActionsToken(token) {
  const [h64, p64, s64] = String(token || '').split('.');
  if (!h64 || !p64 || !s64) throw new Error('bad token');
  const header = JSON.parse(Buffer.from(h64, 'base64url').toString('utf8'));
  const claims = JSON.parse(Buffer.from(p64, 'base64url').toString('utf8'));
  if (Date.now() - jwks.at > 3600_000 || !jwks.keys.some((k) => k.kid === header.kid)) {
    const r = await fetch('https://token.actions.githubusercontent.com/.well-known/jwks', { signal: AbortSignal.timeout(15_000) });
    jwks = { at: Date.now(), keys: (await r.json()).keys || [] };
  }
  const jwk = jwks.keys.find((k) => k.kid === header.kid);
  if (!jwk || header.alg !== 'RS256') throw new Error('unknown key');
  const ok = crypto.verify('RSA-SHA256', Buffer.from(`${h64}.${p64}`), crypto.createPublicKey({ key: jwk, format: 'jwk' }), Buffer.from(s64, 'base64url'));
  if (!ok) throw new Error('bad signature');
  const now = Date.now() / 1000;
  if (claims.iss !== 'https://token.actions.githubusercontent.com') throw new Error('bad issuer');
  if (claims.aud !== 'xcoder-hub') throw new Error('bad audience');
  if (String(claims.repository || '').toLowerCase() !== REPO.toLowerCase()) throw new Error('wrong repository');
  if (claims.ref !== 'refs/heads/main') throw new Error('wrong branch');
  if (!(claims.exp > now) || claims.nbf > now + 60) throw new Error('expired');
  return claims;
}

// ---------------- Gemini ----------------
const GEM = 'https://generativelanguage.googleapis.com/v1beta';
function geminiKeys() {
  return all("SELECT * FROM accounts WHERE provider = 'gemini' AND status NOT IN ('disabled') ORDER BY id ASC")
    .map((a) => { try { return { id: a.id, alias: a.alias, key: decrypt(a.secret_enc) }; } catch { return null; } }).filter((k) => k && k.key);
}
async function gpost(url, key, body, ms = 60_000) {
  const r = await fetch(url, { method: 'POST', headers: { 'content-type': 'application/json', 'x-goog-api-key': key }, body: JSON.stringify(body), signal: AbortSignal.timeout(ms) })
    .catch((e) => ({ ok: false, status: 0, json: async () => ({ error: { message: e.message } }) }));
  const j = await r.json().catch(() => ({}));
  return { ok: r.ok, status: r.status, j };
}
const errOf = (x) => `${x.status || 'network'}: ${String(x.j?.error?.message || 'error').replace(/AIza[\w-]+|AQ\.[\w.-]+/g, '••••').slice(0, 140)}`;

async function testChat(key) {
  for (const model of ['gemini-2.5-flash', 'gemini-2.0-flash', 'gemini-flash-latest']) {
    const x = await gpost(`${GEM}/models/${model}:generateContent`, key, { contents: [{ parts: [{ text: 'Reply with OK' }] }] });
    if (x.ok) return { ok: true, detail: model };
    if (x.status !== 404) return { ok: false, detail: errOf(x) };
  }
  return { ok: false, detail: 'no chat model found' };
}
async function testImage(key) {
  let last = 'no image model found';
  for (const model of ['gemini-2.5-flash-image', 'gemini-2.5-flash-image-preview', 'gemini-2.0-flash-preview-image-generation']) {
    const x = await gpost(`${GEM}/models/${model}:generateContent`, key, { contents: [{ parts: [{ text: 'A tiny red dot on black' }] }],
      generationConfig: { responseModalities: ['TEXT', 'IMAGE'] } }, 120_000);
    if (x.ok && (x.j.candidates?.[0]?.content?.parts || []).some((p) => p.inlineData?.data)) return { ok: true, detail: model };
    if (x.status !== 404 && x.status !== 400) { last = errOf(x); if (x.status === 429) break; }
  }
  return { ok: false, detail: /429/.test(last) ? 'No image quota on this key (image models need billing on most keys).' : last };
}
async function testVideo(key) {
  const r = await fetch(`${GEM}/models?pageSize=1000`, { headers: { 'x-goog-api-key': key }, signal: AbortSignal.timeout(30_000) }).catch(() => null);
  const j = r ? await r.json().catch(() => ({})) : {};
  const veo = (j.models || []).map((m) => String(m.name).replace('models/', '')).filter((n) => /^veo/.test(n));
  if (!veo.length) return { ok: false, detail: 'This key has no Veo video models.' };
  // A probe with no prompt: an access problem answers 403/429, a key with Veo access answers 400 (bad request).
  const pick = veo.find((n) => /veo-3.*fast/.test(n)) || veo[0];
  const x = await gpost(`${GEM}/models/${pick}:predictLongRunning`, key, { instances: [] }, 30_000);
  if (x.status === 403 || x.status === 429) return { ok: false, detail: `Veo needs billing on this key (${x.status}).` };
  return { ok: true, detail: `${pick} (the first real video confirms billing)` };
}
const LIVE = ['gemini-live-2.5-flash-preview', 'gemini-2.5-flash-native-audio-preview-09-2025', 'gemini-2.0-flash-live-001'];
function liveTry(key, model) {
  return new Promise((resolve) => {
    if (typeof WebSocket === 'undefined') { resolve({ ok: false, detail: 'server has no WebSocket client' }); return; }
    let done = false; const end = (v) => { if (done) return; done = true; try { ws.close(); } catch { /* closed */ } resolve(v); };
    const ws = new WebSocket(`wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=${encodeURIComponent(key)}`);
    const t = setTimeout(() => end({ ok: false, detail: 'no answer in 15 s' }), 15_000);
    ws.onopen = () => ws.send(JSON.stringify({ setup: { model: `models/${model}`, generationConfig: { responseModalities: ['AUDIO'] } } }));
    ws.onmessage = async (ev) => {
      let s = ev.data; if (typeof s !== 'string') s = Buffer.from(await (s.arrayBuffer ? s.arrayBuffer() : s)).toString('utf8');
      if (s.includes('setupComplete')) { clearTimeout(t); end({ ok: true, detail: model }); }
    };
    ws.onclose = (ev) => { clearTimeout(t); end({ ok: false, detail: `closed ${ev.code} ${String(ev.reason || '').replace(/AIza[\w-]+|AQ\.[\w.-]+/g, '').slice(0, 120)}` }); };
    ws.onerror = () => {};
  });
}
async function testVoice(key) {
  let last = '';
  for (const m of LIVE) {
    const x = await liveTry(key, m);
    if (x.ok) { setSetting('gemini_live_model', m); return x; }
    last = x.detail;
  }
  return { ok: false, detail: last || 'no Live model answered' };
}

function sseHead(res) { res.writeHead(200, { 'content-type': 'text/event-stream', 'cache-control': 'no-cache', connection: 'keep-alive', 'x-accel-buffering': 'no' }); }
const send = (res, o) => res.write(`data: ${JSON.stringify(o)}\n\n`);

db.exec('CREATE TABLE IF NOT EXISTS app_notices (id INTEGER PRIMARY KEY, at INTEGER NOT NULL, title TEXT, text TEXT, kind TEXT)');
/** One notice for the phone (and an ntfy ring if configured). */
export function addNotice(title, text, kind = 'info') {
  run('INSERT INTO app_notices (at, title, text, kind) VALUES (?, ?, ?, ?)', Date.now(), String(title).slice(0, 120), String(text).slice(0, 300), kind);
  logEvent('info', `notice: ${title}`);
}

export function mountAppApi4(app) {
  // ---------- CI upload (outside /api/app: GitHub's OIDC token instead of the owner key) ----------
  app.post('/api/ci/xcoder-apk', express.raw({ type: '*/*', limit: '300mb' }), async (req, res) => {
    try {
      const claims = await verifyActionsToken(String(req.headers.authorization || '').replace(/^Bearer\s+/i, ''));
      if (!Buffer.isBuffer(req.body) || req.body.length < 100_000) { res.status(400).json({ error: 'no apk' }); return; }
      const version = String(req.query.version || '').slice(0, 40);
      const tag = String(req.query.tag || '').slice(0, 40);
      if (!/^\d+(\.\d+)*$/.test(version)) { res.status(400).json({ error: 'bad version' }); return; }
      fs.writeFileSync(`${APK}.tmp`, req.body); fs.renameSync(`${APK}.tmp`, APK);
      writeMeta({ version, tag, notes: cleanNotes(Buffer.from(String(req.query.notes || ''), 'base64').toString('utf8')), size: req.body.length,
        sha256: crypto.createHash('sha256').update(req.body).digest('hex'), at: Date.now(), from: `ci run ${claims.run_number || ''}`.trim() });
      logEvent('info', `app update: Xcoder AI ${version} (${tag}) uploaded by the build`);
      // 0.7.1: ONE phone notification when a release is finished (build passed, APK on the hub) — not one per task.
      const notes = cleanNotes(Buffer.from(String(req.query.notes || ''), 'base64').toString('utf8'));
      const items = notes.split('\n').filter((l) => /^\s*[-*•]/.test(l)).length;
      addNotice(`✅ All done: Xcoder AI ${version} ready to install`, `${items ? `${items} change${items === 1 ? '' : 's'}, ` : ''}build passed. Open the app to update.`, 'release');
      res.json({ ok: true });
    } catch (err) {
      logEvent('warn', `app update upload refused: ${err.message}`);
      res.status(401).json({ error: 'refused' });
    }
  });

  // ---------- 0.8.0: web providers (the owner's own chat-site accounts; the owner always sends) ----------
  app.post('/api/app/handoff-context', (req, res) => {
    const msgs = (Array.isArray(req.body?.messages) ? req.body.messages : []).map((m) => ({ role: m.role === 'assistant' ? 'assistant' : 'user', content: String(m.content || '').slice(0, 60_000) }));
    const text = handoffText({ chatId: safeId(req.body?.chatId), messages: msgs, full: req.body?.full === true, limit: Number(req.body?.limit) || 8000 });
    res.json({ text, length: text.length });
  });
  app.post('/api/app/weblog', (req, res) => {
    // 0.8.1: why a website account's page is blank (load / console errors from the in-app browser), secrets removed
    const msg = scrubSecrets(String(req.body?.msg || '')).replace(/\s+/g, ' ').slice(0, 300);
    if (msg) logEvent('warn', `web provider ${String(req.body?.site || 'site').slice(0, 40)}: ${msg}`);
    res.json({ ok: true });
  });
  app.post('/api/app/webreply', (req, res) => {
    const chatId = safeId(req.body?.chatId); const text = String(req.body?.text || '').slice(0, 400_000);
    if (!chatId || !text.trim()) { res.status(400).json({ error: 'nothing to bring in' }); return; }
    const r = takeWebReply(chatId, text);
    let preview = null;
    if (r.html) preview = buildPreview({ chatId, text: '```html\n' + r.html + '\n```', request: String(req.body?.label || 'Website') });
    void updateChatState(chatId, String(req.body?.ask || ''), text, runCheap);
    logEvent('info', `web reply into ${chatId} from ${String(req.body?.label || 'a website').slice(0, 60)}: ${r.edited.length} edited, ${r.saved.length} saved`);
    res.json({ ok: true, edited: r.edited, failed: r.failed, diff: r.diff, saved: r.saved, preview });
  });

  // ---------- 0.9.1: who's working (provider → account → model slots) and the gatekeeper approvals ----------
  app.get('/api/app/workers', (req, res) => {
    const st = slotStats(); const busyKeys = new Set(st.keys);
    const jobsRunning = all("SELECT provider, account_id, model FROM jobs WHERE status = 'running'");
    const providers = []; let slots = 0; let busyN = 0;
    for (const pid of all("SELECT DISTINCT provider FROM accounts WHERE status <> 'disabled'").map((r) => r.provider)) {
      const p = getProvider(pid); if (!p?.wired) continue;
      const cli = p.kind === 'cli';
      const models = all('SELECT model FROM models WHERE provider = ? AND enabled = 1 AND healthy = 1 AND COALESCE(paid, 0) = 0 ORDER BY brain DESC', pid).map((r) => r.model);
      const accounts = all("SELECT id, alias, status, reserve, cooldown_until FROM accounts WHERE provider = ? AND status <> 'disabled' ORDER BY reserve ASC, id ASC", pid).map((a) => {
        const backup = Boolean(Number(a.reserve)); const resting = a.status === 'cooling' && Number(a.cooldown_until) > Date.now();
        const ms = cli ? [] : models.filter((m) => keyAllowed(a.id, pid, m));
        const busyModels = cli ? [] : ms.filter((m) => busyKeys.has(`${a.id}|${m}`) || jobsRunning.some((j) => Number(j.account_id) === a.id && j.model === m));
        const busy = cli ? (busyKeys.has(String(a.id)) || jobsRunning.some((j) => Number(j.account_id) === a.id)) : busyModels.length > 0;
        const n = backup || resting ? 0 : (cli ? 1 : ms.length);
        slots += n; busyN += cli ? (busy ? 1 : 0) : busyModels.length;
        return { alias: a.alias, backup, resting, slots: n, busy, busyModels: busyModels.slice(0, 8), models: ms.length };
      });
      providers.push({ provider: pid, label: p.label, kind: p.kind, accounts });
    }
    res.json({ slots, busy: busyN, running: st.running, peak: st.peak, providers });
  });
  app.get('/api/app/gate', (req, res) => res.json({ approved: approvedList() }));
  app.post('/api/app/gate', (req, res) => {
    let { provider, model } = req.body || {}; const { hours, revokeIt, modelId } = req.body || {};
    if (modelId) { const r = get('SELECT provider, model FROM models WHERE id = ?', Number(modelId)); if (r) { provider = r.provider; model = r.model; } }
    if (!provider || !model) { res.status(400).json({ error: 'provider and model' }); return; }
    if (revokeIt) revoke(String(provider), String(model)); else approve(String(provider), String(model), Number(hours) || 6);
    res.json({ approved: approvedList() });
  });

  // ---------- 0.7.1: notices for the phone (checked by the app in the background every 15 min) ----------
  app.get('/api/app/notices', (req, res) => {
    const since = Number(req.query.since) || 0;
    res.json({ now: Date.now(), notices: all('SELECT id, at, title, text, kind FROM app_notices WHERE at > ? ORDER BY at ASC LIMIT 20', since) });
  });

  // ---------- update ----------
  app.get('/api/app/update', async (req, res) => {
    await Promise.race([syncFromGitHub(false), new Promise((r) => setTimeout(r, 8000))]);
    const m = readMeta();
    if (!m || !fs.existsSync(APK)) { res.json({ version: null, notes: '', url: null, newer: false }); return; }
    const current = String(req.query.current || '');
    res.json({ version: m.version, tag: m.tag || '', notes: m.notes || '', url: '/api/app/update/apk', size: m.size || fs.statSync(APK).size,
      sha256: m.sha256 || '', newer: current ? cmpVersion(m.version, current) > 0 : true });
  });
  app.get('/api/app/update/apk', async (req, res) => {
    if (!fs.existsSync(APK)) await syncFromGitHub(true);
    if (!fs.existsSync(APK)) { res.status(404).json({ error: 'No update on the hub yet.' }); return; }
    const m = readMeta() || {};
    res.setHeader('content-type', 'application/vnd.android.package-archive');
    res.setHeader('content-disposition', `attachment; filename="XcoderAI-${m.version || 'latest'}.apk"`);
    res.sendFile(APK);
  });
  app.post('/api/app/update/token', (req, res) => {
    const t = String(req.body?.token || '').trim();
    if (!t) { setSetting('github_token_enc', ''); res.json({ ok: true, has: false }); return; }
    if (t.length < 20) { res.status(400).json({ error: 'That token looks too short.' }); return; }
    setSetting('github_token_enc', encrypt(t));
    ghChecked = 0; void syncFromGitHub(true);
    res.json({ ok: true, has: true });
  });
  app.get('/api/app/update/token', (req, res) => res.json({ has: Boolean(ghToken()) }));

  // ---------- chat jobs ----------
  app.post('/api/app/chatjobs', (req, res) => {
    try {
      const id = createChatJob({ chatId: req.body?.chatId, messages: req.body?.messages, mode: req.body?.mode, modelId: req.body?.modelId, files: req.body?.files,
        work: req.body?.work === true });
      res.json({ ok: true, id });
    } catch (e) { res.status(400).json({ error: e.message }); }
  });
  app.get('/api/app/chatjobs', (req, res) => {
    const chat = safeId(req.query.chat);
    const rows = chat ? all('SELECT * FROM app_chat_jobs WHERE chat_id = ? ORDER BY created_at DESC LIMIT 5', chat)
      : all("SELECT * FROM app_chat_jobs WHERE status IN ('running','paused') ORDER BY created_at DESC LIMIT 20");
    res.json({ jobs: rows.map((r) => ({ ...jobOut(r), text: undefined })) });
  });
  app.get('/api/app/chatjobs/:id', (req, res) => {
    const row = get('SELECT * FROM app_chat_jobs WHERE id = ?', safeId(req.params.id));
    if (!row) { res.status(404).json({ error: 'not found' }); return; }
    res.json(jobOut(row, req.query.from));
  });
  app.get('/api/app/chatjobs/:id/stream', (req, res) => {
    const id = safeId(req.params.id);
    const row = get('SELECT * FROM app_chat_jobs WHERE id = ?', id);
    if (!row) { res.status(404).json({ error: 'not found' }); return; }
    sseHead(res);
    const first = jobOut(row, 0);
    const from = Math.min(Number(req.query.from) || 0, first.len);
    if (first.model) send(res, { model: first.model });
    send(res, { steps: first.steps || [] });
    send(res, { sync: first.text, from: 0, have: from });
    if (!isLive(id)) { send(res, { status: row.status, error: row.error || '', done: true }); res.end(); return; }
    send(res, { status: 'running' });
    const ping = setInterval(() => res.write(': ping\n\n'), 15_000);
    const off = subscribe(id, (ev) => { send(res, ev); if (ev.done) { clearInterval(ping); off(); res.end(); } });
    res.on('close', () => { clearInterval(ping); off(); });
  });
  app.post('/api/app/chatjobs/:id/cancel', (req, res) => res.json({ ok: cancelChatJob(safeId(req.params.id)) }));
  app.post('/api/app/chatjobs/:id/continue', (req, res) => res.json({ ok: continueChatJob(safeId(req.params.id)) }));

  // ---------- Gemini key ----------
  app.get('/api/app/gemini', (req, res) => {
    const k = geminiKeys();
    res.json({ has: k.length > 0, count: k.length, masked: k[0] ? mask(k[0].key) : '', alias: k[0]?.alias || '' });
  });
  app.post('/api/app/gemini', async (req, res) => {
    const key = String(req.body?.key || '').trim();
    if (!/^(AIza[\w-]{20,}|AQ\.[\w.-]{20,})$/.test(key)) { res.status(400).json({ error: 'That doesn\'t look like a Gemini key (it starts with AIza or AQ.).' }); return; }
    const hash = keyHash(key);
    const dup = get("SELECT alias FROM accounts WHERE provider = 'gemini' AND key_hash = ?", hash);
    if (dup) { run("UPDATE accounts SET status = 'ready' WHERE provider = 'gemini' AND key_hash = ? AND status = 'disabled'", hash); res.json({ ok: true, alias: dup.alias, already: true }); return; }
    const r = await fetch(`${GEM}/models?pageSize=5`, { headers: { 'x-goog-api-key': key }, signal: AbortSignal.timeout(20_000) }).catch(() => null);
    if (r && (r.status === 400 || r.status === 401 || r.status === 403)) { res.status(400).json({ error: 'Google refused this key. Check it in AI Studio.' }); return; }
    const provider = getProvider('gemini');
    const alias = randomAlias(provider.short);
    insertAccount({ provider: 'gemini', alias, kind: 'api', channel: 'api', secretEnc: encrypt(key), keyHash: hash });
    rebalanceReserves('gemini');
    let models = [];
    try { models = await provider.discover({ account: { alias }, secret: key }); } catch { models = []; }
    const added = addDiscoveredModels('gemini', models.map((e) => (typeof e === 'string' ? { id: e } : e)));
    logEvent('info', `app: Gemini key ${alias} saved from Settings (${added} new models)`);
    res.json({ ok: true, alias, models: added });
  });
  app.post('/api/app/gemini/test', async (req, res) => {
    const k = geminiKeys()[0];
    if (!k) { res.status(400).json({ error: 'Save a Gemini key first.' }); return; }
    const [chat, image, video, voice] = await Promise.all([testChat(k.key), testImage(k.key), testVideo(k.key), testVoice(k.key)]
      .map((p) => p.catch((e) => ({ ok: false, detail: e.message }))));
    logEvent('info', `app: Gemini test ${k.alias}: chat ${chat.ok ? 'ok' : 'no'}, image ${image.ok ? 'ok' : 'no'}, video ${video.ok ? 'ok' : 'no'}, voice ${voice.ok ? 'ok' : 'no'}`);
    res.json({ alias: k.alias, chat, image, video, voice });
  });
  // Voice: key + the Live model that worked in the last test (the app falls back through its own list).
  app.get('/api/app/voice', (req, res) => {
    const k = geminiKeys()[0];
    res.json({ key: k ? k.key : '', model: setting('gemini_live_model', '') || '' });
  });

  // ---------- CLI accounts ----------
  app.get('/api/app/cli', (req, res) => res.json({ clis: cliStatus() }));
  app.post('/api/app/cli/:kind/login', (req, res) => {
    try { res.json(startCliLogin(String(req.params.kind), { key: req.body?.key, accountId: req.body?.accountId })); }
    catch (e) { res.status(400).json({ error: e.message }); }
  });
  app.get('/api/app/cli/login/:sid', (req, res) => {
    const s = cliLoginSession(safeId(req.params.sid));
    if (!s) { res.status(404).json({ error: 'This sign-in has expired.' }); return; }
    res.json(s);
  });
  app.post('/api/app/cli/login/:sid/input', (req, res) => {
    try { res.json(cliLoginInput(safeId(req.params.sid), req.body?.text)); } catch (e) { res.status(400).json({ error: e.message }); }
  });
  app.post('/api/app/cli/login/:sid/cancel', (req, res) => { cancelCliLogin(safeId(req.params.sid)); res.json({ ok: true }); });
  app.post('/api/app/cli/account/:id/check', async (req, res) => {
    const a = get('SELECT provider FROM accounts WHERE id = ?', Number(req.params.id));
    if (!a || !CLI_KINDS[a.provider]) { res.status(404).json({ error: 'Not a CLI account.' }); return; }
    try { res.json(await checkCliAccount(Number(req.params.id))); } catch (e) { res.status(400).json({ error: e.message }); }
  });

  // ---------- profile picture (kept on the hub so it survives a reinstall) ----------
  const AVATAR = path.join(UPD, '..', 'app-avatar');
  app.post('/api/app/avatar', express.raw({ type: '*/*', limit: '12mb' }), (req, res) => {
    if (!Buffer.isBuffer(req.body) || req.body.length < 16) { res.status(400).json({ error: 'no image' }); return; }
    const mime = /^image\/(png|jpeg|webp|gif)$/.test(String(req.headers['content-type'] || '')) ? String(req.headers['content-type']) : 'image/jpeg';
    fs.writeFileSync(AVATAR, req.body);
    setSetting('app_avatar_mime', mime);
    setSetting('app_avatar_at', String(Date.now()));
    // 0.5.1: a picture set from a link keeps its link too (the cached copy survives the link dying).
    setSetting('app_avatar_url', /^https?:\/\//.test(String(req.query.url || '')) ? String(req.query.url).slice(0, 2000) : '');
    res.json({ ok: true, at: Number(setting('app_avatar_at', '0')) });
  });
  app.get('/api/app/avatar', (req, res) => {
    if (!fs.existsSync(AVATAR)) { res.status(404).json({ error: 'none' }); return; }
    res.setHeader('content-type', setting('app_avatar_mime', 'image/jpeg'));
    res.setHeader('x-avatar-at', setting('app_avatar_at', '0'));
    if (setting('app_avatar_url', '')) res.setHeader('x-avatar-url', encodeURI(setting('app_avatar_url', '')));
    res.send(fs.readFileSync(AVATAR));
  });
  app.delete('/api/app/avatar', (req, res) => {
    try { fs.rmSync(AVATAR, { force: true }); } catch { /* gone */ }
    setSetting('app_avatar_at', String(Date.now()));
    res.json({ ok: true });
  });

  // ---------- 0.6.2: per-account model browser ----------
  app.get('/api/app/accounts/:id/models', async (req, res) => {
    const id = Number(req.params.id);
    let out = accountModels(id);
    if (out) out.autotest = autoTestStatus(out.account.provider);
    if (!out) { res.status(404).json({ error: 'Account not found.' }); return; }
    if (!out.models.length || req.query.rescan === '1') {
      try { await scanAccount(id); } catch (e) { out = { ...accountModels(id), scanError: String(e.message).slice(0, 200) }; res.json(out); return; }
      out = accountModels(id);
      out.autotest = autoTestStatus(out.account.provider);
    }
    res.json(out);
  });
  app.post('/api/app/accounts/:id/models/test', async (req, res) => {
    const id = Number(req.params.id);
    try {
      if (req.body?.all) { res.json({ started: true, testing: testAll(id, { onlyUntested: Boolean(req.body?.onlyUntested) }) }); return; }
      res.json(await testModel(id, String(req.body?.model || '')));
    } catch (e) { res.status(400).json({ error: e.message }); }
  });
  app.post('/api/app/accounts/:id/models/ask', async (req, res) => {
    try { res.json(await askModel(Number(req.params.id), String(req.body?.model || ''), String(req.body?.text || ''))); }
    catch (e) { res.status(400).json({ error: String(e?.output || e?.message || 'error').slice(-400) }); }
  });

  // Automatic model testing: status per provider, and pause / resume.
  app.get('/api/app/autotest', (req, res) => res.json(autoTestStatus(String(req.query.provider || ''))));
  app.post('/api/app/autotest', (req, res) => { setAutoTestPaused(req.body?.paused === true); res.json(autoTestStatus(String(req.body?.provider || ''))); });

  // ---------- 0.6.2: parallel chat (swarm) setting ----------
  app.get('/api/app/settings/swarm', (req, res) => res.json({ mode: setting('app_swarm', 'auto') || 'auto' }));
  app.post('/api/app/settings/swarm', (req, res) => { const m = req.body?.mode === 'off' ? 'off' : 'auto'; setSetting('app_swarm', m); res.json({ mode: m }); });

  // ---------- 0.5.1: website previews and chat names ----------
  app.post('/api/app/previews', (req, res) => {
    const text = String(req.body?.text || '');
    if (!/```/.test(text)) { res.status(400).json({ error: 'No code in this reply.' }); return; }
    res.json(buildPreview({ chatId: safeId(req.body?.chatId), text: text.slice(0, 400_000), request: String(req.body?.request || '').slice(0, 2000) }));
  });
  app.get('/api/app/previews', (req, res) => res.json({ previews: chatPreviews(safeId(req.query.chat)) }));
  app.get('/api/app/previews/:id', (req, res) => {
    const p = getPreview(safeId(req.params.id));
    if (!p) { res.status(404).json({ error: 'not found' }); return; }
    res.json(p);
  });
  app.post('/api/app/chatname', async (req, res) => {
    res.json({ name: await chatName(req.body?.text, req.body?.reply) });
  });

  // ---------- Work mode: plate count ----------
  app.get('/api/app/plate/count', (req, res) => {
    res.json({ ready: Number(get('SELECT COUNT(*) AS c FROM plate WHERE collected = 0')?.c || 0) });
  });

  // ---------- Antigravity CLI with the saved Gemini key ----------
  app.post('/api/app/cli/geminicli/usekey', async (req, res) => {
    try { res.json(await agyUseGeminiKey(Number(req.body?.accountId) || 0)); } catch (e) { res.status(400).json({ error: e.message }); }
  });

  // ---------- Claude (backup) handoffs: the owner presses send in the app's browser ----------
  app.get('/api/app/claude/handoff', (req, res) => {
    const on = !isOff('manager', WEB_CLAUDE);
    res.json({ enabled: on, handoff: currentHandoff() });
  });
  app.post('/api/app/claude/handoff', async (req, res) => {
    const on = !isOff('manager', WEB_CLAUDE);
    try {
      const h = await createHandoff({ chatId: req.body?.chatId, messages: req.body?.messages, note: req.body?.note });
      // Switched off in the role tree: straight to the next Manager.
      res.json({ enabled: on, handoff: on ? h : handOver(h.id, 'Claude (backup) is switched off') });
    } catch (e) { res.status(400).json({ error: e.message }); }
  });
  app.post('/api/app/claude/handoff/:id/limit', (req, res) => res.json({ handoff: handOver(safeId(req.params.id), 'marked "limit reached" by the owner') }));
  app.post('/api/app/claude/handoff/:id/done', (req, res) => { closeHandoff(safeId(req.params.id)); res.json({ ok: true }); });
  app.get('/api/app/claude/handoff/:id', (req, res) => res.json({ handoff: handoffOut(get('SELECT * FROM app_claude WHERE id = ?', safeId(req.params.id))) }));

  // ---------- role tree ----------
  app.post('/api/app/roles/toggle', (req, res) => {
    const role = String(req.body?.role || ''); const key = String(req.body?.key || '');
    try { setOff(role, key, req.body?.on === false); res.json({ ok: true, roles: rolesView() }); } catch (e) { res.status(400).json({ error: e.message }); }
  });
  app.get('/api/app/roles', (req, res) => res.json({ roles: rolesView(), options: roleOptions(), plannedAt: plannedAt() }));
  app.post('/api/app/roles/replan', (req, res) => { planRoles('owner asked'); res.json({ ok: true, roles: rolesView(), plannedAt: plannedAt() }); });
  app.post('/api/app/roles/lock', (req, res) => {
    const role = String(req.body?.role || '');
    try { setLocked(role, req.body?.locked !== false); res.json({ ok: true, roles: rolesView(), plannedAt: plannedAt() }); } catch (e) { res.status(400).json({ error: e.message }); }
  });

  // ---------- OmniRouter (the 'kaggle' provider: OmniRoute running in a Kaggle notebook) ----------
  // Its settings page lives on the notebook's own tunnel; only the owner gets the address.
  app.get('/api/app/omnirouter', (req, res) => {
    const accounts = all("SELECT * FROM accounts WHERE provider = 'kaggle' ORDER BY id ASC").map((a) => {
      let base = ''; try { base = parseKaggleSecret(decrypt(a.secret_enc)).base; } catch { base = ''; }
      let dashboard = '';
      try { if (base) { const u = new URL(base); dashboard = `${u.origin}/dashboard`; } } catch { dashboard = ''; }
      return { id: a.id, alias: a.alias, status: a.status, dashboard };
    });
    res.json({ accounts });
  });
  app.post('/api/app/roles', (req, res) => {
    try { setRoleList(String(req.body?.role || ''), req.body?.list); res.json({ ok: true, roles: rolesView() }); }
    catch (e) { res.status(400).json({ error: e.message }); }
  });
}
