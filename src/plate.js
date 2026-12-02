// The plate: what the manager picks up. One entry per finished task, with the
// summary, produced files (extracted from fenced blocks) and open questions.

import fs from 'node:fs';
import path from 'node:path';
import { OUT_DIR, all, get, run } from './db.js';

const FENCE = /```([^\n]*)\n([\s\S]*?)```/g;
const SAFE_FILE = /^[\w./-]+$/;

function safeRelative(name) {
  const normalized = path.normalize(String(name || '').replace(/^[/\\]+/, ''));
  if (!normalized || normalized.startsWith('..') || path.isAbsolute(normalized)) return null;
  if (!SAFE_FILE.test(normalized)) return null;
  return normalized;
}

/** Fenced blocks whose info string names a file, e.g. ```js src/app.js */
export function extractFiles(taskId, text) {
  const written = [];
  let match;
  FENCE.lastIndex = 0;
  while ((match = FENCE.exec(String(text || ''))) !== null) {
    const info = String(match[1] || '').trim();
    const body = match[2];
    if (!info) continue;
    const candidate = info
      .split(/\s+/)
      .map((token) => token.replace(/^["']|["']$/g, ''))
      .find((token) => /[/.]/.test(token) && !/^[a-z]+$/i.test(token));
    if (!candidate) continue;
    const rel = safeRelative(candidate);
    if (!rel) continue;
    try {
      const dest = path.join(OUT_DIR, String(taskId), rel);
      fs.mkdirSync(path.dirname(dest), { recursive: true });
      fs.writeFileSync(dest, body, 'utf8');
      if (!written.includes(rel)) written.push(rel);
    } catch {
      // a bad filename must never break the pipeline
    }
  }
  return written;
}

export function extractOpenQuestions(text) {
  const out = [];
  for (const line of String(text || '').split('\n')) {
    const match = line.match(/^\s*OPEN:\s*(.+)$/i);
    if (match) out.push(match[1].trim().slice(0, 200));
    if (out.length >= 5) break;
  }
  return out;
}

export function recordPlate({ taskId, final, summary, verified = false, testTail = '' }) {
  const files = extractFiles(taskId, final);
  const open = extractOpenQuestions(final);
  run(
    `INSERT INTO plate (task_id, at, summary, files_json, open_questions, collected, verified, test_tail)
     VALUES (?, ?, ?, ?, ?, 0, ?, ?)`,
    Number(taskId),
    Date.now(),
    String(summary || '').slice(0, 800),
    JSON.stringify(files),
    JSON.stringify(open),
    verified ? 1 : 0,
    String(testTail || '').slice(0, 2000),
  );
  return { files, open };
}

export function listPlate(limit = 20) {
  return all('SELECT * FROM plate ORDER BY id DESC LIMIT ?', limit).map((row) => ({
    ...row,
    files: safeJson(row.files_json),
    open_questions: safeJson(row.open_questions),
  }));
}

function safeJson(value) {
  try {
    const parsed = JSON.parse(value || '[]');
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

/** Uncollected plate entries, <= 1500 chars total; returned entries are marked collected. */
export function takePlate(budget = 1500) {
  const rows = all('SELECT * FROM plate WHERE collected = 0 ORDER BY id ASC');
  if (!rows.length) return { text: '', ids: [] };
  const blocks = [];
  const ids = [];
  let total = 0;
  for (const row of rows) {
    const files = safeJson(row.files_json);
    const open = safeJson(row.open_questions);
    const lines = [`#${row.task_id} ${String(row.summary || '').slice(0, 400)}`];
    lines.push(`verified: ${Number(row.verified) ? 'yes' : 'no'}`);
    if (row.test_tail) lines.push(`tests: ${tailLine(row.test_tail)}`);
    if (files.length) lines.push(`files: ${files.slice(0, 8).join(', ')}`);
    if (open.length) lines.push(`open: ${open.join(' | ')}`);
    const block = lines.join('\n');
    if (total + block.length + 1 > budget) break;
    blocks.push(block);
    ids.push(row.id);
    total += block.length + 1;
  }
  if (!ids.length) return { text: '', ids: [] };
  for (const id of ids) run('UPDATE plate SET collected = 1 WHERE id = ?', id);
  return { text: blocks.join('\n\n'), ids };
}

function tailLine(text) {
  const lines = String(text || '').trim().split('\n').filter(Boolean);
  return lines.slice(-3).join(' | ').slice(0, 200);
}

export function plateForTask(taskId) {
  return get('SELECT * FROM plate WHERE task_id = ? ORDER BY id DESC LIMIT 1', Number(taskId));
}
