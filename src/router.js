// Router: tier-aware provider/account/model pick, streaming with checkpoints,
// failover that continues instead of restarting.

import { busyCount } from './slots.js';
import { keyAllowed } from './keymodels.js';
import { all, get, run, logEvent, resetUsesToday, deleteOldEvents, pruneCheckpoints } from './db.js';
import { getProvider } from './providers/index.js';
import { remoteAlive } from './providers/remote.js';
import { decrypt } from './secrets.js';
import { ring, ringOnce } from './notify.js';
import { onStageDone, failTaskForJob, STAGE_SYSTEM } from './pipeline.js';
import { stageTiers, tierModels, routerModels } from './models.js';
import { roleCandidates, roleOfStage } from './roles.js';
import { playbookPrompt } from './playbook.js';
import { promptWithPartial, partialText, lastCheckpointId, makeProgressWriter } from './checkpoints.js';
import { promptForJob, hasTaskFiles } from './files.js';
import { choicesOf, usedChoices, hasModel, accountOut, isDefaultModel, whyNot, nameOf, noteStart, noteJump } from './choice.js';
import {
  hubMaxRunning, providerOptions, accountsByProvider, invalidateAccounts, promoteReserve,
  recoverAccount, rebalanceAll, recordLimitHit, noteRecovery, limitUntil, providerLimit,
  isDailyReset, learnLimitPatterns, nextDailyReset,
} from './scale.js';

const TICK_MS = 2_000;
const MAX_ATTEMPTS = 6; // fail when attempts > 6
const WAIT_RING_MS = 5 * 60 * 1000; // "no capacity" ring after this long
const NO_ACCOUNT_RING_WINDOW = 60 * 60 * 1000;
const REMOTE_STALE_MS = 30 * 60 * 1000;
const CHECK_WINDOW_MS = 6 * 60 * 60 * 1000;
const TRIED_CLEAR_MS = 60 * 1000; // per-job skip set clears after this long with no route
const RATE_BASE_MS = 2 * 60 * 1000; // cooldown after the first 429
const RATE_MAX_MS = 30 * 60 * 1000; // cooldown ceiling while it keeps hitting
const MAX_CONTINUE = 4; // auto-continues on the same account+model
const CONTINUE_MSG = 'Continue exactly where you stopped. Do not repeat anything. Output only the continuation.';
// Providers that rate limit per key say so in the error text; those are model-wide.
const UPSTREAM_RATE = /upstream|temporarily rate-limited|limit_source"?:"?upstream/i;

const active = new Map(); // jobId -> { accountId, provider, model, at }
const tried = new Map(); // jobId -> Set(providerId)
const waiting = new Map(); // jobId -> { first, cleared }
const checks = new Map(); // accountId -> [unix ms]
const pairCooling = new Map(); // `${accountId}:${provider}/${model}` -> { until, hits }
let lastNoAccountRing = 0;
let lastDay = '';
let ticking = false;
let timer = null;

const EDIT_RULE = 'For files over 3 KB return ONLY `// edit:` blocks with SEARCH/REPLACE hunks. Return a full `// file:` block only for new files or files under 3 KB.';
const EDIT_REVIEW_RULE = 'Return the corrected edit blocks (all of them), not prose.';

/** Playbook first (manager rules), then the stage instruction and file rules. */
export function jobSystem(stage, hasFiles = false) {
  const playbook = playbookPrompt();
  const base = STAGE_SYSTEM[stage] || STAGE_SYSTEM.write;
  const parts = [];
  if (playbook) parts.push(playbook, '---');
  parts.push(base);
  if (hasFiles) {
    parts.push(EDIT_RULE);
    if (stage === 'review' || stage === 'supervise' || stage === 'assemble') parts.push(EDIT_REVIEW_RULE);
  }
  return parts.join('\n\n');
}

function fenceCount(text) {
  return (String(text ?? '').match(/```/g) || []).length;
}

/** finish_reason 'length' or an odd fence count means the answer was cut. */
function isIncomplete(text, finishReason) {
  return finishReason === 'length' || fenceCount(text) % 2 === 1;
}

/** Does this job ask for file blocks (so an open fence must never be 'done')? */
function wantsFileBlocks(job) {
  if (job?.task_id && hasTaskFiles(job.task_id)) return true;
  return /\/\/\s*(?:file|edit):/i.test(String(job?.prompt || ''));
}

function pairKey(accountId, providerId, modelId) {
  return `${accountId}:${providerId}/${modelId}`;
}

function pairCoolingFor(accountId, providerId, modelId) {
  const key = pairKey(accountId, providerId, modelId);
  const hit = pairCooling.get(key);
  if (!hit) return false;
  if (hit.until <= Date.now()) {
    pairCooling.delete(key);
    return false;
  }
  return true;
}

/** Remove a duplicated overlap (up to 200 chars) where a continuation joins. */
function stripOverlap(base, addition) {
  const max = Math.min(200, base.length, addition.length);
  for (let n = max; n > 0; n -= 1) {
    if (base.endsWith(addition.slice(0, n))) return addition.slice(n);
  }
  return addition;
}

function parseAvoid(value) {
  try {
    const parsed = JSON.parse(value || '[]');
    return Array.isArray(parsed) ? parsed.filter((item) => typeof item === 'string') : [];
  } catch {
    return [];
  }
}

function shortError(err) {
  // 0.6.6: a detail that is already a string is the message (it used to become "unknown error", hiding every reason).
  const raw = typeof err === 'string' ? err : (err?.body || err?.output || err?.message);
  const text = String(raw || 'unknown error').replace(/\s+/g, ' ').trim();
  return text.slice(0, 300);
}

/** Post a job result: prior checkpoints + this continuation, then next stage. */
export async function completeJob({ job, provider, account, text }) {
  const attempt = String(text ?? '');
  if (!attempt.trim()) {
    await applyFailure({ job, account, provider, cls: 'other', detail: 'empty output' });
    return;
  }
  const boundary = Number(job.ckpt_start || 0);
  const prior = boundary > 0 ? partialText(job.id, boundary) : '';
  const out = `${prior}${attempt}`.trim();

  // A file-block answer with an open fence is never done: keep it as partial.
  if (wantsFileBlocks(job) && fenceCount(out) % 2 === 1) {
    const model = job.provider && job.model
      ? get('SELECT * FROM models WHERE provider = ? AND model = ?', job.provider, job.model)
      : null;
    await applyFailure({
      job,
      account,
      provider,
      model,
      cls: 'truncated',
      detail: 'answer ends inside a fenced block (odd number of ``` fences)',
    });
    return;
  }

  run("UPDATE jobs SET status = 'done', result = ?, error = NULL, updated_at = ? WHERE id = ?", out, Date.now(), job.id);
  if (account) {
    noteRecovery(account);
    run(
      "UPDATE accounts SET status = 'ready', uses_today = uses_today + 1, last_used = ?, last_error = NULL WHERE id = ?",
      Date.now(), account.id,
    );
    if (job.provider && job.model) pairCooling.delete(pairKey(account.id, job.provider, job.model));
    invalidateAccounts();
  }
  // A clean answer clears the model's rate-limit streak.
  if (job.model && job.provider) {
    run(
      'UPDATE models SET rate_hits = 0, cooldown_until = 0, last_error = NULL WHERE provider = ? AND model = ?',
      job.provider, job.model,
    );
  }
  tried.delete(job.id);
  waiting.delete(job.id);

  const resumed = prior.trim() ? ` (continued ${prior.length} chars from checkpoints)` : '';
  logEvent('info', `job #${job.id} ${job.stage} done on ${account ? account.alias : provider?.id} (${out.length} chars)${resumed}`);

  try {
    await onStageDone({ ...job, status: 'done', result: out, provider: provider?.id ?? job.provider });
  } catch (err) {
    logEvent('error', `pipeline after job #${job.id}: ${err.message}`);
  }
}

/** Shared failure path for local runs and remote worker reports. */
export async function applyFailure({ job, account, provider, model = null, cls, detail, headers = null }) {
  let reason = ['rate', 'limit', 'check', 'auth', 'truncated', 'other'].includes(cls) ? cls : 'other';
  const now = Date.now();
  // Without a known model there is nowhere to park a rate limit; the account
  // is the only safe thing to rest.
  if (reason === 'rate' && !model) reason = 'limit';
  const message = `${reason}: ${shortError(detail)}`.slice(0, 400);
  noteJump(job, reason);

  if (reason === 'rate') {
    // Exact reset from the provider when it says one (Retry-After, reset headers,
    // "try again in N minutes"), otherwise the exponential backoff.
    const exact = limitUntil({ providerId: provider?.id || model?.provider, headers, text: shortError(detail), now });
    if (!account || UPSTREAM_RATE.test(String(detail ?? ''))) {
      // The provider itself is throttling this model: cool the model for everyone.
      const hits = Number(model.rate_hits || 0) + 1;
      const ms = exact ? Math.max(1000, exact - now) : Math.min(RATE_BASE_MS * 2 ** (hits - 1), RATE_MAX_MS);
      run(
        'UPDATE models SET cooldown_until = ?, rate_hits = ?, last_error = ? WHERE id = ?',
        now + ms, hits, message.slice(0, 300), model.id,
      );
      if (account) run("UPDATE accounts SET status = 'ready' WHERE id = ?", account.id);
      // Not a failed attempt and not a skipped provider: another model may work.
      run("UPDATE jobs SET status = 'queued', updated_at = ? WHERE id = ?", now, job.id);
      logEvent(
        'warn',
        `job #${job.id}: upstream rate limit on ${model.provider}/${model.model} -> model cooling ${Math.round(ms / 60000)}m${exact ? ' (provider reset)' : ''}, account ${account ? account.alias : provider?.id || '?'} stays ready`,
      );
      return;
    }

    // Per-key rate limit: only this account+model pair rests. Another account of
    // the same provider can keep using the same model.
    const key = pairKey(account.id, model.provider, model.model);
    const hits = (pairCooling.get(key)?.hits || 0) + 1;
    const ms = exact ? Math.max(1000, exact - now) : Math.min(RATE_BASE_MS * 2 ** (hits - 1), RATE_MAX_MS);
    pairCooling.set(key, { until: now + ms, hits });
    run("UPDATE accounts SET status = 'ready' WHERE id = ?", account.id);
    run("UPDATE jobs SET status = 'queued', updated_at = ? WHERE id = ?", now, job.id);
    logEvent(
      'warn',
      `job #${job.id}: rate limited on ${model.provider}/${model.model} for ${account.alias} -> pair cooling ${Math.round(ms / 60000)}m${exact ? ' (provider reset)' : ''}, other accounts may still use it`,
    );
    return;
  }

  run('UPDATE jobs SET attempts = attempts + 1, error = ?, updated_at = ? WHERE id = ?', message, now, job.id);
  if (account) run('UPDATE accounts SET last_error = ? WHERE id = ?', message, account.id);
  if (model) run('UPDATE models SET last_error = ? WHERE id = ?', message.slice(0, 300), model.id);

  const fresh = get('SELECT * FROM jobs WHERE id = ?', job.id);
  if (!fresh) return;

  if (reason === 'limit') {
    const minutes = provider?.id === 'freebuff' ? 300 : 60;
    // Exact reset from headers/text, or the provider's fixed/rolling pattern.
    const exact = limitUntil({ providerId: provider?.id, headers, text: shortError(detail), now });
    const limit = provider ? providerLimit(provider.id) : null;
    const until = exact
      || (limit?.mode === 'daily' && limit.at
        ? nextDailyReset(limit.at, limit.tz || 'Asia/Kolkata', now)
        : null)
      || (limit?.mode === 'rolling' && limit.minutes ? now + limit.minutes * 60_000 : null)
      || now + minutes * 60 * 1000;
    if (account) {
      run(
        "UPDATE accounts SET status = 'cooling', cooldown_until = ?, last_error = ? WHERE id = ?",
        until, message, account.id,
      );
      recordLimitHit({ providerId: provider?.id || account.provider, accountId: account.id, hitAt: now, resetAt: until });
      promoteReserve(provider?.id || account.provider);
      invalidateAccounts();
    }
    const left = Math.max(1, Math.round((until - now) / 60_000));
    logEvent('warn', `job #${job.id}: ${account ? account.alias : provider?.id} hit a limit -> cooling ${left}m${exact ? ' (provider reset)' : ''} (work kept)`);
  } else if (reason === 'check') {
    if (account) {
      const window = (checks.get(account.id) || []).filter((at) => now - at < CHECK_WINDOW_MS);
      window.push(now);
      checks.set(account.id, window);
      const count = Math.max(window.length, Number(account.check_count || 0) + 1);
      const resting = count >= 3;
      run(
        'UPDATE accounts SET check_count = ?, status = ?, cooldown_until = ? WHERE id = ?',
        count,
        resting ? 'cooling' : 'needs_check',
        resting ? now + 2 * 60 * 60 * 1000 : 0,
        account.id,
      );
      if (resting) {
        logEvent('warn', `job #${job.id}: ${account.alias} hit ${count} security checks in 6h -> resting 2h (work kept)`);
        ringOnce(
          `rest:${account.alias}`, 30 * 60 * 1000,
          'xcoder: account resting',
          `${account.provider} · ${account.alias} kept hitting security checks. Resting this account for 2 h. Work moved to another account.`,
          true,
        );
      } else {
        logEvent('warn', `job #${job.id}: ${account.alias} needs a security check (work kept)`);
        ringOnce(
          `check:${account.alias}`, 10 * 60 * 1000,
          'xcoder: security check',
          `${account.provider} · ${account.alias} needs a security check. Work moved to another account.`,
          true,
        );
      }
    }
  } else if (reason === 'auth') {
    if (account) {
      run("UPDATE accounts SET status = 'disabled', last_error = ? WHERE id = ?", message, account.id);
      promoteReserve(provider?.id || account.provider);
      invalidateAccounts();
      ringOnce(
        `auth:${account.alias}`, 6 * 60 * 60 * 1000,
        'xcoder: sign-in needed',
        `${account.provider} · ${account.alias} needs a sign-in. Account disabled. Work moved to another account.`,
        true,
      );
    }
    logEvent('warn', `job #${job.id}: ${account ? account.alias : provider?.id} auth failed -> disabled`);
  } else {
    if (account) run("UPDATE accounts SET status = 'ready' WHERE id = ?", account.id);
    // 0.6.6: a CLI account that fails for an unclear reason rests 10 minutes (cooling, not failed) so other work
    // doesn't keep landing on it; it comes back by itself.
    // 0.6.9: but a model the CLI doesn't know (agy: "invalid model selection … not recognized") is the MODEL's fault:
    // that model goes red for this CLI and the account stays ready (this cooled every Antigravity account after 1-2 uses).
    const badModel = /invalid model|not recognized as a known model|unknown model|model .{0,40}not (found|supported|available)/i.test(message);
    if (badModel && model) run('UPDATE models SET healthy = 0, last_test = ?, last_error = ? WHERE id = ?', Date.now(), message.slice(0, 300), model.id);
    else if (account && provider?.kind === 'cli') {
      run("UPDATE accounts SET status = 'cooling', cooldown_until = ?, last_error = ? WHERE id = ?", Date.now() + 10 * 60_000, message, account.id);
      invalidateAccounts();
    }
    if (provider) {
      if (!tried.has(job.id)) tried.set(job.id, new Set());
      // 0.6.6: one CLI account failing says nothing about its siblings: only that account is skipped for this job.
      if (!account || provider.kind !== 'cli') tried.get(job.id).add(provider.id);
      if (account) tried.get(job.id).add(`acct:${account.id}`);
    }
    logEvent('warn', `job #${job.id}: ${provider?.id || 'provider'} failed (${reason}) -> next route`);
  }

  if (fresh.attempts > MAX_ATTEMPTS) {
    run("UPDATE jobs SET status = 'failed', updated_at = ? WHERE id = ?", Date.now(), job.id);
    tried.delete(job.id);
    waiting.delete(job.id);
    logEvent('error', `job #${job.id} failed after ${fresh.attempts} attempts`);
    await failTaskForJob({ ...fresh, error: message });
    return;
  }

  run("UPDATE jobs SET status = 'queued', updated_at = ? WHERE id = ?", Date.now(), job.id);
}

/**
 * Fair pick: active (non-reserve) accounts only, lowest uses_today first, then
 * least recently used. `busy` is the set of account ids with a running job.
 */
function pickAccount(provider, model = null, busy = new Set(), skip = new Set()) {
  const now = Date.now();
  // 0.6.6: an account is busy when a router job runs on it OR anything else holds it right now (chat jobs, the
  // assistant, swarm, model tests): before, the router only saw its own jobs and sent work to accounts already in use.
  // 0.9.1: API limits are per model → a key is busy only for the model running on it; a CLI account is busy as a whole.
  const cli = provider.kind === 'cli';
  const taken = (a) => (cli ? busy.has(Number(a.id)) || busyCount(a.id) > 0 : busy.has(`${a.id}|${model?.model}`) || busyCount(a.id, model?.model) > 0) || skip.has(`acct:${a.id}`);
  const free = pickFrom(provider, model, taken, now, false);
  if (free) return free;
  // Owner's rule: ~25% of accounts are BACKUP — used only when no active account can work (limited / cooling), not
  // just because the active ones are busy.
  const activeOk = accountsByProvider(provider.id).some((a) => !(Number(a.reserve) && !isDailyReset(provider.id))
    && (a.status === 'ready' || a.status === 'busy') && !(Number(a.cooldown_until || 0) > now) && !skip.has(`acct:${a.id}`));
  return activeOk ? null : pickFrom(provider, model, taken, now, true);
}

function pickFrom(provider, model, taken, now, reserves) {
  const channels = Array.isArray(provider.channels) && provider.channels.length ? provider.channels : [provider.kind];
  const rows = accountsByProvider(provider.id).slice().sort((a, b) => {
    const remoteA = (a.channel || a.kind) === 'remote' ? 1 : 0;
    const remoteB = (b.channel || b.kind) === 'remote' ? 1 : 0;
    return remoteA - remoteB
      || Number(a.uses_today) - Number(b.uses_today)
      || Number(a.last_used || 0) - Number(b.last_used || 0)
      || Number(a.id) - Number(b.id);
  });

  for (const account of rows) {
    // A fixed daily reset provider keeps every account active at once.
    if (Boolean(Number(account.reserve) && !isDailyReset(provider.id)) !== reserves) continue;
    if (account.status === 'cooling') {
      if (Number(account.cooldown_until || 0) > now) continue;
      const recovered = recoverAccount(account);
      if (recovered) Object.assign(account, recovered);
    }
    if (account.status !== 'ready') continue;
    const channel = account.channel || account.kind;
    if (!channels.includes(channel)) continue;
    if (channel === 'remote' && !remoteAlive(account.alias)) continue;
    if (model && pairCoolingFor(account.id, provider.id, model.model)) continue;
    if (taken(account)) continue;
    if (model && !keyAllowed(account.id, provider.id, model.model)) continue;   // 0.6.8: per-key OpenRouter models
    return account;
  }
  return null;
}

function modelCooling(model) {
  return Number(model.cooldown_until || 0) > Date.now();
}

/** Prompt size in estimated tokens (chars / 3.5) plus the reply reserve. */
function promptTokens(chars) {
  return Math.ceil(Number(chars || 0) / 3.5) + 2000;
}

function routeFor(model, avoid, skip, promptChars, routing = {}) {
  const provider = getProvider(model.provider);
  if (!provider || !provider.wired) return null;
  if (provider.id === 'claude') return null;   // 0.5: only as a pinned Manager entry (pinnedRoute)
  if (Number(model.paid)) return null;          // 0.6.5: paid (credit) models never run automatically
  if (Number(model.enabled) === 0) return null;
  if (avoid.has(provider.id) || skip.has(provider.id)) return null;
  if (modelCooling(model)) return null;
  const perProvider = routing.providerRunning || new Map();
  if (Number(perProvider.get(provider.id) || 0) >= providerOptions(provider.id).maxParallel) return null;
  const ctx = Number(model.ctx || 0) || 16000;
  if (promptTokens(promptChars) > ctx) return null;
  const account = pickAccount(provider, model, routing.busy || new Set(), skip);
  if (!account) return null;
  const channel = account.channel || account.kind;
  if (channel !== 'remote' && !model.healthy) return null;
  return { provider, account, model, channel };
}

/** A role entry pinned to one account: only that account, and a failure of that account doesn't block its siblings. */
function pinnedRoute(model, accountId, skip, promptChars, routing = {}) {
  const provider = getProvider(model.provider);
  if (!provider || !provider.wired || Number(model.enabled) === 0 || modelCooling(model) || Number(model.paid)) return null;
  if (skip.has(`acct:${accountId}`)) return null;
  const perProvider = routing.providerRunning || new Map();
  if (Number(perProvider.get(provider.id) || 0) >= providerOptions(provider.id).maxParallel) return null;
  if (promptTokens(promptChars) > (Number(model.ctx || 0) || 16000)) return null;
  const account = accountsByProvider(provider.id).find((a) => Number(a.id) === Number(accountId));
  if (!account) return null;
  const now = Date.now();
  if (account.status === 'cooling' && Number(account.cooldown_until || 0) > now) return null;
  if (account.status !== 'ready' && account.status !== 'cooling') return null;
  if (provider.kind === 'cli' ? ((routing.busy || new Set()).has(Number(account.id)) || busyCount(account.id) > 0) : ((routing.busy || new Set()).has(`${account.id}|${model.model}`) || busyCount(account.id, model.model) > 0)) return null;
  if (!keyAllowed(account.id, provider.id, model.model)) return null;
  if (pairCoolingFor(account.id, provider.id, model.model)) return null;
  return { provider, account, model, channel: account.channel || account.kind };
}

/**
 * The manager's own list (jobs.workers / jobs.reviewers), before the normal order:
 * a) the list in order; an entry that already failed on this job, or can't start right now, is passed over at once;
 * b) another free account of the same provider that has the same model, in list order.
 */
function chosenRoute(job, list, avoidSet, skip, promptChars, routing) {
  const used = usedChoices(job);
  const skipped = [];
  job.skipped = skipped;   // for job_peek (noteStart), also when the job ends up in the normal order
  // A named choice is only blocked by an account that failed, not by another failure at the same provider.
  const failedAccounts = new Set([...skip].filter((key) => String(key).startsWith('acct:')));
  const without = (base, c) => new Set([...base, ...accountsByProvider(c.provider)
    .filter((a) => accountOut(a) || !hasModel(a, c.provider, c.model)).map((a) => `acct:${a.id}`)]);
  const row = (c) => get('SELECT * FROM models WHERE provider = ? AND model = ?', c.provider, c.model);
  const listed = list.map((c, i) => ({ c, i, model: row(c) }));
  const entries = listed.filter((e) => !avoidSet.has(e.c.provider));

  for (const { c, i, model } of listed) {
    if (used.has(i)) continue;
    if (avoidSet.has(c.provider)) { skipped.push({ i, why: 'same provider as the writer' }); continue; }
    let route = null;
    if (model && c.account) {
      const account = accountsByProvider(c.provider).find((a) => a.alias === c.account);
      const works = Number(model.healthy) || isDefaultModel(c.provider, c.model);
      if (account && works && !accountOut(account) && hasModel(account, c.provider, c.model)) route = pinnedRoute(model, account.id, failedAccounts, promptChars, routing);
    } else if (model) route = routeFor(model, avoidSet, without(failedAccounts, c), promptChars, routing);
    if (route) return { ...route, via: { i, as: nameOf(i) } };
    skipped.push({ i, why: whyNot(c, pairCoolingSnapshot(), (m) => promptTokens(promptChars) > (Number(m.ctx || 0) || 16000)) });
  }
  for (const { c, model } of entries) {
    const route = model && routeFor(model, avoidSet, without(skip, c), promptChars, routing);
    if (route) return { ...route, via: { i: -1, as: 'same provider' } };
  }
  return null;
}

function choose(job, routing = {}) {
  const avoid = new Set(parseAvoid(job.avoid_providers));
  const skip = tried.get(job.id) || new Set();
  let promptChars = String(job.prompt || '').length;
  try {
    promptChars = promptForJob(job).length;
  } catch { /* fall back to the raw prompt length */ }

  // `avoid_providers` is a preference, not a ban: try without it before giving up.
  let roles = [];
  try { roles = roleCandidates(job.stage); } catch { roles = []; }
  // 15 Dec (owner): parts are spread over ALL providers at the same time. Workers' entries are tried with the
  // provider running the fewest parts first (stable, so list order breaks ties), and the tier fallback below
  // gets the same order — before, the top entry's provider took every part while the others sat idle.
  if (roleOfStage(job.stage) === 'workers') {
    const load = routing.providerRunning || new Map();
    roles = roles.map((c, i) => ({ c, i, l: load.get(c.model.provider) || 0 })).sort((x, y) => x.l - y.l || x.i - y.i).map((x) => x.c);
    routing = { ...routing, spreadLoad: load };
  }
  const list = choicesOf(job);
  for (const avoidSet of [avoid, new Set()]) {
    const mine = list.length ? chosenRoute(job, list, avoidSet, skip, promptChars, routing) : null;
    if (mine) return mine;
    // 0.4 role tree: the role's own ordered list goes first (an entry can pin one account, e.g. "Claude 2").
    for (const c of roles) {
      if (avoidSet.has(c.model.provider)) continue;
      // 0.6.6: a role entry pinned to one account (e.g. "Antigravity 4") falls back to any free sibling account
      // of the same CLI when that one is busy — before, every write waited for, or skipped past, that one account
      // while the other Antigravity accounts sat idle. (Claude stays pinned: Manager only.)
      const route = c.accountId
        ? (pinnedRoute(c.model, c.accountId, skip, promptChars, routing)
          || (c.model.provider !== 'claude' ? routeFor(c.model, avoidSet, skip, promptChars, routing) : null))
        : routeFor(c.model, avoidSet, skip, promptChars, routing);
      if (route) return route;
    }
    for (const tier of stageTiers(job.stage)) {
      const tm = tierModels(tier);
      const ld = routing.spreadLoad;
      for (const model of ld ? tm.map((m, i) => ({ m, i })).sort((x, y) => (ld.get(x.m.provider) || 0) - (ld.get(y.m.provider) || 0) || x.i - y.i).map((x) => x.m) : tm) {
        const route = routeFor(model, avoidSet, skip, promptChars, routing);
        if (route) return route;
      }
    }
    // Router models (a provider that routes by itself, e.g. FreeLLMAPI `auto`)
    // serve every stage, but only after the real tier matches.
    for (const model of routerModels()) {
      const route = routeFor(model, avoidSet, skip, promptChars, routing);
      if (route) return route;
    }
  }
  return null;
}

async function execute(job, provider, account, model) {
  // Files are read fresh for every stage, after the instructions.
  const prompt = promptWithPartial({ ...job, prompt: promptForJob(job) });
  const system = jobSystem(job.stage, Boolean(job.task_id) && hasTaskFiles(job.task_id));
  const secret = account.secret_enc ? decrypt(account.secret_enc) : null;
  let text = '';
  let finishReason = null;
  let parts = 0;

  try {
    for (;;) {
      const writer = makeProgressWriter({ jobId: job.id, provider: provider.id, alias: account.alias });
      const messages = parts === 0 ? null : [
        { role: 'system', content: system },
        { role: 'user', content: prompt },
        { role: 'assistant', content: text },
        { role: 'user', content: CONTINUE_MSG },
      ];
      // Providers without message support still get a readable continuation prompt.
      const attemptPrompt = parts === 0
        ? prompt
        : `${prompt}\n\n--- TEXT SO FAR ---\n${text}\n--- END TEXT SO FAR ---\n${CONTINUE_MSG}`;

      let out;
      try {
        out = await provider.run({
          prompt: attemptPrompt,
          messages,
          system,
          account,
          secret,
          model: model.model,
          jobId: job.id,
          onProgress: (fullText) => writer.push(fullText),
        });
      } finally {
        // Checkpoint after every part, so a cut never loses what arrived.
        writer.flush();
        writer.stop();
      }

      const part = String(out?.text || '');
      text = parts === 0 ? part : text + stripOverlap(text, part);
      finishReason = out?.finishReason ?? null;
      parts += 1;

      if (!isIncomplete(text, finishReason)) break;
      if (parts > MAX_CONTINUE) break;
      logEvent(
        'warn',
        `job #${job.id}: incomplete answer (${finishReason || 'odd fences'}) -> continue ${parts}/${MAX_CONTINUE} on ${provider.id}/${model.model}`,
      );
    }

    if (isIncomplete(text, finishReason)) {
      await applyFailure({
        job,
        account,
        provider,
        model,
        cls: 'truncated',
        detail: `still incomplete after ${parts} parts (${finishReason || 'odd number of fences'})`,
      });
      return;
    }

    await completeJob({ job, provider, account, text });
  } catch (err) {
    await applyFailure({
      job,
      account,
      provider,
      model,
      cls: provider.classify ? provider.classify(err) : 'other',
      detail: shortError(err),
      headers: err?.headers || null,
    });
  } finally {
    active.delete(job.id);
  }
}

function launch(job, { provider, account, model, channel, via = null }) {
  const now = Date.now();
  const boundary = lastCheckpointId(job.id);
  run(
    "UPDATE jobs SET status = 'running', provider = ?, account_id = ?, model = ?, ckpt_start = ?, started_at = ?, updated_at = ? WHERE id = ?",
    provider.id, account.id, model.model, boundary, now, now, job.id,
  );
  // 0.9.1: only a CLI account is busy as a whole; an API key keeps taking other models
  if (provider.kind === 'cli') run("UPDATE accounts SET status = 'busy', last_used = ? WHERE id = ?", now, account.id);
  else run('UPDATE accounts SET last_used = ? WHERE id = ?', now, account.id);
  invalidateAccounts();
  noteStart(job, via, model.model);

  const jobWithBoundary = { ...job, provider: provider.id, account_id: account.id, model: model.model, ckpt_start: boundary };

  if (channel === 'remote') {
    logEvent('info', `job #${job.id} (${job.stage}) handed to PC worker ${account.alias} [${model.model}]`);
    return;
  }

  active.set(job.id, { accountId: account.id, provider: provider.id, model: model.model, at: now });
  logEvent('info', `job #${job.id} (${job.stage}) -> ${provider.id}/${account.alias} [${model.model} ${model.tier}]`);
  void execute(jobWithBoundary, provider, account, model).catch((err) => {
    logEvent('error', `job #${job.id} crashed: ${err.message}`);
    active.delete(job.id);
  });
}

function noteWaiting(job) {
  const now = Date.now();
  const entry = waiting.get(job.id);
  if (!entry) waiting.set(job.id, { first: now, cleared: now });
  const wait = waiting.get(job.id);

  // One minute with no route: let the skipped providers be tried again.
  if (now - wait.cleared >= TRIED_CLEAR_MS) {
    const set = tried.get(job.id);
    if (set && set.size) set.clear();
    wait.cleared = now;
  }

  if (now - wait.first < WAIT_RING_MS) return;
  if (now - lastNoAccountRing > NO_ACCOUNT_RING_WINDOW) {
    lastNoAccountRing = now;
    void ring(
      'xcoder: no capacity',
      `all accounts busy/limited (job #${job.id} waiting ${Math.round((now - wait.first) / 60000)}m)`,
      false,
    );
  }
}

function maintain() {
  const day = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Kolkata' }).format(new Date());
  if (day !== lastDay) {
    if (lastDay) {
      resetUsesToday();
      deleteOldEvents(7);
      pruneCheckpoints(7);
      const learned = learnLimitPatterns();
      logEvent('info', `daily reset: uses_today zeroed, old events/checkpoints pruned, limits re-learned (${learned} provider(s) changed)`);
    } else {
      learnLimitPatterns();
    }
    lastDay = day;
  }

  const running = all("SELECT * FROM jobs WHERE status = 'running'");
  for (const job of running) {
    const provider = job.provider ? getProvider(job.provider) : null;
    if (!provider || provider.kind !== 'remote') continue;
    if (Date.now() - Number(job.updated_at || job.created_at) < REMOTE_STALE_MS) continue;
    const attempts = Number(job.attempts || 0) + 1;
    const account = job.account_id ? get('SELECT * FROM accounts WHERE id = ?', job.account_id) : null;
    if (account && account.status === 'busy') run("UPDATE accounts SET status = 'ready' WHERE id = ?", account.id);
    if (attempts > MAX_ATTEMPTS) {
      run("UPDATE jobs SET status = 'failed', attempts = ?, error = ?, updated_at = ? WHERE id = ?", attempts, 'remote worker timed out', Date.now(), job.id);
      logEvent('error', `job #${job.id}: PC worker timed out ${attempts}x -> failed`);
      void failTaskForJob({ ...job, error: 'remote worker timed out' });
    } else {
      run("UPDATE jobs SET status = 'queued', attempts = ?, error = ?, updated_at = ? WHERE id = ?", attempts, 'remote worker timed out', Date.now(), job.id);
      logEvent('warn', `job #${job.id}: PC worker timed out -> requeued with checkpoints`);
    }
  }
}

function dispatch() {
  // One query for running jobs: per-provider caps and one-job-per-account are
  // both enforced from these two maps (O(jobs + accounts) per tick).
  const running = all("SELECT provider, account_id, model FROM jobs WHERE status = 'running'");
  const providerRunning = new Map();
  const busy = new Set();
  for (const row of running) {
    if (row.provider) providerRunning.set(row.provider, Number(providerRunning.get(row.provider) || 0) + 1);
    if (row.account_id) busy.add(getProvider(row.provider)?.kind === 'cli' ? Number(row.account_id) : `${row.account_id}|${row.model}`);
  }
  const maxRunning = hubMaxRunning();
  let slots = maxRunning - running.length;
  if (slots <= 0) return;
  const routing = { busy, providerRunning };

  const queued = all("SELECT * FROM jobs WHERE status = 'queued' ORDER BY created_at ASC, id ASC");
  for (const job of queued) {
    if (slots <= 0) break;
    if (active.has(job.id)) continue;

    if (job.task_id) {
      const task = get('SELECT status FROM tasks WHERE id = ?', job.task_id);
      if (task && task.status === 'failed') {
        run("UPDATE jobs SET status = 'failed', updated_at = ? WHERE id = ?", Date.now(), job.id);
        continue;
      }
    }

    const pick = choose(job, routing);
    if (!pick) {
      noteWaiting(job);
      continue;
    }
    waiting.delete(job.id);
    slots -= 1;
    providerRunning.set(pick.provider.id, Number(providerRunning.get(pick.provider.id) || 0) + 1);
    busy.add(pick.provider.kind === 'cli' ? Number(pick.account.id) : `${pick.account.id}|${pick.model.model}`);
    launch(job, pick);
  }
}

async function tick() {
  if (ticking) return;
  ticking = true;
  try {
    maintain();
    dispatch();
  } catch (err) {
    logEvent('error', `router: ${err.message}`);
  } finally {
    ticking = false;
  }
}

export function recoverOnBoot() {
  run("UPDATE accounts SET status = 'ready' WHERE status = 'busy'");
  rebalanceAll();
  const running = all("SELECT * FROM jobs WHERE status = 'running'");
  for (const job of running) {
    const provider = job.provider ? getProvider(job.provider) : null;
    if (provider && provider.kind === 'remote') continue; // the worker may still deliver
    run("UPDATE jobs SET status = 'queued', updated_at = ? WHERE id = ?", Date.now(), job.id);
  }
  run(
    "UPDATE accounts SET status = 'cooling', cooldown_until = ? WHERE status = 'needs_check' AND check_count >= 3",
    Date.now() + 2 * 60 * 60 * 1000,
  );
  deleteOldEvents(7);
  pruneCheckpoints(7);
  logEvent('info', 'router: boot recovery done (unfinished jobs keep their checkpoints)');
}

export function startRouter() {
  if (timer) return stopRouter;
  timer = setInterval(() => { void tick(); }, TICK_MS);
  void tick();
  logEvent('info', `router started (${TICK_MS}ms tick, max ${hubMaxRunning()} running)`);
  return stopRouter;
}

/** Per-account+model rate cooldowns, for the dashboard. */
export function pairCoolingSnapshot() {
  const now = Date.now();
  return [...pairCooling.entries()]
    .filter(([, value]) => value.until > now)
    .map(([key, value]) => ({ key, until: value.until, hits: value.hits }));
}

export function stopRouter() {
  if (timer) clearInterval(timer);
  timer = null;
}

/** One-shot oracle call. Never used by the automatic stages. */
export async function askOracle(question) {
  const prompt = String(question || '').slice(0, 1500);
  if (!prompt.trim()) return '';
  for (const model of tierModels('oracle')) {
    if (!model.healthy || Number(model.enabled) === 0 || modelCooling(model)) continue;
    const provider = getProvider(model.provider);
    if (!provider || !provider.wired) continue;
    const account = pickAccount(provider, model, new Set());
    if (!account) continue;
    const channel = account.channel || account.kind;
    if (channel === 'remote') continue; // no local execution path for a one-shot oracle
    try {
      const secret = account.secret_enc ? decrypt(account.secret_enc) : null;
      const controller = new AbortController();
      const timeout = setTimeout(() => controller.abort(new Error('oracle timeout')), 120_000);
      try {
        const out = await provider.run({
          prompt,
          system: 'You are the oracle. Answer once, precisely, with no preamble.',
          account,
          secret,
          model: model.model,
          signal: controller.signal,
          jobId: `oracle-${Date.now()}`,
        });
        return String(out?.text || '').slice(0, 3000);
      } finally {
        clearTimeout(timeout);
      }
    } catch (err) {
      logEvent('warn', `oracle ${model.provider}/${model.model}: ${shortError(err)}`);
      run('UPDATE models SET last_error = ? WHERE id = ?', shortError(err), model.id);
    }
  }
  return '';
}

/** One-shot answer from the first usable worker/reviewer model (for gateway tools: search/fetch summaries). */
export async function quickAsk(
  prompt,
  system = 'Answer briefly and precisely.',
  { tiers = ['worker', 'reviewer'], maxOut = 4000, timeoutMs = 90_000, avoid = [] } = {},
) {
  // Clip the request so a huge search dump cannot blow the smallest context.
  const text = String(prompt || '').slice(0, 24_000);
  if (!text.trim()) return '';
  const avoidSet = new Set(Array.isArray(avoid) ? avoid.filter((id) => typeof id === 'string') : []);

  // Same loop shape as askOracle: tiers in order, first usable model wins.
  for (const tier of tiers) {
    for (const model of tierModels(tier)) {
      if (!model.healthy) continue;
      if (Number(model.enabled) === 0) continue;
      if (modelCooling(model)) continue;
      if (avoidSet.has(model.provider)) continue;
      const provider = getProvider(model.provider);
      if (!provider || !provider.wired) continue;
      const account = pickAccount(provider, model, new Set());
      if (!account) continue;
      const channel = account.channel || account.kind;
      if (channel === 'remote') continue; // no local execution path for a one-shot quick answer
      const controller = new AbortController();
      const timeout = setTimeout(() => controller.abort(new Error('quickAsk timeout')), timeoutMs);
      try {
        const secret = account.secret_enc ? decrypt(account.secret_enc) : null;
        const out = await provider.run({
          prompt: text,
          system,
          account,
          secret,
          model: model.model,
          signal: controller.signal,
          jobId: `quick-${Date.now()}`,
        });
        return String(out?.text || '').slice(0, maxOut);
      } catch (err) {
        // Never touch models.last_error here: a one-shot summary must not move routes.
        logEvent('warn', `quickAsk ${model.provider}/${model.model}: ${shortError(err)}`);
      } finally {
        clearTimeout(timeout);
      }
    }
  }
  return '';
}
