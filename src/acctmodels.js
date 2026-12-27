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
import { setCap } from './caps.js';
import { perKey } from './keymodels.js';

db.exec(`CREATE TABLE IF NOT EXISTS app_acct_models (account_id INTEGER NOT NULL, model TEXT NOT NULL, status TEXT DEFAULT 'untested', reason TEXT,
  last_test INTEGER, ms INTEGER, seen_at INTEGER, free INTEGER DEFAULT 0, ctx INTEGER, PRIMARY KEY (account_id, model))`);

// 0.6.5: prices (USD per 1M tokens), output kinds (text / image / video), paid models in the registry, credit.
for (const col of ['price_in REAL', 'price_out REAL', "out_mod TEXT DEFAULT 'text'"]) { try { db.exec(`ALTER TABLE app_acct_models ADD COLUMN ${col}`); } catch { /* there */ } }
try { db.exec('ALTER TABLE models ADD COLUMN paid INTEGER DEFAULT 0'); } catch { /* there */ }
try { db.exec("ALTER TABLE models ADD COLUMN out_mod TEXT DEFAULT 'text'"); } catch { /* there */ }
db.exec('CREATE TABLE IF NOT EXISTS app_acct_credit (account_id INTEGER PRIMARY KEY, remaining REAL, usage REAL, at INTEGER)');
// 0.6.8: models were filed as "uses credit" after tests that asked for 16000 output tokens. Re-test them once with
// the normal 4000 (and the afford-retry), so the ones that really work come back green.
try {
  db.exec('CREATE TABLE IF NOT EXISTS app_flags (k TEXT PRIMARY KEY, v TEXT)');
  db.exec("UPDATE app_acct_models SET status = 'untested', reason = NULL WHERE status = 'paid'");   // no 'paid' status any more
  if (!db.prepare("SELECT 1 FROM app_flags WHERE k = 'retest_paid_068'").get()) {
    db.exec("UPDATE app_acct_models SET status = 'untested' WHERE status IN ('paid', 'limited')");
    db.prepare("INSERT INTO app_flags (k, v) VALUES ('retest_paid_068', '1')").run();
  }
} catch { /* fine */ }
const MIN_USEFUL = 500;   // a paid model whose credit can't pay for 500 output tokens is hidden

/** OpenRouter credit left on this key (USD), cached 10 minutes. null = unknown / unlimited. */
export async function refreshCredit(a, force = false) {
  if (a.provider !== 'openrouter') return null;
  const row = get('SELECT * FROM app_acct_credit WHERE account_id = ?', a.id);
  if (!force && row && Date.now() - row.at < 10 * 60_000) return row.remaining;
  const key = secretOf(a); if (!key) return null;
  let remaining = null; let usage = null;
  try {
    const r = await fetch('https://openrouter.ai/api/v1/key', { headers: { authorization: `Bearer ${key}` }, signal: AbortSignal.timeout(15_000) });
    const d = (await r.json()).data || {};
    usage = Number(d.usage) || 0;
    if (d.limit_remaining != null) remaining = Number(d.limit_remaining);
    if (remaining == null) {
      const c = await fetch('https://openrouter.ai/api/v1/credits', { headers: { authorization: `Bearer ${key}` }, signal: AbortSignal.timeout(15_000) }).then((x) => x.json()).catch(() => ({}));
      if (c?.data?.total_credits != null) remaining = Number(c.data.total_credits) - Number(c.data.total_usage || 0);
    }
  } catch { return row?.remaining ?? null; }
  run('INSERT INTO app_acct_credit (account_id, remaining, usage, at) VALUES (?, ?, ?, ?) ON CONFLICT(account_id) DO UPDATE SET remaining = excluded.remaining, usage = excluded.usage, at = excluded.at',
    a.id, remaining, usage, Date.now());
  return remaining;
}

/** Output tokens the best-funded OpenRouter key can pay for with this model (Infinity when free). */
export function affordable(model) {
  const p = get("SELECT MAX(price_out) AS po, MAX(price_in) AS pi FROM app_acct_models am JOIN accounts a ON a.id = am.account_id WHERE a.provider = 'openrouter' AND am.model = ?", model);
  if (!p || !(Number(p.po) > 0)) return Infinity;
  const best = get("SELECT MAX(remaining) AS r FROM app_acct_credit c JOIN accounts a ON a.id = c.account_id WHERE a.provider = 'openrouter' AND a.status = 'ready'")?.r;
  if (best == null) return 0;
  const left = Number(best) - (1500 * Number(p.pi || 0)) / 1e6;   // room for ~1.5K prompt tokens
  return Math.max(0, Math.floor((left / Number(p.po)) * 1e6 * 0.85));
}

/** Paid OpenRouter models: in the registry as paid (never automatic), capped to what the credit affords, hidden below 500 tokens. */
export function syncPaid() {
  if (true) { try { run("UPDATE models SET paid = 0 WHERE paid = 1"); } catch { /* fine */ } return; }   // 0.6.8: no paid category
  // 0.6.6: passed models (status ok) are normal green models, only capped to what the credit affords.
  for (const r of all("SELECT am.model FROM app_acct_models am JOIN accounts a ON a.id = am.account_id WHERE a.provider = 'openrouter' AND am.free = 0 AND am.status = 'ok' GROUP BY am.model")) {
    setCap('openrouter', r.model, 0);   // it answered a real test: no estimated cap (the request clamps itself on 402)
    run("UPDATE models SET paid = 0 WHERE provider = 'openrouter' AND model = ? AND paid = 1", r.model);
  }
  const rows = all("SELECT am.model, MAX(am.price_out) AS po, MAX(am.out_mod) AS om, MAX(am.ctx) AS ctx FROM app_acct_models am JOIN accounts a ON a.id = am.account_id WHERE a.provider = 'openrouter' AND am.free = 0 AND am.status = 'paid' AND am.model NOT IN (SELECT am2.model FROM app_acct_models am2 JOIN accounts a2 ON a2.id = am2.account_id WHERE a2.provider = 'openrouter' AND am2.status = 'ok') GROUP BY am.model");
  for (const r of rows) {
    const n = affordable(r.model);
    const usable = n >= MIN_USEFUL;
    setCap('openrouter', r.model, Number.isFinite(n) ? Math.min(n, 8000) : 0);
    const row = get("SELECT id FROM models WHERE provider = 'openrouter' AND model = ?", r.model);
    if (!row) {
      if (usable) run("INSERT INTO models (provider, model, tier, brain, ctx, enabled, healthy, last_test, paid, out_mod) VALUES ('openrouter', ?, 'worker', ?, ?, 1, 1, ?, 1, ?)",
        r.model, Math.max(guessBrain(r.model), strength({ model: r.model, brain: guessBrain(r.model) })), Number(r.ctx) || 32000, Date.now(), r.om || 'text');
    } else run('UPDATE models SET paid = 1, enabled = ?, healthy = ?, out_mod = COALESCE(?, out_mod) WHERE id = ?', usable ? 1 : 0, usable ? 1 : 0, r.om || null, row.id);
  }
}

// 15 Dec: gpt-5, gpt-5-mini and o4-mini are refused on a ChatGPT-account Codex login; only gpt-5-codex works.
const CODEX_MODELS = ['gpt-5-codex'];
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
      free: /:free$/.test(m.id) || (Number(m.pricing?.prompt) === 0 && Number(m.pricing?.completion) === 0),
      priceIn: Number(m.pricing?.prompt || 0) * 1e6, priceOut: Number(m.pricing?.completion || 0) * 1e6,
      outMod: (m.architecture?.output_modalities || ['text']).join(',') }));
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
    run(`INSERT INTO app_acct_models (account_id, model, seen_at, free, ctx, price_in, price_out, out_mod) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
      ON CONFLICT(account_id, model) DO UPDATE SET seen_at = excluded.seen_at, free = excluded.free, ctx = COALESCE(app_acct_models.ctx, excluded.ctx),
        price_in = excluded.price_in, price_out = excluded.price_out, out_mod = excluded.out_mod`,
    a.id, m.id, now, m.free ? 1 : 0, m.ctx || null, m.priceIn ?? null, m.priceOut ?? null, m.outMod || 'text');
    if (!had) fresh.push(m);
  }
  return { total: list.length, fresh };
}

const testing = new Map();   // accountId -> { done, total, at }

/** Register a model that works, so every part of the hub can use it. */
function register(a, model, ctx, asWorker = false) {
  const row = get('SELECT * FROM models WHERE provider = ? AND model = ?', a.provider, model);
  const om = get('SELECT out_mod FROM app_acct_models WHERE account_id = ? AND model = ?', a.id, model)?.out_mod || 'text';
  if (row) run('UPDATE models SET out_mod = ? WHERE id = ?', om, row.id);
  const brain = Math.max(guessBrain(model), strength({ model, brain: guessBrain(model) }));
  const tier = asWorker ? 'worker' : brain >= 90 ? 'supervisor' : brain >= 75 ? 'reviewer' : 'worker';
  if (!row) {
    run('INSERT INTO models (provider, model, tier, brain, ctx, enabled, healthy, last_test, last_ms, out_mod) VALUES (?, ?, ?, ?, ?, 1, 1, ?, NULL, ?)',
      a.provider, model, tier, brain, Number(ctx) > 0 ? Number(ctx) : 32000, Date.now(), om);
    logEvent('info', `models: ${a.provider}/${model} works on ${a.alias} → added (${tier}, brain ${brain})`);
  } else if (Number(row.enabled) === 1 || autoOff(a.provider, model) || /paid OpenRouter model: off|auto-test/i.test(String(row.last_error || ''))) {
    // A model the owner switched off by hand stays off; one the hub switched off (auto-test, the 0.6.4 paid
    // clean-up) comes back once it answers a test.
    run('UPDATE models SET enabled = 1, healthy = 1, paid = 0, last_test = ?, last_error = NULL WHERE id = ?', Date.now(), row.id);
  }
  run('DELETE FROM app_auto_off WHERE provider = ? AND model = ?', a.provider, model);
}

export async function testModel(accountId, model, { quick = false, asWorker = false } = {}) {
  const a = get('SELECT * FROM accounts WHERE id = ?', Number(accountId));
  if (!a) throw new Error('Account not found.');
  // 0.6.8: a non-free OpenRouter model is tested only on a key that has credit; an empty key says nothing about it.
  // 0.6.9: always really test it. The credit number OpenRouter reports was negative on keys that still answer.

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
    const msg = String(err?.output || err?.body || err?.message || 'error').replace(/\s+/g, ' ');
    reason = `${kind}: ${msg.slice(-180)}`;
    // 0.6.4: tell apart what the error is about.
    // Google's free tier counts per model ("…PerModel…", "model: gemini-…"): that model waits, the others are still tested.
    const perModel = /PerModel|quotaValue.*model|model:\s*[\w.-]+/i.test(msg) && a.provider === 'gemini';
    if (!perModel && /free-models-per-day|per[- ]day|daily (limit|quota)|requests per day/i.test(msg)) {
      // The ACCOUNT's free daily allowance is used up: the model is not judged; it waits for the next run.
      run(`INSERT INTO app_acct_models (account_id, model, reason, seen_at) VALUES (?, ?, ?, ?)
        ON CONFLICT(account_id, model) DO UPDATE SET reason = excluded.reason`, a.id, model, 'waits: the free daily limit is used up — tested on a later run', Date.now());
      return { model, status: 'quota', reason, ms: Date.now() - t0 };
    }
    const isFree = Boolean(get('SELECT free FROM app_acct_models WHERE account_id = ? AND model = ?', a.id, model)?.free);
    const cap = msg.match(/maximum context length is (\d{3,7})|max(?:imum)?[ _]?(?:output[ _])?tokens?(?: limit)?(?: is| of|:)\s*(\d{3,7})/i);
    if (isFree && cap) {
      // A free model with a small token cap: it stays a worker, and the cap is recorded so only requests that fit go to it.
      const n = Number(cap[1] || cap[2]);
      run('UPDATE app_acct_models SET ctx = ? WHERE account_id = ? AND model = ?', n, a.id, model);
      run('UPDATE models SET ctx = ? WHERE provider = ? AND model = ?', n, a.provider, model);
      status = 'ok'; reason = `works up to ${n} tokens`;
    } else if (/can only afford|more credits|insufficient credits|settings\/credits|requires a paid|payment required|402/i.test(msg)) {
      // 0.6.8 (owner): no "paid / uses credit" category any more — it is just a limit.
      status = 'limited';
      const n = msg.match(/afford (\d+)/i); reason = n ? `limit: up to ${n[1]} tokens on this key` : `limit: ${msg.slice(-120)}`;
    }
    else if (kind === 'rate' && !/limit exceeded: free-models/i.test(msg)) return { model, status: 'retry', reason, ms: Date.now() - t0 };   // per-minute: try again
    else if (kind === 'limit' || perModel) status = 'limited';
    else status = 'fail';
  }
  const ms = Date.now() - t0;
  const freeRow = get('SELECT free FROM app_acct_models WHERE account_id = ? AND model = ?', a.id, model);
  // 0.6.6 (owner): a model that ANSWERED the test is green, free or not (the price stays visible). Only a credit
  // error ("can only afford", 402) makes it yellow "Uses credit".
  void freeRow;
  const ctx = get('SELECT ctx FROM app_acct_models WHERE account_id = ? AND model = ?', a.id, model)?.ctx;
  run(`INSERT INTO app_acct_models (account_id, model, status, reason, last_test, ms, seen_at) VALUES (?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(account_id, model) DO UPDATE SET status = excluded.status, reason = excluded.reason, last_test = excluded.last_test, ms = excluded.ms`,
  a.id, model, status, reason || null, Date.now(), ms, Date.now());
  // Paid models answer while the key has credit, but they cost money: never added for everyone (shown under "Paid").

  if (status === 'ok') register(a, model, ctx, asWorker);
  shareResult(a, model);
  return { model, status, reason, ms, reply: text.slice(0, 200) };
}

/** A model's result holds for every account of the same API provider (same catalogue): copy it over. */
function shareResult(a, model) {
  if (a.kind === 'cli') return;
  if (perKey(a.provider, model)) return;   // 0.6.8: a non-free OpenRouter result belongs to this key only (credit is per key)
  const r = get('SELECT * FROM app_acct_models WHERE account_id = ? AND model = ?', a.id, model);
  if (!r || r.status === 'untested') return;
  for (const o of all("SELECT id FROM accounts WHERE provider = ? AND id <> ? AND kind <> 'cli'", a.provider, a.id)) {
    run(`INSERT INTO app_acct_models (account_id, model, status, reason, last_test, ms, seen_at, free, ctx) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
      ON CONFLICT(account_id, model) DO UPDATE SET status = excluded.status, reason = excluded.reason, last_test = excluded.last_test, ms = excluded.ms`,
    o.id, model, r.status, r.reason, r.last_test, r.ms, r.seen_at, r.free, r.ctx);
  }
}

/** Models still to test on an account: untested FREE ones (paid ones only when asked), in a stable order. */
function untestedQueue(a, { includePaid = false } = {}) {
  return all(`SELECT model FROM app_acct_models WHERE account_id = ? AND status = 'untested'  ORDER BY model ASC`, a.id).map((r) => r.model);
}

/** Test a queue to completion: per-minute rate limits are waited out and retried; when the account's free daily
 *  allowance runs out the run stops and the rest stays queued for the next run. */
async function runQueue(a, models, st, opts = {}) {
  const queue = [...models];
  const width = a.kind === 'cli' ? 1 : 2;
  let backoff = 0; let stopped = ''; let retries = 0;
  const counts = { ok: 0, fail: 0, paid: 0, limited: 0 };
  const worker = async () => {
    while (queue.length && !stopped) {
      const m = queue.shift();
      const r = await testModel(a.id, m, opts).catch((e) => ({ status: 'fail', reason: e.message }));
      if (r.status === 'quota') { stopped = 'daily'; queue.unshift(m); break; }
      if (r.status === 'retry') {
        backoff = Math.min(60_000, (backoff || 4000) * 2); queue.push(m);
        if ((retries += 1) > 40) { stopped = 'rate'; break; }
        await new Promise((z) => setTimeout(z, backoff)); continue;
      }
      backoff = 0;
      counts[r.status] = (counts[r.status] || 0) + 1;
      st.done += 1;
    }
  };
  await Promise.all(Array.from({ length: width }, worker));
  st.stopped = stopped; st.left = queue.length;
  return { counts, stopped, left: queue.length };
}

/** "Test all" / "Test untested": runs until every (free) model has an answer or the daily allowance runs out. */
export function testAll(accountId, { onlyUntested = false } = {}) {
  const a = get('SELECT * FROM accounts WHERE id = ?', Number(accountId));
  if (!a) throw new Error('Account not found.');
  if (testing.has(a.id)) return testing.get(a.id);
  const models = onlyUntested ? untestedQueue(a)
    : all("SELECT model FROM app_acct_models WHERE account_id = ? ORDER BY (status = 'untested') DESC, model ASC", a.id).map((r) => r.model);
  const st = { done: 0, total: models.length, at: Date.now() };
  testing.set(a.id, st);
  void runQueue(a, models, st).then(({ counts, stopped, left }) => {
    logEvent('info', `models: ${a.alias} tested ${st.done}/${st.total}: ${counts.ok} working, ${counts.fail} failing, ${counts.paid} paid${stopped === 'daily' ? ` · free daily limit reached, ${left} wait for the next run` : stopped ? ` · rate limited, ${left} wait` : ''}`);
  }).finally(() => { testing.delete(a.id); notify('accounts', { id: String(a.id) }); });
  return st;
}

export async function askModel(accountId, model, text) {
  const a = get('SELECT * FROM accounts WHERE id = ?', Number(accountId));
  if (!a) throw new Error('Account not found.');
  const p = getProvider(a.provider);
  const t0 = Date.now();
  const out = await p.run({ prompt: String(text || '').slice(0, 20_000), system: 'You are a helpful assistant.', account: a, secret: secretOf(a), model,
    signal: AbortSignal.timeout(a.kind === 'cli' ? 300_000 : 120_000), jobId: `mask-${a.id}` });
  const answer = String(out?.text || '');
  // 0.6.9: a model that answered the owner's own message works on this key: record it green like a passed test.
  if (answer.trim()) {
    run(`INSERT INTO app_acct_models (account_id, model, status, reason, last_test, ms, seen_at) VALUES (?, ?, 'ok', NULL, ?, ?, ?)
      ON CONFLICT(account_id, model) DO UPDATE SET status = 'ok', reason = NULL, last_test = excluded.last_test, ms = excluded.ms`,
    a.id, model, Date.now(), Date.now() - t0, Date.now());
    try { register(a, model, get('SELECT ctx FROM app_acct_models WHERE account_id = ? AND model = ?', a.id, model)?.ctx, false); shareResult(a, model); } catch { /* listed anyway */ }
  }
  return { text: answer, ms: Date.now() - t0 };
}

export function accountModels(accountId) {
  const a = get('SELECT * FROM accounts WHERE id = ?', Number(accountId));
  if (!a) return null;
  void refreshCredit(a).catch(() => {});
  const rows = all('SELECT * FROM app_acct_models WHERE account_id = ?', a.id);
  const rank = { ok: 0, limited: 1, untested: 2, paid: 3, fail: 4 };
  rows.sort((x, y) => (rank[x.status] ?? 2) - (rank[y.status] ?? 2) || y.free - x.free || x.model.localeCompare(y.model));
  const reg = new Set(all('SELECT model FROM models WHERE provider = ? AND enabled = 1 AND healthy = 1', a.provider).map((r) => r.model));
  return {
    account: { id: a.id, alias: a.alias, provider: a.provider, label: getProvider(a.provider)?.label || a.provider,
      credit: null },
    scannedAt: Math.max(0, ...rows.map((r) => Number(r.seen_at) || 0)),
    testing: testing.get(a.id) || null,
    models: rows.map((r) => {
      const paid = r.status === 'paid';   // 0.6.6: yellow = the test failed for credit; a paid model that answers is green
      return { model: String(r.model).split('|').pop(), id: r.model, status: r.status || 'untested', reason: r.reason || '',
        lastTest: r.last_test || 0, ms: r.ms || null, free: Boolean(r.free), paid: perKey(a.provider, r.model),   // 0.7.2: OpenRouter non-free models sit under "Paid"
        ctx: r.ctx || null, inHub: reg.has(r.model),
        priceIn: null, priceOut: null, outMod: r.out_mod || 'text',
        affordable: paid ? (Number.isFinite(affordable(r.model)) ? affordable(r.model) : null) : null };
    }),
    counts: {
      working: rows.filter((r) => r.status === 'ok' && !perKey(a.provider, r.model)).length,
      untested: rows.filter((r) => (r.status || 'untested') === 'untested').length,
      failing: rows.filter((r) => r.status === 'fail' || r.status === 'limited').length,
      paid: rows.filter((r) => perKey(a.provider, r.model)).length,
    },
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
  const accs = all("SELECT * FROM accounts WHERE provider = ? AND alias NOT IN ('cu-MUSE', 'cu-QWEN') AND status = 'ready' AND (cooldown_until IS NULL OR cooldown_until < ?) ORDER BY id ASC", provider, Date.now());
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
  // Untested free models first (they continue where the last run stopped), then re-checks of the rest.
  const firstUntested = untestedQueue(a);
  const rest = models.filter((m) => !firstUntested.includes(m));
  const st = { done: 0, total: firstUntested.length + rest.length, at: Date.now() };
  testing.set(a.id, st);
  const before = new Map(all('SELECT model, status FROM app_acct_models WHERE account_id = ?', a.id).map((r) => [r.model, r.status]));
  const res = await runQueue(a, [...firstUntested, ...rest], st, { quick: true, asWorker: true }).finally(() => testing.delete(a.id));
  const ok = res.counts.ok; const bad = res.counts.fail; const limited = res.stopped ? 3 : 0;
  // Two failed runs in a row → off for every account of this provider (retried later, back on when it works).
  for (const r of all("SELECT model, status FROM app_acct_models WHERE account_id = ? AND last_test >= ?", a.id, st.at)) {
    if (r.status !== 'fail') continue;
    const m = r.model;
    run(`INSERT INTO app_auto_off (provider, model, fails) VALUES (?, ?, 1) ON CONFLICT(provider, model) DO UPDATE SET fails = fails + 1`, provider, m);
    const f = get('SELECT fails FROM app_auto_off WHERE provider = ? AND model = ?', provider, m);
    const row = get('SELECT * FROM models WHERE provider = ? AND model = ?', provider, m);
    if (f.fails >= 2 && row && Number(row.enabled) === 1) {
      run("UPDATE models SET enabled = 0, healthy = 0, last_error = 'auto-test: failed twice' WHERE id = ?", row.id);
      run('UPDATE app_auto_off SET off = 1 WHERE provider = ? AND model = ?', provider, m);
    }
  }
  void before;
  const working = all(`SELECT COUNT(*) AS c FROM app_acct_models WHERE account_id = ? AND status = 'ok' ${provider === 'openrouter' ? 'AND free = 1' : ''}`, a.id)[0]?.c || 0;
  run('UPDATE app_autotest SET last_run = ?, working = ?, total = ?, failed = ?, running = 0 WHERE provider = ?', Date.now(), working, models.length, bad, provider);
  logEvent('info', `auto-test ${provider} on ${a.alias}: tested ${st.done}/${st.total} · ${ok} ok, ${bad} failing, ${res.counts.paid || 0} paid${res.stopped === 'daily' ? ` · free daily limit reached, ${res.left} queued for the next run` : res.stopped ? ` · rate limited, ${res.left} queued` : ''} · ${working} working free`);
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

// One-time (0.6.4): earlier "limited: … can only afford … credits" results are paid models.
if (!setting('acct_models_paid_v1', '')) {
  run("UPDATE app_acct_models SET status = 'paid' WHERE status IN ('limited','ok') AND free = 0 AND (reason LIKE '%afford%' OR reason LIKE '%credit%' OR account_id IN (SELECT id FROM accounts WHERE provider = 'openrouter'))");
  setSetting('acct_models_paid_v1', '1');
}

// Start-up: caps of free capped models, and the paid models' affordability (credit refreshed in the background).
for (const r of all("SELECT a.provider, am.model, MIN(am.ctx) AS cap FROM app_acct_models am JOIN accounts a ON a.id = am.account_id WHERE am.reason LIKE 'works up to %' GROUP BY a.provider, am.model")) setCap(r.provider, r.model, r.cap);
async function creditSweep() {
  for (const a of all("SELECT * FROM accounts WHERE provider = 'openrouter' AND status = 'ready'")) await refreshCredit(a, true).catch(() => {});
  try { syncPaid(); } catch (e) { logEvent('warn', `paid models: ${e.message}`); }
}
setTimeout(() => { void creditSweep(); }, 30_000).unref();
setInterval(() => { void creditSweep(); }, 30 * 60_000).unref();

// 0.6.6 (owner): re-test, once, every OpenRouter model that was filed as "paid" without a real verdict (the 0.6.4
// rule filed every non-free model that answered as paid, and the clean-up switched ~95 off). A model that answers is
// green for all OpenRouter accounts (shareResult); one that fails for credit stays yellow "Uses credit".
async function retestPaid() {
  if (setting('or_retest_066', '')) return;
  const accs = all("SELECT * FROM accounts WHERE provider = 'openrouter' AND status NOT IN ('disabled','needs_check')");
  if (!accs.length) return;
  const models = [...new Set([
    ...all("SELECT DISTINCT am.model FROM app_acct_models am JOIN accounts a ON a.id = am.account_id WHERE a.provider = 'openrouter' AND am.status IN ('paid','limited') AND am.free = 0").map((r) => r.model),
    ...all("SELECT model FROM models WHERE provider = 'openrouter' AND last_error = 'paid OpenRouter model: off'").map((r) => r.model),
  ])];
  logEvent('info', `models: re-testing ${models.length} OpenRouter model(s) filed as paid (green if they answer, yellow only on a credit error)`);
  const counts = { ok: 0, paid: 0, other: 0 };
  let next = 0;
  const worker = async (a) => {
    while (next < models.length) {
      const m = models[next++];
      // a model the browser never listed for this key still gets a row to test against
      run('INSERT OR IGNORE INTO app_acct_models (account_id, model, seen_at, free) VALUES (?, ?, ?, 0)', a.id, m, Date.now());
      const r = await testModel(a.id, m, { quick: true, asWorker: true }).catch((e) => ({ status: 'fail', reason: e.message }));
      counts[r.status === 'ok' ? 'ok' : r.status === 'paid' ? 'paid' : 'other'] += 1;
      if (r.status === 'retry' || r.status === 'quota') await new Promise((res) => setTimeout(res, 5000));
    }
  };
  await Promise.all(accs.flatMap((a) => [worker(a), worker(a)]));
  syncPaid();
  setSetting('or_retest_066', String(Date.now()));
  logEvent('info', `models: OpenRouter re-test done · ${counts.ok} green, ${counts.paid} need credit (yellow), ${counts.other} other`);
}
setTimeout(() => { void retestPaid().catch((e) => logEvent('warn', `models: re-test ${String(e.message).slice(0, 120)}`)); }, 90_000).unref();

// 0.6.8: undo the 0.6.6 sharing of non-free OpenRouter results across keys (credit is per key): every non-free row
// goes back to untested, then each key WITH credit tests its own; keys without credit are left alone (hidden, not red).
async function perKeyRetest() {
  if (setting('or_perkey_068', '')) return;
  setSetting('or_perkey_068', String(Date.now()));
  run("UPDATE app_acct_models SET status = 'untested', reason = NULL WHERE free = 0 AND model NOT LIKE '%:free' AND account_id IN (SELECT id FROM accounts WHERE provider = 'openrouter')");
  const counts = {};
  for (const a of all("SELECT * FROM accounts WHERE provider = 'openrouter' AND status NOT IN ('disabled','needs_check')")) {
    const left = await refreshCredit(a, true).catch(() => null);
    if (left != null && Number(left) <= 0) { counts[a.alias] = 'no credit'; continue; }
    const models = all("SELECT model FROM app_acct_models WHERE account_id = ? AND free = 0 AND model NOT LIKE '%:free' AND status = 'untested' ORDER BY model", a.id).map((r) => r.model);
    const res = await runQueue(a, models, { done: 0, total: models.length, at: Date.now() }, { quick: true, asWorker: true });
    counts[a.alias] = `${res.counts.ok || 0} ok / ${models.length}`;
  }
  logEvent('info', `models: per-key OpenRouter test · ${Object.entries(counts).map(([k, v]) => `${k}: ${v}`).join(' · ')}`);
}
setTimeout(() => { void perKeyRetest().catch((e) => logEvent('warn', `models: per-key test ${String(e.message).slice(0, 120)}`)); }, 60_000).unref();

// 0.6.8: a short per-key summary in the events (start-up and every 6 h): how many non-free OpenRouter models work on
// each key, each key's credit as the hub reads it, and where GLM 5.3 Flash works.
function perKeySummary() {
  try {
    const rows = all(`SELECT a.alias, c.remaining, SUM(CASE WHEN am.status = 'ok' AND am.free = 0 THEN 1 ELSE 0 END) AS ok
      FROM accounts a LEFT JOIN app_acct_models am ON am.account_id = a.id LEFT JOIN app_acct_credit c ON c.account_id = a.id
      WHERE a.provider = 'openrouter' GROUP BY a.id ORDER BY a.alias`);
    const glm = all(`SELECT a.alias, am.status, am.free FROM app_acct_models am JOIN accounts a ON a.id = am.account_id
      WHERE a.provider = 'openrouter' AND am.model = 'z-ai/glm-5.3-flash' ORDER BY a.alias`);
    logEvent('info', `openrouter keys: ${rows.map((r) => `${r.alias} ${r.ok || 0} paid-ok, credit ${r.remaining == null ? '?' : Number(r.remaining).toFixed(2)}`).join(' · ')}`);
    logEvent('info', `glm-5.3-flash: ${glm.length ? `${glm[0].free ? 'free (all keys)' : 'per key'} · ${glm.map((g) => `${g.alias}=${g.status}`).join(' ')}` : 'not listed'}`);
  } catch (e) { logEvent('warn', `per-key summary: ${String(e.message).slice(0, 100)}`); }
}
setTimeout(perKeySummary, 120_000).unref();
setInterval(perKeySummary, 6 * 3600_000).unref();
