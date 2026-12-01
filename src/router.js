// Router: tier-aware provider/account/model pick, streaming with checkpoints,
// failover that continues instead of restarting.

import { all, get, run, logEvent, resetUsesToday, deleteOldEvents, pruneCheckpoints } from './db.js';
import { getProvider } from './providers/index.js';
import { remoteAlive } from './providers/remote.js';
import { decrypt } from './secrets.js';
import { ring, ringOnce } from './notify.js';
import { onStageDone, failTaskForJob, STAGE_SYSTEM } from './pipeline.js';
import { stageTiers, tierModels, routerModels } from './models.js';
import { playbookPrompt } from './playbook.js';
import { promptWithPartial, partialText, lastCheckpointId, makeProgressWriter } from './checkpoints.js';
import { promptForJob } from './files.js';

const TICK_MS = 2_000;
const MAX_RUNNING = 3;
const MAX_ATTEMPTS = 6; // fail when attempts > 6
const WAIT_RING_MS = 10 * 60 * 1000;
const NO_ACCOUNT_RING_WINDOW = 60 * 60 * 1000;
const REMOTE_STALE_MS = 30 * 60 * 1000;
const CHECK_WINDOW_MS = 6 * 60 * 60 * 1000;
const AVOID_MS = 2 * 60 * 1000; // an avoided provider may be reused after this
const RATE_BASE_MS = 2 * 60 * 1000; // model cooldown after the first 429
const RATE_MAX_MS = 30 * 60 * 1000; // cooldown ceiling while it keeps hitting

const active = new Map(); // jobId -> { accountId, provider, model, at }
const tried = new Map(); // jobId -> Set(providerId)
const waiting = new Map(); // jobId -> first tick with no available route
const checks = new Map(); // accountId -> [unix ms]
let lastNoAccountRing = 0;
let lastDay = '';
let ticking = false;
let timer = null;

/** Playbook first (manager rules), then the stage instruction. */
export function jobSystem(stage) {
  const playbook = playbookPrompt();
  const base = STAGE_SYSTEM[stage] || STAGE_SYSTEM.write;
  return playbook ? `${playbook}\n\n---\n\n${base}` : base;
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
  const text = String(err?.body || err?.output || err?.message || 'unknown error').replace(/\s+/g, ' ').trim();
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

  run("UPDATE jobs SET status = 'done', result = ?, error = NULL, updated_at = ? WHERE id = ?", out, Date.now(), job.id);
  if (account) {
    run("UPDATE accounts SET status = 'ready', uses_today = uses_today + 1, last_error = NULL WHERE id = ?", account.id);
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
export async function applyFailure({ job, account, provider, model = null, cls, detail }) {
  let reason = ['rate', 'limit', 'check', 'auth', 'other'].includes(cls) ? cls : 'other';
  const now = Date.now();
  // Without a known model there is nowhere to park a rate limit; the account
  // is the only safe thing to rest.
  if (reason === 'rate' && !model) reason = 'limit';
  const message = `${reason}: ${shortError(detail)}`.slice(0, 400);

  if (reason === 'rate') {
    const hits = Number(model.rate_hits || 0) + 1;
    const ms = Math.min(RATE_BASE_MS * 2 ** (hits - 1), RATE_MAX_MS);
    run(
      'UPDATE models SET cooldown_until = ?, rate_hits = ?, last_error = ? WHERE id = ?',
      now + ms, hits, message.slice(0, 300), model.id,
    );
    if (account) run("UPDATE accounts SET status = 'ready' WHERE id = ?", account.id);
    // Not a failed attempt and not a skipped provider: another model may work.
    run("UPDATE jobs SET status = 'queued', updated_at = ? WHERE id = ?", now, job.id);
    logEvent(
      'warn',
      `job #${job.id}: rate limited on ${model.provider}/${model.model} -> model cooling ${Math.round(ms / 60000)}m, account ${account ? account.alias : provider?.id || '?'} stays ready`,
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
    if (account) {
      run(
        "UPDATE accounts SET status = 'cooling', cooldown_until = ?, last_error = ? WHERE id = ?",
        now + minutes * 60 * 1000, message, account.id,
      );
    }
    logEvent('warn', `job #${job.id}: ${account ? account.alias : provider?.id} hit a limit -> cooling ${minutes}m (work kept)`);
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
    if (provider) {
      if (!tried.has(job.id)) tried.set(job.id, new Set());
      tried.get(job.id).add(provider.id);
    }
    logEvent('warn', `job #${job.id}: ${provider?.id || 'provider'} failed (other) -> next route`);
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

function pickAccount(provider) {
  const now = Date.now();
  const channels = Array.isArray(provider.channels) && provider.channels.length ? provider.channels : [provider.kind];
  const rows = all('SELECT * FROM accounts WHERE provider = ?', provider.id).slice().sort((a, b) => {
    const remoteA = (a.channel || a.kind) === 'remote' ? 1 : 0;
    const remoteB = (b.channel || b.kind) === 'remote' ? 1 : 0;
    return remoteA - remoteB
      || Number(a.uses_today) - Number(b.uses_today)
      || Number(a.id) - Number(b.id);
  });

  for (const account of rows) {
    if (account.status === 'cooling') {
      if (Number(account.cooldown_until || 0) > now) continue;
      run("UPDATE accounts SET status = 'ready', cooldown_until = 0 WHERE id = ?", account.id);
      account.status = 'ready';
      account.cooldown_until = 0;
    }
    if (account.status !== 'ready') continue;
    const channel = account.channel || account.kind;
    if (!channels.includes(channel)) continue;
    if (channel === 'remote' && !remoteAlive(account.alias)) continue;
    if (get("SELECT 1 AS x FROM jobs WHERE status = 'running' AND account_id = ?", account.id)) continue;
    return account;
  }
  return null;
}

function avoidActive(job, avoid, providerId) {
  // After 2 minutes with no other route a stage may reuse an avoided provider.
  return avoid.has(providerId) && Date.now() - Number(job.created_at || 0) < AVOID_MS;
}

function modelCooling(model) {
  return Number(model.cooldown_until || 0) > Date.now();
}

function routeFor(job, model, avoid, skip) {
  const provider = getProvider(model.provider);
  if (!provider || !provider.wired) return null;
  if (avoidActive(job, avoid, provider.id) || skip.has(provider.id)) return null;
  if (modelCooling(model)) return null;
  const account = pickAccount(provider);
  if (!account) return null;
  const channel = account.channel || account.kind;
  if (channel !== 'remote' && !model.healthy) return null;
  return { provider, account, model, channel };
}

function choose(job) {
  const avoid = new Set(parseAvoid(job.avoid_providers));
  const skip = tried.get(job.id) || new Set();

  for (const tier of stageTiers(job.stage)) {
    for (const model of tierModels(tier)) {
      const route = routeFor(job, model, avoid, skip);
      if (route) return route;
    }
  }
  // Router models (a provider that routes by itself, e.g. FreeLLMAPI `auto`)
  // serve every stage, but only after the real tier matches.
  for (const model of routerModels()) {
    const route = routeFor(job, model, avoid, skip);
    if (route) return route;
  }
  return null;
}

async function execute(job, provider, account, model) {
  const writer = makeProgressWriter({ jobId: job.id, provider: provider.id, alias: account.alias });
  try {
    const secret = account.secret_enc ? decrypt(account.secret_enc) : null;
    const out = await provider.run({
      // Files are read fresh for every stage, after the instructions.
      prompt: promptWithPartial({ ...job, prompt: promptForJob(job) }),
      system: jobSystem(job.stage),
      account,
      secret,
      model: model.model,
      jobId: job.id,
      onProgress: (fullText) => writer.push(fullText),
    });
    writer.flush();
    await completeJob({ job, provider, account, text: out?.text });
  } catch (err) {
    writer.flush();
    await applyFailure({
      job,
      account,
      provider,
      model,
      cls: provider.classify ? provider.classify(err) : 'other',
      detail: shortError(err),
    });
  } finally {
    writer.stop();
    active.delete(job.id);
  }
}

function launch(job, { provider, account, model, channel }) {
  const now = Date.now();
  const boundary = lastCheckpointId(job.id);
  run(
    "UPDATE jobs SET status = 'running', provider = ?, account_id = ?, model = ?, ckpt_start = ?, updated_at = ? WHERE id = ?",
    provider.id, account.id, model.model, boundary, now, job.id,
  );
  run("UPDATE accounts SET status = 'busy' WHERE id = ?", account.id);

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
  if (!waiting.has(job.id)) waiting.set(job.id, now);
  const since = waiting.get(job.id);
  if (now - since < WAIT_RING_MS) return;

  // After a long wait, give every provider another chance; attempts still cap it.
  const set = tried.get(job.id);
  if (set && set.size) set.clear();

  if (now - lastNoAccountRing > NO_ACCOUNT_RING_WINDOW) {
    lastNoAccountRing = now;
    void ring(
      'xcoder: no capacity',
      `all accounts busy/limited (job #${job.id} waiting ${Math.round((now - since) / 60000)}m)`,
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
      logEvent('info', 'daily reset: uses_today zeroed, old events/checkpoints pruned (Asia/Kolkata midnight)');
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
  const running = all("SELECT id FROM jobs WHERE status = 'running'");
  let slots = MAX_RUNNING - running.length;
  if (slots <= 0) return;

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

    const pick = choose(job);
    if (!pick) {
      noteWaiting(job);
      continue;
    }
    waiting.delete(job.id);
    slots -= 1;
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
  logEvent('info', `router started (${TICK_MS}ms tick, max ${MAX_RUNNING} running)`);
  return stopRouter;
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
    if (!model.healthy || modelCooling(model)) continue;
    const provider = getProvider(model.provider);
    if (!provider || !provider.wired) continue;
    const account = pickAccount(provider);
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
