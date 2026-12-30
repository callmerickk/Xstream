// Xcoder AI app API (owner only): models ranked strongest first, chat with silent ordered fallback (SSE),
// keys (add with host + key, detect, test, reveal, delete), dashboard stats and server health.
// Auth: "Authorization: Bearer <owner key>" (the same owner key as the MCP connector).

import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import { execFileSync } from 'node:child_process';

import { keyAllowed, keysFor, perKey } from './keymodels.js';
import { all, get, run, db, logEvent, insertAccount, getAccount, deleteAccount, randomAlias } from './db.js';
import { encrypt, decrypt, mask } from './secrets.js';
import { getProvider, listProviders, parseCustom } from './providers/index.js';
import { addDiscoveredModels, discoverAll } from './models.js';
import { testAllInBackground } from './testall.js';
import { keyHash, rebalanceReserves } from './scale.js';
import { filesText, modeModels } from './appapi2.js';
import { bus, notify, kindOf } from './bus.js';
import { cliSpeed } from './clis.js';
import { capOf } from './caps.js';

db.exec(`CREATE TABLE IF NOT EXISTS app_requests (id INTEGER PRIMARY KEY, at INTEGER NOT NULL, provider TEXT, model TEXT, ok INTEGER, ms INTEGER)`);

function safeEq(a, b) {
  const ha = crypto.createHash('sha256').update(String(a || '')).digest();
  const hb = crypto.createHash('sha256').update(String(b || '')).digest();
  return crypto.timingSafeEqual(ha, hb);
}
// 0.6: the web app at /app signs in once with the owner key and then uses a session cookie (HttpOnly, SameSite=Strict).
db.exec('CREATE TABLE IF NOT EXISTS app_sessions (hash TEXT PRIMARY KEY, created_at INTEGER NOT NULL, last_at INTEGER NOT NULL)');
const SESSION_DAYS = 30;
const sidHash = (sid) => crypto.createHash('sha256').update(`xapp:${sid}`).digest('hex');
function cookieOf(req, name) {
  for (const part of String(req.headers.cookie || '').split(';')) {
    const i = part.indexOf('='); if (i < 0) continue;
    if (part.slice(0, i).trim() === name) return decodeURIComponent(part.slice(i + 1).trim());
  }
  return '';
}
function sessionOk(req) {
  const sid = cookieOf(req, 'xapp');
  if (!sid) return false;
  const row = get('SELECT * FROM app_sessions WHERE hash = ?', sidHash(sid));
  if (!row || Date.now() - row.last_at > SESSION_DAYS * 86400_000) return false;
  if (Date.now() - row.last_at > 3600_000) run('UPDATE app_sessions SET last_at = ? WHERE hash = ?', Date.now(), row.hash);
  return true;
}
function ownerAuth(req, res, next) {
  const got = String(req.headers.authorization || '').replace(/^Bearer\s+/i, '');
  if (got && process.env.MCP_TOKEN && safeEq(got, process.env.MCP_TOKEN)) return next();
  if (sessionOk(req)) return next();
  res.status(401).json({ error: 'unauthorized' });
}
/** Announce every successful write, so the phone and the web app refresh each other. */
function busTap(req, res, next) {
  if (req.method !== 'GET') res.on('finish', () => { if (res.statusCode < 400) { const k = kindOf(req.path); if (k) notify(k.type, { ...k, id: k.id || (typeof req.body?.id === 'string' ? req.body.id : '') }); } });
  next();
}

// Strength by model family (higher = stronger); unknown models keep the hub's own brain score.
const FAMILY = [
  [/opus/i, 99], [/glm-5|glm-4\.[5-9]/i, 88], [/kimi-k2\.5|minimax-m2|qwen3\.5/i, 87], [/gpt-5(\.\d)?(-codex)?(?!-mini|-nano)/i, 97], [/sonnet-4|claude-4|sonnet-5/i, 96], [/gemini-(3|2\.5)-pro/i, 95],
  [/\bo3\b|o4-mini-high/i, 93], [/deepseek-(r1|reasoner)/i, 91], [/deepseek-(v3|chat)/i, 90], [/kimi-k2/i, 88], [/qwen3-coder|qwen3-235b/i, 87],
  [/gpt-4\.1|gpt-4o(?!-mini)/i, 84], [/llama-4-maverick/i, 83], [/gemini-(3|2\.5)-flash(?!-lite)/i, 82], [/mistral-large|devstral/i, 80],
  [/llama-3\.3-70b|llama-4-scout/i, 76], [/gpt-5-mini|haiku/i, 75], [/qwen/i, 70], [/gemma/i, 60], [/mini|lite|nano|8b|7b|3b/i, 40],
];
export function strength(row) {
  const id = String(row.model || '');
  for (const [re, s] of FAMILY) if (re.test(id)) return s;
  return Number(row.brain) || 30;
}
const label = (row) => String(row.model || '').split('|').pop();

/** Usable accounts for a provider right now (api/cli/remote that can run, not disabled, not cooling). */
function accountsFor(provider, model) {
  const now = Date.now();
  let rows = all("SELECT * FROM accounts WHERE provider = ? AND status NOT IN ('disabled','needs_check') AND (cooldown_until IS NULL OR cooldown_until < ?) ORDER BY uses_today ASC, id ASC", provider, now);
  if (provider === 'custom') { const alias = String(model || '').split('|')[0]; rows = rows.filter((a) => a.alias === alias); }
  return rows.filter((a) => keyAllowed(a.id, provider, model));   // 0.6.8: per-key OpenRouter models
}

// 0.6.6: a model that tested green (working, free) in an account's model browser is green everywhere. Before, the
// hub-wide health sweep marked a model red on any error, including OpenRouter's free per-minute/per-day limits,
// so the working OpenRouter models (GLM and others) vanished from the home picker while the browser showed them green.
function priceOf(m, col) {
  try { const v = get(`SELECT MAX(am.${col}) AS p FROM app_acct_models am JOIN accounts a ON a.id = am.account_id WHERE a.provider = ? AND am.model = ?`, m.provider, m.model)?.p; return v == null ? null : Number(v); } catch { return null; }
}
let greenAt = 0;
function syncGreen() {
  if (Date.now() - greenAt < 60_000) return;
  greenAt = Date.now();
  try {
    const rows = all(`SELECT a.provider, am.model, MAX(am.last_test) AS lt, MAX(am.ctx) AS ctx FROM app_acct_models am JOIN accounts a ON a.id = am.account_id
      WHERE am.status = 'ok' AND a.status <> 'disabled' GROUP BY a.provider, am.model`);
    for (const r of rows) {
      const m = get('SELECT * FROM models WHERE provider = ? AND model = ?', r.provider, r.model);
      if (!m) {
        run("INSERT INTO models (provider, model, tier, brain, ctx, enabled, healthy, last_test, out_mod) VALUES (?, ?, 'worker', 50, ?, 1, 1, ?, 'text')",
          r.provider, r.model, Number(r.ctx) > 0 ? Number(r.ctx) : 32000, Number(r.lt) || Date.now());
      } else if (!Number(m.paid) && !Number(m.healthy) && Number(r.lt || 0) >= Number(m.last_test || 0)) {
        // the browser's test is newer than the sweep's failure: it works
        run('UPDATE models SET healthy = 1, last_error = NULL WHERE id = ?', m.id);
        if (!Number(m.enabled) && /auto-test|limit|429|rate|per[- ]day/i.test(String(m.last_error || ''))) run('UPDATE models SET enabled = 1 WHERE id = ?', m.id);
      }
    }
  } catch { /* no browser table yet */ }
}

/** The models offered for chat. Only green, free ones: red never, paid (yellow) never — those live only in the
 *  provider's "Uses credit" list. listAll keeps models whose accounts are all resting (shown, sorted after). */
export function rankedModels({ listAll = false } = {}) {
  syncGreen();
  const providers = new Map(listProviders().map((p) => [p.id, p]));
  const now = Date.now();
  return all('SELECT * FROM models WHERE enabled = 1 AND COALESCE(paid, 0) = 0').filter((m) => !perKey(m.provider, m.model)).filter((m) => {   // 0.7.2: OpenRouter: free models only
    const p = getProvider(m.provider);
    return p && p.wired && !['freebuff', 'freebuffweb', 'arena', 'claude'].includes(m.provider);   // 0.5: Claude CLI = Manager only   // paused providers never offered
  }).map((m) => {
    const accs = all('SELECT status, cooldown_until FROM accounts WHERE provider = ?', m.provider);
    const usable = accountsFor(m.provider, m.model).length;
    const cooling = accs.filter((a) => a.status === 'cooling' || Number(a.cooldown_until) > now).length;
    const health = Number(m.healthy) ? (Number(m.cooldown_until) > now ? 'warn' : 'ok') : (Number(m.last_test) ? 'down' : 'untested');
    return {
      id: m.id, provider: m.provider, providerLabel: providers.get(m.provider)?.label || m.provider, model: m.model, name: label(m),
      strength: strength(m), health, ms: m.last_ms || null, available: usable > 0,
      limitPct: accs.length ? Math.round(100 * cooling / accs.length) : 0,
      paid: Boolean(Number(m.paid)), cap: capOf(m.provider, m.model) || null, outMod: m.out_mod || 'text',
      priceIn: null, priceOut: null,   // 0.6.8 (owner): no price / credit labels
      keys: keysFor(m.provider, m.model),   // 0.6.8: the keys a non-free OpenRouter model works on ("works on or-…")
    };
  // 0.6.5: failing (red) models are never listed; paid ones come last (used only when picked or after free ones fail).
  // 0.6.6 (owner): only what really works now — its last real test passed and an account is ready. Resting,
  // cooling or untested models are not offered (no green for something that can't answer right now).
  }).filter((m) => m.available && m.health === 'ok')
    .sort((a, b) => b.available - a.available || (b.health === 'ok') - (a.health === 'ok') || b.strength - a.strength || (a.ms || 9e9) - (b.ms || 9e9));
}

function sse(res, obj) { res.write(`data: ${JSON.stringify(obj)}\n\n`); }

const SYSTEM = {
  chat: 'You are Xcoder AI, the owner\'s personal assistant. Be clear and concise. Use Markdown; put code in fenced blocks.',
  code: 'You are Xcoder AI in Code mode: a senior engineer. Give complete, working code in fenced blocks with the file path on the first line as a comment, then a one-line summary.',
};

// --- detection of a pasted key ---------------------------------------------------------------
function detect(key, host) {
  const k = String(key || '').trim(); const h = String(host || '').trim();
  if (h) {
    const base = /^https?:\/\//i.test(h) ? h : `https://${h}`;
    if (/api\.anthropic\.com/i.test(base)) return { provider: 'anthropic' };
    if (/api\.openai\.com/i.test(base)) return { provider: 'openai' };
    if (/api\.groq\.com/i.test(base)) return { provider: 'groq' };
    if (/api\.deepseek\.com/i.test(base)) return { provider: 'deepseek' };
    if (/openrouter\.ai/i.test(base)) return { provider: 'openrouter' };
    if (/generativelanguage\.googleapis\.com/i.test(base)) return { provider: 'gemini' };
    return { provider: 'custom', base: base.replace(/\/+$/, '') };
  }
  if (k.startsWith('sk-ant-')) return { provider: 'anthropic' };
  if (k.startsWith('sk-or-')) return { provider: 'openrouter' };
  if (k.startsWith('gsk_')) return { provider: 'groq' };
  if (k.startsWith('AIza') || k.startsWith('AQ.')) return { provider: 'gemini' };
  if (k.startsWith('sk-proj-') || k.startsWith('sk-svcacct-')) return { provider: 'openai' };
  if (/^sk-[a-f0-9]{32}$/.test(k)) return { provider: 'deepseek' };
  if (k.startsWith('sk-')) return { provider: 'openai' };
  return { provider: null };
}

function keyOut(a) {
  let clear = ''; try { clear = a.secret_enc ? decrypt(a.secret_enc) : ''; } catch { clear = ''; }
  const custom = a.provider === 'custom' || a.provider === 'kaggle' ? parseCustom(clear) : null;
  const p = getProvider(a.provider);
  return { id: a.id, provider: a.provider, providerLabel: p?.label || a.provider, alias: a.alias, status: a.status,
    usesToday: a.uses_today || 0, masked: mask(custom ? custom.key : clear) || '••••', host: custom?.base || (p?.id ? hostOf(a.provider) : '') };
}
function hostOf(id) {
  return ({ anthropic: 'api.anthropic.com', openai: 'api.openai.com', groq: 'api.groq.com', deepseek: 'api.deepseek.com',
    openrouter: 'openrouter.ai', gemini: 'generativelanguage.googleapis.com', freellmapi: 'local', kaggle: 'OmniRouter (Kaggle notebook)' })[id] || '';
}

function readStatus() { try { return fs.readFileSync('/home/ubuntu/cloud-android.status', 'utf8').trim(); } catch { return ''; } }

export function mountAppApi(app) {
  // Web app sign-in (outside /api/app): the owner key or the connector link → a session cookie.
  app.post('/api/app-login', (req, res) => {
    let key = String(req.body?.key || '').trim();
    if (key.includes('/mcp/')) key = key.split('/mcp/')[1].split(/[?#/]/)[0];
    if (!key || !process.env.MCP_TOKEN || !safeEq(key, process.env.MCP_TOKEN)) { res.status(401).json({ error: 'That key wasn\'t accepted.' }); return; }
    const sid = crypto.randomBytes(32).toString('base64url');
    run('INSERT INTO app_sessions (hash, created_at, last_at) VALUES (?, ?, ?)', sidHash(sid), Date.now(), Date.now());
    res.setHeader('set-cookie', `xapp=${sid}; Path=/; HttpOnly; Secure; SameSite=Strict; Max-Age=${SESSION_DAYS * 86400}`);
    logEvent('info', 'web app: signed in');
    res.json({ ok: true });
  });
  app.post('/api/app-logout', (req, res) => {
    const sid = cookieOf(req, 'xapp');
    if (sid) run('DELETE FROM app_sessions WHERE hash = ?', sidHash(sid));
    res.setHeader('set-cookie', 'xapp=; Path=/; HttpOnly; Secure; SameSite=Strict; Max-Age=0');
    res.json({ ok: true });
  });

  app.use('/api/app', ownerAuth, busTap);

  // Live updates for the phone and the web app (Server-Sent Events).
  app.get('/api/app/live', (req, res) => {
    res.writeHead(200, { 'content-type': 'text/event-stream', 'cache-control': 'no-cache', connection: 'keep-alive', 'x-accel-buffering': 'no' });
    res.write(`data: ${JSON.stringify({ type: 'hello', at: Date.now() })}\n\n`);
    const on = (ev) => res.write(`data: ${JSON.stringify(ev)}\n\n`);
    bus.on('ev', on);
    const ping = setInterval(() => res.write(': ping\n\n'), 20_000);
    req.on('close', () => { clearInterval(ping); bus.off('ev', on); });
  });

  app.get('/api/app/models', (req, res) => res.json({ models: rankedModels({ listAll: true }) }));

  app.post('/api/app/chat', async (req, res) => {
    const msgs = Array.isArray(req.body?.messages) ? req.body.messages.slice(-30)
      .map((m) => ({ role: m.role === 'assistant' ? 'assistant' : 'user', content: String(m.content || '').slice(0, 60000) })) : [];
    if (!msgs.length) { res.status(400).json({ error: 'no messages' }); return; }
    const mode = req.body?.mode === 'code' ? 'code' : 'chat';
    // 0.2: attached files (uploaded in pieces) go to the model as text where they can.
    const ft = filesText(req.body?.files);
    if (ft) msgs[msgs.length - 1].content = `${ft}\n\n${msgs[msgs.length - 1].content}`;
    let order = mode === 'code' ? modeModels('code') : rankedModels();
    const wanted = Number(req.body?.modelId);
    if (wanted) { const i = order.findIndex((m) => m.id === wanted); if (i > 0) order = [order[i], ...order.slice(0, i), ...order.slice(i + 1)]; }
    res.writeHead(200, { 'content-type': 'text/event-stream', 'cache-control': 'no-cache', connection: 'keep-alive', 'x-accel-buffering': 'no' });
    const ac = new AbortController();
    res.on('close', () => ac.abort(new Error('client closed')));
    const messages = [{ role: 'system', content: SYSTEM[mode] }, ...msgs];
    let prev = null;
    for (const m of order.slice(0, 12)) {
      if (ac.signal.aborted) break;
      const provider = getProvider(m.provider);
      const account = accountsFor(m.provider, m.model)[0];
      if (!provider || !account) continue;
      if (prev) sse(res, { note: `${prev.name} reached its limit — continued on ${m.name}` });
      sse(res, { model: { id: m.id, name: m.name, provider: m.providerLabel } });
      let sent = 0; const t0 = Date.now();
      try {
        const secret = account.secret_enc ? decrypt(account.secret_enc) : null;
        const out = await provider.run({
          messages, prompt: msgs[msgs.length - 1].content, system: SYSTEM[mode], account, secret, model: m.model, signal: ac.signal,
          jobId: `app-${Date.now()}`,
          onProgress: (full) => { const t = String(full || ''); if (t.length > sent) { sse(res, { t: t.slice(sent) }); sent = t.length; } },
        });
        const text = String(out?.text || '');
        if (text.length > sent) sse(res, { t: text.slice(sent) });
        if (!text.trim() && !sent) throw new Error('empty answer');
        run('UPDATE accounts SET uses_today = uses_today + 1, last_used = ? WHERE id = ?', Date.now(), account.id);
        run('INSERT INTO app_requests (at, provider, model, ok, ms) VALUES (?, ?, ?, 1, ?)', Date.now(), m.provider, m.model, Date.now() - t0);
        sse(res, { done: true });
        res.end();
        return;
      } catch (err) {
        if (ac.signal.aborted) break;
        const kind = provider.classify ? provider.classify(err) : 'other';
        run('INSERT INTO app_requests (at, provider, model, ok, ms) VALUES (?, ?, ?, 0, ?)', Date.now(), m.provider, m.model, Date.now() - t0);
        if (kind === 'rate' || kind === 'limit' || kind === 'quota') run('UPDATE models SET cooldown_until = ? WHERE id = ?', Date.now() + 15 * 60_000, m.id);
        logEvent('warn', `app chat: ${m.provider}/${label(m)} ${kind} (${String(err?.message || '').slice(0, 120)}) → next model`);
        if (sent) sse(res, { reset: true });
        prev = m;
      }
    }
    if (!res.writableEnded) { sse(res, { t: 'Every model is busy right now. Try again in a minute.' }); sse(res, { done: true }); res.end(); }
  });

  app.get('/api/app/keys', (req, res) => {
    res.json({ keys: all("SELECT * FROM accounts WHERE channel = 'api' OR kind = 'api' ORDER BY id DESC").map(keyOut) });
  });
  app.post('/api/app/keys/:id/reveal', (req, res) => {
    const a = getAccount(req.params.id);
    if (!a?.secret_enc) { res.status(404).json({ error: 'not found' }); return; }
    const clear = decrypt(a.secret_enc);
    res.json({ key: a.provider === 'custom' || a.provider === 'kaggle' ? parseCustom(clear).key : clear });
  });
  app.post('/api/app/keys/detect', (req, res) => {
    const d = detect(req.body?.key, req.body?.host);
    res.json({ provider: d.provider, label: d.provider ? (getProvider(d.provider)?.label || d.provider) : null });
  });
  app.post('/api/app/keys', async (req, res) => {
    const key = String(req.body?.key || '').trim();
    if (key.length < 8) { res.status(400).json({ error: 'That key looks too short.' }); return; }
    const d = detect(key, req.body?.host);
    if (!d.provider) { res.status(400).json({ error: 'Add the host for this key (for example api.example.com/v1).' }); return; }
    const provider = getProvider(d.provider);
    const hash = keyHash(key);
    if (get('SELECT 1 AS x FROM main.accounts WHERE provider = ? AND key_hash = ?', d.provider, hash)) { res.status(409).json({ error: 'This key is already added.' }); return; }
    const secretClear = d.provider === 'custom' ? JSON.stringify({ base: d.base, key }) : key;
    const alias = randomAlias(provider.short);
    // Test before saving: list models, then one tiny call. A limit/quota answer still proves the key works.
    const tmp = { id: 0, alias, provider: d.provider, kind: 'api', channel: 'api' };
    let models = [];
    try { models = provider.discover ? await provider.discover({ account: tmp, secret: secretClear }) : []; } catch { models = []; }
    try {
      const first = models[0] ? (typeof models[0] === 'string' ? models[0] : models[0].id) : undefined;
      await provider.run({ prompt: 'Reply with OK', system: 'Reply with OK.', account: tmp, secret: secretClear, model: first, jobId: 'app-keytest',
        signal: AbortSignal.timeout(45_000) });
    } catch (err) {
      const kind = provider.classify ? provider.classify(err) : 'other';
      if (!['rate', 'limit', 'quota'].includes(kind)) { res.status(400).json({ error: `The key didn't work: ${String(err?.message || kind).slice(0, 160)}` }); return; }
    }
    const account = insertAccount({ provider: d.provider, alias, kind: 'api', channel: 'api', secretEnc: encrypt(secretClear), keyHash: hash });
    rebalanceReserves(d.provider);
    const added = addDiscoveredModels(d.provider, models.map((e) => (typeof e === 'string' ? { id: e } : e)));
    logEvent('info', `app: key ${alias} (${d.provider}) added, ${added} new models`);
    void discoverAll().then(() => testAllInBackground({ onlyUnhealthy: true })).catch(() => {});
    res.json({ ok: true, key: keyOut(account), models: added });
  });
  app.delete('/api/app/keys/:id', (req, res) => {
    const a = getAccount(req.params.id);
    if (!a) { res.status(404).json({ error: 'not found' }); return; }
    deleteAccount(a.id);
    logEvent('info', `app: key ${a.alias} removed`);
    res.json({ ok: true });
  });

  app.get('/api/app/stats', (req, res) => {
    const start = new Date(); start.setHours(0, 0, 0, 0);
    const since = start.getTime();
    const hours = new Array(24).fill(0);
    for (const r of all('SELECT at FROM app_requests WHERE at >= ?', since)) hours[new Date(r.at).getHours()] += 1;
    for (const r of all('SELECT created_at AS at FROM jobs WHERE created_at >= ?', since)) hours[new Date(r.at).getHours()] += 1;
    const models = rankedModels();
    const okToday = Number(get('SELECT COUNT(*) AS c FROM app_requests WHERE at >= ? AND ok = 1', since)?.c || 0);
    const doneToday = Number(get('SELECT COUNT(*) AS c FROM app_requests WHERE at >= ?', since)?.c || 0);
    const providers = new Map();
    for (const m of models) if (!providers.has(m.provider)) providers.set(m.provider, { name: m.providerLabel, pct: m.limitPct });
    const allModels = all('SELECT healthy FROM models WHERE enabled = 1');
    res.json({
      hours,
      modelsUp: allModels.filter((m) => Number(m.healthy)).length, modelsTotal: allModels.length,
      limitsPct: providers.size ? Math.round([...providers.values()].reduce((s, p) => s + p.pct, 0) / providers.size) : 0,
      answers: { ok: okToday, total: doneToday },
      limits: [...providers.values()].slice(0, 8),
      health: models.slice(0, 8).map((m) => ({ name: m.name, health: m.health, ms: m.ms })),
      tasks: all('SELECT id, title, status FROM tasks ORDER BY id DESC LIMIT 5'),
      cliSpeed: cliSpeed(),
    });
  });

  app.get('/api/app/server', (req, res) => {
    const cpus = os.cpus().length;
    const load = os.loadavg()[0];
    let disk = { used: 0, total: 0 };
    try {
      const line = execFileSync('df', ['-B1', '/'], { encoding: 'utf8' }).trim().split('\n').pop().split(/\s+/);
      disk = { total: Number(line[1]), used: Number(line[2]) };
    } catch { /* df missing */ }
    res.json({
      cpu: { pct: Math.min(100, Math.round(100 * load / Math.max(1, cpus))), cores: cpus },
      mem: { used: os.totalmem() - os.freemem(), total: os.totalmem() },
      disk, uptime: os.uptime(), android: readStatus(),
    });
  });
}
