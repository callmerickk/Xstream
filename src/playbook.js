// The manager playbook: data/playbook.md, prepended to every job's system prompt.

import fs from 'node:fs';
import path from 'node:path';
import { DATA_DIR, logEvent, setting, setSetting } from './db.js';

export const PLAYBOOK_FILE = path.join(DATA_DIR, 'playbook.md');
export const PLAYBOOK_CAP = 4000;

export const DEFAULT_PLAYBOOK = `# Manager playbook

## How we work
- Ship complete, working output. No placeholders, no TODOs, no "..." in code.
- Keep changes minimal and reversible; never rewrite what already works.
- Prefer the boring solution. One clear file beats three clever ones.
- If a request is ambiguous, pick the smallest reasonable interpretation and say so once.

## Splitting work
- One subtask = one deliverable that can be verified on its own.
- Write stage gets small/fast models. Review must find real bugs, not restyle code.
- The supervisor merges, removes duplication, and reports risk honestly.

## Done means
- The output can be run or applied as-is.
- Every claim is backed by the output, not by intent.
- Open risks are listed with OPEN: <risk> lines, at most 5.
`;

function ensureFile() {
  if (fs.existsSync(PLAYBOOK_FILE)) return;
  fs.mkdirSync(path.dirname(PLAYBOOK_FILE), { recursive: true });
  fs.writeFileSync(PLAYBOOK_FILE, DEFAULT_PLAYBOOK, 'utf8');
  setSetting('playbook_version', '1');
  logEvent('info', 'playbook: created data/playbook.md');
}

export function playbookVersion() {
  ensureFile();
  return Number(setting('playbook_version', '1')) || 1;
}

/** Full text on disk (the dashboard editor shows all of it). */
export function loadPlaybook() {
  ensureFile();
  try {
    return fs.readFileSync(PLAYBOOK_FILE, 'utf8');
  } catch (err) {
    logEvent('warn', `playbook read failed: ${err.message}`);
    return '';
  }
}

/** Text for the system prompt, capped. */
export function playbookPrompt() {
  return loadPlaybook().slice(0, PLAYBOOK_CAP);
}

export function savePlaybook(text) {
  ensureFile();
  fs.writeFileSync(PLAYBOOK_FILE, String(text ?? ''), 'utf8');
  const next = playbookVersion() + 1;
  setSetting('playbook_version', String(next));
  logEvent('info', `playbook: saved version ${next} (${String(text ?? '').length} chars)`);
  return next;
}
