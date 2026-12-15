// 0.9.2 (15 Dec): Skills — named instructions (SKILL.md) any chat or model can use.
// Picked with @name in a message, or used by themselves when a message matches their "when to use" (max 3).
// Imported from a .skill / zip / SKILL.md upload, a GitHub folder, or saved from a chat answer's ```skill block.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execFileSync } from 'node:child_process';
import { db, all, get, run, logEvent, DATA_DIR } from './db.js';

db.exec(`CREATE TABLE IF NOT EXISTS skills (
  name TEXT PRIMARY KEY,
  when_to_use TEXT DEFAULT '',
  body TEXT NOT NULL,
  extra TEXT DEFAULT '',
  enabled INTEGER DEFAULT 1,
  auto INTEGER DEFAULT 1,
  plugin TEXT DEFAULT '',
  uses INTEGER DEFAULT 0,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
)`);

db.exec(`CREATE TABLE IF NOT EXISTS plugins (
  name TEXT PRIMARY KEY, source TEXT, about TEXT DEFAULT '', instruction TEXT DEFAULT '',
  skills TEXT DEFAULT '[]', connectors TEXT DEFAULT '[]', enabled INTEGER DEFAULT 1, created_at INTEGER NOT NULL
)`);

/** Instructions of the plugins that are on (added to chats). */
export function pluginInstructions() {
  return all("SELECT name, instruction FROM plugins WHERE enabled = 1 AND instruction <> ''").map((r) => `=== PLUGIN ${r.name} ===\n${r.instruction}`).join('\n\n').slice(0, 12_000);
}

const MAX_BODY = 60_000;
const MAX_EXTRA = 120_000;
export const slug = (s) => String(s || '').toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 40);
const STOP = new Set('the a an and or for to of in on with use when this that is are be as it by from at your you any my i me make add how what not but can its into via'.split(' '));
const terms = (s) => [...new Set(String(s || '').toLowerCase().match(/[a-z0-9][a-z0-9+#.-]{2,}/g) || [])].filter((w) => !STOP.has(w));

/** Front matter (name, description) + body of a SKILL.md. */
export function parseSkillMd(md) {
  const text = String(md || '');
  const fm = text.match(/^---\s*\n([\s\S]*?)\n---\s*\n?/);
  const head = fm ? fm[1] : '';
  const val = (k) => { const m = head.match(new RegExp(`^${k}:\\s*(.*)$`, 'mi')); return m ? m[1].trim().replace(/^["']|["']$/g, '') : ''; };
  const body = fm ? text.slice(fm[0].length) : text;
  const title = (body.match(/^#\s+(.+)$/m) || [])[1] || '';
  return { name: slug(val('name') || title), when: val('description') || val('when') || val('when_to_use'), body: body.trim() };
}

export function listSkills() {
  return all('SELECT name, when_to_use AS whenToUse, enabled, auto, plugin, uses, LENGTH(body) AS size, LENGTH(extra) AS extraSize, updated_at AS updatedAt FROM skills ORDER BY uses DESC, name ASC')
    .map((r) => ({ ...r, enabled: Boolean(r.enabled), auto: Boolean(r.auto) }));
}
export const getSkill = (name) => { const r = get('SELECT * FROM skills WHERE name = ?', slug(name)); return r ? { name: r.name, whenToUse: r.when_to_use, body: r.body, extra: r.extra, enabled: Boolean(r.enabled), auto: Boolean(r.auto), plugin: r.plugin } : null; };

export function saveSkill({ name, whenToUse = '', body, extra = '', enabled = true, auto = true, plugin = '' }) {
  const n = slug(name);
  if (!n) throw new Error('a skill needs a name');
  if (!String(body || '').trim()) throw new Error('a skill needs instructions');
  const now = Date.now();
  const had = get('SELECT name FROM skills WHERE name = ?', n);
  if (had) run('UPDATE skills SET when_to_use = ?, body = ?, extra = ?, enabled = ?, auto = ?, plugin = COALESCE(NULLIF(?, \'\'), plugin), updated_at = ? WHERE name = ?',
    String(whenToUse).slice(0, 600), String(body).slice(0, MAX_BODY), String(extra).slice(0, MAX_EXTRA), enabled ? 1 : 0, auto ? 1 : 0, plugin, now, n);
  else run('INSERT INTO skills (name, when_to_use, body, extra, enabled, auto, plugin, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)',
    n, String(whenToUse).slice(0, 600), String(body).slice(0, MAX_BODY), String(extra).slice(0, MAX_EXTRA), enabled ? 1 : 0, auto ? 1 : 0, plugin, now, now);
  logEvent('info', `skills: ${had ? 'updated' : 'added'} ${n}`);
  return n;
}
export function setSkill(name, { enabled, auto } = {}) {
  const n = slug(name);
  if (enabled !== undefined) run('UPDATE skills SET enabled = ?, updated_at = ? WHERE name = ?', enabled ? 1 : 0, Date.now(), n);
  if (auto !== undefined) run('UPDATE skills SET auto = ?, updated_at = ? WHERE name = ?', auto ? 1 : 0, Date.now(), n);
}
export function deleteSkill(name) { run('DELETE FROM skills WHERE name = ?', slug(name)); }

/** Import a .skill / .zip (one or more SKILL.md folders) or a plain SKILL.md / .md file. Returns the names saved. */
export function importSkillFile(file, fileName, plugin = '') {
  if (/\.(md|markdown|txt)$/i.test(fileName)) {
    const p = parseSkillMd(fs.readFileSync(file, 'utf8'));
    return [saveSkill({ name: p.name || path.basename(fileName).replace(/\.[^.]+$/, ''), whenToUse: p.when, body: p.body, plugin })];
  }
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'xskill-'));
  try {
    const list = execFileSync('unzip', ['-Z1', file], { encoding: 'utf8', maxBuffer: 16 << 20 }).split('\n').filter(Boolean);
    if (list.length > 2000 || list.some((e) => e.startsWith('/') || e.split('/').includes('..'))) throw new Error('unsafe or too big archive');
    execFileSync('unzip', ['-qq', '-o', file, '-d', tmp], { timeout: 60_000 });
    return importSkillDir(tmp, plugin);
  } finally { fs.rmSync(tmp, { recursive: true, force: true }); }
}

/** Every SKILL.md under a folder becomes a skill; small text files next to it go into "extra". */
export function importSkillDir(root, plugin = '') {
  const found = [];
  const walk = (d, depth) => { if (depth > 6) return; for (const e of fs.readdirSync(d, { withFileTypes: true })) { const p = path.join(d, e.name); if (e.isDirectory()) { if (!/node_modules|\.git/.test(e.name)) walk(p, depth + 1); } else if (/^skill\.md$/i.test(e.name)) found.push(p); } };
  walk(root, 0);
  const names = [];
  for (const md of found) {
    const dir = path.dirname(md);
    const p = parseSkillMd(fs.readFileSync(md, 'utf8'));
    let extra = ''; let used = 0;
    const walkExtra = (d, rel) => { for (const e of fs.readdirSync(d, { withFileTypes: true })) { const p2 = path.join(d, e.name); const r = rel ? `${rel}/${e.name}` : e.name;
      if (e.isDirectory()) { if (!/node_modules|\.git/.test(e.name)) walkExtra(p2, r); continue; }
      if (/^skill\.md$/i.test(e.name) || used > MAX_EXTRA || !/\.(md|txt|js|mjs|ts|tsx|jsx|css|json|ya?ml|py|kt|sh|html|glsl|frag|vert)$/i.test(e.name)) continue;
      const s = fs.readFileSync(p2).subarray(0, 30_000).toString('utf8'); used += s.length; extra += `\n\n=== ${r} ===\n${s}`; } };
    walkExtra(dir, '');
    names.push(saveSkill({ name: p.name || path.basename(dir), whenToUse: p.when, body: p.body, extra, plugin }));
  }
  if (!names.length) throw new Error('no SKILL.md found');
  return names;
}

/** Skills for one message: @name mentions first, then auto matches by "when to use" words (max 3). */
export function pickSkills(message) {
  const msg = String(message || '');
  const rows = all('SELECT name, when_to_use, auto FROM skills WHERE enabled = 1');
  if (!rows.length) return [];
  const picked = [];
  for (const m of msg.matchAll(/(?:^|\s)@([a-z0-9][a-z0-9-]{1,39})\b/gi)) {
    const n = slug(m[1]); if (rows.some((r) => r.name === n) && !picked.includes(n)) picked.push(n);
  }
  if (picked.length < 3) {
    const words = new Set(terms(msg));
    const scored = rows.filter((r) => Number(r.auto) && !picked.includes(r.name)).map((r) => {
      const w = terms(`${r.when_to_use} ${r.name.replace(/-/g, ' ')}`);
      const hits = w.filter((x) => words.has(x)).length + (msg.toLowerCase().includes(r.name.replace(/-/g, ' ')) ? 2 : 0);
      return { n: r.name, hits };
    }).filter((x) => x.hits >= 2).sort((a, b) => b.hits - a.hits);
    for (const s of scored) { if (picked.length >= 3) break; picked.push(s.n); }
  }
  return picked.slice(0, 3);
}

/** The text block the model gets for the picked skills. */
export function skillsBlock(names) {
  if (!names.length) return '';
  const parts = [];
  for (const n of names) {
    const r = get('SELECT * FROM skills WHERE name = ?', n);
    if (!r) continue;
    run('UPDATE skills SET uses = uses + 1 WHERE name = ?', n);
    parts.push(`=== SKILL: ${r.name} ===\nWhen to use: ${r.when_to_use}\n\n${r.body}${r.extra ? `\n\n--- skill files ---${r.extra.slice(0, 40_000)}` : ''}`);
  }
  return parts.length ? `Follow these skills for this request:\n\n${parts.join('\n\n')}` : '';
}

/** The chat rule that makes "save it as a skill" answers end with a ```skill block the app turns into a Save button. */
export const SKILL_RULE = 'When the owner asks to turn something into a skill (or to "save as skill"), analyse it and end your answer with ONE fenced block ```skill containing a SKILL.md: front matter with name (kebab-case) and description (one line: when to use it), then the instructions in markdown. The app shows a Save button for that block.';

/** Pull a ```skill block out of an answer. */
export function skillFromAnswer(text) {
  const m = String(text || '').match(/```skill\s*\n([\s\S]*?)\n```/);
  return m ? parseSkillMd(m[1]) : null;
}

// First start: the owner's two design skills (seed/skills/*.skill) are imported once.
try {
  if (!get('SELECT name FROM skills LIMIT 1')) {
    const seed = new URL('../seed/skills/', import.meta.url).pathname;
    if (fs.existsSync(seed)) for (const f of fs.readdirSync(seed)) { try { importSkillFile(path.join(seed, f), f, ''); } catch (e) { logEvent('warn', `skills seed ${f}: ${e.message}`); } }
  }
} catch (e) { logEvent('warn', `skills seed: ${e.message}`); }
export const SKILLS_DIR = path.join(DATA_DIR, 'skills');
