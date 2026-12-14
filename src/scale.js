// Scale helpers: per-provider concurrency caps, reserve accounts, limit
// detection (Retry-After / reset headers / reset text), learned reset patterns,
// bulk account adds and ETA statistics. Everything here is synchronous: the
// router calls it on every tick.

import crypto from 'node:crypto';
import { all, get, run, setting, setSetting, logEvent, randomAlias, insertAccount } from './db.js';
import { PROVIDERS, getProvider, channelsOf } from './providers/index.js';
import { encrypt } from './secrets.js';
import { encodeKaggleSecret } from './providers/kaggle.js';

export const DEFAULT_MAX_PARALLEL = { api: 6, cli: 4, remote: 10 };
export const DEFAULT_RESERVE_PCT = 25;   // 0.9.1 owner: ~75% working, ~25% backup (at least 1)
export const DEFAULT_TZ = 'Asia/Kolkata';

// --- concurrency ------------------------------------------------------------

export function hubMaxRunning() {
  const value = Number(process.env.HUB_MAX_RUNNING || 40);
  return Number.isFinite(value) && value > 0 ? Math.floor(value) : 40;
}

let configCache = { at: 0, data: {} };

function providerConfigMap() {
  if (Date.now() - configCache.at > 10_000) {
    try {
      configCache.data = JSON.parse(setting('provider_config', '{}')) || {};
    } catch {
      configCache.data = {};
    }
    configCache.at = Date.now();
  }
  return configCache.data;
}

function activeCount(providerId) {
  try { return accountsByProvider(providerId).filter((a) => !['disabled', 'needs_check'].includes(a.status)).length; } catch { return 0; }
}

/** `providers.<id>.maxParallel` / `providers.<id>.reservePct` from settings. */
export function providerOptions(providerId) {
  const provider = getProvider(providerId);
  const kind = provider?.kind || 'api';
  const cfg = providerConfigMap()[String(providerId)] || {};
  const maxParallel = Number(cfg.maxParallel);
  const reservePct = Number(cfg.reservePct);
  return {
    maxParallel: Number.isFinite(maxParallel) && maxParallel > 0
      ? Math.floor(maxParallel)
      // 0.6.6: unless the owner set a cap, a provider runs as many jobs as it has accounts (one per account is
      // enforced by the router), so 8 Mistral or 7 OpenRouter accounts are all used, not just the first 4 or 6.
      : Math.max(DEFAULT_MAX_PARALLEL[kind] ?? DEFAULT_MAX_PARALLEL.api, activeCount(providerId)),
    reservePct: Number.isFinite(reservePct) && reservePct >= 0 ? Math.min(90, reservePct) : DEFAULT_RESERVE_PCT,
  };
}

// --- limit patterns ---------------------------------------------------------

function tzParts(ms, tz = DEFAULT_TZ) {
  const fmt = new Intl.DateTimeFormat('en-GB', {
    timeZone: tz, year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false,
  });
  return Object.fromEntries(
    fmt.formatToParts(new Date(ms)).filter((part) => part.type !== 'literal').map((part) => [part.type, part.value]),
  );
}

export function tzMinutes(ms, tz = DEFAULT_TZ) {
  const parts = tzParts(ms, tz);
  return Number(parts.hour) * 60 + Number(parts.minute);
}

export function hhmmTz(ms, tz = DEFAULT_TZ) {
  const minutes = tzMinutes(ms, tz);
  return `${String(Math.floor(minutes / 60)).padStart(2, '0')}:${String(minutes % 60).padStart(2, '0')}`;
}

/** Next occurrence of a fixed clock time (HH:MM) in `tz`. */
export function nextDailyReset(at, tz = DEFAULT_TZ, from = Date.now()) {
  const parts = tzParts(from, tz);
  const nowMin = Number(parts.hour) * 60 + Number(parts.minute);
  const match = /^(\d{1,2}):(\d{2})$/.exec(String(at || '00:00').trim());
  const hour = match ? Math.min(23, Number(match[1])) : 0;
  const minute = match ? Math.min(59, Number(match[2])) : 0;
  let delta = hour * 60 + minute - nowMin;
  if (delta <= 0) delta += 24 * 60;
  return from + delta * 60_000 - Number(parts.second) * 1000;
}

const SEEDED_DAILY = new Set(['freebuff']); // known fixed reset providers

export function providerLimit(providerId) {
  const id = String(providerId || '');
  const row = get('SELECT * FROM provider_limits WHERE provider = ?', id);
  if (row) return { ...row, provider: id };
  if (SEEDED_DAILY.has(id)) {
    return { provider: id, mode: 'daily', at: '00:00', minutes: null, tz: DEFAULT_TZ, source: 'default' };
  }
  return { provider: id, mode: 'auto', at: null, minutes: null, tz: DEFAULT_TZ, source: 'auto' };
}

export function isDailyReset(providerId) {
  return providerLimit(providerId).mode === 'daily';
}

export function limitLabel(providerId) {
  const limit = providerLimit(providerId);
  if (limit.mode === 'daily' && limit.at) return `daily@${limit.at}`;
  if (limit.mode === 'rolling' && limit.minutes) return `rolling@${limit.minutes}m`;
  return 'auto';
}

/** Manual override always wins; source auto rows are replaced by learning. */
export function setProviderLimit({ provider, mode = 'auto', at = null, minutes = null, tz = DEFAULT_TZ, source = 'manual' } = {}) {
  const id = String(provider || '').trim();
  if (!id) return null;
  const cleanMode = ['daily', 'rolling', 'auto'].includes(mode) ? mode : 'auto';
  run(
    `INSERT INTO provider_limits (provider, mode, at, minutes, tz, source, updated_at)
     VALUES (?, ?, ?, ?, ?, ?, ?)
     ON CONFLICT(provider) DO UPDATE SET mode = excluded.mode, at = excluded.at,
       minutes = excluded.minutes, tz = excluded.tz, source = excluded.source, updated_at = excluded.updated_at`,
    id, cleanMode,
    cleanMode === 'daily' ? String(at || '00:00') : null,
    cleanMode === 'rolling' ? Math.max(1, Math.round(Number(minutes) || 60)) : null,
    String(tz || DEFAULT_TZ),
    source === 'auto' ? 'auto' : 'manual',
    Date.now(),
  );
  logEvent('info', `provider limit ${id} -> ${limitLabel(id)} (${source === 'auto' ? 'learned' : 'manual'})`);
  return providerLimit(id);
}

function median(values) {
  const list = values.filter((value) => Number.isFinite(value)).sort((a, b) => a - b);
  if (!list.length) return null;
  const mid = Math.floor(list.length / 2);
  return list.length % 2 ? list[mid] : Math.round((list[mid - 1] + list[mid]) / 2);
}

/**
 * Learn each provider's reset pattern from limit -> recovery pairs.
 * >=3 recoveries within ±15 min of one clock time -> daily@HH:MM.
 * A steady recovery interval -> rolling@N min. Manual rows never change.
 */
export function learnLimitPatterns() {
  let changed = 0;
  for (const providerId of Object.keys(PROVIDERS)) {
    const current = providerLimit(providerId);
    if (current.source === 'manual') continue;
    const rows = all(
      'SELECT * FROM limit_hits WHERE provider = ? AND recovery_at IS NOT NULL ORDER BY recovery_at DESC LIMIT 50',
      providerId,
    );
    if (rows.length < 3) continue;
    const tz = current.tz || DEFAULT_TZ;
    const minutes = rows.map((row) => tzMinutes(row.recovery_at, tz));

    let best = null;
    let bestCount = 0;
    for (const candidate of minutes) {
      const count = minutes.filter((value) => {
        const diff = Math.abs(value - candidate);
        return Math.min(diff, 1440 - diff) <= 15;
      }).length;
      if (count > bestCount) {
        bestCount = count;
        best = candidate;
      }
    }
    if (bestCount >= 3) {
      const at = `${String(Math.floor(best / 60)).padStart(2, '0')}:${String(best % 60).padStart(2, '0')}`;
      if (current.mode !== 'daily' || current.at !== at) {
        setProviderLimit({ provider: providerId, mode: 'daily', at, tz, source: 'auto' });
        changed += 1;
      }
      continue;
    }

    const spans = rows
      .map((row) => (Number(row.recovery_at) - Number(row.hit_at)) / 60_000)
      .filter((value) => value > 0.5);
    const mid = median(spans);
    if (spans.length >= 3 && mid && spans.every((value) => Math.abs(value - mid) <= Math.max(5, mid * 0.25))) {
      const mins = Math.max(1, Math.round(mid));
      if (current.mode !== 'rolling' || Number(current.minutes) !== mins) {
        setProviderLimit({ provider: providerId, mode: 'rolling', minutes: mins, tz, source: 'auto' });
        changed += 1;
      }
    }
  }
  return changed;
}

/** Record a limit hit so a later success can close it (learning input). */
export function recordLimitHit({ providerId, accountId = null, hitAt = Date.now(), resetAt = null }) {
  try {
    run(
      'INSERT INTO limit_hits (provider, account_id, hit_at, recovery_at, reset_at) VALUES (?, ?, ?, NULL, ?)',
      String(providerId), accountId === null ? null : Number(accountId), Number(hitAt), resetAt === null ? null : Number(resetAt),
    );
    if (accountId) run('UPDATE accounts SET limit_hit_at = ? WHERE id = ?', Number(hitAt), Number(accountId));
  } catch (err) {
    logEvent('warn', `limit history write failed: ${err.message}`);
  }
}

/** First success after a cooldown closes the open hit. */
export function noteRecovery(account) {
  if (!account || !Number(account.limit_hit_at || 0)) return;
  try {
    const open = get(
      'SELECT id FROM limit_hits WHERE account_id = ? AND recovery_at IS NULL ORDER BY id DESC LIMIT 1',
      Number(account.id),
    );
    if (open) run('UPDATE limit_hits SET recovery_at = ? WHERE id = ?', Date.now(), open.id);
    run('UPDATE accounts SET limit_hit_at = 0 WHERE id = ?', Number(account.id));
  } catch (err) {
    logEvent('warn', `limit recovery write failed: ${err.message}`);
  }
}

function headerValue(headers, name) {
  if (!headers) return null;
  if (typeof headers.get === 'function') return headers.get(name);
  const key = Object.keys(headers).find((entry) => entry.toLowerCase() === name.toLowerCase());
  return key ? headers[key] : null;
}

/**
 * Exact cooldown end from provider signals: Retry-After, x-ratelimit-reset*
 * headers, or a reset time written in the error text. Null when nothing is
 * usable (the caller falls back to its default cooldown).
 */
export function limitUntil({ providerId, headers = null, text = '', now = Date.now() }) {
  const retryAfter = headerValue(headers, 'retry-after');
  if (retryAfter !== null && String(retryAfter).trim() !== '') {
    const raw = String(retryAfter).trim();
    if (/^\d+(?:\.\d+)?$/.test(raw)) return now + Number(raw) * 1000;
    const at = Date.parse(raw);
    if (Number.isFinite(at) && at > now) return at;
  }

  for (const name of ['x-ratelimit-reset', 'ratelimit-reset', 'x-ratelimit-reset-requests', 'x-ratelimit-reset-tokens', 'x-ratelimit-reset-requests-1m']) {
    const raw = headerValue(headers, name);
    if (raw === null || String(raw).trim() === '') continue;
    const value = String(raw).trim();
    if (/^\d+(?:\.\d+)?$/.test(value)) {
      const num = Number(value);
      if (num > 1e12) return Math.round(num);
      if (num > 1e9) return Math.round(num * 1000);
      if (num > 0) return now + Math.round(num * 1000);
      continue;
    }
    const at = Date.parse(value);
    if (Number.isFinite(at) && at > now) return at;
  }

  const body = String(text || '');
  const inMatch = /(?:try again|retry|resets?|available)\s+in\s+(\d+(?:\.\d+)?)\s*(seconds?|secs?|s|minutes?|mins?|m|hours?|hrs?|h)\b/i.exec(body);
  if (inMatch) {
    const amount = Number(inMatch[1]);
    const unit = inMatch[2].toLowerCase();
    const ms = unit.startsWith('h') ? amount * 3_600_000
      : unit.startsWith('m') ? amount * 60_000
        : amount * 1000;
    return now + Math.round(ms);
  }
  const atMatch = /resets?\s+at\s+(\d{1,2}):(\d{2})/i.exec(body);
  if (atMatch) {
    const at = `${String(Number(atMatch[1])).padStart(2, '0')}:${atMatch[2]}`;
    const limit = providerLimit(providerId);
    return nextDailyReset(at, limit.tz || DEFAULT_TZ, now);
  }
  return null;
}

// --- accounts: index, reserve, bulk add -------------------------------------

const INDEX_TTL_MS = 10_000;
const index = { at: 0, byProvider: new Map() };

export function invalidateAccounts() {
  index.at = 0;
}

export function refreshAccounts() {
  const rows = all(
    'SELECT * FROM accounts ORDER BY provider ASC, uses_today ASC, last_used ASC, id ASC',
  );
  const byProvider = new Map();
  for (const row of rows) {
    if (!byProvider.has(row.provider)) byProvider.set(row.provider, []);
    byProvider.get(row.provider).push(row);
  }
  index.byProvider = byProvider;
  index.at = Date.now();
  return byProvider;
}

/** Accounts of one provider, indexed in memory and refreshed every 10 s. */
export function accountsByProvider(providerId) {
  if (Date.now() - index.at > INDEX_TTL_MS) refreshAccounts();
  return index.byProvider.get(String(providerId || '')) || [];
}

export function reserveTarget(providerId, total = null) {
  const count = total === null
    ? Number(get('SELECT COUNT(*) AS c FROM accounts WHERE provider = ?', String(providerId))?.c || 0)
    : Number(total);
  if (count < 2) return 0;
  // Fixed daily reset providers refill at the clock time: resting helps nobody.
  if (isDailyReset(providerId)) return 0;
  const pct = providerOptions(providerId).reservePct;
  return Math.min(count - 1, Math.max(1, Math.round(count * pct / 100)));
}

/** Keep ~reservePct of a provider's accounts as rested backup. */
export function rebalanceReserves(providerId) {
  const id = String(providerId || '');
  const rows = all('SELECT * FROM accounts WHERE provider = ?', id);
  if (!rows.length) return 0;
  const target = reserveTarget(id, rows.length);
  if (!target) {
    const changed = run('UPDATE accounts SET reserve = 0 WHERE provider = ? AND reserve <> 0', id).changes;
    if (changed) invalidateAccounts();
    return 0;
  }
  const activeTarget = rows.length - target;
  const active = rows.filter((row) => !Number(row.reserve));
  let changed = 0;
  if (active.length > activeTarget) {
    const sorted = active.slice().sort((a, b) => Number(a.last_used || 0) - Number(b.last_used || 0) || Number(a.id) - Number(b.id));
    for (const account of sorted.slice(0, active.length - activeTarget)) {
      run('UPDATE accounts SET reserve = 1 WHERE id = ?', account.id);
      changed += 1;
    }
  } else if (active.length < activeTarget) {
    const reserves = rows
      .filter((row) => Number(row.reserve))
      .sort((a, b) => Number(a.last_used || 0) - Number(b.last_used || 0) || Number(a.id) - Number(b.id));
    for (const account of reserves.slice(0, activeTarget - active.length)) {
      run('UPDATE accounts SET reserve = 0 WHERE id = ?', account.id);
      changed += 1;
    }
  }
  if (changed) invalidateAccounts();
  return changed;
}

export function rebalanceAll() {
  let changed = 0;
  for (const id of all('SELECT DISTINCT provider FROM accounts').map((row) => row.provider)) {
    changed += rebalanceReserves(id);
  }
  return changed;
}

/** One reserve becomes active; the one rested longest goes first. */
export function promoteReserve(providerId) {
  const id = String(providerId || '');
  if (isDailyReset(id)) return null;
  const row = get(
    "SELECT * FROM accounts WHERE provider = ? AND reserve = 1 AND status <> 'disabled' ORDER BY last_used ASC, id ASC LIMIT 1",
    id,
  );
  if (!row) return null;
  run('UPDATE accounts SET reserve = 0 WHERE id = ?', row.id);
  invalidateAccounts();
  logEvent('info', `account ${row.alias} promoted from reserve (${id})`);
  return get('SELECT * FROM accounts WHERE id = ?', row.id);
}

/**
 * A cooling account came back. If the active set is already full (its reserve
 * replacement is working), it rejoins as reserve until needed again.
 */
export function recoverAccount(account) {
  const id = String(account.provider);
  run("UPDATE accounts SET status = 'ready', cooldown_until = 0 WHERE id = ?", account.id);
  const rows = all('SELECT * FROM accounts WHERE provider = ?', id);
  const target = reserveTarget(id, rows.length);
  if (target) {
    const activeOthers = rows.filter((row) => !Number(row.reserve) && Number(row.id) !== Number(account.id)).length;
    if (activeOthers >= rows.length - target) run('UPDATE accounts SET reserve = 1 WHERE id = ?', account.id);
  } else {
    run('UPDATE accounts SET reserve = 0 WHERE id = ?', account.id);
  }
  invalidateAccounts();
  return get('SELECT * FROM accounts WHERE id = ?', account.id);
}

export function keyHash(key) {
  return crypto.createHash('sha256').update(String(key), 'utf8').digest('hex');
}

/**
 * One account per distinct key. Duplicates (by sha256 of the key) are skipped
 * and counted. The hash is stored; the key itself only ever exists encrypted.
 */
export function bulkAddAccounts({ providerId, keys, base = null }) {
  const provider = getProvider(providerId);
  if (!provider) return { error: `unknown provider: ${providerId}` };
  const channels = channelsOf(provider);
  const channel = channels.includes('api') ? 'api' : channels[0];
  if (channel !== 'api') return { error: `${provider.id} has no key-based accounts` };
  const list = (Array.isArray(keys) ? keys : String(keys || '').split('\n'))
    .map((key) => String(key || '').trim())
    .filter(Boolean);

  let added = 0;
  let skipped = 0;
  for (const key of list) {
    const hash = keyHash(key);
    if (get('SELECT 1 AS x FROM accounts WHERE provider = ? AND key_hash = ?', provider.id, hash)) {
      skipped += 1;
      continue;
    }
    if (key.length < 8) {
      skipped += 1;
      continue;
    }
    let secretEnc;
    try {
      if (provider.id === 'kaggle') {
        const url = String(base || '').trim();
        if (!/^https?:\/\//i.test(url)) return { error: 'kaggle needs base (http(s)://...)' };
        secretEnc = encrypt(encodeKaggleSecret(url, key));
      } else {
        secretEnc = encrypt(key);
      }
    } catch (err) {
      return { error: err.message };
    }
    insertAccount({
      provider: provider.id,
      alias: randomAlias(provider.short),
      kind: provider.kind,
      channel,
      secretEnc,
      keyHash: hash,
    });
    added += 1;
  }
  const reserves = rebalanceReserves(provider.id);
  if (added) logEvent('info', `bulk add ${provider.id}: ${added} added, ${skipped} skipped${reserves ? `, ${reserves} reserve change(s)` : ''}`);
  return { added, skipped, channel, provider: provider.id };
}

// --- ETA --------------------------------------------------------------------

const DEFAULT_STAGE_MS = {
  plan: 30_000,
  write: 90_000,
  review: 60_000,
  supervise: 45_000,
  assemble: 60_000,
  fix: 60_000,
};

/** Median duration of the last 50 finished jobs per provider/stage. */
export function stageMedians() {
  const rows = all(
    `SELECT provider, stage, (updated_at - started_at) AS ms
       FROM jobs
      WHERE status = 'done' AND started_at > 0 AND updated_at > started_at
      ORDER BY id DESC LIMIT 1000`,
  );
  const buckets = new Map();
  for (const row of rows) {
    const key = `${row.provider || '-'}|${row.stage}`;
    if (!buckets.has(key)) buckets.set(key, []);
    const list = buckets.get(key);
    if (list.length < 50) list.push(Number(row.ms));
  }
  const out = {};
  for (const [key, list] of buckets.entries()) out[key] = median(list);
  return out;
}

/**
 * Expected minutes for one task: the slowest provider's write+review(+supervise)
 * medians, plus the assemble median when the assistant stage runs, +20%.
 */
export function etaMinutes({ mode = 'fast', assistant = false } = {}) {
  const medians = stageMedians();
  const stages = mode === 'full' ? ['write', 'review', 'supervise'] : ['write', 'review'];
  if (assistant) stages.push('assemble');

  const providers = new Set();
  for (const key of Object.keys(medians)) providers.add(key.split('|')[0]);
  let slowest = 0;
  if (providers.size) {
    for (const provider of providers) {
      let sum = 0;
      for (const stage of stages) {
        sum += medians[`${provider}|${stage}`] ?? DEFAULT_STAGE_MS[stage] ?? 60_000;
      }
      slowest = Math.max(slowest, sum);
    }
  } else {
    for (const stage of stages) slowest += DEFAULT_STAGE_MS[stage] ?? 60_000;
  }
  const ms = Math.max(60_000, Math.round(slowest * 1.2));
  return Math.max(1, Math.round(ms / 60_000));
}

export function etaRemaining(task) {
  const eta = Number(task?.eta_min || 0);
  if (!eta) return null;
  const created = Number(task?.created_at || Date.now());
  const left = Math.ceil((created + eta * 60_000 - Date.now()) / 60_000);
  return Math.max(1, left);
}
