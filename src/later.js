// Xconnect "send later" (H4, 31 Dec 2026). The phone seals the message for the chat first (its words and key never come
// here), then leaves the ready message with its time. At that time this server puts it in the chat for the phone, and
// wakes the others' phones, so it still goes when the sending phone is off. The phone keeps its own copy as the backup
// (FriendPost.kt) and asks here before it sends that one, so a message never goes twice.
// - POST   /api/xconnect/later      {chat, at, text (sealed), n, title}  -> {id}       (503 while the Firebase key is missing)
// - GET    /api/xconnect/later/:id                                      -> {state}    wait · sent · gone
// - DELETE /api/xconnect/later/:id                                      -> {was}      taken back (409 when already sent)
// Each also at /x/api/xc/later... (the Cloudflare door). Same sign-in check as the other Xconnect doors; 50 waiting a
// person, at most 31 days ahead. Logs hold no words, chats, uids or keys.
import express from 'express';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { DATA_DIR, logEvent } from './db.js';
import { signedIn } from './xconnect.js';
import { push } from './fcm.js';

const { DatabaseSync } = await import('node:sqlite');
const DB_URL = process.env.XCONNECT_DB_URL || 'https://streamx-d976a-default-rtdb.asia-southeast1.firebasedatabase.app';
const KEY_FILE = path.join(DATA_DIR, 'firebase-key.json');
const CHAT = /^[A-Za-z0-9_-]{3,120}$/;
const ID = /^[A-Za-z0-9_-]{24}$/;
const MAX_WAIT = 50;
const AHEAD = 31 * 86_400_000;
const GIVE_UP = 6 * 3_600_000;

let d; let phones = null;
const q = (sql, ...a) => d.prepare(sql).get(...a);
const qa = (sql, ...a) => d.prepare(sql).all(...a);
const x = (sql, ...a) => d.prepare(sql).run(...a);
const now = () => Date.now();

const hits = new Map();
function limited(k, max, ms) {
  const t = now(); const h = hits.get(k);
  if (!h || t - h.at > ms) { hits.set(k, { at: t, n: 1 }); return false; }
  h.n += 1; return h.n > max;
}
setInterval(() => { const t = now(); for (const [k, h] of hits) if (t - h.at > 3_600_000) hits.delete(k); }, 600_000).unref();

function open(file) {
  d = new DatabaseSync(file || path.join(DATA_DIR, 'xc-later.db'));
  d.exec(`PRAGMA journal_mode=WAL; PRAGMA busy_timeout=5000; PRAGMA secure_delete=ON;
  CREATE TABLE IF NOT EXISTS later(id TEXT PRIMARY KEY, uid TEXT NOT NULL, chat TEXT NOT NULL, at INTEGER NOT NULL, text TEXT NOT NULL,
    n TEXT NOT NULL, title TEXT NOT NULL, state TEXT NOT NULL DEFAULT 'wait', tries INTEGER NOT NULL DEFAULT 0, next INTEGER NOT NULL DEFAULT 0, done INTEGER NOT NULL DEFAULT 0);
  CREATE INDEX IF NOT EXISTS later_due ON later(state, at);
  CREATE INDEX IF NOT EXISTS later_uid ON later(uid, state);`);
  // The message's own key and time, made once on the first try: a retry writes the same place again, never a second copy.
  for (const c of ['mkey TEXT', 'mat INTEGER']) { try { d.exec(`ALTER TABLE later ADD COLUMN ${c}`); } catch { /* already there */ } }
  // The phones' wake-up addresses live with the private space (guest.js); only read here.
  try { phones = new DatabaseSync(path.join(DATA_DIR, 'guest.db'), { readOnly: true }); } catch { phones = null; }
}

// ── the database, as the owner's service account (the same key the calls use) ──
let key; let access = { t: '', till: 0 };
function loadKey() { if (key === undefined) { try { key = JSON.parse(fs.readFileSync(KEY_FILE, 'utf8')); } catch { key = null; } } return key; }
export const ready = () => !!loadKey();
async function dbToken() {
  const k = loadKey(); if (!k) throw new Error('no key');
  if (access.till > now() + 60_000) return access.t;
  const b = (o) => Buffer.from(JSON.stringify(o)).toString('base64url'); const n = Math.floor(now() / 1000);
  const body = `${b({ alg: 'RS256', typ: 'JWT' })}.${b({ iss: k.client_email, scope: 'https://www.googleapis.com/auth/firebase.database https://www.googleapis.com/auth/userinfo.email', aud: 'https://oauth2.googleapis.com/token', iat: n, exp: n + 3600 })}`;
  const sig = crypto.createSign('RSA-SHA256').update(body).sign(k.private_key, 'base64url');
  const r = await fetch('https://oauth2.googleapis.com/token', { method: 'POST', signal: AbortSignal.timeout(10_000), body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: `${body}.${sig}` }) });
  const j = await r.json().catch(() => ({})); if (!r.ok || !j.access_token) throw new Error(`google ${r.status}`);
  access = { t: j.access_token, till: now() + (j.expires_in || 3600) * 1000 }; return access.t;
}
let db = async (method, p, body) => {
  const r = await fetch(`${DB_URL}/social/${p}.json?access_token=${encodeURIComponent(await dbToken())}`, { method, signal: AbortSignal.timeout(12_000), headers: { 'content-type': 'application/json' }, body: body === undefined ? undefined : JSON.stringify(body) });
  if (r.status === 401) access = { t: '', till: 0 };
  if (!r.ok) throw new Error(`db ${r.status}`);
  return r.json();
};
/** For the test only: the database and the wake-ups without Google. */
export function _fake(f, p) { db = f; if (p) wake = p; }

let wake = (uid) => {
  if (!phones) return;
  try { for (const p of phones.prepare('SELECT address FROM phones WHERE uid=?').all(uid)) push(p.address, 'msg'); } catch { /* the wake-up is a bonus */ }
};

/** A Firebase-style key (time first, so it sorts with the phones' own), made once per row. */
const PUSH = '-0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz';
function pushId(t) {
  let a = ''; for (let i = 0; i < 8; i += 1) { a = PUSH[t % 64] + a; t = Math.floor(t / 64); }
  const r = crypto.randomBytes(12); for (let i = 0; i < 12; i += 1) a += PUSH[r[i] % 64];
  return a;
}

/** Puts one message in its chat, as its sender, and wakes the others. */
async function deliver(row) {
  const members = await db('GET', `chats/${row.chat}/members`);
  if (!members || typeof members !== 'object' || !members[row.uid]) { x("UPDATE later SET state='gone', done=? WHERE id=?", now(), row.id); return 'gone'; }
  // 0.9.84 (review): the key and time are made once; if Google takes it but the answer is lost, the next try
  // writes the same key with PUT, so the chat never gets it twice.
  if (!row.mkey) { row.mkey = pushId(now()); row.mat = now(); x('UPDATE later SET mkey=?, mat=? WHERE id=? AND mkey IS NULL', row.mkey, row.mat, row.id); row = q('SELECT * FROM later WHERE id=?', row.id) || row; }
  const t = row.mat || now();
  // Taken back in the meantime (the phone asked while this one was on its way)? Then nothing goes.
  const claim = x("UPDATE later SET state='sending' WHERE id=? AND state='wait'", row.id);
  if (!claim.changes) return 'skip';
  try {
    await db('PUT', `msgs/${row.chat}/${row.mkey}`, { from: row.uid, n: row.n, text: row.text, at: t });
  } catch (e) { x("UPDATE later SET state='wait' WHERE id=?", row.id); throw e; }
  x("UPDATE later SET state='sent', done=? WHERE id=?", t, row.id);
  for (const m of Object.keys(members)) {
    if (m === row.uid) continue;
    db('PUT', `inbox/${m}/${row.mkey}`, { t: 'msg', from: row.uid, fromName: row.n, item: row.chat, title: row.title, about: '', aboutName: '', plan: '', at: 0, code: '', sent: t }).catch(() => {});
    wake(m);
  }
  return 'sent';
}

export async function tick() {
  if (!ready()) return 0;
  const t = now(); let n = 0;
  for (const row of qa("SELECT * FROM later WHERE state='wait' AND at<=? AND next<=? ORDER BY at LIMIT 50", t, t)) {
    try { if ((await deliver(row)) === 'sent') n += 1; } catch (e) {
      const gone = t - row.at > GIVE_UP;
      x(`UPDATE later SET tries=tries+1, next=?${gone ? ", state='gone', done=?" : ''} WHERE id=?`, ...(gone ? [t + 60_000, t, row.id] : [t + 60_000, row.id]));
      logEvent('warn', `xconnect send later: not yet (${String(e.message).slice(0, 40)})${gone ? ', given up' : ''}`);
    }
  }
  x("DELETE FROM later WHERE state IN ('sent','gone') AND done<?", t - 2 * 86_400_000);
  if (n) logEvent('info', `xconnect send later: ${n} sent`);
  return n;
}

export function mountLater(app, file) {
  open(file);
  // A message left "sending" by a restart goes back to waiting; the phone's own copy is still there as the backup.
  x("UPDATE later SET state='wait' WHERE state='sending'");
  let busy = false;
  setInterval(async () => { if (busy) return; busy = true; try { await tick(); } catch (e) { logEvent('warn', `xconnect send later: ${e.message}`); } busy = false; }, 15_000).unref();

  const fb = async (req, res, next) => {
    try { req.uid = await signedIn(req); } catch { res.status(401).json({ error: 'sign in again' }); return; }
    if (limited(`xl:${req.uid}`, 120, 60_000)) { res.status(429).json({ error: 'slow down' }); return; }
    res.set('Cache-Control', 'no-store'); next();
  };
  const doors = (p) => [`/api/xconnect/later${p}`, `/x/api/xc/later${p}`];
  const mine = (req, res, next) => {
    const id = String(req.params.id || ''); const r = ID.test(id) ? q('SELECT id, uid, state FROM later WHERE id=?', id) : null;
    if (!r || r.uid !== req.uid) { res.status(404).json({ state: 'gone' }); return; }
    req.row = r; next();
  };

  app.post(doors(''), fb, express.json({ limit: '24kb' }), (req, res) => {
    if (!ready()) { res.status(503).json({ error: 'not ready' }); return; }
    const b = req.body || {}; const at = Number(b.at); const chat = String(b.chat || ''); const text = b.text;
    if (!CHAT.test(chat) || typeof text !== 'string' || !text || text.length > 16_000) { res.status(400).json({ error: 'what?' }); return; }
    if (!Number.isSafeInteger(at) || at < now() + 20_000 || at > now() + AHEAD) { res.status(400).json({ error: 'when?' }); return; }
    if (Number(q("SELECT COUNT(*) AS n FROM later WHERE uid=? AND state='wait'", req.uid).n) >= MAX_WAIT) { res.status(429).json({ error: 'too many waiting' }); return; }
    const id = crypto.randomBytes(18).toString('base64url');
    x('INSERT INTO later(id,uid,chat,at,text,n,title) VALUES(?,?,?,?,?,?,?)', id, req.uid, chat, at, text, String(b.n || '').slice(0, 80), String(b.title || '').slice(0, 120));
    res.json({ id });
  });
  app.get(doors('/:id'), fb, mine, (req, res) => res.json({ state: req.row.state === 'sending' ? 'wait' : req.row.state }));
  app.delete(doors('/:id'), fb, mine, (req, res) => {
    const r = x("DELETE FROM later WHERE id=? AND state='wait'", req.row.id);
    if (r.changes) { res.json({ was: 'wait' }); return; }
    res.status(409).json({ was: req.row.state === 'sending' ? 'sent' : req.row.state });
  });
}
