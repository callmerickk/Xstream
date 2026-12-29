// The manager chooses the workers (29 Dec 2026): submit_task / submit_batch can carry two ordered lists,
//   workers / reviewers: [{ provider, model, account? }]   first = chosen, rest = backups.
// This file checks those lists, tells what is ready now (workers_list) and explains a job's route (job_peek).
// The routing itself stays in router.js; a job without a list never comes here.
import { all, get, run } from './db.js';
import { getProvider, PROVIDER_IDS } from './providers/index.js';
import { CLI_KINDS } from './clis.js';
import { strength } from './appapi.js';
import { keyAllowed } from './keymodels.js';
import { pickable } from './roles.js';
import { providerOptions } from './scale.js';
import { busyCount } from './slots.js';

export const MAX_CHOICES = 6;   // a job gives up after 6 failed attempts, so a longer list could never be used up
const parse = (text, empty) => { try { return JSON.parse(text || '') || empty; } catch { return empty; } };

/** gemini-3-pro, gpt-5-codex and Mistral's flash: no model name is sent, the CLI uses its own default. */
export const isDefaultModel = (provider, model) => Boolean(CLI_KINDS[provider]?.models.some(([m]) => m === model));

/** The manager's list for this stage of a job ([] = none: route as always). */
export function choicesOf(job) {
  const raw = job?.stage === 'write' ? job.workers : job?.stage === 'review' ? job.reviewers : null;
  const list = raw ? parse(raw, []) : [];
  return Array.isArray(list) ? list : [];
}

/** Does this account have this model? Accounts of one provider differ, so its own tested list decides. */
export function hasModel(account, provider, model) {
  if (provider === 'custom') { if (String(model).split('|')[0] !== account.alias) return false; }
  if (!keyAllowed(account.id, provider, model)) return false;
  if (isDefaultModel(provider, model)) return true;
  const status = get('SELECT status FROM app_acct_models WHERE account_id = ? AND model = ?', account.id, model)?.status;
  if (CLI_KINDS[provider]) return status === 'ok';
  if (status) return status === 'ok' || status === 'untested';
  return !get("SELECT 1 AS x FROM app_acct_models WHERE account_id = ? LIMIT 1", account.id);   // never scanned: unknown, so allowed
}

/** Signed out, or its last check failed. */
export function accountOut(account) {
  if (account.status === 'disabled' || account.status === 'needs_check') return true;
  return Boolean(CLI_KINDS[account.provider]) && Number(get('SELECT ok FROM app_cli WHERE account_id = ?', account.id)?.ok ?? 1) === 0;
}

const accountsOf = (provider) => all('SELECT * FROM accounts WHERE provider = ? ORDER BY id ASC', provider);
const modelRow = (provider, model) => get('SELECT * FROM models WHERE provider = ? AND model = ?', provider, model);
const hhmm = (ms) => new Intl.DateTimeFormat('en-GB', { timeZone: 'Asia/Kolkata', hour: '2-digit', minute: '2-digit', hour12: false }).format(new Date(ms));

/** ready | busy | limited (until) | out, for one account and model. pairs = the router's per-key rate limits. */
function stateOf(account, m, { pairs = [], running = [] } = {}) {
  const now = Date.now();
  if (accountOut(account)) return { state: 'out', until: 0 };
  const pair = pairs.find((p) => p.key === `${account.id}:${m.provider}/${m.model}`);
  const until = Math.max(Number(account.cooldown_until) || 0, Number(m.cooldown_until) || 0, Number(pair?.until) || 0);
  if (until > now) return { state: 'limited', until };
  const cli = Boolean(CLI_KINDS[m.provider]);
  const inUse = running.some((r) => Number(r.account_id) === Number(account.id) && (cli || r.model === m.model)) || (cli ? busyCount(account.id) : busyCount(account.id, m.model)) > 0;
  const full = running.filter((r) => r.provider === m.provider).length >= providerOptions(m.provider).maxParallel;
  return { state: inUse || full || account.status === 'busy' ? 'busy' : 'ready', until: 0 };
}
const runningJobs = () => all("SELECT provider, account_id, model FROM jobs WHERE status = 'running'");

/** One line per provider + model that can work, ready ones first. */
function readyRows({ provider = '', pairs = [], notProvider = [] } = {}) {
  const running = runningJobs(); const accounts = new Map(); const rows = [];
  for (const m of all('SELECT * FROM models WHERE enabled = 1')) {
    if (provider && m.provider !== provider) continue;
    if (!pickable(m) || !getProvider(m.provider)?.wired) continue;
    if (!Number(m.healthy) && !isDefaultModel(m.provider, m.model)) continue;
    if (!accounts.has(m.provider)) accounts.set(m.provider, accountsOf(m.provider));
    const by = { ready: [], reserve: [], busy: [], limited: [] };
    for (const a of accounts.get(m.provider)) {
      if (!hasModel(a, m.provider, m.model)) continue;
      const s = stateOf(a, m, { pairs, running });
      if (s.state === 'ready') by[Number(a.reserve) ? 'reserve' : 'ready'].push(a.alias);
      else if (s.state === 'busy') by.busy.push(a.alias);
      else if (s.state === 'limited') by.limited.push(`${a.alias} till ${hhmm(s.until)}`);
    }
    const free = by.ready.length + by.reserve.length;
    if (!free && !by.busy.length && !by.limited.length) continue;
    const bits = Object.entries(by).filter(([, v]) => v.length).map(([k, v]) => `${k} ${v.join(' ')}`);
    rows.push({ free, last: notProvider.includes(m.provider), score: strength(m),
      text: `${m.provider}/${m.model}${isDefaultModel(m.provider, m.model) ? ' (default model)' : ''} · ${bits.join(' · ')} · ctx ${Math.round((Number(m.ctx) || 16000) / 1000)}k · score ${strength(m)}` });
  }
  return rows.sort((a, b) => Boolean(b.free) - Boolean(a.free) || a.last - b.last || b.score - a.score || a.text.localeCompare(b.text));
}

function page(rows, offset, max) {
  const out = []; let size = 0; let i = Math.max(Number(offset) || 0, 0);
  for (; i < rows.length; i += 1) {
    const line = rows[i].text.length > max - 40 ? `${rows[i].text.slice(0, max - 41)}…` : rows[i].text;
    if (size + line.length + 1 > max - 30) break;
    out.push(line); size += line.length + 1;
  }
  if (i < rows.length) out.push(`[more: offset=${i} of ${rows.length}]`);
  return out.join('\n');
}

export function workersList({ provider = '', offset = 0, pairs = [] } = {}) {
  if (provider && !usableProviders().includes(provider)) return providerError(provider);
  const rows = readyRows({ provider, pairs });
  return rows.length ? page(rows, offset, 1400) : 'nothing can work right now';
}

// ---------- checking a list ----------
const usableProviders = () => PROVIDER_IDS.filter((id) => pickableProvider(id) && get('SELECT 1 AS x FROM accounts WHERE provider = ? LIMIT 1', id));
const pickableProvider = (id) => all('SELECT * FROM models WHERE provider = ? AND enabled = 1', id).some((m) => pickable(m));

function distance(a, b) {
  let prev = Array.from({ length: b.length + 1 }, (_, i) => i);
  for (let i = 1; i <= a.length; i += 1) {
    const cur = [i];
    for (let j = 1; j <= b.length; j += 1) cur[j] = Math.min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1));
    prev = cur;
  }
  return prev[b.length];
}
/** Closest names first. label(x) may add another name people use ("Antigravity CLI" for geminicli). */
export function closest(name, list, label = () => '', n = 4) {
  const want = String(name || '').toLowerCase();
  const score = (x) => Math.min(...[x, String(x).split('|').pop(), label(x)].filter(Boolean).map((t) => { const s = String(t).toLowerCase();
    return want && (s.includes(want) || want.includes(s)) ? Math.abs(s.length - want.length) / 100 : distance(want, s); }));
  return [...new Set(list)].map((x) => ({ x, s: score(x) })).sort((a, b) => a.s - b.s || String(a.x).localeCompare(String(b.x))).slice(0, n).map((r) => r.x);
}
const providerError = (p) => `unknown provider "${p}". Closest: ${closest(p, usableProviders(), (x) => getProvider(x)?.label).join(', ') || 'none'}`;

/** '' when the list can be used, else what is wrong with the closest names. */
export function checkChoices(list, what) {
  if (list.length > MAX_CHOICES) return `${what}: at most ${MAX_CHOICES} entries`;
  for (const [i, c] of list.entries()) {
    const at = `${what}[${i + 1}]: `;
    if (c.provider === 'claude') return `${at}Claude is only the Manager, never a worker or reviewer`;
    if (!usableProviders().includes(c.provider)) return at + providerError(c.provider);
    const accounts = accountsOf(c.provider);
    const models = all('SELECT * FROM models WHERE provider = ? AND enabled = 1', c.provider).filter((m) => pickable(m) && accounts.some((a) => hasModel(a, c.provider, m.model))).map((m) => m.model);
    if (!models.includes(c.model)) return `${at}${c.provider} has no usable model "${c.model}". Closest: ${closest(c.model, models).join(', ') || 'none'}`;
    if (!c.account) continue;
    const a = accounts.find((x) => x.alias === c.account);
    if (!a) return `${at}${c.provider} has no account "${c.account}". Closest: ${closest(c.account, accounts.map((x) => x.alias)).join(', ')}`;
    if (!hasModel(a, c.provider, c.model)) return `${at}${c.account} does not have "${c.model}". Accounts that do: ${closest(c.account, accounts.filter((x) => hasModel(x, c.provider, c.model)).map((x) => x.alias)).join(', ')}`;
  }
  return '';
}

/** Check both lists of one job. mode ask has no review. Returns an error text (nothing may be started) or ''. */
export function refuseChoices({ workers = [], reviewers = [], mode = 'fast', label = '', pairs = [] }) {
  const bad = checkChoices(workers, 'workers') || checkChoices(reviewers, 'reviewers');
  if (bad) return `not started. ${label}${bad}`;
  if (workers.length && !reviewers.length && mode !== 'ask') {
    const rows = readyRows({ pairs, notProvider: [workers[0].provider] }).filter((r) => r.free);
    return `not started. ${label}choose the reviewers too (first = chosen, rest = backups). Ready now, other providers first:\n${page(rows, 0, 1150) || 'nobody is ready right now'}`;
  }
  return '';
}

// ---------- the route a job took (jobs.route_log) ----------
const WHY = { limit: 'limit reached', rate: 'rate limited', check: 'security check', auth: 'signed out', truncated: 'answer cut', other: 'failed' };
const RESTART = 'hub restart';
export const routeLog = (job) => parse(job?.route_log, []);
const saveLog = (id, log) => run('UPDATE jobs SET route_log = ? WHERE id = ?', JSON.stringify(log.slice(-20)), id);

/** Entries of the list that already ran and failed for this job. */
export const usedChoices = (job) => new Set(routeLog(job).filter((r) => r.i >= 0 && r.why && r.why !== RESTART).map((r) => r.i));

export function noteStart(job, via, model) {
  if (!choicesOf(job).length) return;
  const log = routeLog(get('SELECT route_log FROM jobs WHERE id = ?', job.id));
  const last = log.at(-1);
  if (last && !last.why) last.why = RESTART;
  log.push({ i: via?.i ?? -1, as: via?.as || 'normal order', m: String(model), ...(job.skipped?.length ? { skipped: job.skipped } : {}) });
  saveLog(job.id, log);
}
export function noteJump(job, reason) {
  if (!choicesOf(job).length) return;
  const log = routeLog(get('SELECT route_log FROM jobs WHERE id = ?', job.id));
  if (!log.length) return;
  log.at(-1).why = WHY[reason] || WHY.other;
  saveLog(job.id, log);
}

export const nameOf = (i) => (i ? `backup ${i}` : 'chosen');

/** Why an entry of the list can't start right now, in one or two words. */
export function whyNot(c, pairs, promptTooLong) {
  const m = modelRow(c.provider, c.model);
  if (!m || !Number(m.enabled)) return 'switched off';
  if (!Number(m.healthy) && !isDefaultModel(c.provider, c.model)) return 'failing';
  if (promptTooLong(m)) return 'prompt too long';
  const running = runningJobs();
  const states = accountsOf(c.provider).filter((a) => (!c.account || a.alias === c.account) && hasModel(a, c.provider, c.model)).map((a) => stateOf(a, m, { pairs, running }).state);
  for (const [s, text] of [['busy', 'busy'], ['limited', 'limited'], ['out', 'signed out']]) if (states.includes(s)) return text;
  return states.length ? 'failed before' : 'account gone';
}

/** job_peek: "backup 1 · jumped: chosen limit reached". Empty for jobs without a list. */
export function routeText(job) {
  const log = routeLog(job); const last = log.at(-1);
  if (!last) return '';
  const jumps = [];
  for (const r of log) {
    for (const s of r.skipped || []) { const t = `${nameOf(s.i)} ${s.why}`; if (!jumps.includes(t)) jumps.push(t); }
    if (r.why && r !== last) jumps.push(`${r.as} ${r.why}`);
  }
  return ` · ${last.as}${jumps.length ? ` · jumped: ${jumps.join(', ')}` : ''}`;
}
