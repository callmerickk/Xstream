// Xcoder AI 0.4: chats run on the hub. A send creates a chat job that runs to the end even when the phone goes
// away; the app streams it (SSE) or polls it and reattaches when the chat is opened again.
//  - Stop: cancels the job and keeps the text so far.
//  - When every model is out of limits the job is saved as "paused" with its partial text. Continue (or the hub's
//    own retry when a model frees up) resumes from where it stopped, not from the start.

import crypto from 'node:crypto';
import { all, get, run, db, logEvent } from './db.js';
import { decrypt } from './secrets.js';
import { getProvider } from './providers/index.js';
import { rankedModels } from './appapi.js';
import { modeModels, filesText } from './appapi2.js';

db.exec(`CREATE TABLE IF NOT EXISTS app_chat_jobs (id TEXT PRIMARY KEY, chat_id TEXT, mode TEXT, status TEXT NOT NULL, text TEXT DEFAULT '',
  model TEXT, notes TEXT DEFAULT '[]', messages TEXT, model_id INTEGER, error TEXT, tries INTEGER DEFAULT 0, retry_at INTEGER DEFAULT 0,
  created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)`);
db.exec('CREATE INDEX IF NOT EXISTS app_chat_jobs_chat ON app_chat_jobs(chat_id, created_at)');

const SYSTEM = {
  chat: 'You are Xcoder AI, the owner\'s personal assistant. Be clear and concise. Use Markdown; put code in fenced blocks.',
  code: 'You are Xcoder AI in Code mode: a senior engineer. Give complete, working code in fenced blocks with the file path on the first line as a comment, then a one-line summary.',
};
const CONTINUE = 'Your previous answer was cut off. Continue exactly where it stopped. Do not repeat anything already written and do not add a preface: start with the very next character.';
const PAUSED_NOTE = 'Every model is out of limits right now. Saved: tap Continue, or it carries on by itself when a model frees up.';

const live = new Map();   // id -> { ac, listeners:Set<fn>, text, model, notes, cancelled }

function usableAccount(provider, model) {
  const now = Date.now();
  let rows = all("SELECT * FROM accounts WHERE provider = ? AND status NOT IN ('disabled','needs_check') AND (cooldown_until IS NULL OR cooldown_until < ?) ORDER BY uses_today ASC, id ASC", provider, now);
  if (provider === 'custom') { const alias = String(model || '').split('|')[0]; rows = rows.filter((a) => a.alias === alias); }
  return rows[0] || null;
}

function stripOverlap(base, add) {
  const a = String(add || '');
  const tail = String(base || '').slice(-400);
  for (let n = Math.min(tail.length, a.length); n >= 20; n -= 1) if (tail.endsWith(a.slice(0, n))) return a.slice(n);
  return a;
}

function emit(id, ev) { const l = live.get(id); if (l) for (const fn of l.listeners) { try { fn(ev); } catch { /* listener gone */ } } }

function save(id, fields) {
  const keys = Object.keys(fields);
  run(`UPDATE app_chat_jobs SET ${keys.map((k) => `${k} = ?`).join(', ')}, updated_at = ? WHERE id = ?`, ...keys.map((k) => fields[k]), Date.now(), id);
}

/** Put the finished answer into the synced chat too, so a reinstall or another phone sees it. */
function patchChat(job) {
  const c = get('SELECT body FROM app_chats WHERE id = ?', job.chat_id || '');
  if (!c?.body) return;
  let body; try { body = JSON.parse(c.body); } catch { return; }
  let hit = false;
  for (const m of body) if (m && m.job === job.id) { m.text = job.text; m.model = job.model || m.model; m.jobStatus = job.status; hit = true; }
  if (hit) run('UPDATE app_chats SET body = ?, updated_at = ? WHERE id = ?', JSON.stringify(body).slice(0, 900_000), Date.now(), job.chat_id);
}

export function jobOut(row, from = 0) {
  if (!row) return null;
  const l = live.get(row.id);
  const text = l ? l.text : String(row.text || '');
  let notes = []; try { notes = JSON.parse(row.notes || '[]'); } catch { notes = []; }
  return { id: row.id, chatId: row.chat_id, mode: row.mode, status: row.status, model: l?.model || row.model || '', notes: l?.notes || notes,
    text: text.slice(Math.max(0, Number(from) || 0)), len: text.length, error: row.error || '' };
}

async function runJob(id) {
  if (live.has(id)) return;
  const row = get('SELECT * FROM app_chat_jobs WHERE id = ?', id);
  if (!row) return;
  const mode = row.mode === 'code' ? 'code' : 'chat';
  let messages; try { messages = JSON.parse(row.messages || '[]'); } catch { messages = []; }
  let notes; try { notes = JSON.parse(row.notes || '[]'); } catch { notes = []; }
  const st = { ac: new AbortController(), listeners: live.get(id)?.listeners || new Set(), text: String(row.text || ''), model: row.model || '', notes, cancelled: false };
  live.set(id, st);
  save(id, { status: 'running', error: null });
  emit(id, { status: 'running' });

  let order = mode === 'code' ? modeModels('code') : rankedModels();
  const wanted = Number(row.model_id);
  if (wanted) { const i = order.findIndex((m) => m.id === wanted); if (i > 0) order = [order[i], ...order.slice(0, i), ...order.slice(i + 1)]; }
  let lastFlush = 0; let prev = null; let finished = false;
  const flush = (force) => { if (force || Date.now() - lastFlush > 1000) { lastFlush = Date.now(); save(id, { text: st.text, model: st.model, notes: JSON.stringify(st.notes) }); } };

  for (const m of order.slice(0, 14)) {
    if (st.cancelled) break;
    const provider = getProvider(m.provider);
    const account = usableAccount(m.provider, m.model);
    if (!provider || !account) continue;
    if (prev) { const n = `${prev.name} reached its limit — continued on ${m.name}`; st.notes.push(n); emit(id, { note: n }); }
    st.model = `${m.name}${m.providerLabel ? ` · ${m.providerLabel}` : ''}`;
    emit(id, { model: st.model });
    const base = st.text;
    const msgs = [{ role: 'system', content: SYSTEM[mode] }, ...messages,
      ...(base ? [{ role: 'assistant', content: base }, { role: 'user', content: CONTINUE }] : [])];
    let part = ''; const t0 = Date.now();
    try {
      const secret = account.secret_enc ? decrypt(account.secret_enc) : null;
      const out = await provider.run({
        messages: msgs, prompt: msgs[msgs.length - 1].content, system: SYSTEM[mode], account, secret, model: m.model, signal: st.ac.signal,
        jobId: `chat-${id}`,
        onProgress: (full) => {
          const t = String(full || ''); if (t.length <= part.length) return;
          const before = st.text; part = t; st.text = base + (base ? stripOverlap(base, part) : part);
          if (st.text.startsWith(before)) emit(id, { t: st.text.slice(before.length) }); else emit(id, { sync: st.text });
          flush(false);
        },
      });
      const text = String(out?.text || '');
      if (text.length >= part.length) {
        const before = st.text; part = text; st.text = base + (base ? stripOverlap(base, part) : part);
        if (st.text.startsWith(before)) { if (st.text.length > before.length) emit(id, { t: st.text.slice(before.length) }); } else emit(id, { sync: st.text });
      }
      if (!part.trim()) throw new Error('empty answer');
      run('UPDATE accounts SET uses_today = uses_today + 1, last_used = ? WHERE id = ?', Date.now(), account.id);
      run('INSERT INTO app_requests (at, provider, model, ok, ms) VALUES (?, ?, ?, 1, ?)', Date.now(), m.provider, m.model, Date.now() - t0);
      finished = true;
      break;
    } catch (err) {
      if (st.cancelled) break;
      const kind = provider.classify ? provider.classify(err) : 'other';
      run('INSERT INTO app_requests (at, provider, model, ok, ms) VALUES (?, ?, ?, 0, ?)', Date.now(), m.provider, m.model, Date.now() - t0);
      if (['rate', 'limit', 'quota'].includes(kind)) run('UPDATE models SET cooldown_until = ? WHERE id = ?', Date.now() + 15 * 60_000, m.id);
      logEvent('warn', `app chat job ${id}: ${m.provider}/${m.name} ${kind} (${String(err?.message || '').slice(0, 100)}) → next model, ${st.text.length} chars kept`);
      flush(true);
      prev = m;
    }
  }

  let status; let error = null;
  if (st.cancelled) status = 'cancelled';
  else if (finished) status = 'done';
  else {
    status = 'paused'; error = PAUSED_NOTE;
    const tries = Number(get('SELECT tries FROM app_chat_jobs WHERE id = ?', id)?.tries || 0) + 1;
    save(id, { tries, retry_at: Date.now() + Math.min(30, 2 ** tries) * 60_000 });
  }
  save(id, { status, text: st.text, model: st.model, notes: JSON.stringify(st.notes), error });
  emit(id, { status, error, done: true });
  live.delete(id);
  patchChat(get('SELECT * FROM app_chat_jobs WHERE id = ?', id));
}

export function createChatJob({ chatId, messages, mode, modelId, files }) {
  const msgs = (Array.isArray(messages) ? messages : []).slice(-30)
    .map((m) => ({ role: m.role === 'assistant' ? 'assistant' : 'user', content: String(m.content || '').slice(0, 60000) }));
  if (!msgs.length) throw new Error('no messages');
  const ft = filesText(files);
  if (ft) msgs[msgs.length - 1].content = `${ft}\n\n${msgs[msgs.length - 1].content}`;
  const id = crypto.randomBytes(10).toString('hex');
  const now = Date.now();
  run('INSERT INTO app_chat_jobs (id, chat_id, mode, status, text, messages, model_id, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)',
    id, String(chatId || '').slice(0, 64), mode === 'code' ? 'code' : 'chat', 'running', '', JSON.stringify(msgs), Number(modelId) || null, now, now);
  void runJob(id).catch((e) => { logEvent('error', `app chat job ${id} crashed: ${e.message}`); save(id, { status: 'paused', error: PAUSED_NOTE, retry_at: Date.now() + 60_000 }); live.delete(id); });
  return id;
}

export function cancelChatJob(id) {
  const l = live.get(id);
  if (l) { l.cancelled = true; l.ac.abort(new Error('cancelled')); return true; }
  const row = get('SELECT status FROM app_chat_jobs WHERE id = ?', id);
  if (row && row.status === 'paused') { save(id, { status: 'cancelled' }); return true; }
  return false;
}

export function continueChatJob(id) {
  const row = get('SELECT * FROM app_chat_jobs WHERE id = ?', id);
  if (!row) return false;
  if (live.has(id)) return true;
  if (!['paused', 'cancelled', 'failed'].includes(row.status)) return false;
  save(id, { status: 'running', retry_at: 0 });
  void runJob(id).catch(() => {});
  return true;
}

export function subscribe(id, fn) {
  const l = live.get(id);
  if (!l) return () => {};
  l.listeners.add(fn);
  return () => l.listeners.delete(fn);
}
export const isLive = (id) => live.has(id);

// Boot: a job that was running when the hub restarted is resumed right away (from its saved text).
for (const r of all("SELECT id FROM app_chat_jobs WHERE status = 'running'")) run("UPDATE app_chat_jobs SET status = 'paused', retry_at = ? WHERE id = ?", Date.now(), r.id);

// Auto-retry: paused jobs carry on by themselves once a model is free (backoff 2, 4, 8 … 30 min).
setInterval(() => {
  try {
    if (!rankedModels().length) return;
    const due = all("SELECT id FROM app_chat_jobs WHERE status = 'paused' AND retry_at > 0 AND retry_at < ? AND created_at > ? ORDER BY retry_at ASC LIMIT 2",
      Date.now(), Date.now() - 48 * 3600_000);
    for (const r of due) { logEvent('info', `app chat job ${r.id}: a model is free again → resuming`); continueChatJob(r.id); }
  } catch (e) { logEvent('warn', `app chat retry: ${e.message}`); }
}, 60_000).unref();
