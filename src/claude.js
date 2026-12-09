// Claude (backup) handoffs, Xcoder AI 0.5. The owner's free Claude account runs in the app's own browser screen.
// The hub only writes the message (a short summary + "use the Xcoder connector") and watches its own task list.
// The owner reads and presses send; nothing here reads or drives claude.ai. Claude's work arrives through the
// connector as hub tasks, and their results go to the plate.
//  waiting  → a new hub task appears after the handoff → active → all those tasks finish → results
//  waiting  → nothing for 5 minutes, or the owner marks "limit reached" → handed (a planned task for the next Manager)

import crypto from 'node:crypto';
import { all, get, run, db, logEvent } from './db.js';
import { createTask } from './pipeline.js';
import { quickAsk } from './router.js';
import { workContext } from './context.js';

db.exec(`CREATE TABLE IF NOT EXISTS app_claude (id TEXT PRIMARY KEY, chat_id TEXT, at INTEGER NOT NULL, status TEXT NOT NULL, summary TEXT,
  message TEXT, tasks TEXT DEFAULT '[]', handed_task INTEGER, updated_at INTEGER NOT NULL)`);

const WAIT_MS = 5 * 60_000;
export const RESULTS_MESSAGE = 'Check the plate and continue.';
const INSTRUCTION = 'Please act as my manager for this. Use the Xcoder connector: first call memory_read with name "handbook", then bank_read. '
  + 'Then plan the work and assign it as tasks through the hub\'s tools (submit_task or submit_batch), set one timer, and check the plate for results. '
  + 'Keep your replies short.';

function save(id, fields) {
  const keys = Object.keys(fields);
  run(`UPDATE app_claude SET ${keys.map((k) => `${k} = ?`).join(', ')}, updated_at = ? WHERE id = ?`, ...keys.map((k) => fields[k]), Date.now(), id);
}

export function handoffOut(h) {
  if (!h) return null;
  let tasks = []; try { tasks = JSON.parse(h.tasks || '[]'); } catch { tasks = []; }
  return { id: h.id, chatId: h.chat_id, at: h.at, status: h.status, message: h.message, summary: h.summary, tasks,
    handedTask: h.handed_task || null, resultsMessage: RESULTS_MESSAGE, waitLeftMs: h.status === 'waiting' ? Math.max(0, h.at + WAIT_MS - Date.now()) : 0 };
}

export function currentHandoff() {
  return handoffOut(get("SELECT * FROM app_claude WHERE status IN ('waiting','active','results') ORDER BY at DESC LIMIT 1"));
}

/** A short summary of the idea, written by a hub model (falls back to the owner's own words). */
export async function createHandoff({ chatId, messages, note }) {
  const msgs = (Array.isArray(messages) ? messages : []).slice(-12).map((m) => `${m.role === 'assistant' ? 'ASSISTANT' : 'OWNER'}: ${String(m.content || '').slice(0, 3000)}`);
  const extra = String(note || '').trim();
  let summary = '';
  try {
    summary = await quickAsk(`${msgs.join('\n\n')}${extra ? `\n\nFOCUS: ${extra}` : ''}`,
      'Summarise the owner\'s idea from this conversation for a project manager, in at most 8 short lines: the goal, what is decided, what is open. '
      + 'Plain text, no preface. Never include keys, passwords, emails or real names.', { tiers: ['reviewer', 'worker', 'supervisor'], maxOut: 1200, timeoutMs: 60_000 });
  } catch { summary = ''; }
  if (!String(summary).trim()) summary = extra || msgs.filter((m) => m.startsWith('OWNER:')).slice(-1)[0]?.slice(7) || 'See the bank for the current work.';
  const message = `${String(summary).trim()}\n\n${INSTRUCTION}`;
  // One handoff at a time: an older open one is closed.
  run("UPDATE app_claude SET status = 'done', updated_at = ? WHERE status IN ('waiting','active','results')", Date.now());
  const id = crypto.randomBytes(8).toString('hex');
  run('INSERT INTO app_claude (id, chat_id, at, status, summary, message, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)',
    id, String(chatId || '').slice(0, 64), Date.now(), 'waiting', String(summary).slice(0, 4000), message.slice(0, 6000), Date.now());
  logEvent('info', `claude backup: handoff ${id} ready for the owner to send`);
  return handoffOut(get('SELECT * FROM app_claude WHERE id = ?', id));
}

/** The work goes to the next active Manager (the Manager role list) as a planned hub task. */
export function handOver(id, why) {
  const h = get('SELECT * FROM app_claude WHERE id = ?', id);
  if (!h || !['waiting', 'active'].includes(h.status)) return handoffOut(h);
  const instructions = `${workContext()}\n\n=== WORK HANDED OVER FROM CLAUDE (backup) ===\nReason: ${why}\n\n${h.summary || h.message}`;
  const { taskId } = createTask(`Manager: ${String(h.summary || 'handed-over work').replace(/\s+/g, ' ').slice(0, 70)}`, instructions, true, [], 'fast');
  save(id, { status: 'handed', handed_task: taskId });
  logEvent('warn', `claude backup: handoff ${id} ${why} → task #${taskId} for the next Manager`);
  return handoffOut(get('SELECT * FROM app_claude WHERE id = ?', id));
}

export function closeHandoff(id) { save(id, { status: 'done' }); }

function tick() {
  for (const h of all("SELECT * FROM app_claude WHERE status IN ('waiting','active')")) {
    const tasks = all('SELECT id, status FROM tasks WHERE created_at >= ? ORDER BY id ASC LIMIT 40', h.at);
    const plate = get('SELECT COUNT(*) AS c FROM plate WHERE at >= ?', h.at)?.c || 0;
    if (h.status === 'waiting') {
      if (tasks.length) { save(h.id, { status: 'active', tasks: JSON.stringify(tasks.map((t) => t.id)) }); logEvent('info', `claude backup: handoff ${h.id} picked up (${tasks.length} task(s))`); continue; }
      if (!plate && Date.now() - h.at > WAIT_MS) handOver(h.id, 'not acted on within 5 minutes');
      continue;
    }
    save(h.id, { tasks: JSON.stringify(tasks.map((t) => t.id)) });
    if (tasks.length && tasks.every((t) => t.status !== 'working')) {
      save(h.id, { status: 'results' });
      logEvent('info', `claude backup: results ready for handoff ${h.id}`);
    }
  }
}
setInterval(() => { try { tick(); } catch (e) { logEvent('warn', `claude backup tick: ${e.message}`); } }, 30_000).unref();
