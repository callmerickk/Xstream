// Xconnect (28 Dec 2026): usernames, and the private space's chats with people who don't have the app.
// - /api/xconnect/name, /find: Xconnect usernames (Firebase-signed-in phones).
// - /x/            the chat page (web/x). The app shows the same page inside the private space, so a feature is built once.
// - /x/api/*       its API. A person is only a random token: no Firebase uid, email or name is kept with a private space.
// The Cloudflare Pages address passes every request on to /x/ (see web/x/PAGES.md).
// Kept in its own database (data/guest.db) and folder (data/guest-files), apart from the hub's own data.
import express from 'express';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { ROOT, DATA_DIR, logEvent } from './db.js';
import { signedIn } from './xconnect.js';
import { fcmReady, push as fcmPush } from './fcm.js';

const { DatabaseSync } = await import('node:sqlite');
const FILES = path.join(DATA_DIR, 'guest-files');
const WEB = path.join(ROOT, 'web', 'x');
const MAX_FILE = 20 * 1024 * 1024;
const MAX_CHAT_FILES = 300 * 1024 * 1024;
const RING_MS = 40_000;

let d;
const q = (sql, ...a) => d.prepare(sql).get(...a);
const qa = (sql, ...a) => d.prepare(sql).all(...a);
const x = (sql, ...a) => d.prepare(sql).run(...a);
const now = () => Date.now();
const rnd = (n = 24) => crypto.randomBytes(n).toString('base64url');
const sha = (s) => crypto.createHash('sha256').update(String(s)).digest('hex');
const pinHash = (chat, pin) => crypto.scryptSync(String(pin), `xg:${chat}`, 24).toString('hex');
const NAME = /^[a-z0-9._]{3,20}$/;
const cleanName = (s) => String(s || '').trim().replace(/^@/, '').toLowerCase();
const label = (s, n = 20) => String(s || '').replace(/[\u0000-\u001f\u007f\u200b-\u200f\u202a-\u202e\u2066-\u2069]/g, '').trim().slice(0, n);
const RESERVED = new Set(['admin', 'xconnect', 'xstream', 'streamx', 'support', 'help', 'official', 'api', 'static']);

function open() {
  fs.mkdirSync(FILES, { recursive: true });
  d = new DatabaseSync(path.join(DATA_DIR, 'guest.db'));
  d.exec(`PRAGMA journal_mode=WAL; PRAGMA busy_timeout=5000; PRAGMA foreign_keys=ON;
  CREATE TABLE IF NOT EXISTS names(name TEXT PRIMARY KEY, uid TEXT NOT NULL UNIQUE, at INTEGER NOT NULL);
  CREATE TABLE IF NOT EXISTS owners(id TEXT PRIMARY KEY, tok TEXT NOT NULL UNIQUE, name TEXT UNIQUE, paused INTEGER DEFAULT 0, at INTEGER NOT NULL);
  CREATE TABLE IF NOT EXISTS chats(id TEXT PRIMARY KEY, owner TEXT NOT NULL REFERENCES owners(id) ON DELETE CASCADE, tok TEXT NOT NULL UNIQUE, pin TEXT,
    guest TEXT NOT NULL, her TEXT NOT NULL, me TEXT NOT NULL DEFAULT 'Friend', state TEXT NOT NULL DEFAULT 'new', clear_h INTEGER DEFAULT 0,
    read_o INTEGER DEFAULT 0, read_g INTEGER DEFAULT 0, got_o INTEGER DEFAULT 0, got_g INTEGER DEFAULT 0, at INTEGER NOT NULL, last INTEGER NOT NULL);
  CREATE INDEX IF NOT EXISTS chats_owner ON chats(owner,last);
  CREATE TABLE IF NOT EXISTS msgs(id INTEGER PRIMARY KEY AUTOINCREMENT, chat TEXT NOT NULL REFERENCES chats(id) ON DELETE CASCADE, who TEXT NOT NULL, kind TEXT NOT NULL,
    text TEXT NOT NULL DEFAULT '', meta TEXT NOT NULL DEFAULT '{}', reply INTEGER, react TEXT NOT NULL DEFAULT '{}', cid TEXT, at INTEGER NOT NULL);
  CREATE INDEX IF NOT EXISTS msgs_chat ON msgs(chat,id);
  CREATE TABLE IF NOT EXISTS files(id TEXT PRIMARY KEY, chat TEXT NOT NULL REFERENCES chats(id) ON DELETE CASCADE, msg INTEGER, name TEXT, type TEXT, size INTEGER, at INTEGER);
  CREATE TABLE IF NOT EXISTS push(ep TEXT PRIMARY KEY, chat TEXT NOT NULL REFERENCES chats(id) ON DELETE CASCADE, at INTEGER);
  CREATE TABLE IF NOT EXISTS phones(address TEXT PRIMARY KEY, uid TEXT NOT NULL, at INTEGER NOT NULL);
  CREATE INDEX IF NOT EXISTS phones_uid ON phones(uid);
  CREATE TABLE IF NOT EXISTS kv(k TEXT PRIMARY KEY, v TEXT NOT NULL);`);
  // Messages are locked on the phones (web/x/e2.js). Here are only public keys, and copies of a chat's key that this server can't open.
  d.exec(`PRAGMA secure_delete=ON;
  CREATE TABLE IF NOT EXISTS devs(ref TEXT NOT NULL, id TEXT NOT NULL, r TEXT NOT NULL, pub TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY(ref,id));
  CREATE TABLE IF NOT EXISTS wraps(chat TEXT NOT NULL REFERENCES chats(id) ON DELETE CASCADE, kid TEXT NOT NULL, dev TEXT NOT NULL, by TEXT NOT NULL, w TEXT NOT NULL, PRIMARY KEY(chat,kid,dev));`);
  if (!qa('PRAGMA table_info(chats)').some((c) => c.name === 'kid')) d.exec('ALTER TABLE chats ADD COLUMN kid TEXT');
  if (!qa('PRAGMA table_info(chats)').some((c) => c.name === 'wall')) d.exec('ALTER TABLE chats ADD COLUMN wall TEXT');
  // 0.9.83 (H6, C4): "Show when I'm online" for each side (0 = shown, the old way).
  if (!qa('PRAGMA table_info(chats)').some((c) => c.name === 'hide_o')) { d.exec('ALTER TABLE chats ADD COLUMN hide_o INTEGER DEFAULT 0'); d.exec('ALTER TABLE chats ADD COLUMN hide_g INTEGER DEFAULT 0'); }
}

// ── limits (in memory) ──
const hits = new Map();
function limited(key, max, ms) {
  const t = now(); const l = (hits.get(key) || []).filter((v) => t - v < ms); l.push(t); hits.set(key, l);
  if (hits.size > 20_000) for (const [k, v] of hits) if (t - v[v.length - 1] > 3_600_000) hits.delete(k);
  return l.length > max;
}
// Behind our own Pages address every visitor would look like one Cloudflare address, so its header counts (only for limits).
const ip = (req) => String(req.headers['x-xg-ip'] || req.ip || '').slice(0, 60);

// ── live links ──
const live = new Map();   // 'o:<owner>' or 'g:<chat>' -> Set of responses
const rings = new Map();  // chat -> { by, video, at }
const emit = (key, ev) => { const s = live.get(key); if (!s) return 0; const line = `data: ${JSON.stringify(ev)}\n\n`; for (const r of s) r.write(line); return s.size; };
const other = (c, who) => (who === 'o' ? `g:${c.id}` : `o:${c.owner}`);
const both = (c, ev) => { emit(`g:${c.id}`, { chat: c.id, ...ev }); emit(`o:${c.owner}`, { chat: c.id, ...ev }); };
const online = (key) => (live.get(key)?.size || 0) > 0;

// ── web push without any content: it only wakes her page's worker, which then asks this server what's new ──
let vapid;
function vapidKeys() {
  if (vapid) return vapid;
  const row = q('SELECT v FROM kv WHERE k=?', 'vapid');
  if (row) vapid = JSON.parse(row.v);
  else {
    const { publicKey, privateKey } = crypto.generateKeyPairSync('ec', { namedCurve: 'P-256' });
    const j = publicKey.export({ format: 'jwk' });
    vapid = { pub: Buffer.concat([Buffer.from([4]), Buffer.from(j.x, 'base64url'), Buffer.from(j.y, 'base64url')]).toString('base64url'), jwk: privateKey.export({ format: 'jwk' }) };
    x('INSERT INTO kv(k,v) VALUES(?,?)', 'vapid', JSON.stringify(vapid));
  }
  return vapid;
}
export function vapidHeader(endpoint, keys, t = Date.now()) {
  const b = (o) => Buffer.from(JSON.stringify(o)).toString('base64url');
  const body = `${b({ typ: 'JWT', alg: 'ES256' })}.${b({ aud: new URL(endpoint).origin, exp: Math.floor(t / 1000) + 12 * 3600, sub: 'https://github.com/callmerickk/Xstream' })}`;
  const sig = crypto.sign('sha256', Buffer.from(body), { key: crypto.createPrivateKey({ key: keys.jwk, format: 'jwk' }), dsaEncoding: 'ieee-p1363' }).toString('base64url');
  return `vapid t=${body}.${sig}, k=${keys.pub}`;
}
// Only the browsers' own push services: a made-up address must not make this server call other machines.
const PUSH_HOST = /(^|\.)(googleapis\.com|push\.apple\.com|mozilla\.com|notify\.windows\.com)$/;
const pushOk = (u) => { try { const v = new URL(u); return v.protocol === 'https:' && !v.port && PUSH_HOST.test(v.hostname); } catch { return false; } };
async function wake(chat, urgent) {
  for (const p of qa('SELECT ep FROM push WHERE chat=?', chat)) {
    try {
      const r = await fetch(p.ep, { method: 'POST', redirect: 'error', signal: AbortSignal.timeout(10_000), headers: { Authorization: vapidHeader(p.ep, vapidKeys()), TTL: urgent ? '40' : '86400', Urgency: 'high', 'Content-Length': '0' } });
      if (r.status === 404 || r.status === 410) x('DELETE FROM push WHERE ep=?', p.ep);
    } catch { /* tried once: the message itself waits on the server */ }
  }
}

// ── who is asking ──
function who(req) {
  const t = String(req.headers.authorization || '').replace(/^Bearer\s+/i, '');
  if (t.length < 20) return null;
  const h = sha(t);
  const o = q('SELECT * FROM owners WHERE tok=?', h); if (o) return { r: 'o', o };
  const c = q('SELECT * FROM chats WHERE tok=?', h); if (c) return { r: 'g', c };
  return null;
}
const need = (role) => (req, res, next) => {
  const w = who(req);
  if (!w || (role && w.r !== role)) { res.status(401).json({ error: 'gone' }); return; }
  req.w = w; next();
};
/** The chat asked for, if this person is in it. */
function chatOf(req, res, next) {
  const c = req.w.r === 'g' ? req.w.c : q('SELECT * FROM chats WHERE id=? AND owner=?', String(req.params.id || ''), req.w.o.id);
  if (!c || (req.w.r === 'g' && req.params.id !== c.id)) { res.status(404).json({ error: 'gone' }); return; }
  req.c = c; next();
}
const open_ = (req, res, next) => { if (req.c.state !== 'ok') { res.status(403).json({ error: 'not accepted yet' }); return; } next(); };

const FILE_MS = 24 * 3_600_000;
const SEALED = /^e1\.[\w-]{12}\.[\w-]{38,24000}$/;
const isSealed = (v, max = 24_000) => typeof v === 'string' && v.length <= max && SEALED.test(v);
const HIDDEN = '🔒 Message';   // what an older app shows for a locked message
const split = (re) => { const a = {}; const b = {}; for (const [k, v] of Object.entries(re)) (isSealed(v) ? b : a)[k] = v; return { react: a, re: b }; };
const msgOut = (m) => ({ id: m.id, who: m.who, kind: m.kind, ...(isSealed(m.text) ? { text: m.kind === 'text' ? HIDDEN : '', e: m.text } : { text: m.text }), meta: JSON.parse(m.meta), reply: m.reply, ...split(JSON.parse(m.react)), cid: m.cid, at: m.at });
/** The chat's phones, and the locked copies of its key for the one asking. */
const devsOf = (c) => qa('SELECT id,r,pub FROM devs WHERE ref=? OR ref=? ORDER BY at', c.id, c.owner);
const keysOut = (c, dev) => ({ kid: c.kid || '', devs: devsOf(c), have: qa('SELECT kid,dev FROM wraps WHERE chat=?', c.id).map((w) => `${w.kid}:${w.dev}`), wraps: dev ? qa('SELECT kid,by,w FROM wraps WHERE chat=? AND dev=?', c.id, String(dev).slice(0, 20)) : [] });
/** A chat as [r] sees it: she never gets the name he gave her, he sees both. */
const chatOut = (c, r) => ({
  id: c.id, state: c.state, clear: c.clear_h, at: c.at, last: c.last,
  me: r === 'o' ? c.me : c.guest, peer: r === 'o' ? c.her : c.me, guest: r === 'o' ? c.guest : undefined, pin: r === 'g' ? !!c.pin : undefined,
  wall: c.wall ? JSON.parse(c.wall) : null, read: r === 'o' ? c.read_g : c.read_o, got: r === 'o' ? c.got_g : c.got_o, online: !c.hide_o && !c.hide_g && online(r === 'o' ? `g:${c.id}` : `o:${c.owner}`),
  hide: !!(r === 'o' ? c.hide_o : c.hide_g),
});
function addMsg(c, w, kind, text, meta = {}, reply = null, cid = null) {
  const t = now();
  const id = Number(x('INSERT INTO msgs(chat,who,kind,text,meta,reply,cid,at) VALUES(?,?,?,?,?,?,?,?)', c.id, w, kind, text, JSON.stringify(meta), reply, cid, t).lastInsertRowid);
  x('UPDATE chats SET last=? WHERE id=?', t, c.id);
  const m = msgOut(q('SELECT * FROM msgs WHERE id=?', id));
  both(c, { t: 'msg', m });
  if (w === 'o' && !online(`g:${c.id}`)) wake(c.id, false);
  return m;
}
const dropFile = (id) => fs.rm(path.join(FILES, id), { force: true }, () => {});
function dropMsgs(rows) { for (const m of rows) { for (const f of qa('SELECT id FROM files WHERE msg=?', m.id)) { dropFile(f.id); x('DELETE FROM files WHERE id=?', f.id); } x('DELETE FROM msgs WHERE id=?', m.id); } }
function dropChat(c) {
  both(c, { t: 'gone' });
  for (const f of qa('SELECT id FROM files WHERE chat=?', c.id)) dropFile(f.id);
  x('DELETE FROM devs WHERE ref=?', c.id); x('DELETE FROM chats WHERE id=?', c.id); rings.delete(c.id);
}
function sweep() {
  for (const c of qa('SELECT id,clear_h FROM chats WHERE clear_h>0')) {
    const old = qa('SELECT id FROM msgs WHERE chat=? AND at<?', c.id, now() - c.clear_h * 3_600_000);
    if (old.length) { dropMsgs(old); const full = q('SELECT * FROM chats WHERE id=?', c.id); both(full, { t: 'cleared', upto: old[old.length - 1].id }); }
  }
  // 0.9.83 (H6, C2): any file (not photos, videos or voice) stays 24 hours; its message stays and says Expired.
  for (const f of qa("SELECT f.id, f.msg, f.chat FROM files f JOIN msgs m ON m.id=f.msg WHERE m.kind='file' AND f.at<?", now() - FILE_MS)) {
    dropFile(f.id); x('DELETE FROM files WHERE id=?', f.id);
    const m = q('SELECT * FROM msgs WHERE id=?', f.msg); if (!m) continue;
    x('UPDATE msgs SET meta=? WHERE id=?', JSON.stringify({ ...JSON.parse(m.meta), gone: 1 }), m.id);
    const c = q('SELECT * FROM chats WHERE id=?', f.chat); if (c) both(c, { t: 'meta', id: m.id, meta: { ...JSON.parse(m.meta), gone: 1 } });
  }
  // Requests nobody answered for a week, and refused ones after a day.
  for (const c of qa("SELECT * FROM chats WHERE (state='new' AND last<?) OR (state='no' AND last<?)", now() - 7 * 86_400_000, now() - 86_400_000)) dropChat(c);
}

// ── the second relay (Cloudflare's, the one Watch together already uses): for networks that can't reach this server's own ──
let second = { at: 0, l: [] };
export const turnOnly = (l) => (Array.isArray(l) ? l : l ? [l] : []).map((s) => ({ ...s, urls: [].concat(s.urls || []).filter((u) => /^turns?:/.test(u) && !/:53(\?|$)/.test(u)) })).filter((s) => s.urls.length && s.username && s.credential).map(({ urls, username, credential }) => ({ urls, username, credential }));
async function secondRelay() {
  if (now() - second.at < 3_600_000) return second.l;
  try {
    const r = await fetch('https://streamx-home.callmerick093.workers.dev/turn', { signal: AbortSignal.timeout(5_000), headers: { 'x-sx': 'sx-home-1' } });
    const j = await r.json(); second = { at: now(), l: r.ok ? turnOnly(j.iceServers || j) : [] };
  } catch { second = { at: now() - 3_540_000, l: second.l }; }   // asked again in a minute
  return second.l;
}

// ── GIFs and stickers: searched here, so only the picture itself is loaded from Tenor ──
const gifCache = new Map();
const TENOR = /https:\/\/media\d*\.tenor\.com\/(?:m\/)?([A-Za-z0-9_-]{8,}?)(AAAA[A-Za-z0-9])\/[A-Za-z0-9._%-]+\.gif/g;
export function tenorHits(html) {
  const by = new Map();
  for (const m of html.replace(/\\u002F/gi, '/').matchAll(TENOR)) { if (!by.has(m[1])) by.set(m[1], new Map()); by.get(m[1]).set(m[2], m[0]); }
  return [...by.values()].map((v) => { const full = v.get('AAAAC') || v.get('AAAAd') || [...v.values()][0]; return { p: v.get('AAAAM') || v.get('AAAA1') || full, f: full }; }).slice(0, 36);
}
async function gifs(term, sticker) {
  const slug = (term || (sticker ? 'love' : 'reaction')).toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '').slice(0, 60) || 'reaction';
  const key = `${slug}-${sticker ? 'stickers' : 'gifs'}`; const c = gifCache.get(key);
  if (c && now() - c.at < 6 * 3_600_000) return c.l;
  const r = await fetch(`https://tenor.com/search/${key}`, { signal: AbortSignal.timeout(9_000), headers: { 'User-Agent': 'Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36', 'Accept-Language': 'en-US,en;q=0.9' } });
  if (!r.ok) throw new Error(`tenor ${r.status}`);
  const l = tenorHits(await r.text()); if (gifCache.size > 400) gifCache.clear(); if (l.length) gifCache.set(key, { at: now(), l });
  return l;
}
const gifUrl = (u) => /^https:\/\/media\d*\.tenor\.com\/[A-Za-z0-9._%/-]{10,200}\.gif$/.test(u);

export function mountGuest(app) {
  open(); sweep(); setInterval(() => { try { sweep(); } catch (e) { logEvent('warn', `xg sweep: ${e.message}`); } }, 10 * 60_000).unref();

  // ───────── Xconnect usernames ─────────
  const fb = async (req, res, next) => {
    try { req.uid = await signedIn(req); } catch { res.status(401).json({ error: 'sign in again' }); return; }
    if (limited(`n:${req.uid}`, 60, 60_000)) { res.status(429).json({ error: 'slow down' }); return; } next();
  };
  // Two doors: the hub's own path, and /x/api/xc/* for phones whose network can't reach this server directly (they come over
  // the Cloudflare address, which only leads to /x/).
  const both_ = (p) => [`/api/xconnect/${p}`, `/x/api/xc/${p}`];
  app.get(both_('name'), fb, (req, res) => res.json({ name: q('SELECT name FROM names WHERE uid=?', req.uid)?.name || '' }));
  app.get(both_('free/:name'), fb, (req, res) => {
    const n = cleanName(req.params.name); const h = q('SELECT uid FROM names WHERE name=?', n);
    const free = NAME.test(n) && !RESERVED.has(n) && (!h || h.uid === req.uid);
    const ideas = free ? [] : [`${n}.x`, `the${n}`, `${n}${10 + crypto.randomInt(89)}`, `${n}_1`].map((s) => s.slice(0, 20)).filter((s) => NAME.test(s) && !q('SELECT 1 FROM names WHERE name=?', s)).slice(0, 3);
    res.json({ free, ideas });
  });
  app.post(both_('name'), fb, (req, res) => {
    const n = cleanName(req.body?.name);
    if (!NAME.test(n) || RESERVED.has(n)) { res.status(400).json({ error: 'bad name' }); return; }
    // One step in the database: two people asking for the same name at the same moment can't both get it.
    try { x('INSERT INTO names(name,uid,at) VALUES(?,?,?) ON CONFLICT(uid) DO UPDATE SET name=excluded.name, at=excluded.at', n, req.uid, now()); } catch { res.status(409).json({ error: 'taken' }); return; }
    res.json({ name: n });
  });
  app.get(both_('find/:name'), fb, (req, res) => {
    if (limited(`f:${req.uid}`, 30, 3_600_000)) { res.status(429).json({ error: 'slow down' }); return; }
    const h = q('SELECT uid,name FROM names WHERE name=?', cleanName(req.params.name));
    if (!h) { res.status(404).json({ error: 'nobody' }); return; } res.json({ uid: h.uid, name: h.name });
  });

  // ───────── calls when the app is closed: only "wake up" goes through Google, never who or what ─────────
  app.post(both_('push'), fb, (req, res) => {
    const a = String(req.body?.address || ''); if (!/^[\w:-]{60,400}$/.test(a)) { res.status(400).json({ error: 'not an address' }); return; }
    x('INSERT INTO phones(address,uid,at) VALUES(?,?,?) ON CONFLICT(address) DO UPDATE SET uid=excluded.uid, at=excluded.at', a, req.uid, now());
    for (const p of qa('SELECT address FROM phones WHERE uid=? ORDER BY at DESC LIMIT 100 OFFSET 6', req.uid)) x('DELETE FROM phones WHERE address=?', p.address);
    res.json({ ready: fcmReady() });
  });
  app.post(both_('wake'), fb, (req, res) => {
    const k = String(req.body?.k || ''); const to = k === 'test' ? req.uid : String(req.body?.to || '').slice(0, 128);
    if (!['call', 'msg', 'test'].includes(k) || !to) { res.status(400).json({ error: 'what?' }); return; }
    if (limited(`wk:${req.uid}`, 60, 60_000) || limited(`wk:${req.uid}:${to}:${k}`, k === 'msg' ? 30 : 6, 60_000)) { res.status(429).json({ error: 'slow down' }); return; }
    const go = () => { for (const p of qa('SELECT address FROM phones WHERE uid=?', to)) fcmPush(p.address, k).then((r) => { if (r === 'gone') x('DELETE FROM phones WHERE address=?', p.address); }); };
    if (k === 'test') setTimeout(go, 10_000).unref(); else go();
    res.json({ ok: 1 });   // says nothing about whether that person exists
  });

  // ───────── private space ─────────
  const r = express.Router();
  r.use((req, res, next) => { res.set('Cache-Control', 'no-store'); if (limited(`ip:${ip(req)}`, 600, 60_000)) { res.status(429).json({ error: 'slow down' }); return; } next(); });

  r.post('/owner/new', async (req, res) => {
    // Only a signed-in app may make one, but which account it was is not written down.
    let uid; try { uid = await signedIn(req); } catch { res.status(401).json({ error: 'sign in again' }); return; }
    if (limited(`own:${uid}`, 5, 86_400_000)) { res.status(429).json({ error: 'slow down' }); return; }
    const id = rnd(9); const token = rnd(); x('INSERT INTO owners(id,tok,at) VALUES(?,?,?)', id, sha(token), now()); res.json({ id, token });
  });
  r.get('/owner', need('o'), (req, res) => res.json({ name: req.w.o.name || '', paused: !!req.w.o.paused }));
  r.delete('/owner', need('o'), (req, res) => { for (const c of qa('SELECT * FROM chats WHERE owner=?', req.w.o.id)) dropChat(c); x('DELETE FROM devs WHERE ref=?', req.w.o.id); x('DELETE FROM owners WHERE id=?', req.w.o.id); res.json({ ok: 1 }); });
  r.post('/owner/name', need('o'), (req, res) => {
    const n = cleanName(req.body?.name); if (!NAME.test(n) || RESERVED.has(n)) { res.status(400).json({ error: 'bad name' }); return; }
    if (limited(`on:${req.w.o.id}`, 30, 3_600_000)) { res.status(429).json({ error: 'slow down' }); return; }
    try { x('UPDATE owners SET name=? WHERE id=?', n, req.w.o.id); } catch { res.status(409).json({ error: 'taken' }); return; } res.json({ name: n });
  });
  r.post('/owner/paused', need('o'), (req, res) => { x('UPDATE owners SET paused=? WHERE id=?', req.body?.on ? 1 : 0, req.w.o.id); res.json({ ok: 1 }); });
  r.get('/chats', need('o'), (req, res) => res.json({ chats: qa("SELECT * FROM chats WHERE owner=? AND state!='no' ORDER BY last DESC", req.w.o.id).map((c) => {
    const l = q('SELECT * FROM msgs WHERE chat=? ORDER BY id DESC LIMIT 1', c.id);
    return { ...chatOut(c, 'o'), msg: l ? msgOut(l) : null, unread: q("SELECT COUNT(*) n FROM msgs WHERE chat=? AND who='g' AND id>?", c.id, c.read_o).n };
  }).filter((c) => c.msg || c.state === 'ok') }));   // someone who opened the page but wrote nothing isn't shown
  r.post('/chat/:id/accept', need('o'), chatOf, (req, res) => {
    x("UPDATE chats SET state='ok', me=?, her=? WHERE id=?", label(req.body?.me) || 'Friend', label(req.body?.her) || req.c.guest, req.c.id);
    both(req.c, { t: 'chat' }); wake(req.c.id, false); res.json({ ok: 1 });
  });
  r.post('/chat/:id/refuse', need('o'), chatOf, (req, res) => { x("UPDATE chats SET state='no', last=? WHERE id=?", now(), req.c.id); x('DELETE FROM push WHERE chat=?', req.c.id); both(req.c, { t: 'chat' }); res.json({ ok: 1 }); });
  r.post('/chat/:id/names', need('o'), chatOf, (req, res) => { x('UPDATE chats SET me=?, her=? WHERE id=?', label(req.body?.me) || req.c.me, label(req.body?.her) || req.c.her, req.c.id); both(req.c, { t: 'chat' }); res.json({ ok: 1 }); });

  // ───────── her side ─────────
  const nobody = (res) => res.status(404).json({ error: 'nobody' });
  const owner = (n) => { const o = q('SELECT * FROM owners WHERE name=?', cleanName(n)); return o && !o.paused ? o : null; };
  const slowIp = (k, max, ms) => (req, res, next) => { if (limited(`${k}:${ip(req)}`, max, ms) || limited(`${k}!${req.ip}`, max * 15, ms)) { res.status(429).json({ error: 'slow down' }); return; } next(); };
  r.get('/who/:name', slowIp('who', 40, 600_000), (req, res) => (owner(req.params.name) ? res.json({ ok: 1 }) : nobody(res)));
  r.post('/guest/new', slowIp('new', 8, 3_600_000), (req, res) => {
    const o = owner(req.body?.to); if (!o) { nobody(res); return; }
    const name = label(req.body?.name); if (!name || req.body?.adult !== true) { res.status(400).json({ error: 'name and age' }); return; }
    if (q("SELECT COUNT(*) n FROM chats WHERE owner=? AND state='new'", o.id).n >= 40) { res.status(429).json({ error: 'busy' }); return; }
    const id = rnd(9); const token = rnd(); const t = now();
    x('INSERT INTO chats(id,owner,tok,guest,her,at,last) VALUES(?,?,?,?,?,?,?)', id, o.id, sha(token), name, name, t, t); res.json({ id, token });
  });
  r.post('/chat/:id/pin', need('g'), chatOf, (req, res) => {
    const pin = String(req.body?.pin || ''); if (!/^\d{4,8}$/.test(pin)) { res.status(400).json({ error: '4 to 8 digits' }); return; }
    x('UPDATE chats SET pin=? WHERE id=?', pinHash(req.c.id, pin), req.c.id); both(req.c, { t: 'chat' }); res.json({ ok: 1 });
  });
  // Back in after clearing the browser: his username, her name and her PIN. Few tries, and the old browser is signed out.
  r.post('/guest/back', slowIp('back', 10, 3_600_000), (req, res) => {
    const o = q('SELECT * FROM owners WHERE name=?', cleanName(req.body?.to)); const name = label(req.body?.name).toLowerCase(); const pin = String(req.body?.pin || '');
    const fail = () => res.status(403).json({ error: 'no match' });
    if (!o || !name || !pin) { fail(); return; }
    if (limited(`bk:${o.id}:${name}`, 6, 3_600_000)) { res.status(429).json({ error: 'slow down' }); return; }
    const c = qa("SELECT * FROM chats WHERE owner=? AND pin IS NOT NULL AND state!='no'", o.id).find((v) => v.guest.toLowerCase() === name && crypto.timingSafeEqual(Buffer.from(v.pin), Buffer.from(pinHash(v.id, pin))));
    if (!c) { fail(); return; }
    const token = rnd(); x('UPDATE chats SET tok=? WHERE id=?', sha(token), c.id); x('DELETE FROM push WHERE chat=?', c.id);
    // The PIN lets her in, but opens nothing: the other phone has to allow this one first.
    for (const v of qa('SELECT id FROM devs WHERE ref=?', c.id)) x('DELETE FROM wraps WHERE chat=? AND dev=?', c.id, v.id); x('DELETE FROM devs WHERE ref=?', c.id); res.json({ id: c.id, token });
  });
  r.get('/push/key', (req, res) => res.json({ key: vapidKeys().pub }));
  r.post('/push', need('g'), (req, res) => {
    const ep = String(req.body?.endpoint || ''); if (ep.length > 1000 || !pushOk(ep)) { res.status(400).json({ error: 'not a push address' }); return; }
    if (q('SELECT COUNT(*) n FROM push WHERE chat=?', req.w.c.id).n > 5) x('DELETE FROM push WHERE chat=?', req.w.c.id);
    x('INSERT INTO push(ep,chat,at) VALUES(?,?,?) ON CONFLICT(ep) DO UPDATE SET chat=excluded.chat', ep, req.w.c.id, now()); res.json({ ok: 1 });
  });
  /** What her notification should say. */
  r.get('/peek', need('g'), (req, res) => {
    const c = req.w.c; const ring = rings.get(c.id); const l = q("SELECT * FROM msgs WHERE chat=? AND who='o' AND id>? ORDER BY id DESC LIMIT 1", c.id, c.read_g);
    res.json({ id: c.id, peer: c.me, state: c.state, ring: ring && ring.by === 'o' && now() - ring.at < RING_MS ? { video: ring.video } : null, n: q("SELECT COUNT(*) n FROM msgs WHERE chat=? AND who='o' AND id>?", c.id, c.read_g).n, last: l ? msgOut(l) : null });
  });

  // ───────── the chat, for both ─────────
  r.get('/chat/:id', need(), chatOf, (req, res) => {
    const before = Number(req.query.before) || 0; const after = Number(req.query.after) || 0;
    const rows = after ? qa('SELECT * FROM msgs WHERE chat=? AND id>? ORDER BY id LIMIT 500', req.c.id, after)
      : qa('SELECT * FROM msgs WHERE chat=? AND (?=0 OR id<?) ORDER BY id DESC LIMIT 60', req.c.id, before, before).reverse();
    const ring = rings.get(req.c.id);
    res.json({ chat: { ...chatOut(req.c, req.w.r), ...keysOut(req.c, req.query.dev) }, msgs: rows.map(msgOut), ring: ring && ring.by !== req.w.r && now() - ring.at < RING_MS ? { video: ring.video } : null });
  });
  // ───────── end-to-end encryption: this server keeps public keys and passes locked copies on ─────────
  r.post('/dev', need(), (req, res) => {
    const id = String(req.body?.id || ''); const pub = String(req.body?.pub || ''); const ref = req.w.r === 'o' ? req.w.o.id : req.w.c.id;
    if (!/^[\w-]{87}$/.test(pub) || crypto.createHash('sha256').update(pub).digest('base64url').slice(0, 12) !== id) { res.status(400).json({ error: 'bad key' }); return; }
    if (limited(`dev:${ref}`, 20, 3_600_000)) { res.status(429).json({ error: 'slow down' }); return; }
    if (!q('SELECT 1 FROM devs WHERE ref=? AND id=?', ref, id)) {
      x('INSERT INTO devs(ref,id,r,pub,at) VALUES(?,?,?,?,?)', ref, id, req.w.r, pub, now());
      for (const v of qa('SELECT id FROM devs WHERE ref=? ORDER BY at DESC LIMIT 50 OFFSET 6', ref)) { x('DELETE FROM devs WHERE ref=? AND id=?', ref, v.id); x('DELETE FROM wraps WHERE dev=?', v.id); }
      for (const c of req.w.r === 'g' ? [req.w.c] : qa('SELECT * FROM chats WHERE owner=?', ref)) both(c, { t: 'keys' });
    }
    res.json({ ok: 1 });
  });
  r.post('/chat/:id/keys', need(), chatOf, (req, res) => {
    const kid = String(req.body?.kid || ''); const by = String(req.body?.by || ''); const w = Object.entries(req.body?.w || {}).slice(0, 20); const l = devsOf(req.c);
    if (limited(`keys:${req.w.r}:${req.c.id}`, 60, 600_000)) { res.status(429).json({ error: 'slow down' }); return; }
    if (!/^[\w-]{12}$/.test(kid) || !l.some((v) => v.id === by && v.r === req.w.r) || !w.every(([to, v]) => l.some((o) => o.id === to) && /^[\w-]{80}$/.test(v))) { res.status(400).json({ error: 'bad key' }); return; }
    const known = kid === req.c.kid || q('SELECT 1 FROM wraps WHERE chat=? AND kid=?', req.c.id, kid);
    if (!known) { if ((req.c.kid || '') !== String(req.body?.was || '')) { res.status(409).json({ error: 'another key' }); return; } x('UPDATE chats SET kid=? WHERE id=?', kid, req.c.id); }
    for (const [to, v] of w) x('INSERT INTO wraps(chat,kid,dev,by,w) VALUES(?,?,?,?,?) ON CONFLICT(chat,kid,dev) DO UPDATE SET by=excluded.by, w=excluded.w', req.c.id, kid, to, by, v);
    both(req.c, { t: 'keys' }); res.json({ ok: 1 });
  });
  // Messages from before: each phone locks its own ones, once.
  const older = (req, res, next) => {
    if (limited(`old:${req.w.r}:${req.c.id}`, 300, 60_000)) { res.status(429).json({ error: 'slow down' }); return; }
    const m = q('SELECT * FROM msgs WHERE id=? AND chat=?', Number(req.params.m), req.c.id); if (!m || !req.c.kid) { res.status(404).json({ error: 'gone' }); return; } req.m = m; next();
  };
  r.post('/chat/:id/seal/:m', need(), chatOf, older, (req, res) => {
    const { m } = req; const e = req.body?.e; const re = JSON.parse(m.react); const mine = req.body?.re;
    if (e && isSealed(e) && m.who === req.w.r && ['text', 'gif', 'sticker'].includes(m.kind) && !isSealed(m.text)) x('UPDATE msgs SET text=? WHERE id=?', e, m.id);
    if (mine && isSealed(mine, 200) && re[req.w.r] && !isSealed(re[req.w.r])) x('UPDATE msgs SET react=? WHERE id=?', JSON.stringify({ ...re, [req.w.r]: mine }), m.id);
    res.json({ ok: 1 });
  });
  r.post('/chat/:id/sealfile/:m', need(), chatOf, older, express.raw({ type: () => true, limit: MAX_FILE + 64 }), (req, res) => {
    const { m } = req; const e = String(req.query.e || ''); const meta = JSON.parse(m.meta);
    if (m.who !== req.w.r || !meta.f || isSealed(m.text) || !isSealed(e, 1500) || !Buffer.isBuffer(req.body) || req.body.length < 41) { res.status(400).json({ error: 'nothing to do' }); return; }
    const id = rnd(16); fs.writeFileSync(path.join(FILES, id), req.body, { mode: 0o600 });
    x("INSERT INTO files(id,chat,msg,name,type,size,at) VALUES(?,?,?,'','',?,?)", id, req.c.id, m.id, req.body.length, m.at); x('UPDATE msgs SET text=?, meta=? WHERE id=?', e, JSON.stringify({ f: id, size: req.body.length }), m.id);
    dropFile(meta.f); x('DELETE FROM files WHERE id=?', meta.f); res.json({ f: id, size: req.body.length });
  });
  /** Once a chat is encrypted, nothing open is taken any more. */
  const shut = (req, res, ok) => { if (!req.c.kid || ok) return false; res.status(409).json({ error: 'Close this page and open it again' }); return true; };

  const canWrite = (req, res) => {
    if (limited(`w:${req.w.r}:${req.c.id}`, 40, 30_000)) { res.status(429).json({ error: 'slow down' }); return false; }
    if (req.c.state === 'ok') return true;
    // Before he accepts: three short texts, nothing else.
    if (req.c.state === 'new' && req.w.r === 'g' && q('SELECT COUNT(*) n FROM msgs WHERE chat=?', req.c.id).n < 3) return 'first';
    res.status(403).json({ error: req.c.state === 'new' ? 'wait until they accept' : 'gone' }); return false;
  };
  const same = (req) => { const cid = String(req.body?.cid || req.query?.cid || '').slice(0, 40); return cid ? q('SELECT * FROM msgs WHERE chat=? AND who=? AND cid=?', req.c.id, req.w.r, cid) : null; };
  r.post('/chat/:id/send', need(), chatOf, (req, res) => {
    const was = same(req); if (was) { res.json(msgOut(was)); return; }   // sent again after a lost answer: not twice
    const ok = canWrite(req, res); if (!ok) return;
    const kind = req.body?.kind === 'gif' || req.body?.kind === 'sticker' ? req.body.kind : 'text'; const e = isSealed(req.body?.e, ok === 'first' ? 2400 : 24_000) ? req.body.e : null; if (shut(req, res, e)) return;
    const text = e || String(req.body?.text || '').trim().slice(0, ok === 'first' ? 300 : 4000);
    if (!text || (!e && /^e1\./.test(text)) || (kind !== 'text' && (ok === 'first' || (!e && !gifUrl(text))))) { res.status(400).json({ error: 'nothing to send' }); return; }
    const rep = Number(req.body?.reply) || null;
    res.json(addMsg(req.c, req.w.r, kind, text, {}, rep && q('SELECT 1 FROM msgs WHERE id=? AND chat=?', rep, req.c.id) ? rep : null, String(req.body?.cid || '').slice(0, 40) || null));
  });
  r.post('/chat/:id/file', need(), chatOf, open_, express.raw({ type: () => true, limit: MAX_FILE + 64 }), (req, res) => {
    const was = same(req); if (was) { res.json(msgOut(was)); return; }
    if (canWrite(req, res) !== true) return;
    const e = isSealed(req.query.e, 1500) ? req.query.e : ''; if (shut(req, res, e)) return;
    if (!Buffer.isBuffer(req.body) || !req.body.length) { res.status(400).json({ error: 'empty file' }); return; }
    if ((q('SELECT SUM(size) s FROM files WHERE chat=?', req.c.id).s || 0) + req.body.length > MAX_CHAT_FILES) { res.status(413).json({ error: 'this chat is full, delete some files' }); return; }
    const kind = ['photo', 'video', 'voice'].includes(req.query.kind) ? req.query.kind : 'file'; const type = e ? '' : String(req.query.type || '').replace(/[^\w.+/-]/g, '').slice(0, 80); const id = rnd(16);
    const name = e ? '' : label(req.query.name, 120) || 'file'; const ms = Math.min(Number(req.query.ms) || 0, 3_600_000); const wave = String(req.query.wave || '').replace(/[^a-z]/g, '').slice(0, 48);
    fs.writeFileSync(path.join(FILES, id), req.body, { mode: 0o600 });
    x('INSERT INTO files(id,chat,name,type,size,at) VALUES(?,?,?,?,?,?)', id, req.c.id, name, type, req.body.length, now());
    const until = kind === 'file' ? now() + FILE_MS : 0;   // 0.9.83 (C2): any file for 24 hours
    const m = addMsg(req.c, req.w.r, kind, e, e ? { f: id, size: req.body.length, ...(until ? { until } : {}) } : { f: id, name, type, size: req.body.length, ...(ms ? { ms } : {}), ...(wave ? { wave } : {}), ...(until ? { until } : {}) }, null, String(req.query.cid || '').slice(0, 40) || null);
    x('UPDATE files SET msg=? WHERE id=?', m.id, id); res.json(m);
  });
  // The chat's background for both. One at a time; the old one is deleted.
  r.post('/chat/:id/wall', need(), chatOf, open_, express.raw({ type: () => true, limit: MAX_FILE + 64 }), (req, res) => {
    if (limited(`wall:${req.w.r}:${req.c.id}`, 20, 600_000)) { res.status(429).json({ error: 'slow down' }); return; }
    const type = String(req.query.type || '').replace(/[^\w.+/-]/g, '').slice(0, 80); const has = Buffer.isBuffer(req.body) && req.body.length > 0; const e = isSealed(req.query.e, 1500) ? req.query.e : ''; if (has && shut(req, res, e)) return;
    if (has && !e && !/^(image\/(png|jpe?g|gif|webp|avif)|video\/[\w.+-]+)$/.test(type)) { res.status(400).json({ error: 'pick a picture, GIF or video' }); return; }
    const old = req.c.wall ? JSON.parse(req.c.wall).f : null; const at = now(); let w = { at, by: req.w.r };
    if (has) { const id = rnd(16); fs.writeFileSync(path.join(FILES, id), req.body, { mode: 0o600 }); x('INSERT INTO files(id,chat,name,type,size,at) VALUES(?,?,?,?,?,?)', id, req.c.id, 'background', type, req.body.length, at); w = e ? { ...w, f: id, e } : { ...w, f: id, type, dim: Math.min(0.85, Math.max(0, Number(req.query.dim) || 0)) }; }
    x('UPDATE chats SET wall=? WHERE id=?', JSON.stringify(w), req.c.id); if (old) { dropFile(old); x('DELETE FROM files WHERE id=?', old); }
    both(req.c, { t: 'wall', wall: w }); res.json({ wall: w });
  });
  r.get('/chat/:id/file/:f', need(), chatOf, (req, res) => {
    const f = q('SELECT * FROM files WHERE id=? AND chat=?', String(req.params.f), req.c.id); if (!f) { res.status(404).json({ error: 'gone' }); return; }
    // Always a plain download: a file someone sends must never run as a page of this address.
    res.set({ 'Content-Type': 'application/octet-stream', 'Content-Disposition': 'attachment', 'X-Content-Type-Options': 'nosniff', 'Content-Length': String(f.size) });
    fs.createReadStream(path.join(FILES, f.id)).on('error', () => res.destroy()).pipe(res);
  });
  r.post('/chat/:id/react/:m', need(), chatOf, open_, (req, res) => {
    const m = q('SELECT * FROM msgs WHERE id=? AND chat=?', Number(req.params.m), req.c.id); if (!m) { res.status(404).json({ error: 'gone' }); return; }
    const re = JSON.parse(m.react); const set = !!req.body?.set; const e = isSealed(req.body?.e, set ? 600 : 200) ? req.body.e : String(req.body?.e || '').slice(0, set ? 80 : 16); if (e && shut(req, res, isSealed(e))) return;
    if (set) { if (!e) delete re[req.w.r]; else re[req.w.r] = e; } else if (!e || re[req.w.r] === e) delete re[req.w.r]; else re[req.w.r] = e;   // 0.9.83 (C8): set = all of one person's kinds
    x('UPDATE msgs SET react=? WHERE id=?', JSON.stringify(re), m.id); both(req.c, { t: 'react', id: m.id, ...split(re) }); res.json({ ok: 1 });
  });
  r.post('/chat/:id/edit/:m', need(), chatOf, open_, (req, res) => {
    const m = q("SELECT * FROM msgs WHERE id=? AND chat=? AND who=? AND kind='text'", Number(req.params.m), req.c.id, req.w.r); if (!m) { res.status(404).json({ error: 'gone' }); return; }
    const e = isSealed(req.body?.e) ? req.body.e : null; if (shut(req, res, e)) return;
    const text = e || String(req.body?.text || '').trim().slice(0, 4000); if (!text || (!e && /^e1\./.test(text))) { res.status(400).json({ error: 'nothing to send' }); return; }
    if (limited(`w:${req.w.r}:${req.c.id}`, 40, 30_000)) { res.status(429).json({ error: 'slow down' }); return; }
    if (text !== m.text) { const eda = now(); x('UPDATE msgs SET text=?, meta=? WHERE id=?', text, JSON.stringify({ ...JSON.parse(m.meta), ed: 1, eda }), m.id); both(req.c, { t: 'edit', id: m.id, eda, ...(e ? { text: HIDDEN, e } : { text }) }); } res.json({ ok: 1 });   // 0.9.83 (C7): with its time
  });
  // 0.9.83 (H6, C9): a message pinned on top of the chat, for both (only the time; the words stay as they are).
  r.post('/chat/:id/pinmsg/:m', need(), chatOf, open_, (req, res) => {
    const m = q('SELECT * FROM msgs WHERE id=? AND chat=?', Number(req.params.m), req.c.id); if (!m) { res.status(404).json({ error: 'gone' }); return; }
    if (limited(`pm:${req.w.r}:${req.c.id}`, 30, 60_000)) { res.status(429).json({ error: 'slow down' }); return; }
    const meta = JSON.parse(m.meta); if (req.body?.on) meta.pin = now(); else delete meta.pin;
    x('UPDATE msgs SET meta=? WHERE id=?', JSON.stringify(meta), m.id); both(req.c, { t: 'meta', id: m.id, meta }); res.json({ ok: 1 });
  });
  // 0.9.83 (H6, C4): "Show when I'm online". Hidden on either side: neither sees the other's.
  r.post('/chat/:id/online', need(), chatOf, (req, res) => {
    const col = req.w.r === 'o' ? 'hide_o' : 'hide_g'; const hide = req.body?.show === false ? 1 : 0;
    x(`UPDATE chats SET ${col}=? WHERE id=?`, hide, req.c.id); const c = q('SELECT * FROM chats WHERE id=?', req.c.id);
    for (const r_ of ['o', 'g']) emit(r_ === 'o' ? `o:${c.owner}` : `g:${c.id}`, { chat: c.id, t: 'online', on: !c.hide_o && !c.hide_g && online(r_ === 'o' ? `g:${c.id}` : `o:${c.owner}`) });
    res.json({ ok: 1 });
  });
  r.delete('/chat/:id/msg/:m', need(), chatOf, (req, res) => {
    const m = q('SELECT * FROM msgs WHERE id=? AND chat=? AND who=?', Number(req.params.m), req.c.id, req.w.r); if (m) { dropMsgs([m]); both(req.c, { t: 'del', id: m.id }); } res.json({ ok: 1 });
  });
  r.post('/chat/:id/read', need(), chatOf, (req, res) => {
    const id = Math.max(0, Number(req.body?.id) || 0); const f = req.w.r === 'o' ? 'o' : 'g'; const col = req.body?.got ? `got_${f}` : `read_${f}`;
    x(`UPDATE chats SET ${col}=MAX(${col},?) ${req.body?.got ? '' : `, got_${f}=MAX(got_${f},?)`} WHERE id=?`, ...(req.body?.got ? [id, req.c.id] : [id, id, req.c.id]));
    emit(other(req.c, req.w.r), { chat: req.c.id, t: req.body?.got ? 'got' : 'read', id }); if (f === 'o' && !req.body?.got) emit(`o:${req.c.owner}`, { chat: req.c.id, t: 'mine', id }); res.json({ ok: 1 });
  });
  r.post('/chat/:id/typing', need(), chatOf, open_, (req, res) => { emit(other(req.c, req.w.r), { chat: req.c.id, t: 'typing', on: !!req.body?.on }); res.json({ ok: 1 }); });
  r.post('/chat/:id/clear', need(), chatOf, open_, (req, res) => {
    const h = [0, 24, 168].includes(req.body?.h) ? req.body.h : 0; x('UPDATE chats SET clear_h=? WHERE id=?', h, req.c.id); both(req.c, { t: 'chat' });
    addMsg(req.c, req.w.r, 'note', h === 24 ? 'Messages now clear after a day' : h === 168 ? 'Messages now clear after a week' : 'Messages no longer clear by themselves'); res.json({ ok: 1 });
  });
  r.delete('/chat/:id', need(), chatOf, (req, res) => { dropChat(req.c); res.json({ ok: 1 }); });

  // ───────── calls: only the set-up passes here, the sound and picture go through our relay ─────────
  r.get('/chat/:id/turn', need(), chatOf, open_, async (req, res) => {
    const secret = process.env.XCONNECT_TURN_SECRET; const host = process.env.XCONNECT_TURN_HOST || '130.210.108.240'; if (!secret) { res.status(503).json({ error: 'calls are not set up' }); return; }
    if (limited(`turn:${req.c.id}`, 40, 3_600_000)) { res.status(429).json({ error: 'slow down' }); return; }
    const username = `${Math.floor(now() / 1000) + 3 * 3600}:xg${rnd(6)}`;
    res.json({ iceServers: [{ urls: [`turn:${host}:3478?transport=udp`, `turn:${host}:3478?transport=tcp`], username, credential: crypto.createHmac('sha1', secret).update(username).digest('base64') }, ...await secondRelay()] });
  });
  r.post('/chat/:id/call', need(), chatOf, open_, (req, res) => {
    if (limited(`call:${req.w.r}:${req.c.id}`, 400, 60_000)) { res.status(429).json({ error: 'slow down' }); return; }
    const a = String(req.body?.a || ''); if (!['ring', 'accept', 'decline', 'end', 'offer', 'answer', 'ice', 'cam', 'react', 'heal', 'mic', 'scr'].includes(a)) { res.status(400).json({ error: 'what?' }); return; }
    const data = req.body?.d ?? null; if (JSON.stringify(data).length > 60_000) { res.status(413).json({ error: 'too big' }); return; }
    if (a === 'ring') {
      const r0 = rings.get(req.c.id); if (r0 && r0.by !== req.w.r && now() - r0.at < RING_MS) { res.status(409).json({ error: 'they are calling you' }); return; }
      const ring = { by: req.w.r, video: !!data?.video, at: now() }; rings.set(req.c.id, ring); if (req.w.r === 'o') wake(req.c.id, true);
      setTimeout(() => { if (rings.get(req.c.id) === ring) { rings.delete(req.c.id); const c = q('SELECT * FROM chats WHERE id=?', req.c.id); if (c) { addMsg(c, ring.by, 'call', '', { video: ring.video, missed: true }); both(c, { t: 'call', a: 'missed', by: ring.by }); } } }, RING_MS).unref();
    }
    if (['accept', 'decline', 'end'].includes(a)) { const g = rings.get(req.c.id); rings.delete(req.c.id); if (g && a !== 'accept') addMsg(req.c, g.by, 'call', '', { video: g.video, missed: true }); }
    if (a === 'end' && data?.ms > 0) addMsg(req.c, data.by === req.w.r ? req.w.r : req.w.r === 'o' ? 'g' : 'o', 'call', '', { video: !!data.video, ms: Math.min(Number(data.ms), 86_400_000) });
    const n = emit(other(req.c, req.w.r), { chat: req.c.id, t: 'call', a, d: data });
    // Another window of the same person stops ringing too.
    if (['accept', 'decline'].includes(a)) emit(req.w.r === 'o' ? `o:${req.c.owner}` : `g:${req.c.id}`, { chat: req.c.id, t: 'call', a: 'taken', from: String(req.body?.from || '') });
    res.json({ ok: 1, there: n > 0 });
  });

  r.get('/gifs', need(), async (req, res) => {
    if (limited(`gif:${req.w.r}${req.w.c?.id || req.w.o?.id}`, 40, 60_000)) { res.status(429).json({ error: 'slow down' }); return; }
    try { res.json({ l: await gifs(String(req.query.q || ''), req.query.s === '1') }); } catch (e) { res.status(502).json({ error: e.message }); }
  });

  r.get('/events', need(), (req, res) => {
    const key = req.w.r === 'o' ? `o:${req.w.o.id}` : `g:${req.w.c.id}`; const s = live.get(key) || new Set();
    if (s.size > 6) { res.status(429).json({ error: 'too many windows' }); return; }
    res.set({ 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-store, no-transform', 'X-Accel-Buffering': 'no', Connection: 'keep-alive' }); res.flushHeaders(); res.write(': hello\n\n');
    s.add(res); live.set(key, s);
    const chats = () => (req.w.r === 'g' ? [q('SELECT * FROM chats WHERE id=?', req.w.c.id)] : qa("SELECT * FROM chats WHERE owner=? AND state='ok'", req.w.o.id)).filter(Boolean);
    const tell = (on) => chats().forEach((c) => { if (!c.hide_o && !c.hide_g) emit(other(c, req.w.r), { chat: c.id, t: 'online', on }); });
    if (s.size === 1) tell(true);
    for (const c of chats()) { const g = rings.get(c.id); if (g && g.by !== req.w.r && now() - g.at < RING_MS) res.write(`data: ${JSON.stringify({ chat: c.id, t: 'call', a: 'ring', d: { video: g.video } })}\n\n`); }
    const beat = setInterval(() => res.write(': \n\n'), 25_000);
    req.on('close', () => { clearInterval(beat); s.delete(res); if (!s.size) { live.delete(key); tell(false); } });
  });
  r.use((req, res) => res.status(404).json({ error: 'not found' }));
  // eslint-disable-next-line no-unused-vars
  r.use((err, req, res, next) => { if (res.headersSent) { res.destroy(); return; } res.status(err.type === 'entity.too.large' ? 413 : 400).json({ error: err.type === 'entity.too.large' ? 'That file is over 20 MB' : 'bad request' }); });
  app.use('/x/api', r);

  // ───────── the page ─────────
  const CSP = "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' blob: data: https://*.tenor.com; media-src 'self' blob:; connect-src 'self' blob:; manifest-src 'self'; worker-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";
  const head = (res) => res.set({ 'Content-Security-Policy': CSP, 'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'no-referrer', 'X-Robots-Tag': 'noindex', 'Permissions-Policy': 'camera=(self), microphone=(self), display-capture=(self), geolocation=()', 'Cache-Control': 'no-cache' });
  for (const f of ['app.js', 'e2.js', 'app.css', 'sw.js', 'manifest.json', 'icon-192.png', 'icon-512.png', 'icon-mask.png']) app.get(`/x/${f}`, (req, res) => { head(res); res.sendFile(path.join(WEB, f)); });
  app.get('/x', (req, res, next) => { if (req.path === '/x') { res.redirect(302, '/x/'); return; } next(); });
  app.get(['/x/', '/x/:name'], (req, res) => { head(res); res.sendFile(path.join(WEB, 'index.html')); });
  logEvent('info', 'xconnect: usernames and the private space are ready');
}
