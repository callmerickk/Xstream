// Xcoder AI 0.7.0: fast replies and light full context for app chats.
//  - rolling time-to-first-token per model (app_model_ttft) → casual chats and plain questions go to the FASTEST
//    healthy model, hedged on the two fastest (first to stream wins, the other is cancelled)
//  - circuit breaker: a model or account that failed twice is skipped for 10 minutes, no retry per message
//  - a short question vs. build/fix classifier (Work mode only builds a team task for real build/fix jobs)
//  - chat state (goal, decisions, design rules, done, next, open questions; ≤1500 words) kept per chat, refreshed by a
//    fast cheap model after every turn
//  - a project index from the memory INDEX plus keyword-matched memory lines
//  - project files per chat: code a reply produces is saved; edit requests get the current files and answer with
//    SEARCH/REPLACE blocks that the hub applies (the design stays), "Edited N files" + a small diff in the reply

import fs from 'node:fs';
import path from 'node:path';
import { all, get, run, db, logEvent, ROOT } from './db.js';
import { kbContext } from './kb.js';

db.exec('CREATE TABLE IF NOT EXISTS app_model_ttft (id INTEGER PRIMARY KEY, model_id INTEGER, at INTEGER, ttft_ms INTEGER, total_ms INTEGER, ok INTEGER)');
db.exec('CREATE INDEX IF NOT EXISTS app_model_ttft_m ON app_model_ttft(model_id, id)');
db.exec('CREATE TABLE IF NOT EXISTS app_chat_state (chat_id TEXT PRIMARY KEY, state TEXT, updated_at INTEGER)');
db.exec('CREATE TABLE IF NOT EXISTS app_chat_files (chat_id TEXT NOT NULL, path TEXT NOT NULL, content TEXT, updated_at INTEGER, PRIMARY KEY (chat_id, path))');

// ---------- TTFT ----------
export function noteTiming(modelId, ttft, total, ok) {
  if (!modelId) return;
  try { run('INSERT INTO app_model_ttft (model_id, at, ttft_ms, total_ms, ok) VALUES (?, ?, ?, ?, ?)', modelId, Date.now(), ttft ?? null, total ?? null, ok ? 1 : 0); } catch { /* stats */ }
}
const ttftCache = { at: 0, map: new Map() };
/** Median TTFT of the last 10 good answers per model (ms), refreshed every 30 s. */
export function ttftOf(modelId) {
  if (Date.now() - ttftCache.at > 30_000) {
    const map = new Map();
    for (const r of all('SELECT model_id, ttft_ms FROM app_model_ttft WHERE ok = 1 AND ttft_ms IS NOT NULL AND at > ? ORDER BY id DESC', Date.now() - 3 * 86400_000)) {
      const l = map.get(r.model_id) || []; if (l.length < 10) l.push(r.ttft_ms); map.set(r.model_id, l);
    }
    ttftCache.map = new Map([...map].map(([k, l]) => [k, l.sort((a, b) => a - b)[Math.floor(l.length / 2)]]));
    ttftCache.at = Date.now();
  }
  return ttftCache.map.get(modelId) ?? null;
}

// ---------- circuit breaker ----------
const breaker = new Map();   // key -> { fails, until }
const bkey = (m, account) => [`m:${m.provider}|${m.model}`, account ? `a:${account.id}` : null].filter(Boolean);
export function tripped(m, account = null) {
  const now = Date.now();
  return bkey(m, account).some((k) => (breaker.get(k)?.until || 0) > now);
}
export function noteFail(m, account = null) {
  for (const k of bkey(m, account)) {
    const b = breaker.get(k) || { fails: 0, until: 0 };
    b.fails += 1;
    if (b.fails >= 2) { b.until = Date.now() + 10 * 60_000; b.fails = 0; logEvent('warn', `breaker: ${k.slice(2)} failed twice → skipped for 10 min`); }
    breaker.set(k, b);
  }
}
export function noteOk(m, account = null) { for (const k of bkey(m, account)) breaker.delete(k); }

// ---------- classify ----------
const BUILD = /\b(build|create|make|implement|code|write|generate|add|fix|change|update|edit|refactor|rename|remove|delete|replace|redesign|style|deploy|debug|port|convert|migrate)\b/i;
const THING = /\b(site|website|page|app|screen|button|bar|menu|header|footer|component|function|class|file|files|api|endpoint|server|script|bug|error|crash|feature|layout|css|html|kotlin|game|dashboard|form|database|table|test|tests|search)\b/i;
/** 'build' for a real build/fix/edit job, 'question' for questions and discussion. */
export function classify(text) {
  const t = String(text || '').trim();
  if (!t) return 'question';
  const asks = /^(what|why|how|when|where|who|which|is|are|can|could|should|would|do|does|did|explain|tell|describe|compare|summari[sz]e|list)\b/i.test(t) || /\?\s*$/.test(t);
  const build = BUILD.test(t) && THING.test(t);
  if (build && !(asks && !/^(can|could|would) you\b/i.test(t))) return 'build';
  return /```/.test(t) && BUILD.test(t) ? 'build' : 'question';
}
export const isEdit = (text) => /\b(add|fix|change|update|edit|remove|replace|rename|move|make it|make the|improve|tweak|adjust)\b/i.test(String(text || ''));

// ---------- memory: project index + retrieval ----------
const readMax = (f, max) => { try { return fs.readFileSync(f, 'utf8').slice(0, max); } catch { return ''; } };
export function projectIndex() {
  const idx = readMax(path.join(ROOT, 'mem', 'INDEX.md'), 4000).trim();
  const projects = 'Owner projects: Xstream, StreamX, Xstream Music, Xstream Live, Live TV, Xcoder AI (Android app + web), the Xcoder hub (Node, Oracle server).';
  return `${projects}${idx ? `\nMemory index:\n${idx.slice(0, 2500)}` : ''}`;
}
const STOP = new Set('about above after again against also because been before being below between both could does doing down during each from further have having here into itself just more most other over same should some such than that their them then there these they this those through under until very what when where which while will with would your yours please make thanks thank want need like just also into only'.split(' '));
export function memoryHits(text, maxChars = 2500) {
  const dir = path.join(ROOT, 'mem', 'out');
  if (!fs.existsSync(dir)) return '';
  const words = [...new Set(String(text || '').toLowerCase().match(/[a-z][a-z0-9-]{3,}/g) || [])].filter((w) => !STOP.has(w)).slice(0, 6);
  if (!words.length) return '';
  const hits = []; let size = 0;
  for (const f of fs.readdirSync(dir).sort()) {
    for (const line of readMax(path.join(dir, f), 200_000).split('\n')) {
      const l = line.toLowerCase();
      const n = words.filter((w) => l.includes(w)).length;
      if (n >= Math.min(2, words.length)) { const s = `${f.slice(0, 3)}: ${line.trim().slice(0, 220)}`; hits.push(s); size += s.length; if (size > maxChars) break; }
    }
    if (size > maxChars) break;
  }
  return hits.join('\n').slice(0, maxChars);
}

// ---------- chat state ----------
export const DESIGN_RULE = 'Keep the current design (colours, layout, fonts, structure) unless the owner asks to change it.';
export const chatState = (chatId) => (chatId ? get('SELECT state FROM app_chat_state WHERE chat_id = ?', chatId)?.state || '' : '');
const STATE_SYS = 'You keep a compact working memory of one chat. Rewrite the CHAT STATE using the latest turn. Sections: Goal, Decisions, Design rules (colours, layout, fonts…), Done, Next, Open questions. '
  + `Always keep the rule "${DESIGN_RULE}" under Design rules. Short bullet points, at most 1500 words, no preface.`;
/** Refresh the chat state with a fast cheap model (background, never blocks the reply). */
export async function updateChatState(chatId, ask, reply, runCheap) {
  if (!chatId || !reply) return;
  const old = chatState(chatId) || `Design rules:\n- ${DESIGN_RULE}`;
  try {
    const out = await runCheap({ system: STATE_SYS, prompt: `CHAT STATE NOW:\n${old}\n\nOWNER:\n${String(ask).slice(0, 4000)}\n\nASSISTANT:\n${String(reply).slice(0, 6000)}\n\nWrite the new CHAT STATE.` });
    const s = String(out || '').trim();
    if (s.length > 40) run('INSERT INTO app_chat_state (chat_id, state, updated_at) VALUES (?, ?, ?) ON CONFLICT(chat_id) DO UPDATE SET state = excluded.state, updated_at = excluded.updated_at', chatId, s.slice(0, 12_000), Date.now());
  } catch (e) { logEvent('warn', `chat state ${chatId}: ${String(e.message).slice(0, 100)}`); }
}

// ---------- project files ----------
const FENCE = /```([\w+#.-]*)[^\n]*\n([\s\S]*?)```/g;
const pathOf = (lang, body) => {
  const first = body.split('\n')[0].trim();
  const m = first.match(/^(?:\/\/|#|<!--|\/\*|--)\s*(?:file:\s*)?([\w./-]+\.[a-z0-9]{1,6})\b/i);
  if (m) return m[1].replace(/^\.?\//, '');
  if (/^html?$/i.test(lang) && /<html|<!doctype/i.test(body)) return 'index.html';
  return null;
};
export const chatFiles = (chatId) => (chatId ? all('SELECT path, content FROM app_chat_files WHERE chat_id = ? ORDER BY path', chatId) : []);
/** Save the files a reply produced (full files with a path comment, or a standalone html page). */
export function saveReplyFiles(chatId, text) {
  if (!chatId) return [];
  const saved = [];
  for (const m of String(text || '').matchAll(FENCE)) {
    const p = pathOf(m[1], m[2]);
    if (!p || m[2].length < 40) continue;
    run('INSERT INTO app_chat_files (chat_id, path, content, updated_at) VALUES (?, ?, ?, ?) ON CONFLICT(chat_id, path) DO UPDATE SET content = excluded.content, updated_at = excluded.updated_at', chatId, p, m[2], Date.now());
    saved.push(p);
  }
  return saved;
}
export const EDIT_RULE = 'The project files are below. For this change, answer ONLY with edits to the existing files as SEARCH/REPLACE blocks, then one short line saying what changed:\n'
  + 'path/to/file.ext\n<<<<<<< SEARCH\n(exact existing lines)\n=======\n(new lines)\n>>>>>>> REPLACE\n'
  + `SEARCH must match the file exactly (copy it). Several blocks are fine. A new file: an empty SEARCH. ${DESIGN_RULE} Rewrite a whole file only if the owner asks for a rewrite.`;
export function filesContext(files, maxChars = 45_000) {
  let out = ''; for (const f of files) { const b = `\n=== FILE ${f.path} ===\n${f.content}\n`; if (out.length + b.length > maxChars) { out += `\n=== FILE ${f.path} (too long, not shown) ===\n`; continue; } out += b; }
  return out;
}
const BLOCK = /(?:^|\n)[`*]*([\w./-]+\.[a-z0-9]{1,6})[`*]*\s*\n(?:```[\w-]*\n)?<<<<<<< SEARCH\n([\s\S]*?)\n?=======\n([\s\S]*?)\n?>>>>>>> REPLACE/g;
/** Apply SEARCH/REPLACE blocks to the chat's files. Returns { edited:[path], failed:[path], diff } */
export function applyEdits(chatId, text) {
  const files = new Map(chatFiles(chatId).map((f) => [f.path, f.content]));
  const edited = new Set(); const failed = []; const diff = [];
  for (const m of String(text || '').matchAll(BLOCK)) {
    const p = m[1].replace(/^\.?\//, ''); const search = m[2]; const repl = m[3];
    const cur = files.get(p);
    if (cur == null && !search.trim()) { files.set(p, repl); edited.add(p); diff.push(`+++ ${p} (new)`, ...repl.split('\n').slice(0, 6).map((l) => `+${l}`)); continue; }
    if (cur == null) { failed.push(p); continue; }
    let idx = cur.indexOf(search);
    let s = search;
    if (idx < 0) { // tolerate trailing-space / indentation drift: match line by line, trimmed
      const want = search.split('\n').map((l) => l.trim()); const lines = cur.split('\n');
      for (let i = 0; i + want.length <= lines.length; i += 1) {
        if (want.every((w, j) => lines[i + j].trim() === w)) { s = lines.slice(i, i + want.length).join('\n'); idx = cur.indexOf(s); break; }
      }
    }
    if (idx < 0) { failed.push(p); continue; }
    files.set(p, cur.slice(0, idx) + repl + cur.slice(idx + s.length));
    edited.add(p);
    diff.push(`--- ${p}`, ...s.split('\n').slice(0, 4).map((l) => `-${l}`), ...repl.split('\n').slice(0, 6).map((l) => `+${l}`));
  }
  for (const p of edited) run('INSERT INTO app_chat_files (chat_id, path, content, updated_at) VALUES (?, ?, ?, ?) ON CONFLICT(chat_id, path) DO UPDATE SET content = excluded.content, updated_at = excluded.updated_at', chatId, p, files.get(p), Date.now());
  return { edited: [...edited], failed: [...new Set(failed)], diff: diff.join('\n').slice(0, 3000), files };
}

/** The context every model call gets: chat state, project index, memory notes, current files (for edits). */
export function contextBlock({ chatId, ask, withFiles }) {
  const parts = [];
  const state = chatState(chatId);
  parts.push(`=== CHAT STATE ===\n${state || `Design rules:\n- ${DESIGN_RULE}`}`);
  // 0.7.1: the knowledge base (overview of every app + the matching topic cards) replaces the bare project list
  const kb = kbContext(ask);
  parts.push(kb || `=== PROJECTS ===\n${projectIndex()}`);
  const mem = memoryHits(ask, 1500);
  if (mem) parts.push(`=== MEMORY NOTES (matching this message) ===\n${mem}`);
  if (withFiles) { const f = chatFiles(chatId); if (f.length) parts.push(`=== PROJECT FILES ===${filesContext(f)}\n\n${EDIT_RULE}`); }
  return parts.join('\n\n');
}

// ---------- 0.8.0: handoff to a chat website (the owner sends it) and bringing the reply back ----------
/** A compact handoff for a website: chat state + recent messages + current files (trimmed), within `limit` chars. */
export function handoffText({ chatId, messages = [], full = false, limit = 8000 }) {
  const cap = Math.max(1500, Math.min(200_000, Number(limit) || 8000));
  const ask = String(messages[messages.length - 1]?.content || '');
  const state = chatState(chatId) || `Design rules:\n- ${DESIGN_RULE}`;
  const files = chatFiles(chatId);
  const head = `Context from my assistant app (summary of our work so far):\n${state}`;
  const recent = messages.slice(-5, -1).map((m) => `${m.role === 'assistant' ? 'ASSISTANT' : 'ME'}: ${String(m.content).slice(0, full ? 6000 : 1200)}`).join('\n\n');
  const rule = files.length ? `\n\nWhen you change these files, keep the current design and answer with the changed parts (or full files with the path as a comment on the first line).` : '';
  const task = `\n\nMY REQUEST NOW:\n${ask}`;
  let budget = cap - head.length - task.length - rule.length - 200;
  let fileText = '';
  if (files.length && budget > 500) {
    const per = full ? budget : Math.min(budget, 4000);
    for (const f of files) { const b = `\n=== ${f.path} ===\n${f.content}`; if (fileText.length + b.length > per) { fileText += `\n=== ${f.path} (${f.content.length} chars, trimmed) ===\n${f.content.slice(0, Math.max(0, per - fileText.length - 120))}\n…`; break; } fileText += b; }
    budget -= fileText.length;
  }
  const rec = recent && budget > 300 ? `\n\nRECENT MESSAGES:\n${recent.slice(-Math.max(300, budget))}` : '';
  const out = `${head.slice(0, Math.max(800, cap / 2))}${rec}${fileText ? `\n\nCURRENT FILES:${fileText}` : ''}${rule}${task}`;
  return out.slice(0, cap);
}

/** A reply copied from a website: edits applied (or files saved). Returns what changed. */
export function takeWebReply(chatId, text) {
  const t = String(text || '');
  if (/<<<<<<< SEARCH/.test(t) && chatFiles(chatId).length) {
    const r = applyEdits(chatId, t);
    return { edited: r.edited, failed: r.failed, diff: r.diff, saved: [], html: r.files.get('index.html') || null };
  }
  const saved = saveReplyFiles(chatId, t);
  const html = saved.includes('index.html') ? chatFiles(chatId).find((f) => f.path === 'index.html')?.content : null;
  return { edited: [], failed: [], diff: '', saved, html };
}
