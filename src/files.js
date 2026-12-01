// Worker file context: a task may name up to 12 files inside PROJECT_ROOT.
// Paths are validated hard (no .env, no data/, no node_modules/, no .git/, no
// key/token/secret-looking names). Files are read fresh for every stage.

import fs from 'node:fs';
import path from 'node:path';
import { get, logEvent } from './db.js';

export const PROJECT_ROOT = path.resolve(process.env.PROJECT_ROOT || '/home/ubuntu/xcoder');
export const MAX_FILES = 12;
export const MAX_FILE_BYTES = 60 * 1024;
export const MAX_TOTAL_BYTES = 200 * 1024;
const MAX_PATH_CHARS = 300;

const DENY_DIRS = new Set(['data', 'node_modules', '.git']);
const DENY_NAME = /secret|key|token|\.pem$/i;
const FENCE = '```';

/**
 * Resolve one path relative to PROJECT_ROOT.
 * Returns { rel, abs } or { error }.
 */
export function projectPath(input) {
  const raw = String(input ?? '').trim();
  if (!raw) return { error: 'empty path' };
  if (raw.length > MAX_PATH_CHARS) return { error: 'path too long' };
  if (path.isAbsolute(raw) || /^[a-zA-Z]:[\\/]/.test(raw)) return { error: 'absolute path' };

  const normalized = path.normalize(raw).replace(/\\/g, '/').replace(/^\.\//, '');
  if (!normalized || normalized === '.' ) return { error: 'empty path' };
  if (normalized === '..' || normalized.startsWith('../')) return { error: 'outside project' };
  if (/^\.env(\..*)?$/i.test(normalized)) return { error: 'secret file' };
  if (DENY_NAME.test(normalized)) return { error: 'looks like a secret' };

  const segments = normalized.split('/').filter(Boolean);
  if (segments.some((part) => DENY_DIRS.has(part))) return { error: 'denied directory' };

  const abs = path.resolve(PROJECT_ROOT, normalized);
  const root = PROJECT_ROOT.endsWith(path.sep) ? PROJECT_ROOT : `${PROJECT_ROOT}${path.sep}`;
  if (abs !== PROJECT_ROOT && !abs.startsWith(root)) return { error: 'outside project' };
  return { rel: segments.join('/'), abs };
}

/**
 * Read the requested files. Never throws: bad paths are returned as refusals.
 * { files: [{path, content, bytes}], refused: [{path, reason}], totalBytes }
 */
export function resolveFiles(input) {
  const requested = Array.isArray(input) ? input : [];
  const files = [];
  const refused = [];
  const seen = new Set();
  let totalBytes = 0;

  requested.forEach((entry) => {
    if (files.length >= MAX_FILES) {
      refused.push({ path: String(entry ?? '').slice(0, 120), reason: 'too many files' });
      return;
    }
    const target = projectPath(entry);
    if (target.error) {
      refused.push({ path: String(entry ?? '').slice(0, 120), reason: target.error });
      return;
    }
    if (seen.has(target.rel)) return;
    seen.add(target.rel);

    let stat;
    try {
      stat = fs.statSync(target.abs);
    } catch {
      refused.push({ path: target.rel, reason: 'not found' });
      return;
    }
    if (!stat.isFile()) {
      refused.push({ path: target.rel, reason: 'not a file' });
      return;
    }
    if (stat.size > MAX_FILE_BYTES) {
      refused.push({ path: target.rel, reason: 'file over 60 KB' });
      return;
    }
    if (totalBytes + stat.size > MAX_TOTAL_BYTES) {
      refused.push({ path: target.rel, reason: 'total over 200 KB' });
      return;
    }
    let content;
    try {
      content = fs.readFileSync(target.abs, 'utf8');
    } catch {
      refused.push({ path: target.rel, reason: 'unreadable' });
      return;
    }
    totalBytes += stat.size;
    files.push({ path: target.rel, content, bytes: stat.size });
  });

  return { files, refused, totalBytes };
}

function langFor(file) {
  const ext = path.extname(file).slice(1).toLowerCase();
  if (!ext) return '';
  if (ext === 'js' || ext === 'mjs' || ext === 'cjs') return 'js';
  if (ext === 'sh' || ext === 'bash') return 'bash';
  if (ext === 'py') return 'py';
  if (ext === 'yml' || ext === 'yaml') return 'yaml';
  if (ext === 'json') return 'json';
  return ext;
}

/** The exact PROJECT FILES block from the spec, or '' when there are no files. */
export function filesBlock(files) {
  if (!Array.isArray(files) || !files.length) return '';
  const out = ['--- PROJECT FILES (current versions) ---'];
  for (const file of files) {
    out.push(`### ${file.path}`);
    out.push(`${FENCE}${langFor(file.path)}`);
    out.push(String(file.content).replace(/\s+$/, ''));
    out.push(FENCE);
  }
  out.push('--- END FILES ---');
  out.push('Return every file you change IN FULL in its own fenced block whose first line is `// file: <path>` (or `# file: <path>` for shell/yaml/md). Do not return unchanged files.');
  return out.join('\n');
}

export function taskFiles(taskId) {
  return readTaskFiles(taskId);
}

/** True when this task's stages get a project files block. */
export function hasTaskFiles(taskId) {
  return readTaskFiles(taskId).length > 0;
}

function readTaskFiles(taskId) {
  const row = get('SELECT files FROM tasks WHERE id = ?', Number(taskId));
  if (!row) return [];
  try {
    const parsed = JSON.parse(row.files || '[]');
    return Array.isArray(parsed) ? parsed.filter((item) => typeof item === 'string') : [];
  } catch {
    return [];
  }
}

/**
 * A job prompt with the task's files appended after the instructions.
 * Files are re-read here, so every stage sees the current version.
 */
export function promptForJob(job) {
  const base = String(job?.prompt || '');
  const taskId = Number(job?.task_id || 0);
  if (!taskId) return base;
  const wanted = readTaskFiles(taskId);
  if (!wanted.length) return base;
  const { files, refused } = resolveFiles(wanted);
  if (refused.length) {
    logEvent('warn', `task #${taskId}: ${refused.length} file(s) skipped (${refused.map((r) => r.path).join(', ')})`);
  }
  const block = filesBlock(files);
  return block ? `${base}\n\n${block}` : base;
}
