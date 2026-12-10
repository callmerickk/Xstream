// Per-account model browser (Xcoder AI 0.6.2). For one account: every model it can use, fetched live from the
// provider (OpenRouter's whole list incl. :free, Mistral, Antigravity, Codex, FreeLLMAPI, OmniRouter, …), with each
// model's last test (working / failing + reason / untested), time and speed. Testing is parallel and backs off on
// rate limits. A model that passes is added to the hub's registry (healthy), so it shows up everywhere: chat model
// lists, the role tree and the auto-planner. Lists are re-scanned daily and new free models get a first test.

import { spawn } from 'node:child_process';
import { all, get, run, db, logEvent, setting, setSetting } from './db.js';
import { decrypt } from './secrets.js';
import { getProvider } from './providers/index.js';
import { listModelEntries } from './providers/openai_compat.js';
import { parseKaggleSecret } from './providers/kaggle.js';
import { parseCustom } from './providers/index.js';
import { guessBrain } from './models.js';
import { strength } from './appapi.js';
import { CLI_KINDS, binPath } from './clis.js';
import { notify } from './bus.js';

db.exec(`CREATE TABLE IF NOT EXISTS app_acct_models (account_id INTEGER NOT NULL, model TEXT NOT NULL, status TEXT DEFAULT 'untested', reason TEXT,
  last_test INTEGER, ms INTEGER, seen_at INTEGER, free INTEGER DEFAULT 0, ctx INTEGER, PRIMARY KEY (account_id, model))`);

const CODEX_MODELS = ['gpt-5-codex', 'gpt-5', 'gpt-5-mini', 'o4-mini'];
const secretOf = (a) => { try { return a.secret_enc ? decrypt(a.secret_enc) : null; } catch { return null; } };

function runAgyModels(account) {
  return new Promise((resolve) => {
    const home = account.home_dir;
    const wrapper = new URL('../bin/agy-session.sh', import.meta.url).pathname;
    const env = { PATH: `/usr/local/bin:/usr/bin:/bin:/home/ubuntu/.local/bin`, HOME: home, LANG: 'C.UTF-8', NO_COLOR: '1' };
    const key = secretOf(account); if (key) env.GEMINI_API_KEY = key;
    const c = spawn(wrapper, ['models'], { cwd: home, env, stdio: ['ignore', 'pipe', 'pipe'] });
    let out = ''; const t = setTimeout(() => { try { c.kill(); } catch { /* gone */ } }, 40_000);
    c.stdout.on('data', (d) => { out += d; }); c.stderr.on('data', (d) => { out += d; });
    c.on('close', () => { clearTimeout(t); resolve(out); }); c.on('error', () => { clearTimeout(t); resolve(''); });
  });
}

/** Every model this account can use, straight from its provider. */
async function liveList(a) {
  const p = getProvider(a.provider);
  const secret = secretOf(a);
  const signal = AbortSignal.timeout(45_000);
  if (a.provider === 'openrouter') {
    const r = await fetch('https://openrouter.ai/api/v1/models', { headers: secret ? { authorization: `Bearer ${secret}` } : {}, signal });
    const j = await r.json();
    return (j.data || []).map((m) => ({ id: m.id, ctx: m.context_length || 0,
      free: /:free$/.test(m.id) || (Number(m.pricing?.prompt) === 0 && Number(m.pricing?.completion) === 0) }));
  }
  if (a.provider === 'mistral') {
    if (!secret) return CLI_KINDS.mistral.models.map(([id]) => ({ id, free: true }));
    const r = await fetch('https://api.mistral.ai/v1/models', { headers: { authorization: `Bearer ${secret}` }, signal });
    const j = await r.json();
    return (j.data || []).filter((m) => m.capabilities?.completion_chat !== false).map((m) => ({ id: m.id, ctx: m.max_context_length || 0, free: true }));
  }
  if (a.provider === 'geminicli') {
    if (!binPath('geminicli')) return CLI_KINDS.geminicli.models.map(([id]) => ({ id, free: true }));
    const out = await runAgyModels(a);
    const ids = [...new Set(out.split('\n').map((l) => l.trim().replace(/^[-*•>\s]+/, '').split(/\s+/)[0])
      .filter((w) => /^(gemini|claude|gpt|o\d|models\/)[\w.\-:/]*$/i.test(w || '')))];
    return (ids.length ? ids : CLI_KINDS.geminicli.models.map(([id]) => id)).map((id) => ({ id: id.replace(/^models\//, ''), free: true }));
  }
  if (a.provider === 'chatgpt') return CODEX_MODELS.map((id) => ({ id, free: true }));
  if (a.provider === 'claude') return [{ id: 'claude-opus', free: true }];
  if (a.provider === 'kaggle') {
    const { base, key } = parseKaggleSecret(secret);
    return base ? (await listModelEntries(base, { secret: key, signal })).map((e) => ({ ...e, free: true })) : [];
  }
  if (a.provider === 'custom') {
    const { base, key } = parseCustom(secret);
    return base ? (await listModelEntries(base, { secret: key, signal })).map((e) => ({ id: `${a.alias}|${e.id}`, ctx: e.ctx, free: false })) : [];
  }
  if (p?.discover) return (await p.discover({ account: a, secret, signal })).map((e) => (typeof e === 'string' ? { id: e } : e))
    .map((e) => ({ ...e, free: ['freellmapi', 'nara', 'freemodel', 'gemini', 'groq'].includes(a.provider) || /:free$/.test(e.id) }));
  return all('SELECT model AS id FROM models WHERE provider = ?', a.provider);
}

export async function scanAccount(accountId) {
  const a = get('SELECT * FROM accounts WHERE id = ?', Number(accountId));
  if (!a) throw new Error('Account not found.');
  const now = Date.now();
  const list = await liveList(a);
  const fresh = [];
  for (const m of list) {
    const had = get('SELECT 1 AS x FROM app_acct_models WHERE account_id = ? AND model = ?', a.id, m.id);
    run(`INSERT INTO app_acct_models (account_id, model, seen_at, free, ctx) VALUES (?, ?, ?, ?, ?)
      ON CONFLICT(account_id, model) DO UPDATE SET seen_at = excluded.seen_at, free = excluded.free, ctx = excluded.ctx`, a.id, m.id, now, m.free ? 1 : 0, m.ctx || null);
    if (!had) fresh.push(m);
  }
  return { total: list.length, fresh };
}

const testing = new Map();   // accountId -> { done, total, at }

/** Register a model that works, so every part of the hub can use it. */
function register(a, model, ctx, asWorker = false) {
  const row = get('SELECT * FROM models WHERE provider = ? AND model = ?', a.provider, model);
  const brain = Math.max(guessBrain(model), strength({ model, brain: guessBrain(model) }));
  const tier = asWorker ? 'worker' : brain >= 90 ? 'supervisor' : brain >= 75 ? 'reviewer' : 'worker';
  if (!row) {
    run('INSERT INTO models (provider, model, tier, brain, ctx, enabled, healthy, last_test, last_ms) VALUES (?, ?, ?, ?, ?, 1, 1, ?, NULL)',
      a.provider, model, tier, brain, Number(ctx) > 0 ? Number(ctx) : 32000, Date.now());
    logEvent('info', `models: ${a.provider}/${model} works on ${a.alias} → added (${tier}, brain ${brain})`);
  } else if (Number(row.enabled) === 1 || autoOff(a.provider, model)) {
    // A model the owner switched off by hand stays off; one the auto-test switched off comes back.
    run('UPDATE models SET enabled = 1, healthy = 1, last_test = ?, last_error = NULL WHERE id = ?', Date.now(), row.id);
  }
  run('DELETE FROM app_auto_off WHERE provider = ? AND model = ?', a.provider, model);
}

export async function testModel(accountId, model, { quick = false, asWorker = false } = {}) {
  const a = get('SELECT * FROM accounts WHERE id = ?', Number(accountId));
  if (!a) throw new Error('Account not found.');
  const p = getProvider(a.provider);
  if (!p?.wired) throw new Error('This provider is not set up on the hub.');
  const t0 = Date.now();
  let status = 'ok'; let reason = ''; let text = '';
  try {
    const out = await p.run({ prompt: 'Reply with the single word OK.', system: 'You are a connectivity test. Reply with OK.', account: a, secret: secretOf(a), model,
      signal: AbortSignal.timeout(quick ? (a.kind === 'cli' ? 90_000 : 30_000) : (a.kind === 'cli' ? 180_000 : 60_000)), jobId: `mtest-${a.id}` });
    text = String(out?.text || '').trim();
    if (!text) { status = 'fail'; reason = 'empty answer'; }
  } catch (err) {
    const kind = p.classify ? p.classify(err) : 'other';
    status = kind === 'rate' || kind === 'limit' ? 'limited' : 'fail';
    reason = `${kind}: ${String(err?.output || err?.body || err?.message || 'error').replace(/\s+/g, ' ').slice(-180)}`;
  }
  const ms = Date.now() - t0;
  const ctx = get('SELECT ctx FROM app_acct_models WHERE account_id = ? AND model = ?', a.id, model)?.ctx;
  run(`INSERT INTO app_acct_models (account_id, model, status, reason, last_test, ms, seen_at) VALUES (?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(account_id, model) DO UPDATE SET status = excluded.status, reason = excluded.reason, last_test = excluded.last_test, ms = excluded.ms`,
  a.id, model, status, reason || null, Date.now(), ms, Date.now());
  // Paid OpenRouter models answer when the key has credit, but they cost money: they're never added for everyone.
  const paid = a.provider === 'openrouter' && !get('SELECT free FROM app_acct_models WHERE account_id = ? AND model = ?', a.id, model)?.free;
  if (status === 'ok' && paid) run("UPDATE app_acct_models SET reason = 'works, but paid: not added to Xcoder (it would spend credit)' WHERE account_id = ? AND model = ?", a.id, model);
  if (status === 'ok' && !paid) register(a, model, ctx, asWorker);
  return { model, status, reason, ms, reply: text.slice(0, 200) };
}

/** Test every model of an account: a few at a time, and stop pushing when the provider says "slow down". */
export function testAll(accountId, { onlyUntested = false, max = 400 } = {}) {
  const a = get('SELECT * FROM accounts WHERE id = ?', Number(accountId));
  if (!a) throw new Error('Account not found.');
  if (testing.has(a.id)) return testing.get(a.id);
  const rows = all(`SELECT model FROM app_acct_models WHERE account_id = ? ${onlyUntested ? "AND status = 'untested'" : ''} ORDER BY free DESC, model ASC`, a.id).slice(0, max);
  const st = { done: 0, total: rows.length, at: Date.now() };
  testing.set(a.id, st);
  const width = a.kind === 'cli' ? 1 : 3;
  let limited = 0; let i = 0;
  const worker = async () => {
    while (i < rows.length) {
      const m = rows[i++].model;
      if (limited >= 3) { run("UPDATE app_acct_models SET reason = 'not tested yet: rate limited, try later' WHERE account_id = ? AND model = ? AND status = 'untested'", a.id, m); st.done += 1; continue; }
      const r = await testModel(a.id, m).catch((e) => ({ status: 'fail', reason: e.message }));
      if (r.status === 'limited') { limited += 1; await new Promise((z) => setTimeout(z, 4000 * limited)); } else limited = Math.max(0, limited - 1);
      st.done += 1;
    }
  };
  void Promise.all(Array.from({ length: width }, worker)).finally(() => {
    testing.delete(a.id);
    logEvent('info', `models: tested ${st.total} model(s) on ${a.alias}`);
    notify('accounts', { id: String(a.id) });
  });
  return st;
}

export async function askModel(accountId, model, text) {
  const a = get('SELECT * FROM accounts WHERE id = ?', Number(accountId));
  if (!a) throw new Error('Account not found.');
  const p = getProvider(a.provider);
  const t0 = Date.now();
  const out = await p.run({ prompt: String(text || '').slice(0, 20_000), system: 'You are a helpful assistant.', account: a, secret: secretOf(a), model,
    signal: AbortSignal.timeout(a.kind === 'cli' ? 300_000 : 120_000), jobId: `mask-${a.id}` });
  return { text: String(out?.text || ''), ms: Date.now() - t0 };
}

export function accountModels(accountId) {
  const a = get('SELECT * FROM accounts WHERE id = ?', Number(accountId));
  if (!a) return null;
  const rows = all('SELECT * FROM app_acct_models WHERE account_id = ?', a.id);
  const rank = { ok: 0, limited: 1, untested: 2, fail: 3 };
  rows.sort((x, y) => (rank[x.status] ?? 2) - (rank[y.status] ?? 2) || y.free - x.free || x.model.localeCompare(y.model));
  const reg = new Set(all('SELECT model FROM models WHERE provider = ? AND enabled = 1 AND healthy = 1', a.provider).map((r) => r.model));
  return {
    account: { id: a.id, alias: a.alias, provider: a.provider, label: getProvider(a.provider)?.label || a.provider },
    scannedAt: Math.max(0, ...rows.map((r) => Number(r.seen_at) || 0)),
    testing: testing.get(a.id) || null,
    models: rows.map((r) => ({ model: String(r.model).split('|').pop(), id: r.model, status: r.status || 'untested', reason: r.reason || '', lastTest: r.last_test || 0,
      ms: r.ms || null, free: Boolean(r.free), ctx: r.ctx || null, inHub: reg.has(r.model) })),
  };
}

// Daily: re-scan every account's list; a few new free models per account get a first test.
async function daily() {
  for (const a of all("SELECT * FROM accounts WHERE status NOT IN ('disabled') AND provider NOT IN ('freebuff','freebuffweb','arena','duck','v0')")) {
    try {
      const { fresh } = await scanAccount(a.id);
      const free = fresh.filter((m) => m.free).slice(0, 5);
      for (const m of free) await testModel(a.id, m.id).catch(() => {});
      if (fresh.length) logEvent('info', `models: ${a.alias} has ${fresh.length} new model(s)${free.length ? `, tested ${free.length} free` : ''}`);
    } catch (e) { logEvent('warn', `models: scan ${a.alias}: ${String(e.message).slice(0, 120)}`); }
  }
}
setTimeout(() => { void daily(); }, 3 * 60_000).unref();
setInterval(() => { void daily(); }, 24 * 3600_000).unref();


// ---------- 0.6.2: automatic model testing (every 30 minutes, one account per provider, rotating) ----------
db.exec('CREATE TABLE IF NOT EXISTS app_auto_off (provider TEXT NOT NULL, model TEXT NOT NULL, fails INTEGER DEFAULT 0, off INTEGER DEFAULT 0, PRIMARY KEY (provider, model))');
db.exec('CREATE TABLE IF NOT EXISTS app_autotest (provider TEXT PRIMARY KEY, last_run INTEGER, account_id INTEGER, alias TEXT, working INTEGER, total INTEGER, failed INTEGER, running INTEGER DEFAULT 0)');
const AUTO_EVERY = 30 * 60_000;
const SKIP = ['claude', 'freebuff', 'freebuffweb', 'arena', 'duck', 'v0'];
function autoOff(provider, model) { return Boolean(get('SELECT off FROM app_auto_off WHERE provider = ? AND model = ? AND off = 1', provider, model)); }
export const autoTestPaused = () => setting('autotest_paused', '') === '1';
export function setAutoTestPaused(on) { setSetting('autotest_paused', on ? '1' : ''); }
let lastSweep = Number(setting('autotest_last_sweep', '0')) || 0;
export function autoTestStatus(provider) {
  const r = provider ? get('SELECT * FROM app_autotest WHERE provider = ?', provider) : null;
  return { paused: autoTestPaused(), lastRun: r?.last_run || 0, alias: r?.alias || '', working: r?.working ?? null, total: r?.total ?? null, failed: r?.failed ?? null,
    running: Boolean(r?.running), nextAt: (lastSweep || Date.now()) + AUTO_EVERY };
}

async function autoTestProvider(provider) {
  const accs = all("SELECT * FROM accounts WHERE provider = ? AND status = 'ready' AND (cooldown_until IS NULL OR cooldown_until < ?) ORDER BY id ASC", provider, Date.now());
  if (!accs.length) return;
  const prev = get('SELECT account_id FROM app_autotest WHERE provider = ?', provider)?.account_id || 0;
  const a = accs.find((x) => x.id > prev) || accs[0];   // rotate, so no single account's limit is burned
  run(`INSERT INTO app_autotest (provider, account_id, alias, running) VALUES (?, ?, ?, 1)
    ON CONFLICT(provider) DO UPDATE SET account_id = excluded.account_id, alias = excluded.alias, running = 1`, provider, a.id, a.alias);
  let models = [];
  try { await scanAccount(a.id); } catch { /* use what we have */ }
  models = all('SELECT model, free FROM app_acct_models WHERE account_id = ?', a.id)
    .filter((m) => provider !== 'openrouter' || m.free)   // free keys can't run paid OpenRouter models
    .map((m) => m.model)
    // never the ones the owner switched off by hand
    .filter((m) => { const row = get('SELECT enabled FROM models WHERE provider = ? AND model = ?', provider, m); return !row || Number(row.enabled) === 1 || autoOff(provider, m); });
  const width = a.kind === 'cli' ? 1 : 2;
  let i = 0; let limited = 0; let ok = 0; let bad = 0;
  const worker = async () => {
    while (i < models.length && limited < 3) {
      const m = models[i++];
      const r = await testModel(a.id, m, { quick: true, asWorker: true }).catch((e) => ({ status: 'fail', reason: e.message }));
      if (r.status === 'ok') { ok += 1; limited = Math.max(0, limited - 1); continue; }
      if (r.status === 'limited') { limited += 1; await new Promise((z) => setTimeout(z, 5000 * limited)); continue; }
      bad += 1;
      // Two failed runs in a row → off for every account of this provider (retried later, back on when it works).
      run(`INSERT INTO app_auto_off (provider, model, fails) VALUES (?, ?, 1) ON CONFLICT(provider, model) DO UPDATE SET fails = fails + 1`, provider, m);
      const f = get('SELECT fails FROM app_auto_off WHERE provider = ? AND model = ?', provider, m);
      const row = get('SELECT * FROM models WHERE provider = ? AND model = ?', provider, m);
      if (f.fails >= 2 && row && Number(row.enabled) === 1) {
        run('UPDATE models SET enabled = 0, healthy = 0, last_error = ? WHERE id = ?', `auto-test: failed twice (${String(r.reason || '').slice(0, 120)})`, row.id);
        run('UPDATE app_auto_off SET off = 1 WHERE provider = ? AND model = ?', provider, m);
      }
    }
  };
  await Promise.all(Array.from({ length: width }, worker));
  const working = all("SELECT COUNT(*) AS c FROM app_acct_models WHERE account_id = ? AND status = 'ok'", a.id)[0]?.c || 0;
  run('UPDATE app_autotest SET last_run = ?, working = ?, total = ?, failed = ?, running = 0 WHERE provider = ?', Date.now(), working, models.length, bad, provider);
  logEvent('info', `auto-test ${provider} on ${a.alias}: ${ok} ok, ${bad} failing, ${models.length - ok - bad} not reached${limited >= 3 ? ' (rate limited, stopped early)' : ''} · ${working} working`);
  if (ok || bad) notify('accounts', {});
}

let sweeping = false;
async function sweep() {
  if (sweeping || autoTestPaused()) return;
  sweeping = true;
  lastSweep = Date.now(); setSetting('autotest_last_sweep', String(lastSweep));
  try {
    const providers = all('SELECT DISTINCT provider FROM accounts').map((r) => r.provider).filter((p) => !SKIP.includes(p) && getProvider(p)?.wired);
    await Promise.all(providers.map((p) => autoTestProvider(p).catch((e) => logEvent('warn', `auto-test ${p}: ${String(e.message).slice(0, 120)}`))));
  } finally { sweeping = false; }
}
run('UPDATE app_autotest SET running = 0');
setTimeout(() => { if (Date.now() - lastSweep > AUTO_EVERY) void sweep(); }, 5 * 60_000).unref();
setInterval(() => { if (Date.now() - lastSweep >= AUTO_EVERY - 60_000) void sweep(); }, 60_000).unref();

// One-time: paid OpenRouter models that the first model-browser runs added are switched off again (they cost credit).
if (!setting('or_paid_cleanup', '')) {
  const paid = all("SELECT DISTINCT model FROM app_acct_models am JOIN accounts a ON a.id = am.account_id WHERE a.provider = 'openrouter' AND am.free = 0").map((r) => r.model);
  let n = 0;
  for (const m of paid) { const r = run("UPDATE models SET enabled = 0, healthy = 0, last_error = 'paid OpenRouter model: off' WHERE provider = 'openrouter' AND model = ? AND model NOT LIKE '%:free' AND enabled = 1", m); n += Number(r.changes || 0); }
  if (n) logEvent('warn', `models: switched off ${n} paid OpenRouter model(s) the model browser had added (they would spend credit)`);
  setSetting('or_paid_cleanup', '1');
}
