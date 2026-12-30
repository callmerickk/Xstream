// Aiden / June, the friend inside Xstream (31 Dec 2026). The app keeps no AI key: a signed-in phone asks the hub, and
// the hub answers with Groq accounts kept only for this (accounts.reserved = 'friend').
// - Kept accounts are hidden from every normal read of `accounts` (see hideKept in db.js): no worker job, test run,
//   fallback or health check takes them. They are read here through `main.accounts`.
// - POST friend/chat: streamed answer text (Server-Sent Events). POST friend/hear: speech to text.
//   Both on /api/xconnect/<p> and /x/api/xc/<p>, like the other Xconnect doors.
// - Logs hold only the time, how long it took, tokens and ok / error: never the words, the audio, the uid, a name or a key.
import crypto from 'node:crypto';
import { all, get, run, logEvent, setting, setSetting } from './db.js';
import { decrypt } from './secrets.js';
import { signedIn } from './xconnect.js';
import { invalidateAccounts, rebalanceReserves } from './scale.js';

export const FRIEND = 'friend';
const KEEP = 2;
const BASE = () => String(process.env.FRIEND_GROQ_BASE || 'https://api.groq.com/openai/v1').replace(/\/+$/, '');
const CHAT_MODELS = ['openai/gpt-oss-120b', 'openai/gpt-oss-20b'];
const HEAR_MODEL = 'whisper-large-v3-turbo';
const MAX_CHAT_BODY = 48 * 1024;
const MAX_AUDIO = 2 * 1024 * 1024;
const MAX_MESSAGES = 24;
const MAX_TOKENS = 700;
const PER_MIN = 12;
const PER_DAY = 80;
const ROLES = new Set(['system', 'user', 'assistant']);
const AUDIO = new Set(['audio/mp4', 'audio/m4a', 'audio/x-m4a', 'audio/wav', 'audio/x-wav', 'audio/wave', 'audio/vnd.wave']);

// ---------- the kept accounts ----------
export function keptAccounts() {
  return all("SELECT * FROM main.accounts WHERE reserved = ? AND status <> 'disabled' ORDER BY uses_today ASC, last_used ASC, id ASC", FRIEND);
}

/** Keep (on) or give back (off) one Groq account for Aiden. */
export function keepForFriend(id, on) {
  const a = get('SELECT * FROM main.accounts WHERE id = ?', Number(id));
  if (!a) return { error: 'Account not found.' };
  if (a.provider !== 'groq') return { error: 'Only Groq accounts can be kept for Aiden.' };
  run('UPDATE accounts SET reserved = ?, reserve = 0 WHERE id = ?', on ? FRIEND : '', a.id);
  setSetting('friend_picked', '1');   // the owner chose: the hub no longer picks by itself
  invalidateAccounts();
  try { rebalanceReserves('groq'); } catch { /* best effort */ }
  logEvent('info', `friend: account ${a.alias} ${on ? 'kept for Aiden' : 'given back to the workers'}`);
  return { ok: true, friend: Boolean(on) };
}

/** First start: keep the two Groq accounts with the least use today. Only once; after that the owner's switches decide. */
export function pickKeptOnce() {
  if (setting('friend_picked', '') === '1') return;
  const have = all('SELECT id FROM main.accounts WHERE reserved = ?', FRIEND).length;
  const free = all("SELECT id, alias FROM main.accounts WHERE provider = 'groq' AND COALESCE(reserved, '') = '' AND status NOT IN ('disabled', 'needs_check') ORDER BY uses_today ASC, last_used ASC, id ASC");
  const take = free.slice(0, Math.max(0, KEEP - have));
  for (const a of take) run('UPDATE accounts SET reserved = ?, reserve = 0 WHERE id = ?', FRIEND, a.id);
  if (have + take.length >= KEEP) setSetting('friend_picked', '1');
  invalidateAccounts();
  try { rebalanceReserves('groq'); } catch { /* best effort */ }
  logEvent('info', `friend: ${have + take.length} Groq account(s) kept for Aiden${take.length ? ` (${take.map((a) => a.alias).join(', ')})` : ''}`);
}

// A key that hit a limit rests (per model, in memory). Tried in order: least used first.
const resting = new Map();
const restKey = (a, model) => `${a.id}|${model}`;
const isResting = (a, model) => Number(resting.get(restKey(a, model)) || 0) > Date.now();
function rest(a, model, status, headers) {
  let s = Number(headers?.get?.('retry-after'));
  if (!Number.isFinite(s) || s <= 0) s = status === 429 ? 60 : status === 401 || status === 403 ? 600 : 20;
  resting.set(restKey(a, model), Date.now() + Math.min(s, 3600) * 1000);
  if (resting.size > 200) for (const [k, t] of resting) if (t < Date.now()) resting.delete(k);
  if (status === 401 || status === 403) run('UPDATE accounts SET last_error = ? WHERE id = ?', `friend: HTTP ${status}`, a.id);
}
const used = (a) => run('UPDATE accounts SET uses_today = uses_today + 1, last_used = ? WHERE id = ?', Date.now(), a.id);
const secretOf = (a) => { try { return a.secret_enc ? decrypt(a.secret_enc).trim() : ''; } catch { return ''; } };

// ---------- per person limits (in memory; the uid itself is never kept, only a hash) ----------
const hits = new Map();
const istDay = () => new Date(Date.now() + 5.5 * 3_600_000).toISOString().slice(0, 10);
function overLimit(kind, uid) {
  const k = `${kind}:${crypto.createHash('sha256').update(String(uid)).digest('hex').slice(0, 24)}`;
  const now = Date.now(); const day = istDay();
  let h = hits.get(k);
  if (!h || h.day !== day) h = { day, n: 0, min: [] };
  h.min = h.min.filter((t) => now - t < 60_000);
  if (h.min.length >= PER_MIN || h.n >= PER_DAY) { hits.set(k, h); return true; }
  h.min.push(now); h.n += 1; hits.set(k, h);
  if (hits.size > 20_000) hits.clear();
  return false;
}

// ---------- chat ----------
function cleanChat(body) {
  if (!body || typeof body !== 'object' || Array.isArray(body)) return null;
  const list = body.messages;
  if (!Array.isArray(list) || !list.length || list.length > MAX_MESSAGES) return null;
  const messages = [];
  for (const m of list) {
    if (!m || typeof m !== 'object' || !ROLES.has(m.role) || typeof m.content !== 'string') return null;
    messages.push({ role: m.role, content: m.content });
  }
  if (!messages.some((m) => m.role === 'user')) return null;
  let max = body.max === undefined ? 400 : Number(body.max);
  if (!Number.isFinite(max) || max < 1) return null;
  max = Math.min(MAX_TOKENS, Math.floor(max));
  return { messages, max };
}

async function openChat(messages, max, signal) {
  const keys = keptAccounts();
  if (!keys.length) return { busy: true };
  let bad = 0; let tried = 0;
  for (const model of CHAT_MODELS) {
    for (const a of keys) {
      if (isResting(a, model)) continue;
      const key = secretOf(a); if (!key) continue;
      tried += 1;
      const body = { model, messages, max_completion_tokens: max, temperature: 0.7, reasoning_effort: 'low', include_reasoning: false, stream: true, stream_options: { include_usage: true } };
      let r;
      for (let pass = 0; pass < 2; pass += 1) {
        try {
          r = await fetch(`${BASE()}/chat/completions`, {
            method: 'POST', signal: AbortSignal.any([signal, AbortSignal.timeout(15_000)]),
            headers: { Authorization: `Bearer ${key}`, 'Content-Type': 'application/json', Accept: 'text/event-stream' },
            body: JSON.stringify(body),
          });
        } catch (e) { if (signal.aborted) throw e; r = null; break; }
        if (r.status !== 400 || pass) break;
        // An older model answer may refuse a field: try once without the reasoning switches.
        const text = await r.text().catch(() => '');
        if (!/reasoning/i.test(text)) { r = { ok: false, status: 400, headers: r.headers }; break; }
        delete body.include_reasoning; delete body.reasoning_effort;
      }
      if (!r) continue;
      if (r.ok && r.body) return { r, a, model };
      if (r.status === 400) { bad += 1; continue; }
      rest(a, model, r.status, r.headers);
      try { await r.body?.cancel?.(); } catch { /* closed */ }
    }
  }
  return tried && bad === tried ? { bad: true } : { busy: true };
}

async function chat(req, res) {
  const t0 = Date.now();
  if (Number(req.headers['content-length'] || 0) > MAX_CHAT_BODY || Buffer.byteLength(JSON.stringify(req.body ?? '')) > MAX_CHAT_BODY) {
    res.status(413).json({ error: 'too big' }); return;
  }
  const c = cleanChat(req.body);
  if (!c) { res.status(400).json({ error: 'bad body' }); return; }
  if (overLimit('chat', req.uid)) { res.status(429).json({ error: 'slow down' }); return; }

  const ctrl = new AbortController();
  res.on('close', () => { if (!res.writableEnded) ctrl.abort(); });
  let open;
  try { open = await openChat(c.messages, c.max, ctrl.signal); } catch { return; }   // the phone left
  if (open.bad) { logEvent('warn', `friend chat: refused (400) after ${Date.now() - t0} ms`); res.status(400).json({ error: 'bad body' }); return; }
  if (open.busy) { logEvent('warn', `friend chat: busy after ${Date.now() - t0} ms`); res.status(503).json({ error: 'busy' }); return; }

  const { r, a, model } = open;
  used(a);
  res.status(200);
  res.set({ 'Content-Type': 'text/event-stream; charset=utf-8', 'Cache-Control': 'no-cache, no-transform', Connection: 'keep-alive', 'X-Accel-Buffering': 'no' });
  res.flushHeaders?.();
  const send = (o) => { res.write(`data: ${JSON.stringify(o)}\n\n`); res.flush?.(); };
  let first = 0; let tokens = 0; let done = false; let buf = '';
  try {
    const dec = new TextDecoder();
    for await (const part of r.body) {
      buf += dec.decode(part, { stream: true });
      let i;
      while ((i = buf.indexOf('\n')) >= 0) {
        const line = buf.slice(0, i).trim(); buf = buf.slice(i + 1);
        if (!line.startsWith('data:')) continue;
        const data = line.slice(5).trim();
        if (data === '[DONE]') { done = true; continue; }
        let j; try { j = JSON.parse(data); } catch { continue; }
        if (j.error) throw new Error('upstream error');
        const u = j.usage || j.x_groq?.usage; if (u) tokens = Number(u.total_tokens || 0) || tokens;
        const t = j.choices?.[0]?.delta?.content;   // only the answer text, never delta.reasoning
        if (typeof t === 'string' && t) { if (!first) first = Date.now() - t0; send({ t }); }
      }
    }
    if (ctrl.signal.aborted) throw new Error('phone left');
    send({ done: true });
    logEvent('info', `friend chat: ok in ${Date.now() - t0} ms, first text ${first || '-'} ms, ${tokens} tokens, ${model.split('/').pop()}${done ? '' : ' (no end mark)'}`);
  } catch (e) {
    if (ctrl.signal.aborted) logEvent('info', `friend chat: phone closed after ${Date.now() - t0} ms`);
    else { try { send({ error: 'busy' }); } catch { /* gone */ } logEvent('warn', `friend chat: broke after ${Date.now() - t0} ms`); }
  } finally {
    try { await r.body.cancel(); } catch { /* done */ }
    if (!res.writableEnded) res.end();
  }
}

// ---------- hear ----------
const LANGS = { english: 'en', hindi: 'hi', tamil: 'ta', telugu: 'te', malayalam: 'ml', kannada: 'kn', bengali: 'bn', marathi: 'mr', gujarati: 'gu', punjabi: 'pa', urdu: 'ur', nepali: 'ne', sinhala: 'si', assamese: 'as', sanskrit: 'sa', spanish: 'es', french: 'fr', german: 'de', italian: 'it', portuguese: 'pt', russian: 'ru', japanese: 'ja', korean: 'ko', chinese: 'zh', arabic: 'ar', turkish: 'tr', dutch: 'nl', polish: 'pl', indonesian: 'id', malay: 'ms', thai: 'th', vietnamese: 'vi', ukrainian: 'uk', swedish: 'sv', norwegian: 'no', danish: 'da', finnish: 'fi', greek: 'el', hebrew: 'he', persian: 'fa', czech: 'cs', romanian: 'ro', hungarian: 'hu', tagalog: 'tl', swahili: 'sw', filipino: 'tl' };
const langCode = (l) => { const s = String(l || '').trim().toLowerCase(); return /^[a-z]{2}$/.test(s) ? s : LANGS[s] || ''; };

function readAudio(req) {
  return new Promise((resolve, reject) => {
    const parts = []; let n = 0; let over = false;
    req.on('data', (c) => { if (over) return; n += c.length; if (n > MAX_AUDIO) { over = true; parts.length = 0; reject(Object.assign(new Error('too big'), { status: 413 })); req.resume(); return; } parts.push(c); });
    req.on('end', () => { if (!over) resolve(Buffer.concat(parts)); });
    req.on('error', reject);
  });
}

async function hear(req, res) {
  const t0 = Date.now();
  const type = String(req.headers['content-type'] || '').split(';')[0].trim().toLowerCase();
  if (!AUDIO.has(type)) { res.status(400).json({ error: 'send audio/mp4 or audio/wav' }); return; }
  if (Number(req.headers['content-length'] || 0) > MAX_AUDIO) { res.status(413).json({ error: 'too big' }); return; }
  const lang = String(req.query.lang || '').toLowerCase();
  if (lang && !/^[a-z]{2}$/.test(lang)) { res.status(400).json({ error: 'lang is two letters' }); return; }
  let audio;
  try { audio = await readAudio(req); } catch (e) { res.status(e.status || 400).json({ error: e.status === 413 ? 'too big' : 'bad body' }); return; }
  if (audio.length < 100) { res.status(400).json({ error: 'bad body' }); return; }
  if (overLimit('hear', req.uid)) { res.status(429).json({ error: 'slow down' }); return; }

  const ctrl = new AbortController();
  res.on('close', () => { if (!res.writableEnded) ctrl.abort(); });
  const wav = type.includes('wav');
  for (const a of keptAccounts()) {
    if (isResting(a, HEAR_MODEL)) continue;
    const key = secretOf(a); if (!key) continue;
    const form = new FormData();   // in memory only: the audio is never written to disk
    form.append('file', new Blob([audio], { type: wav ? 'audio/wav' : 'audio/mp4' }), wav ? 'speech.wav' : 'speech.m4a');
    form.append('model', HEAR_MODEL);
    form.append('temperature', '0');
    form.append('response_format', 'verbose_json');
    if (lang) form.append('language', lang);
    let r;
    try {
      r = await fetch(`${BASE()}/audio/transcriptions`, { method: 'POST', body: form, headers: { Authorization: `Bearer ${key}` }, signal: AbortSignal.any([ctrl.signal, AbortSignal.timeout(30_000)]) });
    } catch { if (ctrl.signal.aborted) return; continue; }
    if (r.status === 400) { logEvent('warn', `friend hear: refused (400) after ${Date.now() - t0} ms`); res.status(400).json({ error: 'bad audio' }); return; }
    if (!r.ok) { rest(a, HEAR_MODEL, r.status, r.headers); continue; }
    let j; try { j = await r.json(); } catch { continue; }
    used(a);
    const segs = Array.isArray(j.segments) ? j.segments : [];
    const silent = segs.length > 0 && segs.every((s) => Number(s.no_speech_prob) > 0.6);
    const text = silent ? '' : String(j.text || '').trim();
    logEvent('info', `friend hear: ok in ${Date.now() - t0} ms, ${audio.length >> 10} KB${text ? '' : ', nothing heard'}`);
    audio = null;
    res.json(text ? { text, lang: lang || langCode(j.language) || '' } : { text: '' });
    return;
  }
  audio = null;
  logEvent('warn', `friend hear: busy after ${Date.now() - t0} ms`);
  res.status(503).json({ error: 'busy' });
}

// ---------- doors ----------
export function mountFriend(app, { auth = signedIn } = {}) {
  try { pickKeptOnce(); } catch (e) { logEvent('warn', `friend: could not pick kept accounts: ${e.message}`); }
  const fb = async (req, res, next) => {
    res.set('Cache-Control', 'no-store');
    try { req.uid = await auth(req); } catch { res.status(401).json({ error: 'sign in again' }); return; }
    next();
  };
  const both = (p) => [`/api/xconnect/${p}`, `/x/api/xc/${p}`];
  app.post(both('friend/chat'), fb, (req, res) => { chat(req, res).catch(() => { if (!res.headersSent) res.status(503).json({ error: 'busy' }); else if (!res.writableEnded) res.end(); }); });
  app.post(both('friend/hear'), fb, (req, res) => { hear(req, res).catch(() => { if (!res.headersSent) res.status(503).json({ error: 'busy' }); }); });
  logEvent('info', `friend: chat and hear doors ready, ${keptAccounts().length} kept account(s)`);
}

/** One tiny answer after a start, to measure the first text from this server (logged, nothing else kept). */
export function selfTest(delayMs = 25_000) {
  setTimeout(async () => {
    if (!keptAccounts().length) return;
    const t0 = Date.now();
    try {
      const o = await openChat([{ role: 'user', content: 'Say hi in two words.' }], 30, AbortSignal.timeout(20_000));
      if (!o.r) { logEvent('warn', `friend self-test: ${o.bad ? 'refused' : 'busy'}`); return; }
      used(o.a);
      const dec = new TextDecoder(); let buf = ''; let first = 0;
      for await (const part of o.r.body) {
        buf += dec.decode(part, { stream: true });
        if (!first && /"content":"[^"]/.test(buf)) first = Date.now() - t0;
      }
      logEvent('info', `friend self-test: first text ${first ? (first / 1000).toFixed(2) : '-'} s, all ${((Date.now() - t0) / 1000).toFixed(2)} s, ${o.model.split('/').pop()}`);
    } catch (e) { logEvent('warn', `friend self-test failed: ${String(e.message).slice(0, 80)}`); }
  }, delayMs).unref();
}
