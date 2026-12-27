// 0.9.3: models that run in the owner's Kaggle notebooks, behind addresses that never change:
//   https://<hub>/llm/muse/v1   https://<hub>/llm/qwen/v1   (OpenAI-compatible)
// A notebook gets a new Cloudflare quick link on every start. It sends that link here (with its own link key) and
// repeats it every minute; the hub checks the link really answers, then forwards requests to it. No word from the
// notebook for 3 minutes, or a goodbye, means "off". Apps use one fixed key per model; the notebook's own key never
// leaves the hub.
import crypto from 'node:crypto';
import { Readable } from 'node:stream';
import { pipeline } from 'node:stream/promises';
import express from 'express';
import { all, get, run, db, logEvent, insertAccount } from './db.js';
import { encrypt, decrypt } from './secrets.js';

export const LINKS = {
  muse: { label: 'Muse Glimmer 1.5', model: 'muse-glimmer-1.5', alias: 'cu-MUSE', brain: 78 },
  qwen: { label: 'Qwen3.8 Flash-Next', model: 'qwen3.8-flash-next', alias: 'cu-QWEN', brain: 76 },
};
const CTX = 131072;
const STALE_MS = 3 * 60_000;
const TUNNEL = /^https:\/\/[a-z0-9]+(?:-[a-z0-9]+)*\.trycloudflare\.com$/;

db.exec(`CREATE TABLE IF NOT EXISTS llm_links (name TEXT PRIMARY KEY, app_key_enc TEXT NOT NULL, link_key_enc TEXT NOT NULL,
  url TEXT, upstream_key_enc TEXT, upstream_model TEXT, online INTEGER DEFAULT 0, since INTEGER DEFAULT 0, seen_at INTEGER DEFAULT 0)`);
db.exec('CREATE TABLE IF NOT EXISTS llm_hours (name TEXT NOT NULL, week INTEGER NOT NULL, secs INTEGER DEFAULT 0, PRIMARY KEY (name, week))');

const newKey = (p) => `${p}-${crypto.randomBytes(24).toString('hex')}`;
const row = (name) => get('SELECT * FROM llm_links WHERE name = ?', name);
const known = (name) => (Object.hasOwn(LINKS, name) ? LINKS[name] : null);
/** Kaggle weeks start Saturday 00:00 UTC. */
export const weekOf = (t = Date.now()) => { const d = new Date(t); const day = Math.floor(t / 86400_000); return day - ((d.getUTCDay() + 1) % 7); };
const same = (a, b) => { const h = (s) => crypto.createHash('sha256').update(String(s)).digest(); return Boolean(a) && Boolean(b) && crypto.timingSafeEqual(h(a), h(b)); };
const bearer = (req) => String(req.headers.authorization || '').replace(/^Bearer\s+/i, '').trim();
const oaErr = (res, status, message, type) => res.status(status).json({ error: { message, type } });
const localBase = (name) => `http://127.0.0.1:${Number(process.env.HUB_PORT || 8787)}/llm/${name}/v1`;

for (const [name, l] of Object.entries(LINKS)) {
  if (!row(name)) run('INSERT INTO llm_links (name, app_key_enc, link_key_enc) VALUES (?, ?, ?)', name, encrypt(newKey(name)), encrypt(newKey('link')));
  saveAccount(name, l);
}

/** The model shows up in Xcoder's own list as a normal custom host that points at the fixed address. */
function saveAccount(name, l) {
  const secret = encrypt(JSON.stringify({ base: localBase(name), key: decrypt(row(name).app_key_enc) }));
  const a = get("SELECT id FROM accounts WHERE provider = 'custom' AND alias = ?", l.alias);
  if (a) run('UPDATE accounts SET secret_enc = ? WHERE id = ?', secret, a.id);
  else insertAccount({ provider: 'custom', alias: l.alias, kind: 'api', channel: 'api', secretEnc: secret });
  const id = `${l.alias}|${l.model}`;
  if (!get("SELECT id FROM models WHERE provider = 'custom' AND model = ?", id)) {
    run("INSERT INTO models (provider, model, tier, brain, ctx, enabled, healthy, last_test) VALUES ('custom', ?, 'worker', ?, ?, 1, 0, ?)", id, l.brain, CTX, Date.now());
  }
}

function setOnline(name, on, why = '') {
  const l = LINKS[name]; const was = Number(row(name).online) === 1; const now = Date.now();
  if (on !== was) {
    run('UPDATE llm_links SET online = ?, since = ? WHERE name = ?', on ? 1 : 0, now, name);
    logEvent('info', `kaggle: ${l.label} is ${on ? 'on' : `off${why ? ` (${why})` : ''}`}`);
  }
  if (on) run("UPDATE accounts SET status = 'ready', cooldown_until = 0, check_count = 0, last_error = NULL WHERE provider = 'custom' AND alias = ? AND status <> 'disabled'", l.alias);
  run("UPDATE models SET healthy = ?, last_test = ?, cooldown_until = 0, last_error = ? WHERE provider = 'custom' AND model = ?", on ? 1 : 0, now, on ? null : 'off', `${l.alias}|${l.model}`);
}

/** Is this one of the notebook models (they answer one request at a time)? */
export const isLinkModel = (model) => Object.values(LINKS).some((l) => String(model || '').startsWith(`${l.alias}|`));
export const isLinkBase = (base) => /^http:\/\/127\.0\.0\.1:\d+\/llm\/[a-z]+\/v1$/.test(String(base || ''));

export function linksOut(host) {
  return Object.entries(LINKS).map(([name, l]) => {
    const r = row(name); const on = Number(r.online) === 1;
    return { name, label: l.label, model: l.model, online: on, since: Number(r.since) || 0, base: `https://${host}/llm/${name}/v1`,
      appKey: decrypt(r.app_key_enc), linkKey: decrypt(r.link_key_enc),
      hoursThisWeek: Math.round((Number(get('SELECT secs FROM llm_hours WHERE name = ? AND week = ?', name, weekOf())?.secs) || 0) / 360) / 10 };
  });
}

/** Check a new link before using it: it must answer, and accept its own key. Returns the model name it serves. */
async function checkLink(url, key) {
  const r = await fetch(`${url}/v1/models`, { headers: { authorization: `Bearer ${key}` }, redirect: 'manual', signal: AbortSignal.timeout(15_000) });
  if (r.status !== 200) throw new Error(`the link answered ${r.status}`);
  const id = (await r.json())?.data?.[0]?.id;
  if (!id) throw new Error('the link lists no model');
  return String(id);
}

/** Public routes. Mounted before the 1 MB JSON parser: chats with files are bigger. */
export function mountLinks(app) {
  const r = express.Router({ caseSensitive: true });
  r.use((req, res, next) => { res.set('cache-control', 'no-store'); next(); });
  r.param('name', (req, res, next, name) => (known(name) ? next() : oaErr(res, 404, 'Unknown model.', 'not_found')));

  // the notebook: "this is my link now" (every minute), and "I'm stopping"
  r.post('/:name/link', express.json({ limit: '4kb' }), async (req, res) => {
    const { name } = req.params; const cur = row(name);
    if (!same(bearer(req), decrypt(cur.link_key_enc))) { oaErr(res, 401, 'Wrong link key.', 'auth'); return; }
    if (req.body?.off === true) { setOnline(name, false, 'stopped'); res.json({ ok: true, online: false }); return; }
    const url = String(req.body?.url || '').replace(/\/+$/, ''); const key = String(req.body?.key || '');
    if (!TUNNEL.test(url) || key.length < 16 || key.length > 300) { oaErr(res, 400, 'Send the trycloudflare.com link and its key.', 'bad_request'); return; }
    const isNew = cur.url !== url || !same(decrypt(cur.upstream_key_enc), key) || Number(cur.online) !== 1;
    let model = cur.upstream_model;
    if (isNew) { try { model = await checkLink(url, key); } catch (e) { oaErr(res, 502, `The link doesn't work yet: ${String(e.message).slice(0, 100)}`, 'link'); return; } }
    run('UPDATE llm_links SET url = ?, upstream_key_enc = ?, upstream_model = ?, seen_at = ? WHERE name = ?', url, isNew ? encrypt(key) : cur.upstream_key_enc, model, Date.now(), name);
    if (isNew) setOnline(name, true);
    res.json({ ok: true, online: true });
  });

  // apps: the fixed address
  r.use('/:name/v1', (req, res, next) => (same(bearer(req), decrypt(row(req.params.name).app_key_enc)) ? next() : oaErr(res, 401, 'Wrong API key.', 'auth')));
  r.get('/:name/v1/models', (req, res) => { const l = LINKS[req.params.name]; res.json({ object: 'list', data: [{ id: l.model, object: 'model', owned_by: 'kaggle', context_length: CTX }] }); });
  r.post('/:name/v1/chat/completions', express.json({ limit: '12mb' }), async (req, res) => {
    const { name } = req.params; const l = LINKS[name]; const cur = row(name);
    if (Number(cur.online) !== 1) { oaErr(res, 503, `${l.label} is off. Start its Kaggle notebook.`, 'offline'); return; }
    const ac = new AbortController();
    res.on('close', () => { if (!res.writableFinished) ac.abort(); });
    try {
      const up = await fetch(`${cur.url}/v1/chat/completions`, { method: 'POST', redirect: 'manual', signal: ac.signal,
        headers: { 'content-type': 'application/json', authorization: `Bearer ${decrypt(cur.upstream_key_enc)}` },
        body: JSON.stringify({ ...req.body, model: cur.upstream_model }) });
      // Cloudflare's own errors mean the notebook is gone or too slow; its HTML page is no use to an app.
      if (!/json|event-stream/.test(up.headers.get('content-type') || '')) {
        await up.body?.cancel(); oaErr(res, 502, `${l.label} didn't answer (${up.status}). Its notebook may have stopped.`, 'link'); return;
      }
      res.status(up.status).set('content-type', up.headers.get('content-type')); res.flushHeaders();
      await pipeline(Readable.fromWeb(up.body), res);
    } catch (e) {
      if (ac.signal.aborted) return;
      if (!res.headersSent) oaErr(res, 502, `${l.label} can't be reached. Its notebook may have stopped.`, 'link'); else res.destroy();
      logEvent('warn', `kaggle: ${l.label}: ${String(e?.cause?.code || e.message).slice(0, 100)}`);
    }
  });
  r.use((err, req, res, next) => { if (res.headersSent) { next(err); return; } oaErr(res, Number(err.status) || 500, err.status === 413 ? 'That message is too big.' : 'Bad request.', 'bad_request'); });
  app.use('/llm', r);
  app.use('/llm', (req, res) => oaErr(res, 404, 'Not found.', 'not_found'));
}

/** Owner routes (mounted after appapi.js, which guards /api/app). */
export function mountLinksOwner(app) {
  app.get('/api/app/llm', (req, res) => { res.set('cache-control', 'no-store'); res.json({ links: linksOut(process.env.HUB_HOST || req.headers.host) }); });
  app.post('/api/app/llm/:name/newkeys', (req, res) => {
    const { name } = req.params; if (!known(name)) { res.status(404).json({ error: 'not found' }); return; }
    run('UPDATE llm_links SET app_key_enc = ?, link_key_enc = ? WHERE name = ?', encrypt(newKey(name)), encrypt(newKey('link')), name);
    saveAccount(name, LINKS[name]); res.json({ ok: true });
  });
}

const TICK = 30_000;
setInterval(() => {
  try {
    for (const r of all('SELECT name, seen_at FROM llm_links WHERE online = 1')) {
      if (!known(r.name)) continue;
      if (Date.now() - Number(r.seen_at) > STALE_MS) { setOnline(r.name, false, 'the notebook went quiet'); continue; }
      run('INSERT INTO llm_hours (name, week, secs) VALUES (?, ?, ?) ON CONFLICT(name, week) DO UPDATE SET secs = secs + excluded.secs', r.name, weekOf(), TICK / 1000);
    }
  } catch (e) { logEvent('warn', `kaggle links: ${e.message}`); }
}, TICK).unref();
