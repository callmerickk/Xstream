// Work-mode context (Xcoder AI 0.5): the same text the connector's memory_read "handbook" + bank_read give a
// manager chat, plus the memory index, so Work requests and Claude handoffs start with the owner's rules.

import fs from 'node:fs';
import path from 'node:path';
import { ROOT } from './db.js';

const read = (f, max) => { try { return fs.readFileSync(f, 'utf8').slice(0, max); } catch { return ''; } };

export function workContext() {
  const handbook = read(path.join(ROOT, 'MANAGER-HANDBOOK.md'), 14_000);
  const index = read(path.join(ROOT, 'mem', 'INDEX.md'), 5_000);
  const bank = ['active', 'decisions', 'progress']
    .map((n) => `## ${n}\n${read(path.join(ROOT, 'mem', 'bank', `${n}.md`), 6_000).trim() || '(empty)'}`).join('\n\n');
  return [
    handbook && `=== HANDBOOK (memory_read "handbook") ===\n${handbook.trim()}`,
    `=== MEMORY BANK (bank_read) ===\n${bank}`,
    index && `=== MEMORY INDEX (memory_read) ===\n${index.trim()}`,
  ].filter(Boolean).join('\n\n');
}
