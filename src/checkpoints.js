// Job checkpoints: partial output survives a limit/check so another account can
// continue the same answer. Rows hold text deltas in seq order; the route that
// owns the job flushes every few seconds and on error/abort.

import { all, get, run } from './db.js';

export function appendProgress({ jobId, provider, alias, text }) {
  const chunk = String(text || '');
  if (!chunk) return;
  const seq = Number(get('SELECT COALESCE(MAX(seq), 0) AS s FROM checkpoints WHERE job_id = ?', Number(jobId)).s) + 1;
  run(
    'INSERT INTO checkpoints (job_id, seq, provider, alias, text, at) VALUES (?, ?, ?, ?, ?, ?)',
    Number(jobId), seq, provider || null, alias || null, chunk, Date.now(),
  );
}

/** Remote workers send the full text so far: replace that worker's rows. */
export function snapshotProgress({ jobId, provider, alias, text }) {
  if (alias) run('DELETE FROM checkpoints WHERE job_id = ? AND alias = ?', Number(jobId), String(alias));
  appendProgress({ jobId, provider, alias, text });
}

export function partialText(jobId, uptoId = Number.MAX_SAFE_INTEGER) {
  return all(
    'SELECT text FROM checkpoints WHERE job_id = ? AND id <= ? ORDER BY seq ASC, id ASC',
    Number(jobId), Number(uptoId),
  ).map((row) => row.text).join('');
}

export function lastCheckpointId(jobId) {
  return Number(get('SELECT COALESCE(MAX(id), 0) AS m FROM checkpoints WHERE job_id = ?', Number(jobId)).m);
}

export function aliasesFor(jobId) {
  return all(
    'SELECT DISTINCT alias FROM checkpoints WHERE job_id = ? AND alias IS NOT NULL',
    Number(jobId),
  ).map((row) => row.alias);
}

export function clearCheckpoints(jobId) {
  run('DELETE FROM checkpoints WHERE job_id = ?', Number(jobId));
}

export const PARTIAL_HEADER = '--- PARTIAL WORK ALREADY DONE (by another worker, keep it, do not repeat it) ---';
export const PARTIAL_FOOTER = '--- END PARTIAL ---';
export const PARTIAL_INSTRUCTION = 'Continue exactly from where the partial work stops. Output only the continuation.';

/** Prompt for a retry: original + the tail of whatever was already produced. */
export function promptWithPartial(job) {
  const partial = partialText(job.id).slice(-12000);
  if (!partial.trim()) return job.prompt;
  return [
    job.prompt,
    '',
    PARTIAL_HEADER,
    partial,
    PARTIAL_FOOTER,
    PARTIAL_INSTRUCTION,
  ].join('\n');
}

/**
 * Collects streamed text and writes it to checkpoints at most every `everyMs`,
 * plus on flush() (router calls it on success, error and abort).
 */
export function makeProgressWriter({ jobId, provider, alias, everyMs = 3000 }) {
  let seen = '';
  let pending = '';
  let timer = null;

  const flush = () => {
    if (!pending) return;
    const text = pending;
    pending = '';
    try {
      appendProgress({ jobId, provider, alias, text });
    } catch {
      pending = text + pending;
    }
  };

  return {
    push(fullText) {
      const text = String(fullText || '');
      if (text.length <= seen.length) return;
      pending += text.slice(seen.length);
      seen = text;
      if (!timer) {
        timer = setInterval(flush, everyMs);
        timer.unref?.();
      }
    },
    flush() {
      if (timer) {
        clearInterval(timer);
        timer = null;
      }
      flush();
    },
    stop() {
      if (timer) {
        clearInterval(timer);
        timer = null;
      }
    },
    seen() {
      return seen;
    },
  };
}
