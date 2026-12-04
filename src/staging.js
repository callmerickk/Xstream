// Staged updates: a finished task's `// file: <path>` blocks never touch live
// files directly. They land in data/staging/<taskId>/, get a diff, and only the
// MCP tools apply_update/rollback can write them (with backups + node --check).

import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { spawnSync } from 'node:child_process';
import { DATA_DIR, get, logEvent } from './db.js';
import { PROJECT_ROOT, projectPath } from './files.js';

export const STAGING_DIR = path.join(DATA_DIR, 'staging');
export const BACKUP_DIR = path.join(DATA_DIR, 'backups');
const DIFF_CAP = 400;
const MAX_DIFF_CHARS = 20_000;

function sha256(text) {
  return crypto.createHash('sha256').update(String(text), 'utf8').digest('hex');
}

function sha256File(file) {
  try {
    return sha256(fs.readFileSync(file, 'utf8'));
  } catch {
    return null;
  }
}

// --- diff -------------------------------------------------------------------

function lcsOps(a, b) {
  const n = a.length;
  const m = b.length;
  if (n * m > 4_000_000) {
    // Too big for an exact LCS: report the whole file as replaced (capped later).
    return [
      ...a.map((text) => ({ t: '-', text })),
      ...b.map((text) => ({ t: '+', text })),
    ];
  }
  const width = m + 1;
  const dp = new Uint32Array((n + 1) * width);
  for (let i = n - 1; i >= 0; i -= 1) {
    for (let j = m - 1; j >= 0; j -= 1) {
      dp[i * width + j] = a[i] === b[j]
        ? dp[(i + 1) * width + (j + 1)] + 1
        : Math.max(dp[(i + 1) * width + j], dp[i * width + (j + 1)]);
    }
  }
  const out = [];
  let i = 0;
  let j = 0;
  while (i < n && j < m) {
    if (a[i] === b[j]) {
      out.push({ t: ' ', text: a[i] });
      i += 1;
      j += 1;
    } else if (dp[(i + 1) * width + j] >= dp[i * width + (j + 1)]) {
      out.push({ t: '-', text: a[i] });
      i += 1;
    } else {
      out.push({ t: '+', text: b[j] });
      j += 1;
    }
  }
  while (i < n) {
    out.push({ t: '-', text: a[i] });
    i += 1;
  }
  while (j < m) {
    out.push({ t: '+', text: b[j] });
    j += 1;
  }
  return out;
}

/** Small unified diff (LCS, 3 context lines, at most `cap` lines). */
export function unifiedDiff(rel, oldText, newText, cap = DIFF_CAP) {
  const oldLines = oldText === null ? [] : String(oldText).split('\n');
  const newLines = String(newText).split('\n');
  const ops = oldText === null
    ? newLines.map((text) => ({ t: '+', text }))
    : lcsOps(oldLines, newLines);

  const header = [`--- a/${rel}`, oldText === null ? `+++ b/${rel} (new file)` : `+++ b/${rel}`];
  const changes = [];
  ops.forEach((op, index) => {
    if (op.t !== ' ') changes.push(index);
  });
  if (!changes.length) return `${header.join('\n')}\n(no changes)`;

  const ranges = [];
  let start = Math.max(0, changes[0] - 3);
  let end = Math.min(ops.length - 1, changes[0] + 3);
  for (const index of changes.slice(1)) {
    if (index - 3 <= end + 1) {
      end = Math.min(ops.length - 1, index + 3);
    } else {
      ranges.push([start, end]);
      start = Math.max(0, index - 3);
      end = Math.min(ops.length - 1, index + 3);
    }
  }
  ranges.push([start, end]);

  const oldNo = new Array(ops.length + 1).fill(0);
  const newNo = new Array(ops.length + 1).fill(0);
  for (let index = 0; index < ops.length; index += 1) {
    oldNo[index + 1] = oldNo[index] + (ops[index].t === '+' ? 0 : 1);
    newNo[index + 1] = newNo[index] + (ops[index].t === '-' ? 0 : 1);
  }

  const lines = [...header];
  let truncated = false;
  for (const [from, to] of ranges) {
    if (lines.length >= cap) { truncated = true; break; }
    const oldStart = oldNo[from] + 1;
    const newStart = newNo[from] + 1;
    const oldLen = oldNo[to + 1] - oldNo[from];
    const newLen = newNo[to + 1] - newNo[from];
    lines.push(`@@ -${oldStart},${oldLen} +${newStart},${newLen} @@`);
    for (let index = from; index <= to; index += 1) {
      if (lines.length >= cap) { truncated = true; break; }
      lines.push(`${ops[index].t}${ops[index].text}`);
    }
  }
  if (truncated) lines.push(`... (diff truncated at ${cap} lines)`);
  return lines.join('\n');
}

// --- staging ----------------------------------------------------------------

const FENCE_RE = /```[^\n]*\n([\s\S]*?)```/g;
const FILE_MARKER = /^(?:\/\/|#)\s*file:\s*(.+)$/;
const EDIT_MARKER = /^(?:\/\/|#)\s*edit:\s*(.+)$/;
const SEARCH_OPEN = '<<<<<<< SEARCH';
const SEARCH_MID = '=======';
const SEARCH_CLOSE = '>>>>>>> REPLACE';

/** Drop stray markdown fence lines at the very start/end of a staged file (nested-fence accidents). */
function stripStrayFences(text) {
  const raw = String(text ?? '');
  const lines = raw.split('\n');
  while (lines.length && /^\s*$/.test(lines[0])) lines.shift();
  if (lines.length && /^`{3}[\w+-]*\s*$/.test(lines[0])) lines.shift();
  let end = lines.length - 1;
  while (end >= 0 && /^\s*$/.test(lines[end])) end -= 1;
  if (end >= 0 && /^`{3,}\s*$/.test(lines[end])) lines.splice(end, 1);
  const out = lines.join('\n');
  return raw.endsWith('\n') && !out.endsWith('\n') ? `${out}\n` : out;
}

/**
 * Every fenced block whose first line is `// file: <path>` (full file) or
 * `// edit: <path>` (SEARCH/REPLACE hunks). Order is preserved.
 */
export function extractStaged(text) {
  const out = [];
  const source = String(text || '');
  FENCE_RE.lastIndex = 0;
  let match;
  while ((match = FENCE_RE.exec(source)) !== null) {
    const body = match[1];
    const nl = body.indexOf('\n');
    const firstLine = (nl < 0 ? body : body.slice(0, nl)).trim();
    const fileMatch = FILE_MARKER.exec(firstLine);
    const editMatch = fileMatch ? null : EDIT_MARKER.exec(firstLine);
    if (!fileMatch && !editMatch) continue;
    const rel = (fileMatch || editMatch)[1].trim();
    if (!rel) continue;
    out.push({
      path: rel,
      kind: fileMatch ? 'file' : 'edit',
      content: nl < 0 ? '' : body.slice(nl + 1),
    });
  }
  if (!out.length) return extractUnfenced(source);
  return out;
}

/** Fallback for models that drop the ``` fences: a block starts at a line that
 *  is exactly `// file: <path>` / `// edit: <path>` and runs until the next
 *  marker line, a SUMMARY:/OPEN:/REVIEW NOTES: line, or the end. */
function extractUnfenced(source) {
  const out = [];
  const lines = source.split('\n');
  let cur = null;
  const flush = () => {
    if (cur) {
      while (cur.lines.length && !cur.lines[cur.lines.length - 1].trim()) cur.lines.pop();
      out.push({ path: cur.path, kind: cur.kind, content: `${cur.lines.join('\n')}\n` });
    }
    cur = null;
  };
  for (const line of lines) {
    const t = line.trim();
    const f = FILE_MARKER.exec(t);
    const e = f ? null : EDIT_MARKER.exec(t);
    if (f || e) {
      flush();
      const rel = (f || e)[1].trim();
      cur = rel ? { path: rel, kind: f ? 'file' : 'edit', lines: [] } : null;
      continue;
    }
    if (/^(SUMMARY|OPEN|REVIEW NOTES):/.test(t)) { flush(); continue; }
    if (cur) cur.lines.push(line);
  }
  flush();
  return out;
}

// --- edit blocks ------------------------------------------------------------

function parseHunks(body) {
  const lines = String(body || '').split('\n');
  const hunks = [];
  let i = 0;
  while (i < lines.length) {
    if (lines[i].trim() !== SEARCH_OPEN) {
      i += 1;
      continue;
    }
    i += 1;
    const search = [];
    while (i < lines.length && lines[i].trim() !== SEARCH_MID) {
      search.push(lines[i]);
      i += 1;
    }
    if (i >= lines.length) return [];
    i += 1;
    const replace = [];
    while (i < lines.length && lines[i].trim() !== SEARCH_CLOSE) {
      replace.push(lines[i]);
      i += 1;
    }
    if (i >= lines.length) return [];
    i += 1;
    hunks.push({ search: search.join('\n'), replace: replace.join('\n') });
  }
  return hunks;
}

/**
 * Find one occurrence of `search` in `text`: exact first, then with every line
 * compared whitespace-trimmed. Returns { start, end } or { error }.
 */
function findOnce(text, search) {
  if (!search) return { error: 'empty SEARCH block' };
  const count = text.split(search).length - 1;
  if (count === 1) {
    const start = text.indexOf(search);
    return { start, end: start + search.length };
  }
  if (count > 1) return { error: `SEARCH matches ${count} times (needs exactly one)` };

  const lines = text.split('\n');
  const want = search.split('\n').map((line) => line.trim());
  const offsets = [];
  let at = 0;
  for (const line of lines) {
    offsets.push(at);
    at += line.length + 1;
  }
  const hits = [];
  for (let i = 0; i + want.length <= lines.length; i += 1) {
    let ok = true;
    for (let j = 0; j < want.length; j += 1) {
      if (lines[i + j].trim() !== want[j]) { ok = false; break; }
    }
    if (ok) hits.push(i);
  }
  if (hits.length === 1) {
    const first = hits[0];
    const last = first + want.length - 1;
    return { start: offsets[first], end: offsets[last] + lines[last].length };
  }
  if (hits.length > 1) return { error: `SEARCH matches ${hits.length} times (needs exactly one)` };
  return { error: 'SEARCH not found in the current file' };
}

/** Apply every SEARCH/REPLACE hunk of one `// edit:` block to `base`. */
export function applyEditBlocks(base, body) {
  const hunks = parseHunks(body);
  if (!hunks.length) return { error: 'no SEARCH/REPLACE hunks found' };
  let text = String(base);
  for (const hunk of hunks) {
    const hit = findOnce(text, hunk.search);
    if (hit.error) return { error: hit.error };
    text = text.slice(0, hit.start) + hunk.replace + text.slice(hit.end);
  }
  return { text };
}

export function readManifest(taskId) {
  try {
    const parsed = JSON.parse(
      fs.readFileSync(path.join(STAGING_DIR, String(Number(taskId)), 'MANIFEST.json'), 'utf8'),
    );
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

/**
 * Stage a finished task's blocks. `// edit:` hunks are applied to the live file
 * (or to a full `// file:` block from the same answer); the full result is what
 * gets staged. Same path rules as the worker files.
 */
export function stageTask(taskId, finalText) {
  const entries = extractStaged(finalText);
  const refused = [];
  const wanted = new Map();

  for (const entry of entries) {
    const target = projectPath(entry.path);
    if (target.error) {
      refused.push({ path: String(entry.path).slice(0, 120), reason: target.error });
      continue;
    }
    if (entry.kind === 'edit') {
      const base = wanted.has(target.rel) ? wanted.get(target.rel).content : liveText(target.rel);
      if (base === null) {
        refused.push({ path: target.rel, reason: 'edit target does not exist' });
        continue;
      }
      const applied = applyEditBlocks(base, entry.content);
      if (applied.error) {
        refused.push({ path: target.rel, reason: applied.error });
        continue;
      }
      wanted.set(target.rel, { rel: target.rel, abs: target.abs, content: applied.text });
    } else {
      wanted.set(target.rel, { rel: target.rel, abs: target.abs, content: entry.content });
    }
  }

  const id = Number(taskId);
  const dir = path.join(STAGING_DIR, String(id));
  if (!wanted.size && !refused.length) return { staged: 0, refused, manifest: [] };

  fs.rmSync(dir, { recursive: true, force: true });
  fs.mkdirSync(dir, { recursive: true });
  if (refused.length) {
    fs.writeFileSync(path.join(dir, 'REFUSED.json'), `${JSON.stringify(refused, null, 2)}\n`, 'utf8');
  }
  if (!wanted.size) {
    logEvent('warn', `task #${id}: ${refused.length} file(s) refused, nothing staged`);
    return { staged: 0, refused, manifest: [] };
  }

  const manifest = [];
  for (const item of wanted.values()) {
    item.content = stripStrayFences(item.content);
    const bytes = Buffer.byteLength(item.content, 'utf8');
    const existed = fs.existsSync(item.abs);
    const dest = path.join(dir, item.rel);
    fs.mkdirSync(path.dirname(dest), { recursive: true });
    fs.writeFileSync(dest, item.content, 'utf8');
    manifest.push({
      path: item.rel,
      bytes,
      existed,
      sha256_old: existed ? sha256File(item.abs) : null,
      sha256_new: sha256(item.content),
    });
  }
  fs.writeFileSync(path.join(dir, 'MANIFEST.json'), `${JSON.stringify(manifest, null, 2)}\n`, 'utf8');
  logEvent(
    'info',
    `task #${id}: staged ${manifest.length} file(s) for review${refused.length ? `, refused ${refused.length}` : ''}`,
  );
  return { staged: manifest.length, refused, manifest };
}

function readRefused(taskId) {
  try {
    const parsed = JSON.parse(
      fs.readFileSync(path.join(STAGING_DIR, String(Number(taskId)), 'REFUSED.json'), 'utf8'),
    );
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

function refusedText(taskId) {
  const refused = readRefused(taskId);
  if (!refused.length) return '';
  return `refused: ${refused.map((entry) => `${entry.path} (${entry.reason})`).join('; ')}`;
}

function appliedMarker(taskId) {
  return path.join(STAGING_DIR, String(Number(taskId)), 'APPLIED');
}

/** Staged task ids that are waiting for a decision, newest first. */
export function listStaged() {
  if (!fs.existsSync(STAGING_DIR)) return [];
  const rows = [];
  for (const name of fs.readdirSync(STAGING_DIR)) {
    if (!/^\d+$/.test(name)) continue;
    const dir = path.join(STAGING_DIR, name);
    if (fs.existsSync(path.join(dir, 'APPLIED'))) continue;
    const manifest = readManifest(name);
    if (!manifest.length) continue;
    const task = get('SELECT id, title, status FROM tasks WHERE id = ?', Number(name));
    let at = Date.now();
    try {
      at = fs.statSync(path.join(dir, 'MANIFEST.json')).mtimeMs;
    } catch { /* keep now */ }
    rows.push({
      id: Number(name),
      title: task?.title || null,
      status: task?.status || null,
      at,
      files: manifest.map((entry) => ({
        path: entry.path,
        bytes: entry.bytes,
        existed: Boolean(entry.existed),
      })),
    });
  }
  return rows.sort((a, b) => b.at - a.at);
}

function liveText(rel) {
  const abs = path.resolve(PROJECT_ROOT, rel);
  try {
    return fs.readFileSync(abs, 'utf8');
  } catch {
    return null;
  }
}

/** Compact diff text for one staged task (or one file of it). */
export function stagedDiff(taskId, rel = null, maxChars = 3000, offset = 0) {
  const id = Number(taskId);
  const manifest = readManifest(id);
  const refusal = refusedText(id);
  if (!manifest.length) {
    return { text: refusal || `nothing staged for task #${id}`, total: 0 };
  }

  let wanted = manifest;
  if (rel) {
    const target = projectPath(rel);
    const key = target.error ? String(rel) : target.rel;
    wanted = manifest.filter((entry) => entry.path === key);
    if (!wanted.length) return { text: `not staged: ${key}`, total: 0 };
  }

  const blocks = [];
  for (const entry of wanted) {
    const stagedPath = path.join(STAGING_DIR, String(id), entry.path);
    let next;
    try {
      next = fs.readFileSync(stagedPath, 'utf8');
    } catch {
      continue;
    }
    blocks.push(unifiedDiff(entry.path, liveText(entry.path), next, DIFF_CAP));
  }
  const full = [refusal, blocks.join('\n\n')].filter(Boolean).join('\n\n');
  const limit = Math.min(Math.max(Number(maxChars) || 3000, 200), MAX_DIFF_CHARS);
  const start = Math.max(Number(offset) || 0, 0);
  const slice = full.slice(start, start + limit);
  const more = start + limit < full.length ? `\n[more: offset=${start + limit}]` : '';
  return { text: `${slice || '(empty diff)'}${more}`, total: full.length };
}

/** Per-file diffs for the read-only dashboard view. */
export function diffsForTask(taskId, perFile = 6000) {
  const id = Number(taskId);
  return readManifest(id).map((entry) => {
    let next = '';
    try {
      next = fs.readFileSync(path.join(STAGING_DIR, String(id), entry.path), 'utf8');
    } catch { /* missing staged copy */ }
    const diff = unifiedDiff(entry.path, liveText(entry.path), next, DIFF_CAP);
    return { path: entry.path, bytes: entry.bytes, existed: Boolean(entry.existed), diff: diff.slice(0, perFile) };
  });
}

// --- apply / rollback -------------------------------------------------------

function checkSyntax(paths) {
  const tmp = fs.mkdtempSync(path.join(process.env.TMPDIR || '/tmp', 'xcoder-check-'));
  try {
    for (const rel of paths) {
      const abs = path.resolve(PROJECT_ROOT, rel);
      const ext = path.extname(rel).toLowerCase();
      if (ext === '.json') {
        try {
          JSON.parse(fs.readFileSync(abs, 'utf8'));
        } catch (err) {
          return `${rel}: ${err.message}`;
        }
        continue;
      }
      if (!['.js', '.mjs', '.cjs'].includes(ext)) continue;
      const copy = path.join(tmp, `${crypto.createHash('sha1').update(rel).digest('hex')}${ext === '.cjs' ? '.cjs' : '.mjs'}`);
      fs.copyFileSync(abs, copy);
      const check = spawnSync(process.execPath, ['--check', copy], { encoding: 'utf8', timeout: 20_000 });
      if (check.status !== 0) {
        const detail = String(check.stderr || check.stdout || 'syntax error').trim().split('\n').slice(0, 2).join(' ');
        return `${rel}: ${detail.slice(0, 300)}`;
      }
    }
    return null;
  } finally {
    fs.rmSync(tmp, { recursive: true, force: true });
  }
}

function restoreBackups(dir, manifest) {
  for (const entry of manifest) {
    const abs = path.resolve(PROJECT_ROOT, entry.path);
    if (entry.existed) {
      const src = path.join(dir, entry.path);
      if (!fs.existsSync(src)) continue;
      fs.mkdirSync(path.dirname(abs), { recursive: true });
      fs.copyFileSync(src, abs);
    } else {
      fs.rmSync(abs, { force: true });
    }
  }
}

let restarting = false;

function scheduleRestart(reason) {
  if (restarting) return;
  restarting = true;
  logEvent('info', `restart requested after ${reason} (systemd Restart=always)`);
  setTimeout(() => process.exit(0), 500);
  setTimeout(() => process.exit(0), 1500).unref?.();
}

/** Write a staged task live: backup, write, node --check, else restore. */
export function applyStaged(taskId) {
  const id = Number(taskId);
  const manifest = readManifest(id);
  if (!manifest.length) return { ok: false, text: `nothing staged for task #${id}` };

  const stamp = String(Date.now());
  const backupDir = path.join(BACKUP_DIR, stamp);
  const backupManifest = [];
  const written = [];

  try {
    for (const entry of manifest) {
      const abs = path.resolve(PROJECT_ROOT, entry.path);
      const staged = path.join(STAGING_DIR, String(id), entry.path);
      if (!fs.existsSync(staged)) throw new Error(`staged copy missing: ${entry.path}`);
      const existed = fs.existsSync(abs);
      if (existed) {
        const dest = path.join(backupDir, entry.path);
        fs.mkdirSync(path.dirname(dest), { recursive: true });
        fs.copyFileSync(abs, dest);
      }
      backupManifest.push({ path: entry.path, existed });
      fs.mkdirSync(path.dirname(abs), { recursive: true });
      fs.copyFileSync(staged, abs);
      written.push(entry.path);
    }
    fs.mkdirSync(backupDir, { recursive: true });
    fs.writeFileSync(path.join(backupDir, 'MANIFEST.json'), `${JSON.stringify(backupManifest, null, 2)}\n`, 'utf8');
    fs.writeFileSync(path.join(backupDir, 'TASK'), `${id}\n`, 'utf8');
  } catch (err) {
    restoreBackups(backupDir, backupManifest);
    return { ok: false, text: `apply failed, restored: ${err.message}`.slice(0, 400) };
  }

  const bad = checkSyntax(written);
  if (bad) {
    restoreBackups(backupDir, backupManifest);
    fs.rmSync(backupDir, { recursive: true, force: true });
    logEvent('warn', `task #${id}: staged update refused (${bad.slice(0, 200)})`);
    return { ok: false, text: `refused, nothing changed: ${bad}`.slice(0, 400) };
  }

  fs.mkdirSync(path.dirname(appliedMarker(id)), { recursive: true });
  fs.writeFileSync(appliedMarker(id), `${stamp}\n`, 'utf8');
  logEvent('info', `task #${id}: applied ${written.length} file(s) (backup ${stamp})`);
  scheduleRestart(`apply_update task #${id}`);
  syncToGit(id, written);
  return { ok: true, text: `applied ${written.length} files, restarting (mirroring to git)`, applied: written };
}

/** Restore the newest backup set (one rollback per set). */
export function rollbackLast() {
  if (!fs.existsSync(BACKUP_DIR)) return { ok: false, text: 'no backups to roll back' };
  const sets = fs.readdirSync(BACKUP_DIR)
    .filter((name) => /^\d+$/.test(name))
    .sort((a, b) => Number(b) - Number(a));
  if (!sets.length) return { ok: false, text: 'no backups to roll back' };

  const latest = path.join(BACKUP_DIR, sets[0]);
  let manifest;
  try {
    manifest = JSON.parse(fs.readFileSync(path.join(latest, 'MANIFEST.json'), 'utf8'));
  } catch {
    return { ok: false, text: 'latest backup set has no manifest' };
  }
  if (!Array.isArray(manifest) || !manifest.length) {
    return { ok: false, text: 'latest backup set is empty' };
  }

  restoreBackups(latest, manifest);
  try {
    fs.renameSync(latest, `${latest}.rolledback`);
  } catch { /* keep going: the restore already happened */ }
  logEvent('warn', `rollback: restored ${manifest.length} file(s) from backup ${sets[0]}`);
  scheduleRestart('rollback');
  return { ok: true, text: `rolled back ${manifest.length} files, restarting`, restored: manifest.map((e) => e.path) };
}

/** Push applied files back to the hub-release branch (needs a write deploy key).
 * apply_update restarts the hub at once and systemd kills child processes, so the
 * file list is saved and the push runs right after the next start (runPendingSync). */
const PENDING_SYNC = path.join(DATA_DIR, 'pending-sync.json');
function syncToGit(id, written) {
  try {
    const files = (written || []).map((w) => (typeof w === 'string' ? w : w.path || w.rel)).filter(Boolean);
    if (!files.length) return;
    let list = [];
    try { list = JSON.parse(fs.readFileSync(PENDING_SYNC, 'utf8')); } catch {}
    list.push({ id, files });
    fs.writeFileSync(PENDING_SYNC, JSON.stringify(list));
  } catch (e) { logEvent('warn', `git sync error: ${e.message}`); }
}

export function runPendingSync() {
  let list = [];
  try { list = JSON.parse(fs.readFileSync(PENDING_SYNC, 'utf8')); } catch { return; }
  try { fs.unlinkSync(PENDING_SYNC); } catch {}
  const script = path.join(PROJECT_ROOT, 'scripts', 'sync-push.sh');
  for (const { id, files } of list) {
    const r = spawnSync('bash', [script, String(id), ...files], { encoding: 'utf8', timeout: 120000 });
    const out = `${r.stdout || ''}${r.stderr || ''}`.trim().split('\n').slice(-2).join(' ').slice(0, 200);
    logEvent(r.status === 0 ? 'info' : 'warn', `git sync task #${id}: ${r.status === 0 ? out || 'done' : 'failed ' + out}`);
  }
}
