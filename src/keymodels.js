// 0.6.8: OpenRouter credit is PER KEY. A free model (":free" / zero price) works the same on every key, so its test
// result is shared; a non-free model works only on keys with credit, so it is tracked per key: the router sends it
// only to keys where it passed, and a credit refusal parks that key+model alone ("limited"), never the model for all.
import { get, all, run, logEvent } from './db.js';

const freeCache = new Map();   // model -> { free, at }
export function isFreeModel(model) {
  const m = String(model || '');
  if (/:free$/.test(m) || m === 'openrouter/free') return true;
  const c = freeCache.get(m);
  if (c && Date.now() - c.at < 5 * 60_000) return c.free;
  let free = false;
  try { free = Number(get("SELECT MAX(am.free) AS f FROM app_acct_models am JOIN accounts a ON a.id = am.account_id WHERE a.provider = 'openrouter' AND am.model = ?", m)?.f) === 1; } catch { /* no table yet */ }
  freeCache.set(m, { free, at: Date.now() });
  return free;
}

/** True when this model's availability depends on the key (non-free OpenRouter models). */
export function perKey(providerId, model) {
  return providerId === 'openrouter' && Boolean(model) && !isFreeModel(model);
}

/** May this account run this model? Always for shared models; for per-key ones only where its own test passed. */
export function keyAllowed(accountId, providerId, model) {
  // 10 Dec (owner): the OpenRouter keys never bought credit, so only free models are ever used there.
  if (providerId === 'openrouter' && !isFreeModel(model)) return false;
  if (!perKey(providerId, model)) return true;
  try { return get('SELECT status FROM app_acct_models WHERE account_id = ? AND model = ?', Number(accountId), String(model))?.status === 'ok'; } catch { return false; }
}

/** Aliases of the ready keys where a per-key model passed (empty for shared models). */
export function keysFor(providerId, model) {
  if (!perKey(providerId, model)) return [];
  try {
    return all(`SELECT a.alias FROM app_acct_models am JOIN accounts a ON a.id = am.account_id
      WHERE a.provider = ? AND am.model = ? AND am.status = 'ok' AND a.status NOT IN ('disabled','needs_check') ORDER BY a.alias`, providerId, String(model)).map((r) => r.alias);
  } catch { return []; }
}

/** A key refused a per-key model for credit: only that key+model becomes limited. */
export function markKeyLimited(account, model, why) {
  try {
    run(`INSERT INTO app_acct_models (account_id, model, status, reason, last_test, seen_at, free) VALUES (?, ?, 'limited', ?, ?, ?, 0)
      ON CONFLICT(account_id, model) DO UPDATE SET status = 'limited', reason = excluded.reason, last_test = excluded.last_test`,
    account.id, String(model), `limit: no credit on this key (${String(why || '').replace(/\s+/g, ' ').slice(0, 120)})`, Date.now(), Date.now());
    logEvent('warn', `openrouter ${model}: no credit on ${account.alias} → limited on that key only`);
  } catch { /* best effort */ }
}

// 10 Dec (owner): free-only on OpenRouter. Paid models are switched off (they answer "Insufficient credits").
try {
  let n = 0;
  for (const m of all("SELECT id, model FROM models WHERE provider = 'openrouter' AND enabled = 1")) {
    if (!isFreeModel(m.model)) { run("UPDATE models SET enabled = 0, healthy = 0, last_error = 'paid OpenRouter model: off (free models only)' WHERE id = ?", m.id); n += 1; }
  }
  if (n) logEvent('info', `openrouter: ${n} paid model(s) switched off — free models only`);
} catch { /* keyAllowed still blocks them */ }
