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
import { pickSkills, skillsBlock, pluginInstructions, SKILL_RULE } from './skills.js';
import { createTask, batchStatus } from './pipeline.js';
import { workContext } from './context.js';
import { setting } from './db.js';
import { notify } from './bus.js';
import { classify, isEdit, contextBlock, chatFiles, applyEdits, saveReplyFiles, updateChatState, noteTiming, ttftOf, tripped, noteFail, noteOk } from './fastchat.js';
import { buildPreview } from './preview.js';
import { eyesText, eyesSaved, needsEyes } from './vision.js';
import { isLinkModel } from './llmlinks.js';
import { buildKb, kbContext, bankStamp } from './kb.js';
import { agentAnswer, AGENT_RULES, runTool, liveVersions, isVersionQuestion } from './agent.js';

db.exec(`CREATE TABLE IF NOT EXISTS app_chat_jobs (id TEXT PRIMARY KEY, chat_id TEXT, mode TEXT, status TEXT NOT NULL, text TEXT DEFAULT '',
  model TEXT, notes TEXT DEFAULT '[]', messages TEXT, model_id INTEGER, error TEXT, tries INTEGER DEFAULT 0, retry_at INTEGER DEFAULT 0,
  created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)`);
db.exec('CREATE INDEX IF NOT EXISTS app_chat_jobs_chat ON app_chat_jobs(chat_id, created_at)');
// 0.5 Work mode: the job follows a hub task (manager → workers) instead of one model.
for (const col of ['task_id INTEGER', 'work INTEGER DEFAULT 0', "steps TEXT DEFAULT '[]'", 'strong INTEGER DEFAULT 0', 'legacy INTEGER DEFAULT 0', 'ttft_ms INTEGER', 'total_ms INTEGER', 'files TEXT']) { try { db.exec(`ALTER TABLE app_chat_jobs ADD COLUMN ${col}`); } catch { /* already there */ } }

const WEBSITE_RULE = 'For a website or web page request, unless the owner asks for a framework project, deliver ONE standalone, preview-ready index.html '
  + '(inline CSS and JS; Tailwind via its CDN script and React 18 UMD + Babel standalone are fine) in a single ```html block, so it opens directly in the in-app browser.';
// 0.7.1 house style for every answering model (style only: no model is told to be anyone else).
export const HOUSE_STYLE = 'How to answer: give the direct answer first. Short, plain sentences; no filler, no hype, no flattery. '
  + 'Bullets only when listing things; numbered steps for instructions. Be honest about limits and about what was not checked or verified. '
  + 'Never claim work you did not do. When it helps, end with one clear next step or one question.';
const SYSTEM = {
  chat: `You are Xcoder AI, the owner's personal assistant. Use Markdown; put code in fenced blocks. ${HOUSE_STYLE}`,
  code: `${HOUSE_STYLE} ` + 'You are Xcoder AI in Code mode: a senior engineer. Give complete, working code in fenced blocks with the file path on the first line as a comment, then a one-line summary. '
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

/** Run two models at once; the first to produce text streams to the app, the other is cancelled. Returns the winner. */
async function hedge(id, st, pair, msgs, sysText, mode, onFirst) {
  let winner = null; const t0 = Date.now();
  const tries = pair.map(({ m, acc }) => {
    const ac = new AbortController();
    const stop = () => ac.abort(new Error('hedge: other model won'));
    st.ac.signal.addEventListener('abort', stop, { once: true });
    const provider = getProvider(m.provider);
    let secret = null; try { secret = acc.secret_enc ? decrypt(acc.secret_enc) : null; } catch { /* none */ }
    let first = null;
    const p = provider.run({ messages: msgs, prompt: msgs[msgs.length - 1].content, system: sysText, account: acc, secret, model: m.model, signal: ac.signal, jobId: `chat-${id}`, fast: true,
      onProgress: (full) => {
        const t = String(full || ''); if (!t) return;
        if (first == null) first = Date.now();
        if (!winner) { winner = { m, acc, ac }; for (const o of tries) if (o !== me) o.ac.abort(new Error('hedge: other model won')); st.model = `${m.name}${m.providerLabel ? ` · ${m.providerLabel}` : ''}`; emit(id, { model: st.model }); onFirst(); }
        if (winner?.m !== m || t.length <= st.text.length) return;
        const before = st.text; st.text = t;
        if (st.text.startsWith(before)) emit(id, { t: st.text.slice(before.length) }); else emit(id, { sync: st.text });
        onFirst();
      } }).then((out) => ({ ok: true, out }), (err) => ({ ok: false, err }));
    const me = { m, acc, ac, p, get first() { return first; } };
    return me;
  });
  activity(id, st, { phase: 'think', text: 'Thinking…', detail: pair.map((x) => x.m.name).join(' + ') });
  const results = await Promise.all(tries.map((t) => t.p));
  for (let i = 0; i < tries.length; i += 1) {
    const t = tries[i]; const r = results[i];
    if (winner && winner.m === t.m) {
      if (r.ok && String(r.out?.text || '').trim()) {
        const text = String(r.out.text); if (text.length > st.text.length) { const before = st.text; st.text = text; emit(id, st.text.startsWith(before) ? { t: st.text.slice(before.length) } : { sync: st.text }); }
        noteTiming(t.m.id, t.first ? t.first - t0 : null, Date.now() - t0, true); noteOk(t.m, t.acc);
        run('UPDATE accounts SET uses_today = uses_today + 1, last_used = ? WHERE id = ?', Date.now(), t.acc.id);
        run('INSERT INTO app_requests (at, provider, model, ok, ms) VALUES (?, ?, ?, 1, ?)', Date.now(), t.m.provider, t.m.model, Date.now() - t0);
        return t.m;
      }
      noteFail(t.m, t.acc); logEvent('warn', `app chat job ${id}: hedge winner ${t.m.name} broke off (${String(r.err?.message || 'empty').slice(0, 80)}) → next model, ${st.text.length} chars kept`);
    } else if (!r.ok && !/hedge: other model won|abort/i.test(String(r.err?.message || ''))) noteFail(t.m, t.acc);
  }
  return null;
}

/** A fast cheap API model for small background jobs (chat state). */
/** 15 Dec: one answer from a preferred provider order (Connector finder / skill drafts: Codex first, Mistral backup), then any cheap model. */
export async function runPreferred({ system, prompt, prefer = ['chatgpt', 'mistral'], timeoutMs = 120_000 }) {
  const ranked = rankedModels();
  for (const pv of prefer) {
    for (const m of ranked.filter((x) => x.provider === pv && !tripped(x)).slice(0, 3)) {
      const acc = usableAccount(m.provider, m.model); const provider = getProvider(m.provider);
      if (!acc || !provider) continue;
      try {
        const secret = acc.secret_enc ? decrypt(acc.secret_enc) : null;
        const out = await provider.run({ prompt, system, messages: [{ role: 'system', content: system }, { role: 'user', content: prompt }], account: acc, secret, model: m.model, signal: AbortSignal.timeout(timeoutMs), jobId: `pref-${Date.now()}`, fast: false });
        const t = String(out?.text || '');
        if (t.trim()) return { text: t, model: m.name || m.model };
      } catch (e) { noteFail(m, acc); logEvent('warn', `preferred ${m.provider}/${m.model}: ${String(e?.message || e).slice(0, 120)}`); }
    }
  }
  const t = await runCheap({ system, prompt });
  return { text: t, model: t ? 'fallback model' : '' };
}

export async function runCheap({ system, prompt }) {
  const isCli = (m) => getProvider(m.provider)?.kind === 'cli';
  const speed = (m) => ttftOf(m.id) ?? (m.ms || 6000);
  const order = rankedModels().filter((m) => !isCli(m) && !isLinkModel(m.model) && !tripped(m) && m.strength >= 55).sort((a, b) => speed(a) - speed(b)).slice(0, 4);
  for (const m of order) {
    const acc = usableAccount(m.provider, m.model); const provider = getProvider(m.provider);
    if (!acc || !provider) continue;
    try {
      const secret = acc.secret_enc ? decrypt(acc.secret_enc) : null;
      const out = await provider.run({ prompt, system, messages: [{ role: 'system', content: system }, { role: 'user', content: prompt }], account: acc, secret, model: m.model, signal: AbortSignal.timeout(60_000), jobId: 'chat-state', fast: true });
      if (String(out?.text || '').trim()) return out.text;
    } catch { noteFail(m, acc); }
  }
  return '';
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

  // 0.9.3: pictures, video, sound and scans become text first, so any model can answer about them (also in later questions of the chat).
  if (messages.length) {
    const parse = (r) => { try { return JSON.parse(r?.files || '[]') || []; } catch { return []; } };
    const mine = parse(row); const parts = [];
    if (needsEyes(mine).length) {
      activity(id, st, { phase: 'read', text: 'Looking at your file…', detail: 'vision model' });
      const stop = new Promise((r) => st.ac.signal.addEventListener('abort', () => r(null), { once: true }));
      const seen = await Promise.race([eyesText(mine), stop]);
      if (seen?.text) parts.push(seen.text);
      if (seen?.by) { const n = `file read by ${seen.by}`; if (!st.notes.includes(n)) { st.notes.push(n); emit(id, { note: n }); } }
    }
    const before = row.chat_id ? all("SELECT files FROM app_chat_jobs WHERE chat_id = ? AND id <> ? AND created_at < ? AND files IS NOT NULL AND files <> '[]' ORDER BY created_at DESC LIMIT 3", row.chat_id, id, row.created_at).flatMap(parse) : [];
    const old = eyesSaved([...new Set(before)].filter((f) => !mine.includes(f)).slice(0, 4));
    if (old) parts.push(`FILES SENT EARLIER IN THIS CHAT:\n${old}`);
    if (parts.length) { const last = messages[messages.length - 1]; const c = String(last.content); last.content = `${parts.join('\n\n')}\n\n${c.includes(MSG_MARK) ? '' : MSG_MARK}${c}`; }
  }

  const legacy = Number(row.legacy) === 1;   // 0.7.0 bench: the 0.6 path, for before/after numbers
  const ask = ownerText(String(messages[messages.length - 1]?.content || ''));
  const kind = classify(ask);
  const wanted = Number(row.model_id);
  // 0.7.0 fast lane: casual chats and plain questions (Code and Work too) → the fastest healthy API model by measured
  // time-to-first-token, hedged on the two fastest. CLIs only for heavy code.
  const fastLane = !legacy && !wanted && (mode === 'chat' || kind === 'question');
  const editing = !legacy && kind === 'build' && isEdit(ask) && chatFiles(row.chat_id).length > 0;
  const fast = mode !== 'code' || fastLane;
  let order;
  if (legacy) {
      order = mode === 'code' ? modeModels('code') : rankedModels();
    // 0.6 Casual: the quickest good API model first (CLIs last); Code keeps the strongest first.
    const fast = mode !== 'code';
    if (fast) {
      const isCli = (m) => getProvider(m.provider)?.kind === 'cli';
      const good = (m) => m.strength >= 70;
      order = [...order].sort((a, b) => a.paid - b.paid || isCli(a) - isCli(b) || good(b) - good(a) || (b.health === 'ok') - (a.health === 'ok')
        || (a.ms || 9e9) - (b.ms || 9e9) || b.strength - a.strength);
    }
  } else if (fastLane) {
    const isCli = (m) => getProvider(m.provider)?.kind === 'cli';
    const floor = Number(row.strong) ? 75 : 55;
    const speed = (m) => ttftOf(m.id) ?? (m.ms ? m.ms * 0.6 : 6000);
    order = rankedModels().filter((m) => !isCli(m) && !isLinkModel(m.model) && m.strength >= floor && !tripped(m))
      .sort((x, y) => speed(x) - speed(y) || y.strength - x.strength);
  } else {
    order = (mode === 'code' ? modeModels('code') : rankedModels()).filter((m) => !tripped(m));
  }
  if (wanted) {
    const i = order.findIndex((m) => m.id === wanted);
    if (i > 0) order = [order[i], ...order.slice(0, i), ...order.slice(i + 1)];
    else if (i < 0) {
      const r = get('SELECT * FROM models WHERE id = ? AND enabled = 1', wanted);
      if (r) order = [{ id: r.id, provider: r.provider, model: r.model, name: r.model.split('/').pop(), strength: Number(r.brain) || 50, health: 'ok', paid: Boolean(Number(r.paid)), ms: r.last_ms || null }, ...order];
    }
    logEvent('info', `app chat job ${id}: picked model ${order[0]?.provider}/${order[0]?.model}${i < 0 ? ' (added to the list)' : ''}`);
  }
  // 0.7.0 light full context: chat state + projects + matching memory (+ current files for edits) + the last 6 messages.
  // 0.9.1: a version / latest / pending question gets the live GitHub versions first; they override cards and memory.
  let liveVer = '';
  if (!legacy && isVersionQuestion(ask)) { activity(id, st, { phase: 'search', text: 'Checking GitHub releases…', detail: 'versions' }); liveVer = await liveVersions().catch((e) => `LIVE VERSIONS: GitHub check failed (${e.message}) — say so, don't guess from notes.`); }
  const sysText = legacy ? SYSTEM[mode] : `${SYSTEM[mode]}\n\n${liveVer ? `${liveVer}\n\n` : ''}${contextBlock({ chatId: row.chat_id, ask, withFiles: editing })}`;
  const recent = legacy ? messages : messages.slice(-6);
  const t0job = Date.now(); let firstAt = null;
  let lastFlush = 0; let prev = null; let prevKind = ''; let finished = false;
  const flush = (force) => { if (force || Date.now() - lastFlush > 1000) { lastFlush = Date.now(); save(id, { text: st.text, model: st.model, notes: JSON.stringify(st.notes) }); } };

  // 0.6.2 swarm: a bigger Code request is split into parts that free workers write at the same time, then merged.
  if (mode === 'code' && !editing && kind === 'build' && !wanted && !st.text && (setting('app_swarm', 'auto') || 'auto') !== 'off' && isBig(ask)) {
    try { finished = await runSwarm(id, st, messages, order, flush); } catch (e) { logEvent('warn', `swarm ${id}: ${e.message}`); }
  }

  // 0.9.0: Work-mode questions get the hub's tools (logs, memory, bank, GitHub, events) through a tool loop on a strong model.
  if (Number(row.strong) && !legacy && !finished && !st.text) {
    // 0.9.1 model lock: a model the owner picked answers (with the tools); others only if it fails
    const strongOrder = wanted ? order.slice(0, 1) : rankedModels().filter((m) => m.strength >= 80 && !tripped(m))
      .sort((a, b) => (getProvider(a.provider)?.kind === 'cli') - (getProvider(b.provider)?.kind === 'cli') || b.strength - a.strength).slice(0, 4);
    for (const m of strongOrder) {
      if (st.cancelled) break;
      const provider = getProvider(m.provider); const account = usableAccount(m.provider, m.model);
      if (!provider || !account) continue;
      st.model = `${m.name}${m.providerLabel ? ` · ${m.providerLabel}` : ''} · with tools`; emit(id, { model: st.model });
      activity(id, st, { phase: 'think', text: 'Thinking…', detail: m.name });
      const t0 = Date.now();
      try {
        const secret = account.secret_enc ? decrypt(account.secret_enc) : null;
        const sys = `${sysText}\n\n${AGENT_RULES}`;
        const text = await agentAnswer({
          messages: [{ role: 'system', content: sys }, ...recent],
          onStep: (a) => activity(id, st, a),
          ask: async (msgs) => String((await provider.run({ messages: msgs, prompt: msgs[msgs.length - 1].content, system: sys, account, secret, model: m.model, signal: st.ac.signal, jobId: `chat-${id}`, fast: false }))?.text || ''),
        });
        if (!text.trim()) throw new Error('empty answer');
        st.text = text; if (firstAt == null) firstAt = Date.now(); emit(id, { sync: st.text }); flush(true);
        noteTiming(m.id, null, Date.now() - t0, true); noteOk(m, account);
        run('UPDATE accounts SET uses_today = uses_today + 1, last_used = ? WHERE id = ?', Date.now(), account.id);
        finished = true; break;
      } catch (err) {
        if (st.cancelled) break;
        noteFail(m, account);
        logEvent('warn', `app chat job ${id}: tool loop on ${m.name} failed (${String(err?.message || '').slice(0, 100)}) → next`);
      }
    }
  }

  // 0.7.0 hedge: the two fastest at once; the first to stream wins, the other is cancelled.
  if (fastLane && !finished && !st.text) {
    const pair = [];
    for (const m of order) { const acc = usableAccount(m.provider, m.model); if (acc && getProvider(m.provider) && !tripped(m, acc)) pair.push({ m, acc }); if (pair.length === 2) break; }
    if (pair.length === 2) {
      const r = await hedge(id, st, pair, [{ role: 'system', content: sysText }, ...recent], sysText, mode, () => { if (firstAt == null) firstAt = Date.now(); flush(false); });
      if (r) { finished = true; order = order.filter((x) => x.id !== r.id); }
      else order = order.filter((x) => !pair.some((p) => p.m.id === x.id));
    }
  }

  for (const m of (finished ? [] : order.slice(0, 14))) {
    if (st.cancelled) break;
    const provider = getProvider(m.provider);
    const account = usableAccount(m.provider, m.model);
    if (!provider || !account || (m.id !== wanted && tripped(m, account))) continue;   // 0.9.1: the picked model is never skipped
    if (prev) { const n = prev.id === wanted ? `${prev.name} failed (${prevKind}) → answered by ${m.name}` : `${prev.name} reached its limit — continued on ${m.name}`; st.notes.push(n); emit(id, { note: n }); }
    activity(id, st, prev ? { phase: 'switch', text: `Switching to ${m.name}…` } : { phase: 'think', text: st.text ? 'Picking up where it stopped…' : 'Thinking…', detail: m.name });
    st.model = `${m.name}${m.providerLabel ? ` · ${m.providerLabel}` : ''}`;
    emit(id, { model: st.model });
    const base = st.text;
    const msgs = [{ role: 'system', content: sysText }, ...recent,
      ...(base ? [{ role: 'assistant', content: base }, { role: 'user', content: CONTINUE }] : [])];
    let part = ''; const t0 = Date.now();
    try {
      const secret = account.secret_enc ? decrypt(account.secret_enc) : null;
      const out = await provider.run({
        messages: msgs, prompt: msgs[msgs.length - 1].content, system: sysText, account, secret, model: m.model, signal: st.ac.signal,
        jobId: `chat-${id}`, fast,
        onActivity: (a) => activity(id, st, a),
        onProgress: (full) => {
          const t = String(full || ''); if (t.length <= part.length) return;
          const before = st.text; part = t; st.text = base + (base ? stripOverlap(base, part) : part);
          if (firstAt == null) firstAt = Date.now();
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
      noteTiming(m.id, firstAt ? firstAt - t0 : null, Date.now() - t0, true); noteOk(m, account);
      finished = true;
      break;
    } catch (err) {
      if (st.cancelled) break;
      const kind = provider.classify ? provider.classify(err) : 'other';
      run('INSERT INTO app_requests (at, provider, model, ok, ms) VALUES (?, ?, ?, 0, ?)', Date.now(), m.provider, m.model, Date.now() - t0);
      if (['rate', 'limit', 'quota'].includes(kind)) run('UPDATE models SET cooldown_until = ? WHERE id = ?', Date.now() + 15 * 60_000, m.id);
      noteFail(m, account);
      activity(id, st, { phase: 'wait', text: 'Waiting for a free model…', detail: `${m.name}: ${kind}` });
      logEvent('warn', `app chat job ${id}: ${m.provider}/${m.name} ${kind} (${String(err?.message || '').slice(0, 100)}) → next model, ${st.text.length} chars kept`);
      flush(true);
      prev = m; prevKind = kind;
    }
  }

  if (finished && !legacy && !st.cancelled) {
    // 0.7.0: edits are applied to the chat's files (design kept); new full files are saved; the chat state refreshes.
    try {
      if (editing) {
        const r = applyEdits(row.chat_id, st.text);
        if (r.edited.length) {
          const add = `\n\n**Edited ${r.edited.length} file${r.edited.length === 1 ? '' : 's'}:** ${r.edited.join(', ')}${r.failed.length ? ` · couldn't apply to ${r.failed.join(', ')}` : ''}\n\n\`\`\`diff\n${r.diff}\n\`\`\``;
          st.text += add; emit(id, { t: add });
          const html = r.files.get('index.html');
          if (html && !String(row.chat_id).startsWith('bench-')) buildPreview({ chatId: row.chat_id, text: `\`\`\`html\n${html}\n\`\`\``, request: ask });
        }
      } else saveReplyFiles(row.chat_id, st.text);
    } catch (e) { logEvent('warn', `chat files ${id}: ${e.message}`); }
    const reply = st.text;
    void updateChatState(row.chat_id, ask, reply, runCheap);
  }
  save(id, { ttft_ms: firstAt ? firstAt - t0job : null, total_ms: Date.now() - t0job });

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
  const ask = ownerText(String(messages[messages.length - 1].content));
  const isCli = (m) => getProvider(m.provider)?.kind === 'cli';
  order = order.filter((m) => !m.paid);   // never spend credit inside an automatic swarm
  const quick = rankedModels().filter((m) => !isCli(m) && !isLinkModel(m.model) && !m.paid && m.strength >= 70).sort((a, b) => (a.ms || 9e9) - (b.ms || 9e9));
  activity(id, st, { phase: 'plan', text: 'Splitting the work…' });
  const used = new Set();
  const plan = await oneShot(quick.length ? quick : order, { prompt: `REQUEST:\n${ask.slice(0, 12_000)}`, system: SPLIT_SYS, used, signal: st.ac.signal });
  if (!plan) return false;
  let parts = [];
  try { const t = String(plan?.text || ''); parts = JSON.parse(t.slice(t.indexOf('['), t.lastIndexOf(']') + 1)); } catch { parts = []; }
  parts = (Array.isArray(parts) ? parts : []).filter((p) => p?.instructions).slice(0, 6);
  if (parts.length < 2) { activity(id, st, { phase: 'think', text: 'One part is enough — writing it…' }); return false; }
  // Free / fast workers first, each part on a different account where possible.
  const workers = rankedModels().filter((m) => !isCli(m) && !isLinkModel(m.model) && !m.paid).sort((a, b) => (b.health === 'ok') - (a.health === 'ok') || (a.ms || 9e9) - (b.ms || 9e9) || b.strength - a.strength);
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

const MSG_MARK = '=== MESSAGE ===\n';
/** The owner's own words (without the files / skills context put in front). */
const ownerText = (t) => { const s = String(t || ''); const i = s.lastIndexOf(MSG_MARK); return i >= 0 ? s.slice(i + MSG_MARK.length) : s; };

// 0.9.3 (owner): Work mode answers in the chat. Something becomes a task only when he says so, or taps "Add to tasks".
const TASK_SAYS = [
  /\b(?:add|put|send|save|move|turn|make|convert)\s+(?:this|it|that|these|them|all this|all of this)\b[^.?!\n]{0,30}\btasks?\b(?!\s*(?:manager|app|page|screen|bar|tracker|board|view|tab|button))/i,
  /\b(?:as|into) (?:a |an |one )?(?:new |xcoder |hub )?task\b(?!\s*(?:manager|app|page|screen|list|bar|tracker|board|view|tab|button))/i,
  /\b(?:create|start|make|add) (?:a |one )?(?:new |xcoder |hub )?task\b(?!\s*(?:manager|app|page|screen|list|bar|tracker|board|view|tab|button))/i,
  /\b(?:give|send|assign|hand)\s+(?:this|it|that)\s+(?:over )?to\s+(?:the |my )?(?:xcoder )?(?:workers?|team)\b/i,
];
export function asksForTask(text) {
  const t = String(text || '').trim();
  if (/^(?:how|why|what|when|where|who|which|is|are|does|did|do you|should)\b/i.test(t)) return false;
  if (/\b(?:don'?t|do not|never|not|without|stop|no)\b[^.?!\n]{0,50}\b(?:tasks?|workers?|team)\b/i.test(t)) return false;
  return TASK_SAYS.some((re) => re.test(t));
}
function taskText({ ask, convo, files = '', code = false }) {
  return `${workContext()}\n\n${kbContext(ask)}\n\n=== ANSWER STYLE ===\n${HOUSE_STYLE}\n\n=== CONVERSATION SO FAR ===\n${convo || '(new)'}\n\n${files ? `=== FILES THE OWNER SENT ===\n${files.slice(0, 60_000)}\n\n` : ''}=== OWNER REQUEST (Xcoder AI app, Work mode${code ? ', code' : ''}) ===\n${ask}\n\n${WEBSITE_RULE}`;
}
const titleOf = (t) => String(t || '').replace(/[#*`>_]/g, '').replace(/\s+/g, ' ').trim().slice(0, 80) || 'Work request';
/** Long-press on a reply → "Add to tasks": the question, the reply and a little context become a planned hub task. */
export function addReplyAsTask({ ask, reply, before = [] }) {
  const r = String(reply || '').trim(); if (!r) throw new Error('That reply is empty.');
  const q = String(ask || '').trim().slice(0, 12_000);
  const convo = (Array.isArray(before) ? before : []).slice(-6).map((m) => `${m?.role === 'assistant' ? 'ASSISTANT' : 'OWNER'}: ${String(m?.content || '').slice(0, 3000)}`).join('\n\n');
  return createTask(titleOf(q || r), taskText({ convo, ask: `${q || '(see the reply)'}\n\nThe owner added this reply to the tasks. Carry out what it proposes:\n--- REPLY ---\n${r.slice(0, 30_000)}\n--- END ---` }), true, [], 'fast').taskId;
}

export function createChatJob({ chatId, messages, mode, modelId, files, work = false, legacy = false }) {
  const msgs = (Array.isArray(messages) ? messages : []).slice(-30)
    .map((m) => ({ role: m.role === 'assistant' ? 'assistant' : 'user', content: String(m.content || '').slice(0, 60000) }));
  if (!msgs.length) throw new Error('no messages');
  const ft = filesText(files);
  // 0.9.2: skills (@name or matching "when to use", max 3) and the instructions of plugins that are on.
  let usedSkills = [];
  try { usedSkills = pickSkills(msgs[msgs.length - 1].content); } catch { usedSkills = []; }
  const extraCtx = [skillsBlock(usedSkills), pluginInstructions(), /\bskill/i.test(msgs[msgs.length - 1].content) ? SKILL_RULE : ''].filter(Boolean).join('\n\n');
  if (extraCtx || ft) msgs[msgs.length - 1].content = `${extraCtx ? `${extraCtx}\n\n` : ''}${ft ? `${ft}\n\n` : ''}${MSG_MARK}${msgs[msgs.length - 1].content}`;
  const id = crypto.randomBytes(10).toString('hex');
  const now = Date.now();
  let taskId = null; let strong = 0;
  // 0.9.3: Work mode is answered here by a strong model with the hub's tools; only an explicit "add this to tasks" starts a task.
  if (work && !asksForTask(ownerText(msgs[msgs.length - 1].content))) { work = false; strong = 1; }
  if (work) {
    // Work mode: the owner's rules (handbook, memory, bank) + the conversation become a planned hub task.
    const ask = ownerText(msgs[msgs.length - 1].content);
    const convo = msgs.slice(-8, -1).map((m) => `${m.role === 'assistant' ? 'ASSISTANT' : 'OWNER'}: ${m.content.slice(0, 4000)}`).join('\n\n');
    const earlier = msgs.slice(0, -1).filter((m) => m.role === 'user').pop()?.content;
    const instructions = taskText({ ask, convo, files: [ft, eyesSaved(files)].filter(Boolean).join('\n\n'), code: mode === 'code' });
    taskId = createTask(titleOf(ask.length < 60 && earlier ? earlier : ask), instructions, true, [], 'fast').taskId;
  }
  run('INSERT INTO app_chat_jobs (id, chat_id, mode, status, text, messages, model_id, created_at, updated_at, task_id, work, strong, legacy, files) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)',
    id, String(chatId || '').slice(0, 64), mode === 'code' ? 'code' : 'chat', 'running', '', JSON.stringify(msgs), Number(modelId) || null, now, now, taskId, work ? 1 : 0, strong, legacy ? 1 : 0, JSON.stringify((Array.isArray(files) ? files : []).slice(0, 10).map(String)));
  if (usedSkills.length) save(id, { notes: JSON.stringify(usedSkills.map((n) => `using skill: ${n}`)) });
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

// ---------- 0.7.0: before/after measurement (runs once after the deploy; results in the events) ----------
async function waitJob(id, maxMs = 240_000) {
  const t0 = Date.now();
  for (;;) {
    const r = get('SELECT status, ttft_ms, total_ms, text, model FROM app_chat_jobs WHERE id = ?', id);
    if (r && r.status !== 'running') return r;
    if (Date.now() - t0 > maxMs) { cancelChatJob(id); return { ...(r || {}), status: 'timeout' }; }
    await sleep(1500);
  }
}
const med = (a) => { const l = a.filter((x) => Number.isFinite(x)).sort((x, y) => x - y); return l.length ? l[Math.floor(l.length / 2)] : null; };
const sec = (ms) => (ms == null ? '?' : `${(ms / 1000).toFixed(1)}s`);
export async function benchFast() {
  const qs = ['What is the difference between TCP and UDP?', 'Give me 3 name ideas for a music streaming app.', 'How do I center a div in CSS?',
    'What is a good way to cache API responses on Android?', 'Explain what a webhook is in two sentences.'];
  const res = { before: [], after: [] };
  for (const q of qs) {
    for (const lane of ['before', 'after']) {
      const id = createChatJob({ chatId: `bench-${lane}-${Date.now()}`, messages: [{ role: 'user', content: q }], mode: 'chat', legacy: lane === 'before' });
      const r = await waitJob(id);
      res[lane].push({ ttft: r.ttft_ms ?? null, total: r.total_ms ?? null, ok: r.status === 'done', model: r.model });
    }
  }
  const line = (k) => `TTFT median ${sec(med(res[k].map((x) => x.ttft)))}, total median ${sec(med(res[k].map((x) => x.total)))}, ${res[k].filter((x) => x.ok).length}/5 ok`;
  logEvent('info', `bench 0.7.0 questions · before: ${line('before')} · after: ${line('after')} · after models: ${res.after.map((x) => String(x.model || '?').split(' · ')[0]).join(', ')}`.slice(0, 900));
  // the edit: one site, then "add a search bar" the old way (full rewrite) and the new way (search/replace on the saved files)
  const chat = `bench-nf-${Date.now()}`;
  const build = 'Build a Netflix-style homepage as ONE standalone index.html: dark theme, red accents, a top bar with the logo, a hero banner and 3 rows of movie posters (coloured placeholder boxes with titles).';
  const b = await waitJob(createChatJob({ chatId: chat, messages: [{ role: 'user', content: build }], mode: 'code' }), 420_000);
  if (b.status !== 'done') { logEvent('warn', `bench 0.7.0 edit: the site didn't build (${b.status})`); return; }
  const msgs = [{ role: 'user', content: build }, { role: 'assistant', content: b.text }, { role: 'user', content: 'Add a search bar to the Netflix site' }];
  const e1 = await waitJob(createChatJob({ chatId: `${chat}-old`, messages: msgs, mode: 'code', legacy: true }), 420_000);
  const e2 = await waitJob(createChatJob({ chatId: chat, messages: msgs, mode: 'code' }), 420_000);
  const edited = (String(e2.text || '').match(/\*\*Edited (\d+) file/) || [])[1] || 0;
  logEvent('info', `bench 0.7.0 edit "add a search bar" · before (full rewrite): TTFT ${sec(e1.ttft_ms)}, total ${sec(e1.total_ms)}, ${String(e1.text || '').length} chars, ${e1.status} · after (search/replace): TTFT ${sec(e2.ttft_ms)}, total ${sec(e2.total_ms)}, ${String(e2.text || '').length} chars, edited ${edited} file(s), ${e2.status}`);
}
setTimeout(() => {
  if (setting('bench_070', '')) return;
  import('./db.js').then(({ setSetting }) => setSetting('bench_070', String(Date.now())));
  void benchFast().catch((e) => logEvent('warn', `bench 0.7.0: ${e.message}`));
}, 3 * 60_000).unref();

// ---------- 0.7.1: knowledge base upkeep (nightly + when the bank changes) and a Work-mode self-test ----------
async function runStrong({ system, prompt }) {
  const isCli = (m) => getProvider(m.provider)?.kind === 'cli';
  const order = rankedModels().filter((m) => !isCli(m) && !isLinkModel(m.model) && !tripped(m) && m.strength >= 70).slice(0, 6);
  for (const m of order) {
    const acc = usableAccount(m.provider, m.model); const provider = getProvider(m.provider);
    if (!acc || !provider) continue;
    try {
      const secret = acc.secret_enc ? decrypt(acc.secret_enc) : null;
      const out = await provider.run({ prompt, system, messages: [{ role: 'system', content: system }, { role: 'user', content: prompt }], account: acc, secret, model: m.model, signal: AbortSignal.timeout(150_000), jobId: 'kb' });
      if (String(out?.text || '').trim()) return out.text;
    } catch { noteFail(m, acc); }
  }
  return '';
}
let kbStamp = ''; let kbAt = 0;
async function kbTick(first = false) {
  const stamp = bankStamp();
  const nightly = Date.now() - kbAt > 23 * 3600_000 && new Date(Date.now() + 5.5 * 3600_000).getUTCHours() === 3;
  if (!first && stamp === kbStamp && !nightly) return;
  kbStamp = stamp; kbAt = Date.now();
  await buildKb(runStrong).catch((e) => logEvent('warn', `knowledge base: ${e.message}`));
  // 0.9.0: a live-versions card from GitHub releases (refreshed with the cards; 0.9.1: every repo, every 30 min below)
  if (false) try {
    const lines = [];
    for (const repo of ['Xstream', 'StreamNest', 'Xcoder-AI']) lines.push(`- ${repo}: ${String(await runTool('github', { repo, what: 'latest' })).split('\n').slice(0, 3).join(' | ')}`);
    run("INSERT INTO app_kb (topic, card, src_hash, updated_at) VALUES ('versions', ?, '', ?) ON CONFLICT(topic) DO UPDATE SET card = excluded.card, updated_at = excluded.updated_at",
      `## Live versions (GitHub releases, newest first, checked ${new Date().toISOString().slice(0, 10)})\n${lines.join('\n')}`, Date.now());
  } catch (e) { logEvent('warn', `versions card: ${e.message}`); }
  if (first && !setting('kb_selftest_071', '')) {
    import('./db.js').then(({ setSetting }) => setSetting('kb_selftest_071', String(Date.now())));
    for (const q of ['what is Xstream Live?', "what's pending in StreamX?"]) {
      const r = await waitJob(createChatJob({ chatId: `bench-kb-${Date.now()}`, messages: [{ role: 'user', content: q }], mode: 'chat', work: true }), 180_000);
      logEvent('info', `kb self-test "${q}" → ${String(r.text || r.status).replace(/\s+/g, ' ').slice(0, 380)}`);
    }
  }
}
setTimeout(() => { void kbTick(true); }, 4 * 60_000).unref();
setInterval(() => { void kbTick(false); }, 10 * 60_000).unref();

// 0.9.0: one-time live test of Work mode with tools (answers in the events)
setTimeout(async () => {
  if (setting('agent_selftest_090b', '')) return;
  import('./db.js').then(({ setSetting }) => setSetting('agent_selftest_090b', String(Date.now())));
  for (const q of ['check Xstream music logs', 'what Xstream Live version am I on']) {
    const r = await waitJob(createChatJob({ chatId: `bench-agent-${Date.now()}`, messages: [{ role: 'user', content: q }], mode: 'chat', work: true }), 300_000);
    logEvent('info', `agent self-test "${q}" [${String(r.model || '').slice(0, 60)}] → ${String(r.text || r.status).replace(/\s+/g, ' ').slice(0, 420)}`);
  }
}, 3 * 60_000).unref();

// 0.9.1: the versions card from GitHub for every repo of the owner, every 30 minutes
async function versionsCard() {
  try {
    const t = await liveVersions(true);
    run("INSERT INTO app_kb (topic, card, src_hash, updated_at) VALUES ('versions', ?, '', ?) ON CONFLICT(topic) DO UPDATE SET card = excluded.card, updated_at = excluded.updated_at", `## ${t}`, Date.now());
  } catch (e) { logEvent('warn', `versions card: ${e.message}`); }
}
setTimeout(() => { void versionsCard(); }, 60_000).unref();
setInterval(() => { void versionsCard(); }, 30 * 60_000).unref();
setTimeout(async () => {
  if (setting('agent_selftest_091c', '')) return;
  import('./db.js').then(({ setSetting }) => setSetting('agent_selftest_091c', String(Date.now())));
  for (const q of ['which Xstream live version I\'m on?', 'what Xstream Live version am I on']) {
    const r = await waitJob(createChatJob({ chatId: `bench-agent-${Date.now()}`, messages: [{ role: 'user', content: q }], mode: 'chat', work: true }), 300_000);
    const t = String(r.text || r.status).replace(/\s+/g, ' '); const k = Math.max(0, t.search(/\d+\.\d+\.\d+/) - 80);
    logEvent('info', `agent self-test 0.9.1 "${q}" → …${t.slice(k, k + 260)}`);
  }
}, 4 * 60_000).unref();
