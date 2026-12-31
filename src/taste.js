// A Music guest's taste (H3, 31 Dec 2026). Without Google, Xstream Music keeps a small list here so it comes back after the
// app is installed again on the same phone: song ids (how often played, liked or not) and artist ids, under an id the phone
// makes (a hash of the phone's own random number for the app). No name, no phone number, no account.
// - PUT    /api/xconnect/taste/:id  {s:[[songId, plays, liked]], a:[artistId]}  -> {ok}
// - GET    /api/xconnect/taste/:id                                                -> {s, a} or 404
// - DELETE /api/xconnect/taste/:id                                                -> 204 (the phone's switch "Remember my taste")
// Each also at /x/api/xc/taste/:id (the Cloudflare door). Guests may have no Xstream account, so a sign-in is checked when
// the phone sends one and otherwise the limits per address are tighter. Only a hash of the id is stored; a list nobody
// read or wrote for a year is deleted. Logs hold no ids, songs or addresses.
import express from 'express';
import crypto from 'node:crypto';
import path from 'node:path';
import { DATA_DIR, logEvent } from './db.js';
import { signedIn } from './xconnect.js';

const { DatabaseSync } = await import('node:sqlite');
const ID = /^[a-f0-9]{32}$/;
const SONG = /^[A-Za-z0-9_-]{11}$/;
const ARTIST = /^UC[A-Za-z0-9_-]{22}$/;
const MAX_SONGS = 100;
const MAX_ARTISTS = 40;
const MAX_ROWS = 500_000;
const KEEP_MS = 365 * 86_400_000;

let d;
const q = (sql, ...a) => d.prepare(sql).get(...a);
const x = (sql, ...a) => d.prepare(sql).run(...a);
const now = () => Date.now();
const key = (id) => crypto.createHash('sha256').update(`mt:${id}`).digest('hex');

const hits = new Map();
function limited(k, max, ms) {
  const t = now(); const h = hits.get(k);
  if (!h || t - h.at > ms) { hits.set(k, { at: t, n: 1 }); return false; }
  h.n += 1; return h.n > max;
}
setInterval(() => { const t = now(); for (const [k, h] of hits) if (t - h.at > 86_400_000) hits.delete(k); }, 600_000).unref();

function open(file) {
  d = new DatabaseSync(file || path.join(DATA_DIR, 'music-taste.db'));
  d.exec(`PRAGMA journal_mode=WAL; PRAGMA busy_timeout=5000; PRAGMA secure_delete=ON;
  CREATE TABLE IF NOT EXISTS taste(k TEXT PRIMARY KEY, v TEXT NOT NULL, at INTEGER NOT NULL);
  CREATE INDEX IF NOT EXISTS taste_at ON taste(at);`);
}

export function sweep() {
  const r = x('DELETE FROM taste WHERE at<?', now() - KEEP_MS);
  if (r.changes) logEvent('info', `music taste: ${r.changes} unused lists removed`);
  return Number(r.changes || 0);
}

/** Only well-formed ids go in; anything else is dropped, never stored. */
export function clean(body) {
  const s = []; const seen = new Set();
  for (const e of Array.isArray(body?.s) ? body.s : []) {
    if (!Array.isArray(e) || !SONG.test(String(e[0])) || seen.has(e[0])) continue;
    seen.add(e[0]);
    const n = Math.min(999, Math.max(1, Math.trunc(Number(e[1])) || 1));
    s.push([e[0], n, e[2] === 1 ? 1 : 0]);
    if (s.length >= MAX_SONGS) break;
  }
  const a = [...new Set((Array.isArray(body?.a) ? body.a : []).map(String).filter((v) => ARTIST.test(v)))].slice(0, MAX_ARTISTS);
  return { s, a };
}

export function mountTaste(app, file) {
  open(file); sweep();
  setInterval(() => { try { sweep(); } catch (e) { logEvent('warn', `music taste sweep: ${e.message}`); } }, 24 * 3_600_000).unref();

  // Through the Cloudflare door the person's address comes in x-xg-ip (as in guest.js); the door itself gets a wider limit.
  const ipOf = (req) => String(req.headers['x-xg-ip'] || req.ip || '').slice(0, 60);
  const gate = async (req, res, next) => {
    const id = String(req.params.id || '');
    if (!ID.test(id)) { res.status(404).json({ error: 'gone' }); return; }
    let uid = null;
    if (req.headers.authorization) {
      try { uid = await signedIn(req); } catch { res.status(401).json({ error: 'sign in again' }); return; }
    }
    // Signed in: the same limit per account as the other Xconnect doors. A guest: tighter, per address.
    const busy = uid ? limited(`mt:${uid}`, 60, 60_000) : (limited(`mt:${ipOf(req)}`, 20, 60_000) || limited(`mtd:${ipOf(req)}`, 300, 86_400_000) || limited(`mt!${req.ip}`, 300, 60_000));
    if (busy) { res.status(429).json({ error: 'slow down' }); return; }
    req.k = key(id); res.set('Cache-Control', 'no-store'); next();
  };
  const doors = ['/api/xconnect/taste/:id', '/x/api/xc/taste/:id'];

  app.put(doors, gate, express.json({ limit: '16kb' }), (req, res) => {
    const v = clean(req.body);
    if (!v.s.length && !v.a.length) { res.status(400).json({ error: 'nothing to keep' }); return; }
    if (!q('SELECT 1 FROM taste WHERE k=?', req.k) && Number(q('SELECT COUNT(*) AS n FROM taste').n) >= MAX_ROWS) { res.status(507).json({ error: 'full' }); return; }
    x('INSERT INTO taste(k,v,at) VALUES(?,?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v, at=excluded.at', req.k, JSON.stringify(v), now());
    res.json({ ok: true });
  });
  app.get(doors, gate, (req, res) => {
    const r = q('SELECT v FROM taste WHERE k=?', req.k);
    if (!r) { res.status(404).json({ error: 'gone' }); return; }
    x('UPDATE taste SET at=? WHERE k=?', now(), req.k);
    res.type('application/json').send(r.v);
  });
  app.delete(doors, gate, (req, res) => { x('DELETE FROM taste WHERE k=?', req.k); res.status(204).end(); });
}

/** At start: an old list goes and a new one stays. */
export function selfTest() {
  const k = key('0'.repeat(32));
  x('INSERT OR REPLACE INTO taste(k,v,at) VALUES(?,?,?)', k, '{"s":[],"a":[]}', now() - KEEP_MS - 1);
  sweep();
  if (q('SELECT 1 FROM taste WHERE k=?', k)) throw new Error('the music taste sweep did not delete');
}
