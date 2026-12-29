// Pipeline: write -> review -> supervise (80/20), plus plan -> subtasks and
// assemble for the acting manager. One task owns its stage jobs.

import { all, get, run, logEvent } from './db.js';
import { recordPlate } from './plate.js';
import { stageTask } from './staging.js';
import { ring, postWebhook } from './notify.js';
import { etaMinutes, etaRemaining } from './scale.js';
import { verifyOutput } from './verify.js';
import { resolveFiles, filesBlock } from './files.js';

const MAX_FIX_ROUNDS = 2;

export const STAGE_SYSTEM = {
  write: 'You are a senior software engineer. Produce complete, working output. No placeholders.',
  review: 'You are a strict reviewer. Find real bugs, missing parts and unsafe assumptions. Return the full corrected version. No placeholders.',
  supervise: 'You are the final supervisor. Return the full, final, working version. No placeholders.',
  plan: 'You are the acting manager. Decompose the request into at most 8 independent subtasks. Return ONLY a JSON array of objects with "title" and "instructions". No prose, no code fences.',
  assemble: 'You are the acting manager. Merge the sub-results into one coherent final answer. Keep every detail that matters. Return one combined set of `// file:` / `// edit:` blocks (no duplicate paths), then `SUMMARY:` with max 5 short bullets and `OPEN:` lines for anything still open.',
  fix: 'You are the acting manager. A verification step found problems in the merged answer. Fix exactly those problems. Return the FULL corrected version with `// file:` / `// edit:` blocks, then `SUMMARY:` and `OPEN:`. No prose outside the blocks.',
};

// Fast mode stops after the review, so that stage must report the summary itself.
const FAST_REVIEW_TAIL = 'Find bugs and missing parts. Return the FULL corrected version, then a line `SUMMARY:` with max 5 short bullets and `OPEN:` lines for anything still open.';
const FULL_REVIEW_TAIL = 'Find bugs and missing parts. Return the FULL corrected version, then a line `REVIEW NOTES:` with max 5 bullets.';

export function taskMode(task) {
  const m = String(task?.mode || 'fast');
  return m === 'full' || m === 'ask' ? m : 'fast';
}

function updateTask(id, fields) {
  const keys = Object.keys(fields);
  if (!keys.length) return;
  const sets = keys.map((key) => `${key} = ?`).join(', ');
  run(`UPDATE tasks SET ${sets}, updated_at = ? WHERE id = ?`, ...keys.map((key) => fields[key]), Date.now(), Number(id));
}

const listText = (list) => (Array.isArray(list) ? (list.length ? JSON.stringify(list) : null) : list || null);

function insertJob({ taskId, parentId = null, stage, title, prompt, avoid = [], sub = 0, workers = null, reviewers = null }) {
  const now = Date.now();
  const res = run(
    `INSERT INTO jobs (task_id, parent_id, stage, title, prompt, status, avoid_providers, sub, workers, reviewers, created_at, updated_at)
     VALUES (?, ?, ?, ?, ?, 'queued', ?, ?, ?, ?, ?, ?)`,
    Number(taskId),
    parentId === null ? null : Number(parentId),
    String(stage),
    String(title).slice(0, 200),
    String(prompt),
    JSON.stringify(avoid.filter(Boolean)),
    Number(sub) || 0,
    listText(workers),
    listText(reviewers),
    now,
    now,
  );
  return Number(res.lastInsertRowid);
}

function existingStage(taskId, stage, sub = 0) {
  return get(
    'SELECT * FROM jobs WHERE task_id = ? AND stage = ? AND sub = ? ORDER BY id DESC LIMIT 1',
    Number(taskId), String(stage), Number(sub) || 0,
  );
}

/**
 * Insert a task and its first job (plan or write). mode: 'fast' (default) or 'full'.
 * options: { assistant, run_tests, batch, items, workers, reviewers } — workers / reviewers
 * are the manager's lists (choice.js), kept on the job; items skip AI planning and
 * become subtasks directly (swarm batches).
 */
export function createTask(title, instructions, plan = false, files = [], mode = 'fast', options = {}) {
  const now = Date.now();
  const cleanTitle = String(title || '').trim().slice(0, 200) || 'untitled';
  const cleanInstructions = String(instructions || '');
  const cleanMode = ['full', 'ask'].includes(String(mode)) ? String(mode) : 'fast';
  const fileList = Array.isArray(files) ? files.filter((item) => typeof item === 'string').slice(0, 12) : [];
  const items = Array.isArray(options.items)
    ? options.items
      .filter((item) => item && item.instructions)
      .slice(0, 40)
      .map((item, index) => ({
        title: String(item.title || `item ${index + 1}`).slice(0, 120),
        instructions: String(item.instructions).slice(0, 6000),
        files: Array.isArray(item.files) ? item.files.filter((entry) => typeof entry === 'string').slice(0, 12) : [],
        workers: item.workers,
        reviewers: item.reviewers,
      }))
    : null;
  const planned = Boolean(plan) || Boolean(items?.length);
  // The assistant stage (assemble -> verify -> fix) is on for planned work.
  const assistant = planned && (options.assistant === undefined ? true : Boolean(options.assistant));
  const runTests = Boolean(options.run_tests);
  const eta = etaMinutes({ mode: cleanMode, assistant });
  const res = run(
    `INSERT INTO tasks (title, instructions, status, plan, subtasks, files, mode, assistant, run_tests, batch, verified, eta_min, created_at, updated_at)
     VALUES (?, ?, 'working', ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?)`,
    cleanTitle, cleanInstructions, planned ? 1 : 0, items ? items.length : 0, JSON.stringify(fileList), cleanMode,
    assistant ? 1 : 0, runTests ? 1 : 0, options.batch ? 1 : 0, eta, now, now,
  );
  const taskId = Number(res.lastInsertRowid);

  if (items) {
    const ids = items.map((item, index) => {
      const picked = resolveFiles(item.files);
      const block = filesBlock(picked.files);
      const prompt = `${item.instructions}${block ? `\n\n${block}` : ''}\n\n--- SUBTASK ${index + 1} OF ${items.length} (context) ---\n${cleanInstructions}`;
      return insertJob({ taskId, stage: 'write', title: item.title, prompt, sub: index + 1, workers: item.workers, reviewers: item.reviewers });
    });
    logEvent('info', `task #${taskId} queued (batch of ${items.length}, ${cleanMode} mode, eta ~${eta}m)`);
    return { taskId, jobId: ids[0] };
  }

  const lists = { workers: options.workers, reviewers: options.reviewers };
  const jobId = planned
    ? insertJob({
        taskId,
        stage: 'plan',
        title: cleanTitle,
        prompt: `${cleanInstructions}\n\nReturn ONLY a JSON array of at most 8 objects: [{"title": "...", "instructions": "..."}]. No prose, no code fences.`,
        ...lists,
      })
    : insertJob({ taskId, stage: 'write', title: cleanTitle, prompt: cleanInstructions, ...lists });

  logEvent('info', `task #${taskId} queued (${planned ? 'plan' : 'write'} job #${jobId}, ${cleanMode} mode${assistant ? ', assistant' : ''})`);
  return { taskId, jobId };
}

function extractSection(text, name) {
  const re = new RegExp(`(?:^|\\n)\\s*${name}\\s*:\\s*([\\s\\S]*)$`, 'i');
  const match = String(text || '').match(re);
  return match ? match[1].trim() : '';
}

function parsePlan(text) {
  let body = String(text || '').trim();
  const fenced = body.match(/```(?:json)?\s*([\s\S]*?)```/i);
  if (fenced) body = fenced[1].trim();
  const start = body.indexOf('[');
  const end = body.lastIndexOf(']');
  if (start >= 0 && end > start) body = body.slice(start, end + 1);
  let parsed;
  try {
    parsed = JSON.parse(body);
  } catch {
    return null;
  }
  if (!Array.isArray(parsed)) return null;
  const items = parsed
    .filter((item) => item && typeof item === 'object' && item.instructions)
    .slice(0, 8)
    .map((item, index) => ({
      title: String(item.title || `subtask ${index + 1}`).slice(0, 120),
      instructions: String(item.instructions).slice(0, 4000),
    }));
  return items.length ? items : null;
}

function contributorsFor(taskId) {
  const fromJobs = all(
    `SELECT DISTINCT a.alias AS alias
       FROM jobs j JOIN accounts a ON a.id = j.account_id
      WHERE j.task_id = ? AND j.status = 'done'`,
    taskId,
  ).map((row) => row.alias);
  const fromCheckpoints = all(
    `SELECT DISTINCT c.alias AS alias
       FROM checkpoints c JOIN jobs j ON j.id = c.job_id
      WHERE j.task_id = ? AND c.alias IS NOT NULL`,
    taskId,
  ).map((row) => row.alias);
  return [...new Set([...fromJobs, ...fromCheckpoints].filter(Boolean))];
}

function notifyReady(task, verified, summary) {
  if (!Number(task.assistant) && !Number(task.batch)) return;
  const clean = String(summary || '').replace(/\s+/g, ' ').trim().slice(0, 140);
  void ring(`READY #${task.id}`, `#${task.id} verified ${verified ? 'yes' : 'no'} · ${clean}`, true);
  void postWebhook({ id: task.id, status: 'ready', verified, summary: clean });
}

function notifyFailed(task, reason) {
  if (!Number(task.assistant) && !Number(task.batch)) return;
  const clean = String(reason || '').replace(/\s+/g, ' ').trim().slice(0, 140);
  void ring(`FAILED #${task.id}`, `#${task.id} failed · ${clean}`, true);
  void postWebhook({ id: task.id, status: 'failed', verified: false, summary: clean });
}

function finalizeTask(task, final, { verified = false, testTail = '', noStage = false } = {}) {
  const finalText = String(final || '');
  const summary = (extractSection(finalText, 'SUMMARY') || finalText.slice(0, 400)).slice(0, 800);
  const contributors = contributorsFor(task.id);
  updateTask(task.id, {
    status: 'ready',
    final: finalText,
    summary,
    contributors: JSON.stringify(contributors),
    verified: verified ? 1 : 0,
  });
  const plate = recordPlate({ taskId: task.id, final: finalText, summary, verified, testTail });
  // `// file: <path>` blocks never go live here: they wait in data/staging.
  const staged = noStage ? { staged: 0 } : stageTask(task.id, finalText);
  logEvent(
    'info',
    `task #${task.id} ready${task.plan ? ' (planned)' : ''} (${finalText.length} chars, ${contributors.length} accounts, ${plate.files.length} files${staged.staged ? `, ${staged.staged} staged` : ''}${Number(task.assistant) ? `, verified ${verified ? 'yes' : 'no'}` : ''})`,
  );
  notifyReady(task, verified, summary);
}

/**
 * Assistant stage: verify the merged answer (node --check / npm test), send
 * failures back as one fix job (max 2 rounds), then stage and mark ready.
 */
async function assistantFinish(task, finalText) {
  const rounds = Number(all("SELECT COUNT(*) AS c FROM jobs WHERE task_id = ? AND stage = 'fix'", task.id)[0]?.c || 0);
  let result;
  try {
    result = await verifyOutput(task, finalText);
  } catch (err) {
    result = { ok: false, errors: `verification crashed: ${err.message}`, tail: '', refused: [] };
  }

  if (result.ok || rounds >= MAX_FIX_ROUNDS) {
    if (!result.ok) logEvent('warn', `task #${task.id}: verification still failing after ${rounds} fix round(s)`);
    finalizeTask(task, finalText, { verified: result.ok, testTail: result.tail || '' });
    return;
  }

  const refused = (result.refused || []).map((entry) => `${entry.path} (${entry.reason})`).join('; ');
  const errors = [result.errors || '', refused ? `refused blocks: ${refused}` : ''].filter(Boolean).join('\n\n');
  const id = insertJob({
    taskId: task.id,
    stage: 'fix',
    title: task.title,
    prompt: `${task.instructions}\n\n--- VERIFY ERRORS ---\n${errors.slice(0, 4000)}\n\nFix exactly these problems. Return the FULL corrected version with \`// file:\` / \`// edit:\` blocks, then \`SUMMARY:\` and \`OPEN:\`.`,
  });
  logEvent('warn', `task #${task.id}: verification failed -> fix job #${id} queued (round ${rounds + 1}/${MAX_FIX_ROUNDS})`);
}

/** One parent task, items as parallel subtasks, then the assistant stage. */
export function createBatch(title, items, options = {}) {
  const clean = (Array.isArray(items) ? items : []).filter((item) => item && item.instructions);
  if (!clean.length) return null;
  const instructions = `Batch: ${clean.map((item, index) => `${index + 1}. ${String(item.title || `item ${index + 1}`)}`).join('; ')}`;
  return createTask(String(title || 'batch'), instructions, true, [], 'fast', {
    items: clean,
    batch: true,
    assistant: true,
    run_tests: Boolean(options.run_tests),
  });
}

function handlePlan(task, job) {
  const items = parsePlan(job.result);
  if (!items) {
    updateTask(task.id, { status: 'failed', summary: 'plan stage did not return a JSON subtask list' });
    logEvent('error', `task #${task.id} failed: unparseable plan`);
    return;
  }
  updateTask(task.id, { subtasks: items.length });
  items.forEach((item, index) => {
    const prompt = `${item.instructions}\n\n--- SUBTASK ${index + 1} OF ${items.length} (context) ---\n${task.instructions}`;
    const jobId = insertJob({
      taskId: task.id,
      stage: 'write',
      title: item.title,
      prompt,
      sub: index + 1,
      workers: job.workers,
      reviewers: job.reviewers,
    });
    logEvent('info', `task #${task.id}: subtask ${index + 1}/${items.length} "${item.title}" -> write job #${jobId}`);
  });
}

function handleWrite(task, job) {
  const sub = Number(job.sub || 0);
  // Ask mode: one write stage, no review, never staged (questions, research, summaries).
  if (taskMode(task) === 'ask' && !Number(task.plan)) { finalizeTask(task, job.result, { noStage: true }); return; }
  if (existingStage(task.id, 'review', sub)) return;
  const tail = taskMode(task) === 'fast' ? FAST_REVIEW_TAIL : FULL_REVIEW_TAIL;
  const prompt = `${job.prompt}\n\n--- WORK TO REVIEW ---\n${job.result}\n\n${tail}`;
  const id = insertJob({
    taskId: task.id,
    parentId: job.id,
    stage: 'review',
    title: job.title,
    prompt,
    avoid: [job.provider],
    sub,
    reviewers: job.reviewers,
  });
  logEvent('info', `task #${task.id}${sub ? ` sub ${sub}` : ''}: review job #${id} queued (avoiding ${job.provider || 'nobody'})`);
}

function handleReview(task, job) {
  const sub = Number(job.sub || 0);
  // Fast mode: the review is the last stage. Planned tasks still assemble.
  if (taskMode(task) === 'fast') {
    if (task.plan) maybeAssemble(task, 'review');
    else finalizeTask(task, job.result);
    return;
  }
  if (existingStage(task.id, 'supervise', sub)) return;
  const writeJob = job.parent_id ? get('SELECT * FROM jobs WHERE id = ?', Number(job.parent_id)) : null;
  const avoid = [...new Set([job.provider, writeJob?.provider].filter(Boolean))];
  const base = writeJob?.prompt || task.instructions;
  const prompt = `${base}\n\n--- CORRECTED WORK ---\n${job.result}\n\nFinal check. Return the FULL final version, then a line \`SUMMARY:\` with max 5 short bullets of what was done and any open risk.`;
  const id = insertJob({
    taskId: task.id,
    parentId: writeJob ? writeJob.id : job.id,
    stage: 'supervise',
    title: job.title,
    prompt,
    avoid,
    sub,
  });
  logEvent('info', `task #${task.id}${sub ? ` sub ${sub}` : ''}: supervise job #${id} queued (avoiding ${avoid.join(', ') || 'nobody'})`);
}

function handleSupervise(task, job) {
  if (!task.plan) {
    finalizeTask(task, job.result);
    return;
  }
  maybeAssemble(task, 'supervise');
}

/** Queue the assemble job once every subtask finished its last stage. */
function maybeAssemble(task, stage) {
  if (existingStage(task.id, 'assemble', 0)) return;

  const total = Number(task.subtasks || 0);
  const done = all(
    `SELECT * FROM jobs WHERE task_id = ? AND stage = ? AND status = 'done' ORDER BY sub ASC, id ASC`,
    task.id, String(stage),
  );
  const pending = get(
    "SELECT 1 AS x FROM jobs WHERE task_id = ? AND stage = ? AND status IN ('queued', 'running')",
    task.id, String(stage),
  );
  if (pending || done.length < total) {
    logEvent('info', `task #${task.id}: ${done.length}/${total} subtasks ${stage}, waiting`);
    return;
  }

  // Text-only batches (no item wrote a file block): join the items as they are.
  // An AI assemble step here used to invent app code for non-code work.
  if (Number(task.batch)) {
    const writes = all("SELECT sub, title, result FROM jobs WHERE task_id = ? AND stage = 'write' AND status = 'done' ORDER BY sub ASC, id ASC", task.id);
    const latest = new Map(writes.map((w) => [w.sub, w]));
    const texts = [...latest.values()];
    if (texts.length && !texts.some((w) => /^\s*\/\/\s*(file|edit):/m.test(String(w.result || '')))) {
      const joined = texts.map((w) => `## ${w.title}\n\n${String(w.result || '').trim()}`).join('\n\n');
      logEvent('info', `task #${task.id}: text batch, joined ${texts.length} items without assemble`);
      finalizeTask(task, joined);
      return;
    }
  }

  const header = Number(task.batch)
    ? '--- BATCH ITEMS / SUBTASK RESULTS (swarm) ---'
    : '--- BATCH ITEMS / SUBTASK RESULTS ---';
  const prompt = `${task.instructions}\n\n${header}\n${done
    .map((entry, index) => `### ${index + 1}. ${entry.title}\n${entry.result}`)
    .join('\n\n')}\n\nMerge these into ONE final answer. Return a single combined set of \`// file:\` / \`// edit:\` blocks (each path once), then \`SUMMARY:\` with max 5 short bullets and \`OPEN:\` lines.`;
  const id = insertJob({
    taskId: task.id,
    stage: 'assemble',
    title: task.title,
    prompt,
  });
  logEvent('info', `task #${task.id}: assemble job #${id} queued`);
}

/** Router calls this when a stage job finishes. Idempotent per stage/sub. */
export async function onStageDone(job) {
  const taskId = Number(job.task_id || 0);
  if (!taskId) return;
  const task = get('SELECT * FROM tasks WHERE id = ?', taskId);
  if (!task) return;

  if (job.stage === 'plan') return handlePlan(task, job);
  if (job.stage === 'write') return handleWrite(task, job);
  if (job.stage === 'review') return handleReview(task, job);
  if (job.stage === 'supervise') return handleSupervise(task, job);
  if (job.stage === 'fix') return assistantFinish(task, job.result);
  if (job.stage === 'assemble') {
    if (Number(task.assistant)) return assistantFinish(task, job.result);
    finalizeTask(task, job.result);
  }
}

/** Keep the files of every finished write stage in staging, so a later failing check never loses the work (task #72). */
function keepWrittenWork(task) {
  try {
    const writes = all("SELECT sub, result FROM jobs WHERE task_id = ? AND stage = 'write' AND status = 'done' ORDER BY sub ASC, id ASC", task.id);
    const latest = new Map(writes.map((w) => [w.sub, w]));
    const text = [...latest.values()].map((w) => String(w.result || '')).filter((t) => /^\s*\/\/\s*(file|edit):/m.test(t)).join('\n\n');
    if (!text) return 0;
    const out = stageTask(task.id, text);
    if (out.staged) logEvent('info', `task #${task.id}: kept ${out.staged} staged file(s) from finished write stages`);
    return out.staged || 0;
  } catch (err) {
    logEvent('warn', `task #${task.id}: could not keep written work: ${err.message}`);
    return 0;
  }
}

/** Router calls this when a stage job hits MAX_ATTEMPTS. */
export async function failTaskForJob(job) {
  const taskId = Number(job?.task_id || 0);
  if (!taskId) return;
  const task = get('SELECT * FROM tasks WHERE id = ?', taskId);
  if (!task || task.status !== 'working') return;
  // 0.4: a check stage (review / supervise / fix) that failed on every model in its role never sinks the task:
  // the earlier stage's work goes on as if the check passed, marked as unchecked.
  const sub = Number(job.sub || 0);
  let carry = null;
  if (job.stage === 'review') carry = get("SELECT result FROM jobs WHERE task_id = ? AND stage = 'write' AND sub = ? AND status = 'done' ORDER BY id DESC LIMIT 1", taskId, sub);
  else if (job.stage === 'supervise') carry = get("SELECT result FROM jobs WHERE task_id = ? AND stage = 'review' AND sub = ? AND status = 'done' ORDER BY id DESC LIMIT 1", taskId, sub)
    || get("SELECT result FROM jobs WHERE task_id = ? AND stage = 'write' AND sub = ? AND status = 'done' ORDER BY id DESC LIMIT 1", taskId, sub);
  else if (job.stage === 'fix') carry = get("SELECT result FROM jobs WHERE task_id = ? AND stage IN ('fix', 'assemble') AND status = 'done' ORDER BY id DESC LIMIT 1", taskId);
  if (carry?.result) {
    const note = `${job.stage} failed on every model (${String(job.error || 'unknown error').slice(0, 120)}) -> kept the earlier work, unchecked`;
    run("UPDATE jobs SET status = 'done', result = ?, error = ?, updated_at = ? WHERE id = ?", carry.result, note.slice(0, 400), Date.now(), Number(job.id));
    logEvent('warn', `task #${taskId}${sub ? ` sub ${sub}` : ''}: ${note}`);
    if (job.stage === 'fix') { finalizeTask(task, carry.result, { verified: false }); return; }
    const fresh = get('SELECT * FROM jobs WHERE id = ?', Number(job.id));
    await onStageDone(fresh || { ...job, result: carry.result, status: 'done' });
    return;
  }
  keepWrittenWork(task);
  const reason = `${job.stage || 'stage'} failed: ${String(job.error || 'unknown error').slice(0, 200)}`;
  updateTask(taskId, { status: 'failed', summary: reason });
  logEvent('error', `task #${taskId} failed (${reason})`);
  notifyFailed(task, reason);
}

/** One-line batch progress for MCP and the dashboard. */
export function batchStatus(taskId) {
  const task = get('SELECT * FROM tasks WHERE id = ?', Number(taskId));
  if (!task) return null;
  const total = Number(task.subtasks || 0);
  const writes = all("SELECT status FROM jobs WHERE task_id = ? AND stage = 'write'", task.id);
  const done = writes.filter((job) => job.status === 'done').length;
  const failed = Number(all("SELECT COUNT(*) AS c FROM jobs WHERE task_id = ? AND status = 'failed'", task.id)[0]?.c || 0);
  const eta = Number(task.eta_min || 0);
  const left = task.status === 'working' ? etaRemaining(task) : null;
  const batches = Number(task.batch) ? `batch #${task.id}` : `task #${task.id}`;
  return `${batches} ${done}/${total} done${failed ? ` · ${failed} failed` : ''} · ${task.status}`
    + `${left ? ` · eta ~${left}m` : eta && task.status === 'working' ? ` · eta ~${eta}m` : ''}`;
}

/** Minutes until the expected finish, so the manager sets one timer. */
export function batchWaitHint(taskId) {
  const task = get('SELECT * FROM tasks WHERE id = ?', Number(taskId));
  if (!task) return null;
  if (task.status !== 'working') return { minutes: 0, text: `${task.status}: no wait needed` };
  const minutes = etaRemaining(task) || Number(task.eta_min || 1);
  return { minutes, text: `wait ~${minutes} min then check batch #${task.id}` };
}

/** Re-run a task from its first stage (plan or write), optionally with a note. */
export function retryTask(taskId, note = '') {
  const task = get('SELECT * FROM tasks WHERE id = ?', Number(taskId));
  if (!task) return null;
  const first = get(
    "SELECT * FROM jobs WHERE task_id = ? AND stage IN ('plan', 'write') ORDER BY id ASC LIMIT 1",
    task.id,
  );
  if (!first) return null;

  run('DELETE FROM checkpoints WHERE job_id IN (SELECT id FROM jobs WHERE task_id = ?)', task.id);
  run('DELETE FROM jobs WHERE task_id = ? AND id <> ?', task.id, first.id);

  const extra = String(note || '').trim();
  const revision = extra ? `\n\nRevision note from manager: ${extra}` : '';
  const prompt = first.stage === 'plan'
    ? `${task.instructions}${revision}\n\nReturn ONLY a JSON array of at most 8 objects: [{"title": "...", "instructions": "..."}]. No prose, no code fences.`
    : `${task.instructions}${revision}`;

  run(
    `UPDATE jobs
        SET status = 'queued', prompt = ?, result = NULL, error = NULL, attempts = 0,
            provider = NULL, account_id = NULL, model = NULL, ckpt_start = 0,
            avoid_providers = '[]', sub = 0, route_log = NULL, updated_at = ?
      WHERE id = ?`,
    prompt, Date.now(), first.id,
  );
  updateTask(task.id, {
    status: 'working', summary: null, final: null, contributors: null, subtasks: 0,
  });
  logEvent('info', `task #${task.id} retry requested`);
  return first.id;
}
