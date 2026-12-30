// Xcoder AI app API part 3 (0.3.0, owner only — mounted after appapi.js, which puts ownerAuth on /api/app):
// Accounts (providers with their accounts, add / test / disable / delete), Activity (tasks as stage
// timelines, plate with collect, live events) and Developer (playbook, staged updates apply / rollback).
// Reuses the hub's own account logic: randomAlias, AES-256-GCM secrets, insertAccount, rebalanceReserves.

import { slotStats } from './slots.js';
import { all, get, run, logEvent, insertAccount, getAccount, deleteAccount, randomAlias, setting } from './db.js';
import { encrypt, decrypt, mask } from './secrets.js';
import { getProvider, listProviders, parseCustom } from './providers/index.js';
import { addDiscoveredModels, discoverAll, bestModelFor } from './models.js';
import { testAllInBackground, isTesting } from './testall.js';
import { keyHash, rebalanceReserves } from './scale.js';
import { listPlate } from './plate.js';
import { keepForFriend } from './friend.js';
import { addReplyAsTask } from './appjobs.js';
import { loadPlaybook, savePlaybook, playbookVersion } from './playbook.js';
import { listStaged, diffsForTask, applyStaged, rollbackLast } from './staging.js';

const PAUSED = ['freebuff', 'freebuffweb', 'arena'];
const ALIAS_RE = /^[a-z0-9]{1,8}-[A-Z0-9]{4}$/;

function dayStart() { const d = new Date(); d.setHours(0, 0, 0, 0); return d.getTime(); }

/** Nominal daily requests per account used for the limit bar (settings: app_daily_cap_<provider>, default 200). */
function capFor(provider) {
  const v = Number(setting(`app_daily_cap_${provider}`, null) ?? setting('app_daily_cap', null));
  return Number.isFinite(v) && v > 0 ? v : 200;
}

function statusOf(a, now) {
  if (a.status === 'disabled') return 'disabled';
  if (a.status === 'cooling' || Number(a.cooldown_until) > now) return 'cooldown';
  if (a.status === 'ready') return a.last_error && Number(a.check_count) > 0 ? 'error' : 'ready';
  return 'error';
}

function maskedKey(a) {
  if (!a.secret_enc) return '';
  try {
    const clear = decrypt(a.secret_enc);
    const custom = a.provider === 'custom' || a.provider === 'kaggle' ? parseCustom(clear) : null;
    return mask(custom ? custom.key : clear) || '••••';
  } catch { return '••••'; }
}

/** Provider answering right now: the last app answer or worker job in the last 30 minutes. */
function busyProviders() {
  const set = new Set();
  try { for (const r of all("SELECT DISTINCT provider FROM jobs WHERE status = 'running' AND provider IS NOT NULL")) set.add(r.provider); } catch { /* jobs table shape */ }
  try { for (const k of slotStats().keys) { const id = Number(String(k).split('|')[0]); const a = get('SELECT provider FROM accounts WHERE id = ?', id); if (a) set.add(a.provider); } } catch { /* no slots */ }
  return set;
}
function inUseProvider() {
  const since = Date.now() - 30 * 60_000;
  const a = get('SELECT provider, at FROM app_requests WHERE ok = 1 AND at >= ? ORDER BY at DESC LIMIT 1', since);
  const j = get("SELECT provider, updated_at AS at FROM jobs WHERE provider IS NOT NULL AND updated_at >= ? ORDER BY updated_at DESC LIMIT 1", since);
  if (a && j) return a.at >= j.at ? a.provider : j.provider;
  return a?.provider || j?.provider || null;
}

function accountRow(a, now) {
  const st = statusOf(a, now);
  // 0.6.9: 100% only when the account really hit a limit; a failure cool-down is not "today's limit used up".
  const limitHit = st === 'cooldown' && /^(limit|rate)\b|limit|quota|429|usage/i.test(String(a.last_error || '')) && !/^other:/i.test(String(a.last_error || ''));
  const pct = limitHit ? 100 : Math.min(100, Math.round(100 * (Number(a.uses_today) || 0) / capFor(a.provider)));
  return {
    id: a.id, alias: a.alias, status: st, limitPct: pct, usesToday: Number(a.uses_today) || 0,
    lastError: a.last_error ? String(a.last_error).slice(0, 160) : '', masked: maskedKey(a), hasKey: Boolean(a.secret_enc),
    channel: a.channel || a.kind, friend: a.reserved === 'friend',
  };
}

async function testAccount(account, provider, secret, signal) {
  const model = bestModelFor(provider.id);
  return provider.run({
    prompt: 'Reply with OK', system: 'You are a connectivity test. Reply with OK.',
    account, secret, model: model?.model, signal, jobId: `apptest-${account.id || 0}`,
  });
}

function stagesOf(task) {
  const jobs = all('SELECT stage, status FROM jobs WHERE task_id = ? ORDER BY id ASC', task.id);
  const ask = (task.mode || '') === 'ask';
  const stages = ask ? ['queued', 'write', 'done'] : ['queued', 'write', 'review', 'done'];
  const last = stages.length - 1;
  let at = 0;
  if (task.status === 'done') at = stages.length;   // everything ticked
  else if (task.status === 'failed') at = Math.max(1, jobs.some((j) => j.stage === 'review') ? 2 : 1);
  else {
    const live = jobs.filter((j) => j.status !== 'done' && j.status !== 'failed');
    if (!ask && jobs.some((j) => ['review', 'supervise', 'assemble', 'fix'].includes(j.stage))) at = 2;
    else if (jobs.some((j) => j.status === 'running' || (j.stage === 'write' && j.status === 'done'))) at = 1;
    else at = live.length ? 0 : 1;
    at = Math.min(at, last - 1 < 0 ? 0 : last);
  }
  return { stages, at };
}

export function mountAppApi3(app) {
  // ---------- Accounts ----------
  app.get('/api/app/accounts', (req, res) => {
    const now = Date.now();
    const since = dayStart();
    const inUse = inUseProvider();
    const busy = busyProviders();
    const accounts = all('SELECT * FROM main.accounts ORDER BY provider ASC, id ASC');   // main.: kept (Aiden) accounts are shown too
    const reqToday = new Map(all('SELECT provider, COUNT(*) AS c FROM app_requests WHERE at >= ? GROUP BY provider', since).map((r) => [r.provider, Number(r.c)]));
    const providers = listProviders().filter((p) => !PAUSED.includes(p.id)).map((p) => {
      const rows = accounts.filter((a) => a.provider === p.id).map((a) => accountRow(a, now));
      const models = all('SELECT model, healthy FROM models WHERE provider = ? AND enabled = 1 ORDER BY brain DESC, id ASC LIMIT 24', p.id)
        .map((m) => ({ name: String(m.model || '').split('|').pop(), ok: Boolean(Number(m.healthy)) }));
      const uses = rows.reduce((s, a) => s + a.usesToday, 0);
      return {
        id: p.id, label: p.label, short: p.short || p.id.slice(0, 2), wired: Boolean(p.wired), inUse: p.id === inUse || busy.has(p.id),
        accounts: rows, models, requestsToday: Math.max(uses, reqToday.get(p.id) || 0),
        avgLimit: rows.length ? Math.round(rows.reduce((s, a) => s + a.limitPct, 0) / rows.length) : 0,
      };
    }).filter((p) => p.accounts.length || p.wired);
    const every = providers.flatMap((p) => p.accounts);
    res.json({
      providers: providers.sort((a, b) => b.inUse - a.inUse || b.accounts.length - a.accounts.length || a.label.localeCompare(b.label)),
      summary: {
        healthy: every.filter((a) => a.status === 'ready').length, total: every.length,
        requestsToday: providers.reduce((s, p) => s + p.requestsToday, 0),
        inUse: providers.find((p) => p.inUse)?.label || null, testing: isTesting(),
      },
    });
  });

  app.post('/api/app/accounts', async (req, res) => {
    const providerId = String(req.body?.provider || '');
    const provider = getProvider(providerId);
    if (!provider) { res.status(400).json({ error: 'Unknown provider.' }); return; }
    const key = String(req.body?.key || '').trim();
    if (key.length < 8) { res.status(400).json({ error: 'That key looks too short.' }); return; }
    let base = String(req.body?.base || '').trim();
    if (providerId === 'custom') {
      if (!base) { res.status(400).json({ error: 'Add the host for a custom provider (for example api.example.com/v1).' }); return; }
      if (!/^https?:\/\//i.test(base)) base = `https://${base}`;
      base = base.replace(/\/+$/, '');
    }
    const alias = String(req.body?.alias || '').trim() || randomAlias(provider.short);
    if (!ALIAS_RE.test(alias)) { res.status(400).json({ error: 'The name must look like ab-CD12.' }); return; }
    if (get('SELECT 1 AS x FROM main.accounts WHERE alias = ?', alias)) { res.status(409).json({ error: 'That name is taken — roll the dice.' }); return; }
    const hash = keyHash(key);
    if (get('SELECT 1 AS x FROM main.accounts WHERE provider = ? AND key_hash = ?', providerId, hash)) { res.status(409).json({ error: 'This key is already added.' }); return; }
    const secretClear = providerId === 'custom' ? JSON.stringify({ base, key }) : key;
    const tmp = { id: 0, alias, provider: providerId, kind: 'api', channel: 'api' };
    let models = [];
    try { models = provider.discover ? await provider.discover({ account: tmp, secret: secretClear }) : []; } catch { models = []; }
    try {
      const first = models[0] ? (typeof models[0] === 'string' ? models[0] : models[0].id) : undefined;
      await provider.run({ prompt: 'Reply with OK', system: 'Reply with OK.', account: tmp, secret: secretClear, model: first, jobId: 'app-acctest',
        signal: AbortSignal.timeout(45_000) });
    } catch (err) {
      const kind = provider.classify ? provider.classify(err) : 'other';
      if (!['rate', 'limit', 'quota'].includes(kind)) { res.status(400).json({ error: `The key didn't work: ${String(err?.message || kind).slice(0, 160)}` }); return; }
    }
    const account = insertAccount({ provider: providerId, alias, kind: 'api', channel: 'api', secretEnc: encrypt(secretClear), keyHash: hash });
    rebalanceReserves(providerId);
    const added = addDiscoveredModels(providerId, models.map((e) => (typeof e === 'string' ? { id: e } : e)));
    logEvent('info', `app: account ${alias} (${providerId}) added, ${added} new models`);
    void discoverAll().then(() => testAllInBackground({ onlyUnhealthy: true })).catch(() => {});
    res.json({ ok: true, account: accountRow(account, Date.now()), models: added });
  });

  app.post('/api/app/accounts/:id/test', async (req, res) => {
    const account = getAccount(req.params.id);
    if (!account) { res.status(404).json({ error: 'Account not found.' }); return; }
    const provider = getProvider(account.provider);
    if (!provider?.wired) { res.json({ ok: false, error: 'This provider is not wired yet.' }); return; }
    if ((account.channel || account.kind) === 'remote') { res.json({ ok: false, error: 'Remote account: needs the PC worker.' }); return; }
    try {
      const secret = account.secret_enc ? decrypt(account.secret_enc) : null;
      const out = await testAccount(account, provider, secret, AbortSignal.timeout(90_000));
      run("UPDATE accounts SET status = CASE WHEN status = 'disabled' THEN status ELSE 'ready' END, last_error = NULL, check_count = 0 WHERE id = ?", account.id);
      logEvent('info', `app test ${account.alias}: ok (${out?.model || 'model'})`);
      res.json({ ok: true, model: out?.model || null });
    } catch (err) {
      const kind = provider.classify ? provider.classify(err) : 'other';
      const detail = `${kind}: ${String(err?.body || err?.message || 'error').slice(0, 200)}`;
      run('UPDATE accounts SET last_error = ? WHERE id = ?', detail, account.id);
      logEvent('warn', `app test ${account.alias}: ${detail.slice(0, 120)}`);
      res.json({ ok: false, error: detail });
    }
  });

  // Kept for Aiden (src/friend.js): on = only the friend door uses it, off = back to the workers.
  app.post('/api/app/accounts/:id/friend', (req, res) => {
    const r = keepForFriend(req.params.id, Boolean(req.body?.on));
    if (r.error) { res.status(r.error === 'Account not found.' ? 404 : 400).json(r); return; }
    res.json(r);
  });

  app.post('/api/app/accounts/:id/toggle', (req, res) => {
    const account = getAccount(req.params.id);
    if (!account) { res.status(404).json({ error: 'Account not found.' }); return; }
    const next = account.status === 'disabled' ? 'ready' : 'disabled';
    run('UPDATE accounts SET status = ? WHERE id = ?', next, account.id);
    logEvent('info', `app: account ${account.alias} -> ${next}`);
    res.json({ ok: true, status: next });
  });

  app.delete('/api/app/accounts/:id', (req, res) => {
    const account = getAccount(req.params.id);
    if (!account) { res.status(404).json({ error: 'Account not found.' }); return; }
    deleteAccount(account.id);
    rebalanceReserves(account.provider);
    logEvent('warn', `app: account ${account.alias} deleted`);
    res.json({ ok: true });
  });

  app.post('/api/app/accounts/test-all', (req, res) => {
    res.json({ ok: true, started: testAllInBackground({ onlyUnhealthy: false }), running: isTesting() });
  });

  // ---------- Activity ----------
  app.get('/api/app/tasks', (req, res) => {
    const now = Date.now();
    const hours = new Array(12).fill(0);
    for (const t of all("SELECT updated_at FROM tasks WHERE status = 'done' AND updated_at >= ?", now - 12 * 3_600_000)) {
      const i = 11 - Math.floor((now - Number(t.updated_at)) / 3_600_000);
      if (i >= 0 && i < 12) hours[i] += 1;
    }
    const tasks = all('SELECT id, title, status, mode, updated_at FROM tasks ORDER BY id DESC LIMIT 25').map((t) => ({
      id: t.id, title: t.title, status: t.status, mode: t.mode || 'fast', at: t.updated_at, ...stagesOf(t),
    }));
    res.json({ hours, tasks });
  });

  // 0.9.3: long-press on a reply → Add to tasks
  app.post('/api/app/tasks', (req, res) => {
    try { res.json({ ok: true, id: addReplyAsTask(req.body || {}) }); } catch (e) { res.status(400).json({ error: e.message }); }
  });

  app.get('/api/app/plate', (req, res) => {
    const plate = listPlate(40).filter((p) => !Number(p.collected) || req.query.all === '1').map((p) => ({
      id: p.id, taskId: p.task_id, at: p.at, summary: p.summary || '', files: p.files, open: p.open_questions,
      verified: Boolean(Number(p.verified)), collected: Boolean(Number(p.collected)),
      title: get('SELECT title FROM tasks WHERE id = ?', p.task_id)?.title || `Task #${p.task_id}`,
    }));
    res.json({ plate });
  });

  app.post('/api/app/plate/:id/collect', (req, res) => {
    const row = get('SELECT * FROM plate WHERE id = ?', Number(req.params.id));
    if (!row) { res.status(404).json({ error: 'Not on the plate.' }); return; }
    run('UPDATE plate SET collected = 1 WHERE id = ?', row.id);
    const final = get('SELECT final FROM tasks WHERE id = ?', row.task_id)?.final || '';
    res.json({ ok: true, taskId: row.task_id, summary: row.summary || '', text: String(final || row.summary || '').slice(0, 20000) });
  });

  app.get('/api/app/events', (req, res) => {
    const after = Number(req.query.after) || 0;
    const rows = after
      ? all('SELECT * FROM events WHERE id > ? ORDER BY id DESC LIMIT 60', after)
      : all('SELECT * FROM events ORDER BY id DESC LIMIT 60');
    res.json({ events: rows.map((e) => ({ id: e.id, at: e.at, level: e.level, msg: e.msg })) });
  });

  // ---------- Developer ----------
  app.get('/api/app/playbook', (req, res) => res.json({ version: playbookVersion(), text: loadPlaybook() }));
  app.post('/api/app/playbook', (req, res) => {
    const version = savePlaybook(String(req.body?.text ?? ''));
    logEvent('info', `app: playbook saved (v${version})`);
    res.json({ ok: true, version });
  });

  app.get('/api/app/staged', (req, res) => res.json({ staged: listStaged() }));
  app.get('/api/app/staged/:id', (req, res) => {
    const files = diffsForTask(Number(req.params.id));
    if (!files.length) { res.status(404).json({ error: 'Nothing staged for this task.' }); return; }
    res.json({ id: Number(req.params.id), files });
  });
  app.post('/api/app/staged/rollback', (req, res) => {
    const out = rollbackLast();
    res.status(out.ok ? 200 : 400).json({ ...out, error: out.ok ? undefined : out.text });
  });
  app.post('/api/app/staged/:id/apply', (req, res) => {
    const out = applyStaged(Number(req.params.id));
    res.status(out.ok ? 200 : 400).json({ ...out, error: out.ok ? undefined : out.text });
  });
}
