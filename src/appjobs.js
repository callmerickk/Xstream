// Xcoder AI 0.4: chats run on the hub. A send creates a chat job that runs to the end even when the phone goes
// away; the app streams it (SSE) or polls it and reattaches when the chat is opened again.
//  - Stop: cancels the job and keeps the text so far.
//  - When every model is out of limits the job is saved as "paused" with its partial text. Continue (or the hub's
//    own retry when a model frees up) resumes from where it stopped, not from the start.

import crypto from 'node:crypto';
import { all, get, run, db, logEvent } from './db.js';
import { decrypt } from './secrets.js';
import { getProvider } from './providers/index.js';
import { rankedModels } from './appapi.js';
import { busyCount } from './slots.js';
import { keyAllowed } from './keymodels.js';
import { modeModels, filesText } from './appapi2.js';
import { createTask, batchStatus } from './pipeline.js';
import { workContext } from './context.js';
import { setting } from './db.js';
import { notify } from './bus.js';

db.exec(`CREATE TABLE IF NOT EXISTS app_chat_jobs (id TEXT PRIMARY KEY, chat_id TEXT, mode TEXT, status TEXT NOT NULL, text TEXT DEFAULT '',
  model TEXT, notes TEXT DEFAULT '[]', messages TEXT, model_id INTEGER, error TEXT, tries INTEGER DEFAULT 0, retry_at INTEGER DEFAULT 0,
  created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)`);
db.exec('CREATE INDEX IF NOT EXISTS app_chat_jobs_chat ON app_chat_jobs(chat_id, created_at)');
// 0.5 Work mode: the job follows a hub task (manager → workers) instead of one model.
for (const col of ['task_id INTEGER', 'work INTEGER DEFAULT 0', "steps TEXT DEFAULT '[]'"]) { try { db.exec(`ALTER TABLE app_chat_jobs ADD COLUMN ${col}`); } catch { /* already there */ } }

const WEBSITE_RULE = 'For a website or web page request, unless the owner asks for a framework project, deliver ONE standalone, preview-ready index.html '
  + '(inline CSS and JS; Tailwind via its CDN script and React 18 UMD + Babel standalone are fine) in a single ```html block, so it opens directly in the in-app browser.';
const SYSTEM = {
  chat: 'You are Xcoder AI, the owner\'s personal assistant. Be clear and concise. Use Markdown; put code in fenced blocks.',
  code: 'You are Xcoder AI in Code mode: a senior engineer. Give complete, working code in fenced blocks with the file path on the first line as a comment, then a one-line summary. '
    + WEBSITE_RULE,
};
const CONTINUE = 'Your previous answer was cut off. Continue exactly where it stopped. Do not repeat anything already written and do not add a preface: start with the very next character.';
const PAUSED_NOTE = 'Every model is out of limits right now. Saved: tap Continue, or it carries on by itself when a model frees up.';

const live = new Map();   // id -> { ac, listeners:Set<fn>, text, model, notes, cancelled }

function usableAccounts(provider, model) {
  const now = Date.now();
  let rows = all("SELECT * FROM accounts WHERE provider = ? AND status NOT IN ('disabled','needs_check') AND (cooldown_until IS NULL OR cooldown_until < ?) ORDER BY uses_today ASC, id ASC", provider, now);
  if (provider === 'custom') { const alias = String(model || '').split('|')[0]; rows = rows.filter((a) => a.alias === alias); }
  rows = rows.filter((a) => keyAllowed(a.id, provider, model));   // 0.6.8: a non-free OpenRouter model only on keys where it passed
  return leastBusy(rows);
}

// 0.6.6: free accounts first (nothing running on them now), then the least used today — not always the first one.
function leastBusy(rows) {
  const load = (a) => busyCount(a.id) + (a.status === 'busy' ? 1 : 0);
  return rows.slice().sort((a, b) => load(a) - load(b) || Number(a.uses_today || 0) - Number(b.uses_today || 0) || Number(a.last_used || 0) - Number(b.last_used || 0));
}

function usableAccount(provider, model) {
  const now = Date.now();
  let rows = all("SELECT * FROM accounts WHERE provider = ? AND status NOT IN ('disabled','needs_check') AND (cooldown_until IS NULL OR cooldown_until < ?) ORDER BY uses_today ASC, id ASC", provider, now);
  if (provider === 'custom') { const alias = String(model || '').split('|')[0]; rows = rows.filter((a) => a.alias === alias); }
  rows = rows.filter((a) => keyAllowed(a.id, provider, model));
  return leastBusy(rows)[0] || null;
}

function stripOverlap(base, add) {
  const a = String(add || '');
  const tail = String(base || '').slice(-400);
  for (let n = Math.min(tail.length, a.length); n >= 20; n -= 1) if (tail.endsWith(a.slice(0, n))) return a.slice(n);
  return a;
}

function emit(id, ev) {
  if (ev.status) notify('job', { id, status: ev.status }); const l = live.get(id); if (l) for (const fn of l.listeners) { try { fn(ev); } catch { /* listener gone */ } } }

function save(id, fields) {
  const keys = Object.keys(fields);
  run(`UPDATE app_chat_jobs SET ${keys.map((k) => `${k} = ?`).join(', ')}, updated_at = ? WHERE id = ?`, ...keys.map((k) => fields[k]), Date.now(), id);
}

/** Put the finished answer into the synced chat too, so a reinstall or another phone sees it. */
function patchChat(job) {
  const c = get('SELECT body FROM app_chats WHERE id = ?', job.chat_id || '');
  if (!c?.body) return;
  let body; try { body = JSON.parse(c.body); } catch { return; }
  let hit = false;
  for (const m of body) if (m && m.job === job.id) { m.text = job.text; m.model = job.model || m.model; m.jobStatus = job.status; hit = true; }
  if (hit) { run('UPDATE app_chats SET body = ?, updated_at = ? WHERE id = ?', JSON.stringify(body).slice(0, 900_000), Date.now(), job.chat_id); notify('chats', { id: job.chat_id }); }
}

export function jobOut(row, from = 0) {
  if (!row) return null;
  const l = live.get(row.id);
  const text = l ? l.text : String(row.text || '');
  let notes = []; try { notes = JSON.parse(row.notes || '[]'); } catch { notes = []; }
  return { id: row.id, chatId: row.chat_id, mode: row.mode, status: row.status, model: l?.model || row.model || '', notes: l?.notes || notes, steps: l?.steps || parseSteps(row),
    text: text.slice(Math.max(0, Number(from) || 0)), len: text.length, error: row.error || '' };
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// 0.6.1: live activity ("Reading files… app/page.tsx") from real events, kept with the job (max 60 steps).
const parseSteps = (row) => { try { return JSON.parse(row?.steps || '[]') || []; } catch { return []; } };
function activity(id, st, a) {
  const last = st.steps[st.steps.length - 1];
  if (last && last.text === a.text && (last.detail || '') === (a.detail || '')) return;
  const step = { phase: a.phase || 'think', text: a.text, ...(a.detail ? { detail: String(a.detail).slice(0, 140) } : {}), at: Date.now() };
  st.steps.push(step); if (st.steps.length > 60) st.steps.shift();
  emit(id, { act: step });
  save(id, { steps: JSON.stringify(st.steps) });
}
const STAGE_ACT = {
  plan: { phase: 'plan', text: 'Planning…' }, write: { phase: 'hand', text: 'Handing to a worker…' }, review: { phase: 'review', text: 'Reviewing…' },
  supervise: { phase: 'review', text: 'Checking the final version…' }, assemble: { phase: 'build', text: 'Building…' }, fix: { phase: 'fix', text: 'Fixing…' },
};

/** Work mode: follow the hub task until it is ready, then put its summary (and the result) in the chat. */
async function runWorkJob(id, row) {
  const st = { ac: new AbortController(), listeners: live.get(id)?.listeners || new Set(), text: String(row.text || ''), model: 'Team · Manager → Workers', notes: [], cancelled: false, steps: parseSteps(row) };
  live.set(id, st);
  if (!st.steps.length) activity(id, st, { phase: 'plan', text: 'Planning…', detail: `task #${row.task_id}` });
  save(id, { status: 'running', error: null, model: st.model });
  emit(id, { status: 'running' }); emit(id, { model: st.model });
  const taskId = Number(row.task_id);
  let last = '';
  while (!st.cancelled) {
    const t = get('SELECT * FROM tasks WHERE id = ?', taskId);
    if (!t) { st.text = `Task #${taskId} is gone.`; break; }
    if (t.status !== 'working') {
      const final = String(t.final || '');
      st.text = t.status === 'failed'
        ? `**Task #${taskId} failed.** ${t.summary || ''}\n\nAny finished files were kept in staging.`
        : `**Task #${taskId} is ready** · it's on the plate.\n\n${t.summary || ''}${final && final !== t.summary ? `\n\n---\n\n${final.slice(0, 30_000)}` : ''}`;
      break;
    }
    // What the team is doing right now (stage, worker and model).
    const runningJob = get("SELECT stage, provider, model FROM jobs WHERE task_id = ? AND status = 'running' ORDER BY id DESC LIMIT 1", taskId);
    if (runningJob) {
      const a = STAGE_ACT[runningJob.stage] || { phase: 'think', text: 'Working…' };
      activity(id, st, { ...a, detail: `${String(runningJob.model || '').split('|').pop()}${runningJob.provider ? ` · ${runningJob.provider}` : ''}` });
    } else if (get("SELECT 1 AS x FROM jobs WHERE task_id = ? AND status = 'queued' LIMIT 1", taskId)) activity(id, st, { phase: 'wait', text: 'Waiting for a free model…' });
    // 0.6.1: progress shows in the activity row; the reply text stays empty until the result is in.
    const line = batchStatus(taskId) || '';
    if (line !== last) { last = line; if (/\d+\/[1-9]\d* done/.test(line)) activity(id, st, { phase: 'hand', text: 'Workers are writing…', detail: line.replace(/^(task|batch) #\d+ /, '') }); }
    await sleep(4000);
  }
  const status = st.cancelled ? 'cancelled' : 'done';
  emit(id, { sync: st.text });
  save(id, { status, text: st.text });
  emit(id, { status, done: true });
  live.delete(id);
  patchChat(get('SELECT * FROM app_chat_jobs WHERE id = ?', id));
}

async function runJob(id) {
  if (live.has(id)) return;
  const row = get('SELECT * FROM app_chat_jobs WHERE id = ?', id);
  if (!row) return;
  if (Number(row.work) && Number(row.task_id)) { await runWorkJob(id, row); return; }
  const mode = row.mode === 'code' ? 'code' : 'chat';
  let messages; try { messages = JSON.parse(row.messages || '[]'); } catch { messages = []; }
  let notes; try { notes = JSON.parse(row.notes || '[]'); } catch { notes = []; }
  const st = { ac: new AbortController(), listeners: live.get(id)?.listeners || new Set(), text: String(row.text || ''), model: row.model || '', notes, cancelled: false, steps: parseSteps(row) };
  live.set(id, st);
  save(id, { status: 'running', error: null });
  emit(id, { status: 'running' });

  let order = mode === 'code' ? modeModels('code') : rankedModels();
  // 0.6 Casual: the quickest good API model first (CLIs last); Code keeps the strongest first.
  const fast = mode !== 'code';
  if (fast) {
    const isCli = (m) => getProvider(m.provider)?.kind === 'cli';
    const good = (m) => m.strength >= 70;
    order = [...order].sort((a, b) => a.paid - b.paid || isCli(a) - isCli(b) || good(b) - good(a) || (b.health === 'ok') - (a.health === 'ok')
      || (a.ms || 9e9) - (b.ms || 9e9) || b.strength - a.strength);
  }
  const wanted = Number(row.model_id);
  if (wanted) {
    // 0.6.6: the model picked in the app always goes first. Before, a picked model that wasn't in this job's own
    // list (e.g. its account was resting a moment, or it was filtered as paid) was silently ignored and Auto answered.
    const i = order.findIndex((m) => m.id === wanted);
    if (i > 0) order = [order[i], ...order.slice(0, i), ...order.slice(i + 1)];
    else if (i < 0) {
      const r = get('SELECT * FROM models WHERE id = ? AND enabled = 1', wanted);
      if (r) order = [{ id: r.id, provider: r.provider, model: r.model, name: r.model.split('/').pop(), strength: Number(r.brain) || 50, health: 'ok', paid: Boolean(Number(r.paid)), ms: r.last_ms || null }, ...order];
    }
    logEvent('info', `app chat job ${id}: picked model ${order[0]?.provider}/${order[0]?.model}${i < 0 ? ' (added to the list)' : ''}`);
  }
  let lastFlush = 0; let prev = null; let finished = false;
  const flush = (force) => { if (force || Date.now() - lastFlush > 1000) { lastFlush = Date.now(); save(id, { text: st.text, model: st.model, notes: JSON.stringify(st.notes) }); } };

  // 0.6.2 swarm: a bigger Code request is split into parts that free workers write at the same time, then merged.
  const ask = String(messages[messages.length - 1]?.content || '');
  if (mode === 'code' && !wanted && !st.text && (setting('app_swarm', 'auto') || 'auto') !== 'off' && isBig(ask)) {
    try { finished = await runSwarm(id, st, messages, order, flush); } catch (e) { logEvent('warn', `swarm ${id}: ${e.message}`); }
  }

  for (const m of (finished ? [] : order.slice(0, 14))) {
    if (st.cancelled) break;
    const provider = getProvider(m.provider);
    const account = usableAccount(m.provider, m.model);
    if (!provider || !account) continue;
    if (prev) { const n = `${prev.name} reached its limit — continued on ${m.name}`; st.notes.push(n); emit(id, { note: n }); }
    activity(id, st, prev ? { phase: 'switch', text: `Switching to ${m.name}…` } : { phase: 'think', text: st.text ? 'Picking up where it stopped…' : 'Thinking…', detail: m.name });
    st.model = `${m.name}${m.providerLabel ? ` · ${m.providerLabel}` : ''}`;
    emit(id, { model: st.model });
    const base = st.text;
    const msgs = [{ role: 'system', content: SYSTEM[mode] }, ...messages,
      ...(base ? [{ role: 'assistant', content: base }, { role: 'user', content: CONTINUE }] : [])];
    let part = ''; const t0 = Date.now();
    try {
      const secret = account.secret_enc ? decrypt(account.secret_enc) : null;
      const out = await provider.run({
        messages: msgs, prompt: msgs[msgs.length - 1].content, system: SYSTEM[mode], account, secret, model: m.model, signal: st.ac.signal,
        jobId: `chat-${id}`, fast,
        onActivity: (a) => activity(id, st, a),
        onProgress: (full) => {
          const t = String(full || ''); if (t.length <= part.length) return;
          const before = st.text; part = t; st.text = base + (base ? stripOverlap(base, part) : part);
          if (st.text.startsWith(before)) emit(id, { t: st.text.slice(before.length) }); else emit(id, { sync: st.text });
          flush(false);
        },
      });
      const text = String(out?.text || '');
      if (text.length >= part.length) {
        const before = st.text; part = text; st.text = base + (base ? stripOverlap(base, part) : part);
        if (st.text.startsWith(before)) { if (st.text.length > before.length) emit(id, { t: st.text.slice(before.length) }); } else emit(id, { sync: st.text });
      }
      if (!part.trim()) throw new Error('empty answer');
      run('UPDATE accounts SET uses_today = uses_today + 1, last_used = ? WHERE id = ?', Date.now(), account.id);
      run('INSERT INTO app_requests (at, provider, model, ok, ms) VALUES (?, ?, ?, 1, ?)', Date.now(), m.provider, m.model, Date.now() - t0);
      finished = true;
      break;
    } catch (err) {
      if (st.cancelled) break;
      const kind = provider.classify ? provider.classify(err) : 'other';
      run('INSERT INTO app_requests (at, provider, model, ok, ms) VALUES (?, ?, ?, 0, ?)', Date.now(), m.provider, m.model, Date.now() - t0);
      if (['rate', 'limit', 'quota'].includes(kind)) run('UPDATE models SET cooldown_until = ? WHERE id = ?', Date.now() + 15 * 60_000, m.id);
      activity(id, st, { phase: 'wait', text: 'Waiting for a free model…', detail: `${m.name}: ${kind}` });
      logEvent('warn', `app chat job ${id}: ${m.provider}/${m.name} ${kind} (${String(err?.message || '').slice(0, 100)}) → next model, ${st.text.length} chars kept`);
      flush(true);
      prev = m;
    }
  }

  let status; let error = null;
  if (st.cancelled) status = 'cancelled';
  else if (finished) status = 'done';
  else {
    status = 'paused'; error = PAUSED_NOTE;
    activity(id, st, { phase: 'wait', text: 'Waiting for a free model…', detail: 'every model is out of limits' });
    const tries = Number(get('SELECT tries FROM app_chat_jobs WHERE id = ?', id)?.tries || 0) + 1;
    save(id, { tries, retry_at: Date.now() + Math.min(30, 2 ** tries) * 60_000 });
  }
  save(id, { status, text: st.text, model: st.model, notes: JSON.stringify(st.notes), error });
  emit(id, { status, error, done: true });
  live.delete(id);
  patchChat(get('SELECT * FROM app_chat_jobs WHERE id = ?', id));
}

// ---------- 0.6.2: swarm ----------
const isBig = (t) => t.length > 600 || /\b(build|create|implement|make|write|generate|code)\b[\s\S]{0,80}\b(app|website|site|game|api|server|project|files|module|system|dashboard|components|backend|frontend|clone)\b/i.test(t);
const SPLIT_SYS = 'You split a coding request into independent parts that different engineers can write at the same time without seeing each other. '
  + 'Reply with ONLY a JSON array of 2-6 objects {"title": "...", "instructions": "..."} (each self-contained: say which files/functions to write and the shared names/interfaces to use). '
  + 'If the request is small or can\'t be split cleanly, reply with [].';
const PART_SYS = 'You are one engineer of a team working in parallel. Write ONLY your part, complete and working, in fenced code blocks with the file path on the first line as a comment. No preface.';
const MERGE_SYS = 'You are the lead engineer. Merge the parts your team wrote into ONE complete, consistent answer to the original request: fix mismatched names, remove duplicates, fill gaps. '
  + 'Return the final code in fenced blocks (file path on the first line), then a one-line summary. Do not mention the team.';

/** One answer from the first model in [models] that has a free account not already busy in this swarm. */
async function oneShot(models, { prompt, messages, system, used, signal, onProgress }) {
  for (const m of models) {
    const provider = getProvider(m.provider);
    if (!provider) continue;
    const account = usableAccounts(m.provider, m.model).find((a) => !used.has(a.id));
    if (!account) continue;
    used.add(account.id);
    const t0 = Date.now();
    try {
      const secret = account.secret_enc ? decrypt(account.secret_enc) : null;
      const out = await provider.run({ prompt, messages, system, account, secret, model: m.model, signal, jobId: `swarm-${Date.now()}`, onProgress });
      const text = String(out?.text || '');
      if (!text.trim()) throw new Error('empty answer');
      run('UPDATE accounts SET uses_today = uses_today + 1, last_used = ? WHERE id = ?', Date.now(), account.id);
      run('INSERT INTO app_requests (at, provider, model, ok, ms) VALUES (?, ?, ?, 1, ?)', Date.now(), m.provider, m.model, Date.now() - t0);
      return { text, m };
    } catch (err) {
      const kind = provider.classify ? provider.classify(err) : 'other';
      if (['rate', 'limit', 'quota'].includes(kind)) run('UPDATE models SET cooldown_until = ? WHERE id = ?', Date.now() + 15 * 60_000, m.id);
      if (signal?.aborted) throw err;
    } finally { used.delete(account.id); }
  }
  return null;
}

async function runSwarm(id, st, messages, order, flush) {
  const ask = String(messages[messages.length - 1].content);
  const isCli = (m) => getProvider(m.provider)?.kind === 'cli';
  order = order.filter((m) => !m.paid);   // never spend credit inside an automatic swarm
  const quick = rankedModels().filter((m) => !isCli(m) && !m.paid && m.strength >= 70).sort((a, b) => (a.ms || 9e9) - (b.ms || 9e9));
  activity(id, st, { phase: 'plan', text: 'Splitting the work…' });
  const used = new Set();
  const plan = await oneShot(quick.length ? quick : order, { prompt: `REQUEST:\n${ask.slice(0, 12_000)}`, system: SPLIT_SYS, used, signal: st.ac.signal });
  if (!plan) return false;
  let parts = [];
  try { const t = String(plan?.text || ''); parts = JSON.parse(t.slice(t.indexOf('['), t.lastIndexOf(']') + 1)); } catch { parts = []; }
  parts = (Array.isArray(parts) ? parts : []).filter((p) => p?.instructions).slice(0, 6);
  if (parts.length < 2) { activity(id, st, { phase: 'think', text: 'One part is enough — writing it…' }); return false; }
  // Free / fast workers first, each part on a different account where possible.
  const workers = rankedModels().filter((m) => !isCli(m) && !m.paid).sort((a, b) => (b.health === 'ok') - (a.health === 'ok') || (a.ms || 9e9) - (b.ms || 9e9) || b.strength - a.strength);
  let done = 0;
  activity(id, st, { phase: 'hand', text: `Split into ${parts.length} parts · 0 done…`, detail: parts.map((p) => p.title).join(', ') });
  const results = await Promise.all(parts.map(async (p, k) => {
    const mine = [...workers.slice(k % Math.max(1, workers.length)), ...workers.slice(0, k % Math.max(1, workers.length))];
    const r = await oneShot(mine, { prompt: `ORIGINAL REQUEST:\n${ask.slice(0, 8000)}\n\nYOUR PART (${k + 1} of ${parts.length}): ${p.title}\n${p.instructions}`, system: PART_SYS, used, signal: st.ac.signal })
      .catch(() => null);
    done += 1;
    activity(id, st, { phase: 'hand', text: `Split into ${parts.length} parts · ${done} done…`, detail: r ? `${p.title} · ${r.m.name}` : `${p.title} · no free worker` });
    return r ? { title: p.title, text: r.text, by: r.m.name } : null;
  }));
  const ok = results.filter(Boolean);
  if (!ok.length || st.cancelled) return false;
  // One strong model merges, streaming the final answer.
  activity(id, st, { phase: 'build', text: `Merging ${ok.length} parts…` });
  const mergeMsgs = [{ role: 'system', content: MERGE_SYS }, ...messages.slice(0, -1),
    { role: 'user', content: `ORIGINAL REQUEST:\n${ask}\n\n${ok.map((r, k) => `=== PART ${k + 1}: ${r.title} ===\n${r.text}`).join('\n\n')}` }];
  const merged = await oneShot(order, { messages: mergeMsgs, prompt: mergeMsgs[mergeMsgs.length - 1].content, system: MERGE_SYS, used: new Set(), signal: st.ac.signal,
    onProgress: (full) => { const t = String(full || ''); if (t.length > st.text.length) { const add = t.slice(st.text.length); st.text = t; emit(id, { t: add }); flush(false); } } });
  const final = merged ? merged.text : ok.map((r) => `### ${r.title}\n\n${r.text}`).join('\n\n');
  if (final.length > st.text.length && final.startsWith(st.text)) emit(id, { t: final.slice(st.text.length) }); else if (final !== st.text) emit(id, { sync: final });
  st.text = final;
  st.model = `${merged ? merged.m.name : 'Team'} · swarm of ${ok.length}`;
  emit(id, { model: st.model });
  flush(true);
  return true;
}

export function createChatJob({ chatId, messages, mode, modelId, files, work = false }) {
  const msgs = (Array.isArray(messages) ? messages : []).slice(-30)
    .map((m) => ({ role: m.role === 'assistant' ? 'assistant' : 'user', content: String(m.content || '').slice(0, 60000) }));
  if (!msgs.length) throw new Error('no messages');
  const ft = filesText(files);
  if (ft) msgs[msgs.length - 1].content = `${ft}\n\n${msgs[msgs.length - 1].content}`;
  const id = crypto.randomBytes(10).toString('hex');
  const now = Date.now();
  let taskId = null;
  if (work) {
    // Work mode: the owner's rules (handbook, memory, bank) + the conversation become a planned hub task.
    const ask = msgs[msgs.length - 1].content;
    const convo = msgs.slice(-8, -1).map((m) => `${m.role === 'assistant' ? 'ASSISTANT' : 'OWNER'}: ${m.content.slice(0, 4000)}`).join('\n\n');
    const instructions = `${workContext()}\n\n=== CONVERSATION SO FAR ===\n${convo || '(new)'}\n\n=== OWNER REQUEST (Xcoder AI app, Work mode${mode === 'code' ? ', code' : ''}) ===\n${ask}\n\n${WEBSITE_RULE}`;
    taskId = createTask(ask.replace(/\s+/g, ' ').slice(0, 80) || 'Work request', instructions, true, [], 'fast').taskId;
  }
  run('INSERT INTO app_chat_jobs (id, chat_id, mode, status, text, messages, model_id, created_at, updated_at, task_id, work) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)',
    id, String(chatId || '').slice(0, 64), mode === 'code' ? 'code' : 'chat', 'running', '', JSON.stringify(msgs), Number(modelId) || null, now, now, taskId, work ? 1 : 0);
  void runJob(id).catch((e) => { logEvent('error', `app chat job ${id} crashed: ${e.message}`); save(id, { status: 'paused', error: PAUSED_NOTE, retry_at: Date.now() + 60_000 }); live.delete(id); });
  return id;
}

export function cancelChatJob(id) {
  const l = live.get(id);
  if (l) { l.cancelled = true; l.ac.abort(new Error('cancelled')); return true; }
  const row = get('SELECT status FROM app_chat_jobs WHERE id = ?', id);
  if (row && row.status === 'paused') { save(id, { status: 'cancelled' }); return true; }
  return false;
}

export function continueChatJob(id) {
  const row = get('SELECT * FROM app_chat_jobs WHERE id = ?', id);
  if (!row) return false;
  if (live.has(id)) return true;
  if (!['paused', 'cancelled', 'failed'].includes(row.status)) return false;
  save(id, { status: 'running', retry_at: 0 });
  void runJob(id).catch(() => {});
  return true;
}

export function subscribe(id, fn) {
  const l = live.get(id);
  if (!l) return () => {};
  l.listeners.add(fn);
  return () => l.listeners.delete(fn);
}
export const isLive = (id) => live.has(id);

// Boot: a job that was running when the hub restarted is resumed right away (from its saved text).
for (const r of all("SELECT id FROM app_chat_jobs WHERE status = 'running'")) run("UPDATE app_chat_jobs SET status = 'paused', retry_at = ? WHERE id = ?", Date.now(), r.id);

// Auto-retry: paused jobs carry on by themselves once a model is free (backoff 2, 4, 8 … 30 min).
setInterval(() => {
  try {
    if (!rankedModels().length) return;
    const due = all("SELECT id FROM app_chat_jobs WHERE status = 'paused' AND retry_at > 0 AND retry_at < ? AND created_at > ? ORDER BY retry_at ASC LIMIT 2",
      Date.now(), Date.now() - 48 * 3600_000);
    for (const r of due) { logEvent('info', `app chat job ${r.id}: a model is free again → resuming`); continueChatJob(r.id); }
  } catch (e) { logEvent('warn', `app chat retry: ${e.message}`); }
}, 60_000).unref();
