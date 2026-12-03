// Task inbox: the owner assigns work; free chat accounts (guest key) take one,
// do it themselves and submit the result; the owner collects on a schedule.
import { db, all, get, run, logEvent } from './db.js';
import { ring } from './notify.js';

db.exec(`
CREATE TABLE IF NOT EXISTS inbox (
  id INTEGER PRIMARY KEY,
  title TEXT NOT NULL,
  body TEXT NOT NULL,
  for_agent TEXT NOT NULL DEFAULT 'any',
  status TEXT NOT NULL DEFAULT 'open',
  taken_by TEXT, taken_at INTEGER DEFAULT 0,
  result TEXT, notes TEXT,
  created_at INTEGER NOT NULL, done_at INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS inbox_status ON inbox(status, id);
`);

const AGENTS = ['any', 'claude', 'chatgpt', 'lechat', 'gemini'];
const STALE_MS = 2 * 60 * 60 * 1000;
const MAX_BODY = 15000;
const MAX_RESULT = 60000;
const cut = (value, max) => String(value ?? '').trim().slice(0, max);

export function assignTask({ title, body, forAgent }) {
  const t = cut(title, 200);
  const b = cut(body, MAX_BODY);
  if (!t || !b) return 'title and body are required';
  const fa = AGENTS.includes(forAgent) ? forAgent : 'any';
  const res = run('INSERT INTO inbox (title, body, for_agent, created_at) VALUES (?, ?, ?, ?)', t, b, fa, Date.now());
  return `inbox #${Number(res.lastInsertRowid)} open (for ${fa})`;
}

function taskText(item) {
  return `inbox #${item.id}: ${item.title}\n---\n${item.body}\n---\nDo this task yourself, then call submit_result with id ${item.id}. Due within 2 hours.`;
}

export function takeTask({ agent, kind }) {
  const ag = cut(agent, 60);
  if (!ag) return 'agent name required';
  const k = AGENTS.includes(kind) ? kind : 'any';
  const now = Date.now();
  run("UPDATE inbox SET status = 'open', taken_by = NULL, taken_at = 0 WHERE status = 'taken' AND taken_at < ?", now - STALE_MS);
  const held = get("SELECT * FROM inbox WHERE status = 'taken' AND taken_by = ? ORDER BY id LIMIT 1", ag);
  if (held) return taskText(held);
  const item = db.prepare(
    `UPDATE inbox SET status = 'taken', taken_by = ?, taken_at = ?
      WHERE id = (SELECT id FROM inbox WHERE status = 'open' AND for_agent IN ('any', ?) ORDER BY id LIMIT 1)
      RETURNING *`,
  ).get(ag, now, k);
  if (!item) return 'inbox empty';
  logEvent('info', `inbox #${item.id} taken by ${ag}`);
  return taskText(item);
}

export function submitResult({ id, agent, result, notes }) {
  const item = get('SELECT * FROM inbox WHERE id = ?', Number(id));
  if (!item) return `inbox #${id} not found`;
  if (item.status !== 'taken') return `inbox #${id} is ${item.status}, not taken`;
  const ag = cut(agent, 60) || 'unknown';
  const text = cut(result, MAX_RESULT);
  if (!text) return 'result is empty';
  let note = cut(notes, 2000);
  if (item.taken_by && item.taken_by !== ag) note = `${note ? `${note} · ` : ''}submitted by ${ag}`;
  run("UPDATE inbox SET status = 'done', result = ?, notes = ?, done_at = ? WHERE id = ?", text, note || null, Date.now(), item.id);
  logEvent('info', `inbox #${item.id} done by ${ag}`);
  ring('Xcoder inbox', `#${item.id} done: ${item.title}`).catch(() => {});
  return `inbox #${item.id} saved (${text.length} chars)`;
}

export function collectResults({ maxChars = 12000 } = {}) {
  const rows = all("SELECT * FROM inbox WHERE status = 'done' ORDER BY id ASC");
  if (!rows.length) return 'no new results';
  let out = '';
  let used = 0;
  for (const row of rows) {
    const block = `## inbox #${row.id} · ${row.title} · by ${row.taken_by || '-'}\n${row.notes ? `notes: ${row.notes}\n` : ''}${row.result}\n\n`;
    if (out.length + block.length <= maxChars) {
      out += block;
      used += 1;
      run("UPDATE inbox SET status = 'collected' WHERE id = ?", row.id);
      continue;
    }
    if (!out) {
      // First item alone is too long: show the start, keep it 'done'.
      out = `${block.slice(0, Math.max(0, maxChars - 60))}\n[clipped: read inbox_result id ${row.id}]\n\n`;
    }
    break;
  }
  const left = rows.length - used;
  return `${out}${left ? `(${left} more waiting)` : ''}`.trim();
}

export function inboxResult({ id, offset = 0, maxChars = 12000 } = {}) {
  const row = get('SELECT * FROM inbox WHERE id = ?', Number(id));
  if (!row) return `inbox #${id} not found`;
  if (!row.result) return `inbox #${row.id} is ${row.status}, no result yet`;
  const start = Math.max(Number(offset) || 0, 0);
  const size = Math.min(Math.max(Number(maxChars) || 12000, 200), 12000);
  const text = String(row.result);
  const slice = text.slice(start, start + size);
  if (row.status === 'done' && start + size >= text.length) run("UPDATE inbox SET status = 'collected' WHERE id = ?", row.id);
  return `${slice}${start + size < text.length ? `\n[more: offset=${start + size}]` : ''}`;
}

export function inboxStatus() {
  const counts = get(`SELECT
    SUM(status = 'open') AS o, SUM(status = 'taken') AS t, SUM(status = 'done') AS d FROM inbox`) || {};
  const rows = all('SELECT id, status, for_agent, taken_by, title FROM inbox ORDER BY id DESC LIMIT 15');
  const lines = rows.map((r) => `#${r.id} ${r.status} ${r.for_agent} · ${r.taken_by || '-'} · ${String(r.title).slice(0, 60)}`);
  return [`open ${counts.o || 0} · taken ${counts.t || 0} · done ${counts.d || 0}`, ...lines].join('\n');
}

export function cancelTask({ id }) {
  const row = get('SELECT * FROM inbox WHERE id = ?', Number(id));
  if (!row) return `inbox #${id} not found`;
  if (!['open', 'taken'].includes(row.status)) return `inbox #${row.id} is ${row.status}`;
  run("UPDATE inbox SET status = 'cancelled' WHERE id = ?", row.id);
  return `inbox #${row.id} cancelled`;
}
