// Express app: dashboard API, worker API, MCP endpoint, static dashboard.
// Binds 127.0.0.1 only; Caddy is the public door.

import express from 'express';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';

import {
  ROOT, HOMES_DIR, all, get, run, logEvent,
  randomAlias, listAccounts, getAccount, insertAccount, deleteAccount,
} from './db.js';
import { encrypt, decrypt, mask } from './secrets.js';
import { getProvider, listProviders, channelsOf } from './providers/index.js';
import { remoteHeartbeat, remoteLastSeen, remoteAlive } from './providers/remote.js';
import { encodeKaggleSecret, parseKaggleSecret } from './providers/kaggle.js';
import { createTask, retryTask } from './pipeline.js';
import { startRouter, recoverOnBoot, applyFailure, completeJob, jobSystem, pairCoolingSnapshot } from './router.js';
import {
  hubMaxRunning, bulkAddAccounts, providerOptions, setProviderLimit, providerLimit,
  limitLabel, reserveTarget, rebalanceReserves, keyHash as keyHashOf,
} from './scale.js';
import { mountMcp } from './mcp.js';
import { mountPages } from './tools/pages.js';
import {
  seedModels, discoverAll, listModels, updateModel, bestModelFor, tierSummary,
} from './models.js';
import { testAllInBackground, testScheduler, isTesting } from './testall.js';
import { listPlate } from './plate.js';
import { loadPlaybook, savePlaybook, playbookVersion } from './playbook.js';
import { snapshotProgress } from './checkpoints.js';
import { promptForJob } from './files.js';
import { diffsForTask, listStaged, rollbackLast } from './staging.js';
import { mountVault } from './vault.js';
import { runPendingSync } from './staging.js';
import { mountAppApi } from './appapi.js';
import { mountAppApi2 } from './appapi2.js';
import { mountAppApi3 } from './appapi3.js';
import { mountAppApi4 } from './appapi4.js';
import { mountAppApi5 } from './appapi5.js';
import { mountXconnect } from './xconnect.js';
import { mountGuest } from './guest.js';
import { mountFriend, selfTest as friendSelfTest } from './friend.js';
import { fcmReady, saveKey } from './fcm.js';
import { mountLinks, mountLinksOwner } from './llmlinks.js';

const app = express();
const PUBLIC_DIR = path.join(ROOT, 'public');
const PORT = Number(process.env.HUB_PORT || 8787);
const BIND = '127.0.0.1';
const SESSION_TTL = 7 * 24 * 60 * 60 * 1000;

app.disable('x-powered-by');
app.set('trust proxy', 1);
mountLinks(app);   // /llm/<name>/v1: the Kaggle models' fixed addresses (own keys, own body limit)
app.use(express.json({ limit: '1mb' }));

// --- sessions ---------------------------------------------------------------
const sessions = new Map();

function newSession() {
  const sid = crypto.randomBytes(32).toString('base64url');
  sessions.set(sid, Date.now() + SESSION_TTL);
  return sid;
}

function cookieValue(req, name) {
  for (const part of String(req.headers.cookie || '').split(';')) {
    const idx = part.indexOf('=');
    if (idx < 0) continue;
    if (part.slice(0, idx).trim() !== name) continue;
    return decodeURIComponent(part.slice(idx + 1).trim());
  }
  return '';
}

function authed(req) {
  const sid = cookieValue(req, 'hub_sid');
  if (!sid) return false;
  const expires = sessions.get(sid);
  if (!expires) return false;
  if (expires < Date.now()) {
    sessions.delete(sid);
    return false;
  }
  return true;
}

function requireAuth(req, res, next) {
  if (authed(req)) {
    next();
    return;
  }
  res.status(401).json({ error: 'unauthorized' });
}

function safeEqual(a, b) {
  const ha = crypto.createHash('sha256').update(String(a)).digest();
  const hb = crypto.createHash('sha256').update(String(b)).digest();
  return crypto.timingSafeEqual(ha, hb);
}

// --- serializers ------------------------------------------------------------
function accountOut(account) {
  const { secret_enc: secretEnc, key_hash: keyHash, ...rest } = account;
  let secretMask = null;
  if (secretEnc) {
    try {
      const clear = decrypt(secretEnc);
      secretMask = account.provider === 'kaggle' ? mask(parseKaggleSecret(clear).key) : mask(clear);
    } catch {
      secretMask = '••••';
    }
  }
  return {
    ...rest,
    channel: account.channel || account.kind,
    has_secret: Boolean(secretEnc),
    secret_mask: secretMask,
  };
}

function jobOut(job) {
  return {
    id: job.id,
    stage: job.stage,
    sub: job.sub,
    status: job.status,
    provider: job.provider,
    model: job.model,
    alias: job.account_id ? get('SELECT alias FROM accounts WHERE id = ?', job.account_id)?.alias || null : null,
    attempts: job.attempts,
    error: job.error,
    updated_at: job.updated_at,
  };
}

function taskOut(task) {
  const jobs = all('SELECT * FROM jobs WHERE task_id = ? ORDER BY id ASC', task.id);
  let contributors = [];
  try {
    contributors = JSON.parse(task.contributors || '[]');
  } catch {
    contributors = [];
  }
  return {
    id: task.id,
    title: task.title,
    status: task.status,
    summary: task.summary,
    plan: task.plan,
    subtasks: task.subtasks,
    mode: task.mode || 'fast',
    assistant: task.assistant,
    run_tests: task.run_tests,
    batch: task.batch,
    verified: task.verified,
    eta_min: task.eta_min,
    contributors,
    preview: String(task.final || '').slice(0, 400),
    created_at: task.created_at,
    updated_at: task.updated_at,
    jobs: jobs.map(jobOut),
  };
}

// --- worker API (token auth, no dashboard session) -------------------------
function workerAuth(req, res, next) {
  const want = String(process.env.WORKER_TOKEN || '');
  const got = String(req.headers.authorization || '').replace(/^Bearer\s+/i, '');
  if (!want || !got || !safeEqual(want, got)) {
    res.status(401).json({ error: 'unauthorized' });
    return;
  }
  next();
}

function workerJob(jobId) {
  const job = Number(jobId) ? get('SELECT * FROM jobs WHERE id = ?', Number(jobId)) : null;
  if (!job) return { job: null };
  const account = job.account_id ? getAccount(job.account_id) : null;
  const provider = job.provider ? getProvider(job.provider) : null;
  return { job, account, provider };
}

// The extension sends a site's login cookies (never Cloudflare ones) into the server's cloud
// browser (Xcoder Web), so that site runs on the server like duck.ai. Uses the first account of
// that site, or creates one.
app.post('/api/worker/site-login', workerAuth, async (req, res) => {
  const site = String(req.body?.site || '').replace(/[^a-z0-9-]/g, '');
  const skip = /^(cf_clearance|__cf_bm|_cfuvid|cf_chl.*)$/i;
  const cookies = (Array.isArray(req.body?.cookies) ? req.body.cookies : []).filter((c) => c && c.name && !skip.test(c.name));
  if (!site || !cookies.length) { res.status(400).json({ error: 'site and cookies required' }); return; }
  const WB = 'http://127.0.0.1:4545';
  try {
    const list = await (await fetch(`${WB}/api/accounts`)).json();
    let acc = list.find((a) => a.site === site && !a.remote);
    if (!acc) {
      const r = await fetch(`${WB}/api/accounts`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ site }) });
      acc = await r.json(); if (!r.ok) throw new Error(acc.error || 'could not create the account');
    }
    const r2 = await fetch(`${WB}/api/accounts/${encodeURIComponent(acc.id)}/cookies`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ cookies }) });
    const j = await r2.json(); if (!r2.ok) throw new Error(j.error || 'import failed');
    logEvent('info', `site login: ${j.imported} ${site} cookies imported into cloud account ${acc.id}`);
    res.json({ ok: true, account: acc.id, imported: j.imported });
  } catch (e) {
    logEvent('warn', `site login for ${site} failed: ${e.message}`);
    res.status(500).json({ error: e.message });
  }
});

// The extension sends a short outline of the page after each job, so reading can be fixed without screenshots.
app.post('/api/worker/debug', workerAuth, (req, res) => {
  try {
    const alias = String(req.body?.alias || 'x').replace(/[^\w-]/g, '');
    const dir = path.join(ROOT, 'mem', 'debug'); fs.mkdirSync(dir, { recursive: true });
    fs.writeFileSync(path.join(dir, `${alias}.txt`), String(req.body?.text || '').slice(0, 30000));
    res.json({ ok: true });
  } catch (e) { res.status(500).json({ error: e.message }); }
});

// The extension creates its own browser account (remote channel) and keeps the alias.
app.post('/api/worker/register', workerAuth, (req, res) => {
  const provider = getProvider(String(req.body?.provider || ''));
  if (!provider || !channelsOf(provider).includes('remote')) {
    res.status(400).json({ error: 'not a browser provider' });
    return;
  }
  let alias = randomAlias(provider.short);
  while (get('SELECT 1 AS x FROM accounts WHERE alias = ?', alias)) alias = randomAlias(provider.short);
  insertAccount({ provider: provider.id, alias, kind: provider.kind, channel: 'remote', secretEnc: null, keyHash: null, homeDir: null });
  logEvent('info', `browser account ${alias} registered by the extension`);
  res.json({ ok: true, alias });
});

// --- Direct chats: Xcoder Web talks to a browser-extension account (no hub task) ---
const directJobs = new Map(); // id -> { alias, prompt, status, text, error, at }
let directSeq = 0;
function directAuth(req, res, next) { return workerAuth(req, res, next); }
app.post('/api/direct', directAuth, (req, res) => {
  const alias = String(req.body?.alias || ''); const prompt = String(req.body?.prompt || '');
  if (!alias || !prompt) { res.status(400).json({ error: 'alias and prompt required' }); return; }
  const id = `d${Date.now().toString(36)}${(directSeq += 1)}`;
  directJobs.set(id, { alias, prompt, status: 'queued', text: '', error: null, at: Date.now() });
  logEvent('info', `direct ${id} queued for ${alias} (${prompt.length} chars)`);
  for (const [k, v] of directJobs) if (Date.now() - v.at > 3600000) directJobs.delete(k);
  res.json({ id });
});
app.get('/api/direct/:id', directAuth, (req, res) => {
  const j = directJobs.get(String(req.params.id));
  if (!j) { res.status(404).json({ error: 'unknown' }); return; }
  res.json({ status: j.status, text: j.text, error: j.error });
});
app.get('/api/direct-accounts', directAuth, (req, res) => {
  const rows = all("SELECT alias, provider, status FROM accounts WHERE channel = 'remote' ORDER BY provider, alias");
  res.json(rows.map((r) => ({ ...r, alive: remoteAlive(r.alias) })));
});
function directFor(alias) {
  for (const [id, j] of directJobs) if (j.alias === alias && j.status === 'queued') return [id, j];
  return null;
}
function directUpdate(req, res, fields) {
  const id = String(req.body?.jobId || '');
  if (!id.startsWith('d')) return false;
  const j = directJobs.get(id);
  if (!j) { res.status(404).json({ error: 'unknown job' }); return true; }
  const before = j.status;
  Object.assign(j, fields(j), { at: Date.now() });
  if (j.status !== before || (before === 'running' && !j.logged)) { j.logged = true; logEvent(j.status === 'failed' ? 'warn' : 'info', `direct ${id} ${j.status}${j.status === 'failed' ? ': ' + (req.body?.reason || '') + ' ' + String(req.body?.detail || '').slice(0, 160) : ''}${j.status === 'done' ? ' (' + j.text.length + ' chars): ' + j.text.replace(/\s+/g, ' ').slice(0, 140) : ''}`); }
  res.json({ ok: true, jobId: id });
  return true;
}

app.post('/api/worker/heartbeat', workerAuth, (req, res) => {
  const alias = String(req.body?.alias || '');
  const account = alias ? get('SELECT * FROM accounts WHERE alias = ?', alias) : null;
  if (!account) {
    res.status(404).json({ error: 'unknown alias' });
    return;
  }
  remoteHeartbeat(account.alias);
  res.json({ ok: true, alias: account.alias, at: Date.now() });
});

app.post('/api/worker/pull', workerAuth, (req, res) => {
  const provider = String(req.body?.provider || '');
  const alias = String(req.body?.alias || '');
  const account = alias ? get('SELECT * FROM accounts WHERE alias = ?', alias) : null;
  if (!account || account.provider !== provider) {
    res.status(404).json({ error: 'unknown provider/alias' });
    return;
  }
  remoteHeartbeat(account.alias);
  if (account.status === 'disabled' || account.status === 'needs_check') {
    res.status(204).end();
    return;
  }
  const d = directFor(account.alias);
  if (d) { d[1].status = 'running'; logEvent('info', `direct ${d[0]} picked up by ${account.alias}`); res.json({ jobId: d[0], prompt: d[1].prompt, system: '', model: null }); return; }
  const job = get(
    "SELECT * FROM jobs WHERE status = 'running' AND provider = ? AND account_id = ? ORDER BY created_at ASC, id ASC LIMIT 1",
    provider, account.id,
  );
  if (!job) {
    res.status(204).end();
    return;
  }
  run('UPDATE jobs SET updated_at = ? WHERE id = ?', Date.now(), job.id);
  res.json({
    jobId: job.id,
    // Same playbook + stage system prompt + fresh file block the local path uses.
    prompt: promptForJob(job),
    system: jobSystem(job.stage),
    model: job.model || null,
  });
});

app.post('/api/worker/progress', workerAuth, (req, res) => {
  if (directUpdate(req, res, () => ({ text: String(req.body?.text || '') }))) return;
  const { job, account } = workerJob(req.body?.jobId);
  if (!job || !account) {
    res.status(404).json({ error: 'unknown job' });
    return;
  }
  snapshotProgress({
    jobId: job.id,
    provider: job.provider,
    alias: account.alias,
    text: String(req.body?.text || '').slice(0, 500_000),
  });
  run('UPDATE jobs SET updated_at = ? WHERE id = ?', Date.now(), job.id);
  res.json({ ok: true, jobId: job.id });
});

app.post('/api/worker/push', workerAuth, async (req, res) => {
  if (directUpdate(req, res, () => ({ text: String(req.body?.text || ''), status: 'done' }))) return;
  const { job, account, provider } = workerJob(req.body?.jobId);
  if (!job) {
    res.status(404).json({ error: 'unknown job' });
    return;
  }
  if (job.status === 'done') {
    res.json({ ok: true, already: true });
    return;
  }
  if (!account || !provider) {
    res.status(409).json({ error: 'job is not assigned to a worker account' });
    return;
  }
  await completeJob({ job, provider, account, text: String(req.body?.text || '') });
  res.json({ ok: true, jobId: job.id });
});

app.post('/api/worker/fail', workerAuth, async (req, res) => {
  if (directUpdate(req, res, (j) => ({ text: String(req.body?.partial || j.text), status: 'failed', error: String(req.body?.reason || 'other') }))) return;
  const { job, account, provider } = workerJob(req.body?.jobId);
  if (!job) {
    res.status(404).json({ error: 'unknown job' });
    return;
  }
  const partial = String(req.body?.partial || '');
  if (partial && account) {
    snapshotProgress({ jobId: job.id, provider: job.provider, alias: account.alias, text: partial.slice(0, 500_000) });
  }
  const model = job.provider && job.model
    ? get('SELECT * FROM models WHERE provider = ? AND model = ?', job.provider, job.model)
    : null;
  await applyFailure({
    job,
    account,
    provider,
    model,
    cls: String(req.body?.reason || 'other'),
    detail: String(req.body?.detail || req.body?.reason || 'worker reported failure'),
  });
  res.json({ ok: true, jobId: job.id });
});

// --- login -----------------------------------------------------------------
app.post('/api/login', (req, res) => {
  const expected = String(process.env.DASH_PASSWORD || '');
  if (!expected) {
    res.status(500).json({ error: 'DASH_PASSWORD is not configured' });
    return;
  }
  const given = String(req.body?.password || '');
  if (!given || !safeEqual(given, expected)) {
    logEvent('warn', 'dashboard login failed');
    res.status(401).json({ error: 'wrong password' });
    return;
  }
  const sid = newSession();
  res.cookie('hub_sid', sid, {
    httpOnly: true,
    secure: true,
    sameSite: 'strict',
    path: '/',
    maxAge: SESSION_TTL,
  });
  res.json({ ok: true, expires: Date.now() + SESSION_TTL });
});

// Xcoder AI app (owner key, Bearer) — mounted before the session gate.
mountAppApi(app);
mountAppApi2(app);
mountAppApi3(app);
mountAppApi4(app);
mountAppApi5(app);
mountLinksOwner(app);
// Aiden / June in Xstream: friend/chat and friend/hear for signed-in phones, on Groq accounts kept for them (src/friend.js).
try { mountFriend(app); friendSelfTest(); } catch (e) { logEvent('error', `friend doors are off: ${e.message}`); }
mountXconnect(app);   // Xconnect: Firebase-signed-in phones, not the owner key
// Xconnect files for 24 hours (H1): only locked pieces, deleted after a day. Off by itself if it can't start.
try { const xf = await import('./xfiles.js'); xf.mountXfiles(app); xf.selfTest(); } catch (e) { logEvent('error', `xconnect files are off: ${e.message}`); }
try { const xl = await import('./later.js'); xl.mountLater(app); } catch (e) { logEvent('error', `xconnect send later is off: ${e.message}`); }
try { const mt = await import('./taste.js'); mt.mountTaste(app); mt.selfTest(); } catch (e) { logEvent('error', `music taste is off: ${e.message}`); }
try { const lk = await import('./linkcheck.js'); lk.mountLinkCheck(app); } catch (e) { logEvent('error', `link check is off: ${e.message}`); }
// Usernames and the private space. A fault in here must never stop the hub from starting.
try { mountGuest(app); } catch (e) { logEvent('error', `xconnect private space is off: ${e.message}`); }

// --- dashboard API (session auth) -----------------------------------------
app.use('/api', requireAuth);

// Xconnect: the owner's Firebase key for calls when the app is closed (/calls-key.html). It can be put in, never read back.
app.get('/api/calls-key', (req, res) => res.json({ ready: fcmReady() }));
app.post('/api/calls-key', async (req, res) => { const why = await saveKey(req.body); if (why) res.status(400).json({ error: why }); else res.json({ ready: true }); });
mountVault(app);
// Worker token for the Xcoder Web extension (dashboard login required).
app.get('/api/worker-token', (req, res) => res.json({ token: process.env.WORKER_TOKEN || '', hubUrl: `https://${process.env.HUB_HOST || req.headers.host}` }));

const pageOf = (value, fallback = 1) => {
  const num = Number(value);
  return Number.isFinite(num) && num > 0 ? Math.floor(num) : fallback;
};
const limitOf = (value, fallback = 50) => {
  const num = Number(value);
  return Number.isFinite(num) && num > 0 ? Math.min(200, Math.floor(num)) : fallback;
};

app.get('/api/state', (req, res) => {
  // Accounts and models are paginated (50/page by default) and filterable by
  // provider/status. Provider counts are always computed over every account.
  const accountsPage = pageOf(req.query.accounts_page);
  const accountsLimit = limitOf(req.query.accounts_limit);
  const accWhere = [];
  const accParams = [];
  if (req.query.accounts_provider) { accWhere.push('provider = ?'); accParams.push(String(req.query.accounts_provider)); }
  if (req.query.accounts_status) { accWhere.push('status = ?'); accParams.push(String(req.query.accounts_status)); }
  const accSql = accWhere.length ? `WHERE ${accWhere.join(' AND ')}` : '';
  const accTotal = Number(get(`SELECT COUNT(*) AS c FROM accounts ${accSql}`, ...accParams)?.c || 0);
  const accounts = all(
    `SELECT * FROM accounts ${accSql} ORDER BY provider ASC, uses_today ASC, last_used ASC, id ASC LIMIT ? OFFSET ?`,
    ...accParams, accountsLimit, (accountsPage - 1) * accountsLimit,
  );

  const modelsPage = pageOf(req.query.models_page);
  const modelsLimit = limitOf(req.query.models_limit);
  const modelWhere = [];
  const modelParams = [];
  if (req.query.models_provider) { modelWhere.push('provider = ?'); modelParams.push(String(req.query.models_provider)); }
  const modelStatus = String(req.query.models_status || '');
  if (modelStatus === 'healthy') modelWhere.push('healthy = 1');
  else if (modelStatus === 'unhealthy') modelWhere.push('healthy = 0 AND last_test > 0');
  else if (modelStatus === 'off') modelWhere.push('enabled = 0');
  const modelSql = modelWhere.length ? `WHERE ${modelWhere.join(' AND ')}` : '';
  const modelTotal = Number(get(`SELECT COUNT(*) AS c FROM models ${modelSql}`, ...modelParams)?.c || 0);
  const models = all(
    `SELECT * FROM models ${modelSql} ORDER BY provider ASC, brain DESC, id ASC LIMIT ? OFFSET ?`,
    ...modelParams, modelsLimit, (modelsPage - 1) * modelsLimit,
  );

  const everyAccount = all('SELECT provider, status, reserve FROM accounts');
  const providerCounts = listProviders().map((provider) => {
    const rows = everyAccount.filter((row) => row.provider === provider.id);
    const active = rows.filter((row) => !Number(row.reserve)).length;
    const reserve = rows.filter((row) => Number(row.reserve)).length;
    const cooling = rows.filter((row) => row.status === 'cooling').length;
    const disabled = rows.filter((row) => row.status === 'disabled').length;
    return {
      id: provider.id,
      label: provider.label,
      total: rows.length,
      active,
      reserve,
      cooling,
      disabled,
      reserve_target: reserveTarget(provider.id, rows.length),
      max_parallel: providerOptions(provider.id).maxParallel,
      limit: limitLabel(provider.id),
    };
  });

  res.json({
    now: Date.now(),
    providers: listProviders().map((provider) => ({ ...provider, limit: limitLabel(provider.id) })),
    accounts: accounts.map(accountOut),
    models,
    tasks: all('SELECT * FROM tasks ORDER BY id DESC LIMIT 20').map(taskOut),
    events: all('SELECT * FROM events ORDER BY id DESC LIMIT 50'),
    tiers: tierSummary(),
    plate: listPlate(10),
    staged: listStaged(),
    playbook: { version: playbookVersion(), chars: loadPlaybook().length },
    provider_counts: providerCounts,
    paging: {
      accounts: {
        page: accountsPage,
        limit: accountsLimit,
        total: accTotal,
        pages: Math.max(1, Math.ceil(accTotal / accountsLimit)),
      },
      models: {
        page: modelsPage,
        limit: modelsLimit,
        total: modelTotal,
        pages: Math.max(1, Math.ceil(modelTotal / modelsLimit)),
      },
    },
    runtime: {
      hub: true,
      testing: isTesting(),
      max_running: hubMaxRunning(),
      mcp_ready: Boolean(process.env.MCP_TOKEN),
      ntfy_ready: Boolean(process.env.NTFY_TOPIC),
      freellmapi_key: Boolean(process.env.FREELLMAPI_KEY),
      pair_cooling: pairCoolingSnapshot(),
      remote_seen: Object.fromEntries(
        listAccounts()
          .filter((account) => (account.channel || account.kind) === 'remote')
          .map((account) => [account.alias, remoteLastSeen(account.alias)]),
      ),
    },
  });
});

app.post('/api/accounts', (req, res) => {
  const providerId = String(req.body?.provider || '');
  const provider = getProvider(providerId);
  if (!provider) {
    res.status(400).json({ error: 'unknown provider' });
    return;
  }
  const channels = channelsOf(provider);
  const requested = String(req.body?.channel || '');
  const channel = channels.includes(requested) ? requested : channels[0];

  // CLI logins need a terminal, so the dashboard shows the command instead.
  if (channel === 'cli') {
    res.json({
      ok: true,
      created: false,
      command: `~/xcoder/bin/add-cli-account.sh ${provider.id}`,
      note: 'Run that over SSH, finish the login in the terminal, then refresh.',
    });
    return;
  }

  const wanted = String(req.body?.alias || '').trim();
  const alias = wanted || randomAlias(provider.short);
  if (!/^[a-z0-9]{1,8}-[A-Z0-9]{4}$/.test(alias)) {
    res.status(400).json({ error: 'alias must look like xx-ABCD' });
    return;
  }
  if (get('SELECT 1 AS x FROM accounts WHERE alias = ?', alias)) {
    res.status(409).json({ error: 'alias already exists' });
    return;
  }

  let secretEnc = null;
  if (channel === 'api') {
    const secret = String(req.body?.secret || '');
    if (secret.length < 8) {
      res.status(400).json({ error: 'API key looks too short' });
      return;
    }
    try {
      if (provider.id === 'kaggle') {
        const base = String(req.body?.base || '').trim();
        if (!/^https?:\/\//i.test(base)) {
          res.status(400).json({ error: 'base URL must start with http:// or https://' });
          return;
        }
        secretEnc = encrypt(encodeKaggleSecret(base, secret));
      } else {
        secretEnc = encrypt(secret);
      }
    } catch (err) {
      res.status(500).json({ error: err.message });
      return;
    }
  }

  const secretClear = channel === 'api' ? String(req.body?.secret || '') : '';
  const hash = secretClear ? keyHashOf(secretClear) : null;
  if (hash && get('SELECT 1 AS x FROM accounts WHERE provider = ? AND key_hash = ?', provider.id, hash)) {
    res.status(409).json({ error: 'this key is already added for this provider' });
    return;
  }
  const account = insertAccount({
    provider: provider.id,
    alias,
    kind: provider.kind,
    channel,
    secretEnc,
    keyHash: hash,
    homeDir: null,
  });
  rebalanceReserves(provider.id);
  logEvent('info', `account ${alias} (${provider.id}/${channel}) added`);
  // New account: discover its models, then health-check whatever is still untested.
  void discoverAll()
    .then(() => testAllInBackground({ onlyUnhealthy: true }))
    .catch((err) => logEvent('warn', `post-add discovery: ${err.message}`));

  res.json({
    ok: true,
    created: true,
    account: accountOut(account),
    note: channel === 'remote'
      ? 'Will be used once the PC worker for this account is running (Phase 2).'
      : null,
  });
});

app.post('/api/accounts/bulk', (req, res) => {
  const providerId = String(req.body?.provider || '');
  if (!getProvider(providerId)) {
    res.status(400).json({ error: 'unknown provider' });
    return;
  }
  const keys = Array.isArray(req.body?.keys)
    ? req.body.keys
    : String(req.body?.keys || '').split('\n');
  const out = bulkAddAccounts({ providerId, keys, base: req.body?.base });
  if (out.error) {
    res.status(400).json({ error: out.error });
    return;
  }
  void discoverAll()
    .then(() => testAllInBackground({ onlyUnhealthy: true }))
    .catch((err) => logEvent('warn', `post-bulk discovery: ${err.message}`));
  res.json({ ok: true, ...out, text: `added ${out.added}, skipped ${out.skipped}` });
});

app.post('/api/providers/:id/limit', (req, res) => {
  const provider = getProvider(req.params.id);
  if (!provider) {
    res.status(400).json({ error: 'unknown provider' });
    return;
  }
  const mode = String(req.body?.mode || 'auto');
  if (!['daily', 'rolling', 'auto'].includes(mode)) {
    res.status(400).json({ error: 'mode must be daily, rolling or auto' });
    return;
  }
  if (mode === 'daily' && !/^\d{1,2}:\d{2}$/.test(String(req.body?.at || ''))) {
    res.status(400).json({ error: 'daily needs at: HH:MM' });
    return;
  }
  if (mode === 'rolling' && !(Number(req.body?.minutes) > 0)) {
    res.status(400).json({ error: 'rolling needs minutes' });
    return;
  }
  const limit = setProviderLimit({
    provider: provider.id,
    mode,
    at: req.body?.at,
    minutes: req.body?.minutes,
    tz: req.body?.tz,
  });
  rebalanceReserves(provider.id);
  if (mode === 'auto') {
    // Back to learned values (or the provider default).
    run('DELETE FROM provider_limits WHERE provider = ? AND source = ?', provider.id, 'manual');
  }
  res.json({ ok: true, provider: provider.id, limit: mode === 'auto' ? providerLimit(provider.id) : limit, label: limitLabel(provider.id) });
});

app.post('/api/accounts/:id/test', async (req, res) => {
  const account = getAccount(req.params.id);
  if (!account) {
    res.status(404).json({ error: 'account not found' });
    return;
  }
  const provider = getProvider(account.provider);
  if (!provider) {
    res.status(400).json({ error: 'unknown provider' });
    return;
  }
  const channel = account.channel || account.kind;
  if (channel === 'remote') {
    res.json({ ok: false, error: 'remote account: needs the PC worker (Phase 2)', kind: 'other' });
    return;
  }
  if (!provider.wired) {
    res.json({ ok: false, error: 'not wired yet', kind: 'other' });
    return;
  }

  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(new Error('test timeout')), 120_000);
  try {
    const secret = account.secret_enc ? decrypt(account.secret_enc) : null;
    const model = bestModelFor(provider.id);
    const out = await provider.run({
      prompt: 'Reply with OK',
      system: 'You are a connectivity test. Reply with OK.',
      account,
      secret,
      model: model?.model,
      signal: controller.signal,
      jobId: `test-${account.id}`,
    });
    logEvent('info', `test ${account.alias}: ok (${out.model || 'unknown model'})`);
    res.json({ ok: true, text: String(out.text || '').slice(0, 400), model: out.model || null });
  } catch (err) {
    const kind = provider.classify ? provider.classify(err) : 'other';
    const detail = String(err?.body || err?.output || err?.message || 'error').slice(0, 400);
    logEvent('warn', `test ${account.alias}: ${kind} (${detail.slice(0, 120)})`);
    res.json({ ok: false, error: detail, kind });
  } finally {
    clearTimeout(timeout);
  }
});

app.post('/api/accounts/:id/solved', (req, res) => {
  const account = getAccount(req.params.id);
  if (!account) {
    res.status(404).json({ error: 'account not found' });
    return;
  }
  run("UPDATE accounts SET status = 'ready', check_count = 0, cooldown_until = 0, last_error = NULL WHERE id = ?", account.id);
  logEvent('info', `account ${account.alias} marked solved`);
  res.json({ ok: true, account: accountOut(getAccount(account.id)) });
});

app.post('/api/accounts/:id/toggle', (req, res) => {
  const account = getAccount(req.params.id);
  if (!account) {
    res.status(404).json({ error: 'account not found' });
    return;
  }
  const next = account.status === 'disabled' ? 'ready' : 'disabled';
  run('UPDATE accounts SET status = ? WHERE id = ?', next, account.id);
  logEvent('info', `account ${account.alias} -> ${next}`);
  res.json({ ok: true, account: accountOut(getAccount(account.id)) });
});

app.delete('/api/accounts/:id', (req, res) => {
  const account = getAccount(req.params.id);
  if (!account) {
    res.status(404).json({ error: 'account not found' });
    return;
  }
  deleteAccount(account.id);
  logEvent('warn', `account ${account.alias} deleted`);
  res.json({ ok: true });
});

// --- models / playbook / plate / tests -------------------------------------
app.post('/api/models/:id', (req, res) => {
  const updated = updateModel(req.params.id, {
    tier: String(req.body?.tier || ''),
    brain: req.body?.brain === undefined ? undefined : Number(req.body.brain),
  });
  if (!updated) {
    res.status(404).json({ error: 'model not found' });
    return;
  }
  res.json({ ok: true, model: updated });
});

app.post('/api/test-all', (req, res) => {
  const started = testAllInBackground({ onlyUnhealthy: false });
  res.json({ ok: true, started, running: isTesting() });
});

app.get('/api/playbook', (req, res) => {
  res.json({ ok: true, version: playbookVersion(), text: loadPlaybook() });
});

app.post('/api/playbook', (req, res) => {
  const version = savePlaybook(String(req.body?.text ?? ''));
  res.json({ ok: true, version });
});

app.get('/api/plate', (req, res) => {
  res.json({ ok: true, plate: listPlate(50) });
});

// --- staged updates (read-only here; only MCP apply_update/rollback write) --
app.get('/api/staging', (req, res) => {
  res.json({ ok: true, staged: listStaged() });
});

app.get('/api/staging/:id', (req, res) => {
  const files = diffsForTask(Number(req.params.id));
  if (!files.length) {
    res.status(404).json({ error: 'nothing staged for this task' });
    return;
  }
  res.json({ ok: true, id: Number(req.params.id), files });
});

app.post('/api/staging/rollback', (req, res) => {
  const out = rollbackLast();
  res.status(out.ok ? 200 : 400).json(out);
});

// --- tasks -----------------------------------------------------------------
app.post('/api/tasks', (req, res) => {
  const title = String(req.body?.title || '').trim();
  const instructions = String(req.body?.instructions || '').trim();
  if (!title || !instructions) {
    res.status(400).json({ error: 'title and instructions are required' });
    return;
  }
  const { taskId, jobId } = createTask(title, instructions, req.body?.plan === true, [], req.body?.mode, {
    assistant: req.body?.assistant,
    run_tests: req.body?.run_tests === true,
  });
  res.json({ ok: true, taskId, jobId });
});

app.get('/api/tasks/:id', (req, res) => {
  const task = get('SELECT * FROM tasks WHERE id = ?', Number(req.params.id));
  if (!task) {
    res.status(404).json({ error: 'task not found' });
    return;
  }
  res.json({
    task: { ...taskOut(task), instructions: task.instructions },
    final: task.final || '',
    jobs: all('SELECT * FROM jobs WHERE task_id = ? ORDER BY id ASC', task.id).map((job) => ({
      ...jobOut(job),
      prompt: job.prompt,
      result: job.result,
    })),
  });
});

app.post('/api/tasks/:id/retry', (req, res) => {
  const jobId = retryTask(Number(req.params.id), String(req.body?.note || ''));
  if (!jobId) {
    res.status(404).json({ error: 'task not found' });
    return;
  }
  res.json({ ok: true, taskId: Number(req.params.id), jobId });
});

// --- MCP + static ----------------------------------------------------------
mountMcp(app);
mountPages(app);
app.use(express.static(PUBLIC_DIR, { extensions: ['html'] }));

// --- boot ------------------------------------------------------------------
fs.mkdirSync(HOMES_DIR, { recursive: true });
seedModels();
recoverOnBoot();
const stopRouter = startRouter();
const stopTests = testScheduler();
void discoverAll()
  .then(() => testAllInBackground({ onlyUnhealthy: true }))
  .catch((err) => logEvent('warn', `startup discovery/tests: ${err.message}`));

const server = app.listen(PORT, BIND, () => {
  logEvent('info', `hub listening on http://${BIND}:${PORT}`);
  setTimeout(() => { try { runPendingSync(); } catch (e) { logEvent('warn', `git sync: ${e.message}`); } }, 3000);
  logEvent('info', `dashboard host: ${process.env.HUB_HOST || '(HUB_HOST not set)'}`);
  if (!process.env.MCP_TOKEN) logEvent('warn', 'MCP_TOKEN is not set; /mcp/* will 404');
  if (!process.env.DASH_PASSWORD) logEvent('warn', 'DASH_PASSWORD is not set; the dashboard cannot log in');
});

for (const signal of ['SIGINT', 'SIGTERM']) {
  process.on(signal, () => {
    logEvent('info', `hub stopping (${signal})`);
    stopTests();
    stopRouter();
    server.close(() => process.exit(0));
    setTimeout(() => process.exit(0), 3000).unref();
  });
}
