// Assistant-stage verification (no AI): write the combined blocks into a temp
// copy of PROJECT_ROOT, run `node --check` on changed .js files and, when the
// task asked for it, `npm test` (5 min). Returns the errors for a fix round.

import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { extractStaged, applyEditBlocks } from './staging.js';
import { PROJECT_ROOT, projectPath } from './files.js';

const TEST_TIMEOUT_MS = 5 * 60 * 1000;
const SKIP_COPY = new Set(['data', 'node_modules', '.git']);

function copyTree(from, to) {
  fs.mkdirSync(to, { recursive: true });
  for (const entry of fs.readdirSync(from, { withFileTypes: true })) {
    if (SKIP_COPY.has(entry.name)) continue;
    const source = path.join(from, entry.name);
    const dest = path.join(to, entry.name);
    if (entry.isSymbolicLink()) {
      try {
        fs.symlinkSync(fs.readlinkSync(source), dest);
      } catch { /* skip odd links */ }
      continue;
    }
    if (entry.isDirectory()) copyTree(source, dest);
    else if (entry.isFile()) {
      try {
        fs.copyFileSync(source, dest);
      } catch { /* a file we cannot read is not part of the change */ }
    }
  }
}

function liveText(rel) {
  const target = projectPath(rel);
  if (target.error) return null;
  try {
    return fs.readFileSync(target.abs, 'utf8');
  } catch {
    return null;
  }
}

/** `// file:` blocks and `// edit:` hunks resolved into whole files. */
export function resolveStagedFiles(text) {
  const entries = extractStaged(text);
  const wanted = new Map();
  const refused = [];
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
      wanted.set(target.rel, { rel: target.rel, content: applied.text });
    } else {
      wanted.set(target.rel, { rel: target.rel, content: entry.content });
    }
  }
  return { files: [...wanted.values()], refused };
}

/** Last 20 lines of test output, for the plate entry. */
export function tailLines(text, count = 20) {
  const lines = String(text || '').trimEnd().split('\n').filter(Boolean);
  return lines.slice(-count).join('\n');
}

export async function verifyOutput(task, finalText) {
  const { files, refused } = resolveStagedFiles(finalText);
  if (!files.length) {
    return {
      ok: refused.length === 0,
      errors: '',
      tail: '',
      files: [],
      refused,
    };
  }

  const errors = [];
  if (refused.length) errors.push(`refused blocks: ${refused.map((entry) => `${entry.path} (${entry.reason})`).join('; ')}`);

  let dir;
  let tail = '';
  try {
    dir = fs.mkdtempSync(path.join(os.tmpdir(), 'hub-verify-'));
    copyTree(PROJECT_ROOT, dir);
    const nodeModules = path.join(PROJECT_ROOT, 'node_modules');
    if (fs.existsSync(nodeModules)) {
      try {
        fs.symlinkSync(nodeModules, path.join(dir, 'node_modules'), 'dir');
      } catch { /* tests that need npm will report their own error */ }
    }

    for (const file of files) {
      const dest = path.join(dir, file.rel);
      fs.mkdirSync(path.dirname(dest), { recursive: true });
      fs.writeFileSync(dest, file.content, 'utf8');
    }

    for (const file of files) {
      if (!/\.(?:c?js|mjs)$/i.test(file.rel)) continue;
      const check = spawnSync(process.execPath, ['--check', path.join(dir, file.rel)], {
        encoding: 'utf8',
        timeout: 30_000,
      });
      if (check.status !== 0) {
        const detail = String(check.stderr || check.stdout || 'syntax error').trim();
        errors.push(`${file.rel}: ${detail.split('\n').slice(0, 6).join('\n')}`);
      }
    }

    if (Number(task?.run_tests)) {
      let pkg = null;
      try {
        pkg = JSON.parse(fs.readFileSync(path.join(dir, 'package.json'), 'utf8'));
      } catch { /* no package.json, no tests */ }
      if (pkg?.scripts?.test) {
        const test = spawnSync('npm', ['test'], {
          cwd: dir,
          encoding: 'utf8',
          timeout: TEST_TIMEOUT_MS,
          env: { ...process.env, HUB_VERIFY: '1' },
        });
        tail = tailLines(`${test.stdout || ''}\n${test.stderr || ''}`);
        if (test.status !== 0) {
          errors.push(`npm test failed${test.error ? ` (${test.error.message})` : ''}:\n${tail || '(no output)'}`);
        }
      }
    }
  } catch (err) {
    errors.push(`verification could not run: ${err.message}`);
  } finally {
    if (dir) {
      try {
        fs.rmSync(dir, { recursive: true, force: true });
      } catch { /* temp dir cleanup is best effort */ }
    }
  }

  return {
    ok: errors.length === 0,
    errors: errors.join('\n\n').slice(0, 4000),
    tail,
    files: files.map((file) => file.rel),
    refused,
  };
}
