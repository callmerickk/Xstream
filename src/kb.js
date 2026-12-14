// Xcoder AI 0.7.1: the knowledge base Work mode (and every chat) draws on, so it knows what the main assistant
// knows, minus secrets. Sources: the memory INDEX and every memory part, the bank (active / decisions / progress),
// the handbook, and project docs dropped in mem/docs/. Hub workers condense them into one card per topic; a one-page
// overview of every app is always included, matching cards are added by topic synonyms. Rebuilt nightly and when the
// bank changes (only cards whose sources changed are re-written).

import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { all, get, run, db, logEvent, ROOT } from './db.js';

db.exec('CREATE TABLE IF NOT EXISTS app_kb (topic TEXT PRIMARY KEY, card TEXT, src_hash TEXT, updated_at INTEGER)');

export const TOPICS = [
  { id: 'xstream', title: 'Xstream (main streaming app)', syn: ['xstream app', 'xstream'], not: ['xstream music', 'xstream live'] },
  { id: 'streamx', title: 'StreamX', syn: ['streamx', 'stream x', 'stream-x'] },
  { id: 'music', title: 'Xstream Music', syn: ['xstream music', 'music app', 'music'] },
  { id: 'live', title: 'Xstream Live', syn: ['xstream live', 'pencarimovie', 'pencari movie', 'live server', 'live app'] },
  { id: 'livetv', title: 'Live TV', syn: ['live tv', 'livetv', 'iptv', 'tv channels', 'channels'] },
  { id: 'xcoder', title: 'Xcoder AI (Android app + web app)', syn: ['xcoder ai', 'xcoder app', 'xcoder-ai', 'xcoder'] },
  { id: 'hub', title: 'Hub and server', syn: ['hub', 'oracle', 'server', 'sslip', 'deploy', 'node', 'mcp'] },
  { id: 'accounts', title: 'Accounts by alias', syn: ['account', 'accounts', 'alias', 'openrouter', 'antigravity', 'mistral', 'codex', 'gemini', 'omnirouter'] },
  { id: 'rules', title: 'Owner rules', syn: ['rule', 'rules', 'always', 'never', 'must', 'prefer', 'owner wants', 'owner said'] },
  { id: 'bounds', title: 'Boundaries', syn: ['boundary', 'boundaries', 'not allowed', 'forbidden', 'do not', "don't", 'gpl', 'secret'] },
];

const read = (f, max = 400_000) => { try { return fs.readFileSync(f, 'utf8').slice(0, max); } catch { return ''; } };
const memDir = path.join(ROOT, 'mem');

/** Remove anything secret: keys, tokens, emails, passwords, private keys. */
export function scrubSecrets(t) {
  return String(t || '')
    .replace(/-----BEGIN [A-Z ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z ]*PRIVATE KEY-----/g, '[private key removed]')
    .replace(/\b(ssh-(?:rsa|ed25519)|ecdsa-sha2-\S+) [A-Za-z0-9+/=]{40,}(\s+\S+)?/g, '[ssh key removed]')
    .replace(/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/g, '[email]')
    .replace(/\b(sk-(?:ant|or|proj)?[-_A-Za-z0-9]{12,}|AIza[0-9A-Za-z_-]{20,}|ya29\.[0-9A-Za-z_-]{20,}|gh[pousr]_[A-Za-z0-9]{20,}|gsk_[A-Za-z0-9]{20,}|xox[abp]-[A-Za-z0-9-]{10,}|AQ\.[A-Za-z0-9._-]{16,})/g, '[key]')
    .replace(/\b(pass(?:word|code|wd)?|token|secret|api[_ -]?key|bearer)(\s*[:=]\s*|\s+is\s+)\S+/gi, '$1$2[removed]')
    .replace(/\b[A-Za-z0-9+/_-]{40,}={0,2}\b/g, '[token]');
}

function sources() {
  const out = [];
  const idx = read(path.join(memDir, 'INDEX.md'), 20_000); if (idx) out.push({ name: 'memory index', text: idx });
  const partsDir = path.join(memDir, 'out');
  if (fs.existsSync(partsDir)) for (const f of fs.readdirSync(partsDir).sort()) out.push({ name: `memory part ${f.slice(0, 3)}`, text: read(path.join(partsDir, f), 60_000) });
  for (const n of ['active', 'decisions', 'progress']) { const t = read(path.join(memDir, 'bank', `${n}.md`), 40_000); if (t) out.push({ name: `bank ${n}`, text: t }); }
  const hb = read(path.join(ROOT, 'MANAGER-HANDBOOK.md'), 30_000); if (hb) out.push({ name: 'handbook', text: hb });
  const docs = path.join(memDir, 'docs');
  if (fs.existsSync(docs)) for (const f of fs.readdirSync(docs).sort()) out.push({ name: `doc ${f}`, text: read(path.join(docs, f), 60_000) });
  return out;
}

const hit = (line, t) => { const l = line.toLowerCase(); return t.syn.some((s) => l.includes(s)) && !(t.not || []).some((s) => l.includes(s) && !t.syn.slice(0, 1).some((x) => l.includes(x))); };
function topicText(t, srcs, max = 28_000) {
  let out = '';
  for (const s of srcs) {
    const lines = s.text.split('\n'); const keep = [];
    for (let i = 0; i < lines.length; i += 1) if (hit(lines[i], t)) keep.push(lines.slice(Math.max(0, i - 1), i + 2).join('\n'));
    if (keep.length) out += `\n--- ${s.name} ---\n${[...new Set(keep)].join('\n')}\n`;
    if (out.length > max) break;
  }
  return scrubSecrets(out.slice(0, max));
}

const CARD_SYS = 'You write a knowledge card for the owner\'s assistant from notes. Plain facts only, from the notes: what it is, where it lives (repos, branches, paths, hosts — never keys or passwords), how it is built/deployed, its current status, decisions and rules, what is pending, accounts by alias. '
  + 'Newest notes win when they disagree. Short bullet points under headings. At most 450 words. If the notes say nothing about something, leave it out — never invent.';
const OVERVIEW_SYS = 'From these knowledge cards write ONE page (at most 350 words) that says, for every app and part, in one or two lines: what it is and its current state / what is pending. Plain, short, no invention.';

let building = false;
/** Rebuild changed cards with the hub's own workers (runModel: ({system,prompt}) => text). */
export async function buildKb(runModel, { force = false } = {}) {
  if (building) return { skipped: true }; building = true;
  try {
    const srcs = sources(); let changed = 0;
    for (const t of TOPICS) {
      const text = topicText(t, srcs);
      const hash = crypto.createHash('sha1').update(text).digest('hex');
      const have = get('SELECT src_hash FROM app_kb WHERE topic = ?', t.id);
      if (!force && have?.src_hash === hash) continue;
      if (!text.trim()) { run('INSERT INTO app_kb (topic, card, src_hash, updated_at) VALUES (?, ?, ?, ?) ON CONFLICT(topic) DO UPDATE SET card = excluded.card, src_hash = excluded.src_hash, updated_at = excluded.updated_at', t.id, `${t.title}: no notes yet.`, hash, Date.now()); continue; }
      const card = scrubSecrets(await runModel({ system: CARD_SYS, prompt: `TOPIC: ${t.title}\n\nNOTES:\n${text}\n\nWrite the card.` }));
      if (card.trim().length < 40) continue;
      run('INSERT INTO app_kb (topic, card, src_hash, updated_at) VALUES (?, ?, ?, ?) ON CONFLICT(topic) DO UPDATE SET card = excluded.card, src_hash = excluded.src_hash, updated_at = excluded.updated_at', t.id, `## ${t.title}\n${card.trim()}`, hash, Date.now());
      changed += 1;
    }
    if (changed || force || !get("SELECT 1 AS x FROM app_kb WHERE topic = '_overview'")) {
      const cards = all("SELECT card FROM app_kb WHERE topic <> '_overview' ORDER BY topic").map((r) => r.card).join('\n\n');
      const ov = scrubSecrets(await runModel({ system: OVERVIEW_SYS, prompt: cards.slice(0, 30_000) }));
      if (ov.trim().length > 40) run("INSERT INTO app_kb (topic, card, src_hash, updated_at) VALUES ('_overview', ?, '', ?) ON CONFLICT(topic) DO UPDATE SET card = excluded.card, updated_at = excluded.updated_at", ov.trim(), Date.now());
    }
    logEvent('info', `knowledge base: ${changed} card(s) rewritten, ${all('SELECT topic FROM app_kb').length} in total`);
    return { changed };
  } finally { building = false; }
}

// 0.9.1: version numbers and "pending" lines in cards come from notes and can be old: they are marked, never trusted.
const stale = (card, at) => String(card || '').split('\n').map((l) => (/\b\d+\.\d+(\.\d+)?\b|build[-_ ]?\d+|\bpending\b|\bv\d+\b/i.test(l)
  ? `${l} [from notes of ${new Date(at || Date.now()).toISOString().slice(0, 10)} — may be outdated; LIVE VERSIONS win]` : l)).join('\n');

/** Overview + the cards whose topic (or a synonym) the message mentions. */
export function kbContext(text, maxChars = 7000) {
  const ov = get("SELECT card FROM app_kb WHERE topic = '_overview'")?.card || '';
  const l = ` ${String(text || '').toLowerCase()} `;
  const want = TOPICS.filter((t) => t.syn.some((s) => l.includes(s)));
  // "Live" alone, "the live one", "pencari" → Xstream Live
  if (/\blive\b/.test(l) && !/\blive tv\b/.test(l) && !want.some((t) => t.id === 'live')) want.push(TOPICS.find((t) => t.id === 'live'));
  let out = ov ? `=== OVERVIEW OF EVERY APP ===\n${stale(ov, get("SELECT updated_at FROM app_kb WHERE topic = '_overview'")?.updated_at)}` : '';
  const ver = get("SELECT card FROM app_kb WHERE topic = 'versions'")?.card; if (ver) out += `\n\n${ver}`;   // 0.9.0
  for (const t of want) { const c = get('SELECT card, updated_at FROM app_kb WHERE topic = ?', t.id); if (c?.card && out.length + c.card.length < maxChars) out += `\n\n${stale(c.card, c.updated_at)}`; }
  return out;
}

/** Bank files' change stamp, to rebuild when the bank changes. */
export function bankStamp() {
  return ['active', 'decisions', 'progress'].map((n) => { try { return fs.statSync(path.join(memDir, 'bank', `${n}.md`)).mtimeMs; } catch { return 0; } }).join('|');
}
