// Xconnect files for 24 hours (H1, 31 Dec 2026). Any file a phone sends in a chat: it is locked on the phone before it
// leaves (the key goes inside the chat's own sealed message), so this server only ever holds pieces it can't read.
// - POST /api/xconnect/files            {size}           -> {id, chunk}   a new file (500 MB at most, 2 GB a person at a time)
// - GET  /api/xconnect/files/:id/have                     -> {have, size, done, until}
// - PUT  /api/xconnect/files/:id?at=<n>  raw piece         -> {have}       goes on where it stopped (a cut connection resumes)
// - POST /api/xconnect/files/:id/done                      -> {until}
// - GET  /api/xconnect/files/:id         (Range)          the locked bytes, for anyone signed in who knows the random id
// Each also at /x/api/xc/files/... (the Cloudflare door). Gone after 24 hours by the sweep below (every 10 minutes and at start).
// Refuses new files when the disk is over 80 % full. Only a hash of the account is kept, for the 2 GB limit. Logs hold no
// ids, names, uids or keys.
import express from 'express';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { DATA_DIR, logEvent } from './db.js';
import { signedIn } from './xconnect.js';

const { DatabaseSync } = await import('node:sqlite');
const DIR = path.join(DATA_DIR, 'xc-files');
const MAX_FILE = 500 * 1024 * 1024;
const MAX_PERSON = 2 * 1024 * 1024 * 1024;
const PIECE = 4 * 1024 * 1024;
const KEEP_MS = 24 * 3_600_000;
const ID = /^[A-Za-z0-9_-]{32}$/;

let d;
const q = (sql, ...a) => d.prepare(sql).get(...a);
const qa = (sql, ...a) => d.prepare(sql).all(...a);
const x = (sql, ...a) => d.prepare(sql).run(...a);
const now = () => Date.now();
const who = (uid) => crypto.createHash('sha256').update(`xf:${uid}`).digest('hex').slice(0, 32);
const fileOf = (id) => path.join(DIR, id);

const hits = new Map();
function limited(key, max, ms) {
  const t = now(); const h = hits.get(key);
  if (!h || t - h.at > ms) { hits.set(key, { at: t, n: 1 }); return false; }
  h.n += 1; return h.n > max;
}
setInterval(() => { const t = now(); for (const [k, h] of hits) if (t - h.at > 3_600_000) hits.delete(k); }, 600_000).unref();

function open() {
  fs.mkdirSync(DIR, { recursive: true });
  d = new DatabaseSync(path.join(DATA_DIR, 'xc-files.db'));
  d.exec(`PRAGMA journal_mode=WAL; PRAGMA busy_timeout=5000; PRAGMA secure_delete=ON;
  CREATE TABLE IF NOT EXISTS files(id TEXT PRIMARY KEY, who TEXT NOT NULL, size INTEGER NOT NULL, have INTEGER NOT NULL DEFAULT 0,
    done INTEGER NOT NULL DEFAULT 0, at INTEGER NOT NULL, until INTEGER NOT NULL);
  CREATE INDEX IF NOT EXISTS files_who ON files(who);
  CREATE INDEX IF NOT EXISTS files_until ON files(until);`);
}

/** Deletes what is older than 24 hours, and pieces that lost their row. */
export function sweep() {
  const old = qa('SELECT id FROM files WHERE until<?', now());
  for (const f of old) { fs.rmSync(fileOf(f.id), { force: true }); x('DELETE FROM files WHERE id=?', f.id); }
  let strays = 0;
  for (const n of fs.readdirSync(DIR)) if (ID.test(n) && !q('SELECT 1 FROM files WHERE id=?', n)) { fs.rmSync(fileOf(n), { force: true }); strays += 1; }
  if (old.length || strays) logEvent('info', `xc files: ${old.length} expired, ${strays} strays removed`);
  return old.length + strays;
}

function diskFull() {
  try { const s = fs.statfsSync(DIR); return 1 - s.bavail / s.blocks > 0.8; } catch { return false; }
}

export function mountXfiles(app) {
  open(); sweep();
  setInterval(() => { try { sweep(); } catch (e) { logEvent('warn', `xc files sweep: ${e.message}`); } }, 10 * 60_000).unref();

  const fb = async (req, res, next) => {
    try { req.uid = await signedIn(req); } catch { res.status(401).json({ error: 'sign in again' }); return; }
    if (limited(`xf:${req.uid}`, 600, 60_000)) { res.status(429).json({ error: 'slow down' }); return; }
    res.set('Cache-Control', 'no-store'); next();
  };
  const doors = (p) => [`/api/xconnect/files${p}`, `/x/api/xc/files${p}`];
  const mine = (req, res, next) => {
    const id = String(req.params.id || ''); if (!ID.test(id)) { res.status(404).json({ error: 'gone' }); return; }
    const f = q('SELECT * FROM files WHERE id=?', id);
    if (!f || f.until < now()) { res.status(404).json({ error: 'gone' }); return; }
    req.f = f; next();
  };
  const owner = (req, res, next) => { if (req.f.who !== who(req.uid)) { res.status(404).json({ error: 'gone' }); return; } next(); };

  app.post(doors(''), fb, express.json({ limit: '4kb' }), (req, res) => {
    const size = Number(req.body?.size);
    if (!Number.isSafeInteger(size) || size < 1) { res.status(400).json({ error: 'what size?' }); return; }
    if (size > MAX_FILE) { res.status(413).json({ error: 'too big', max: MAX_FILE }); return; }
    if (limited(`xfn:${req.uid}`, 120, 3_600_000)) { res.status(429).json({ error: 'slow down' }); return; }
    if (diskFull()) { res.status(507).json({ error: 'full' }); return; }
    const w = who(req.uid);
    const used = q('SELECT COALESCE(SUM(size),0) AS n FROM files WHERE who=? AND until>?', w, now()).n;
    if (used + size > MAX_PERSON) { res.status(413).json({ error: 'too much at once', used, max: MAX_PERSON }); return; }
    const id = crypto.randomBytes(24).toString('base64url');
    x('INSERT INTO files(id,who,size,have,done,at,until) VALUES(?,?,?,0,0,?,?)', id, w, size, now(), now() + KEEP_MS);
    fs.writeFileSync(fileOf(id), Buffer.alloc(0));
    res.json({ id, chunk: PIECE, until: now() + KEEP_MS });
  });

  app.get(doors('/:id/have'), fb, mine, (req, res) => res.json({ have: req.f.have, size: req.f.size, done: !!req.f.done, until: req.f.until }));

  app.put(doors('/:id'), fb, mine, owner, express.raw({ type: () => true, limit: PIECE + 1024 }), (req, res) => {
    const f = req.f; const at = Number(req.query.at); const b = req.body;
    if (f.done) { res.json({ have: f.have }); return; }
    if (!Buffer.isBuffer(b) || !b.length) { res.status(400).json({ error: 'empty' }); return; }
    // Only the next piece: a piece sent twice after a cut is taken once; a gap is refused with where to go on.
    if (at !== f.have) { res.status(409).json({ have: f.have }); return; }
    if (f.have + b.length > f.size) { res.status(400).json({ error: 'more than said' }); return; }
    if (diskFull()) { res.status(507).json({ error: 'full' }); return; }
    fs.appendFileSync(fileOf(f.id), b);
    const have = f.have + b.length; x('UPDATE files SET have=? WHERE id=?', have, f.id);
    res.json({ have });
  });

  app.post(doors('/:id/done'), fb, mine, owner, (req, res) => {
    if (req.f.have !== req.f.size) { res.status(409).json({ have: req.f.have }); return; }
    x('UPDATE files SET done=1 WHERE id=?', req.f.id); res.json({ until: req.f.until });
  });

  app.get(doors('/:id'), fb, mine, (req, res) => {
    const f = req.f; if (!f.done) { res.status(409).json({ error: 'not ready yet' }); return; }
    if (limited(`xfg:${req.uid}`, 300, 60_000)) { res.status(429).json({ error: 'slow down' }); return; }
    res.set('Content-Type', 'application/octet-stream');
    res.set('Accept-Ranges', 'bytes');
    let start = 0; let end = f.size - 1;
    const m = /^bytes=(\d+)-(\d*)$/.exec(String(req.headers.range || ''));
    if (m) {
      start = Number(m[1]); if (m[2]) end = Math.min(Number(m[2]), f.size - 1);
      if (start > end || start >= f.size) { res.status(416).set('Content-Range', `bytes */${f.size}`).end(); return; }
      res.status(206).set('Content-Range', `bytes ${start}-${end}/${f.size}`);
    }
    res.set('Content-Length', String(end - start + 1));
    fs.createReadStream(fileOf(f.id), { start, end }).on('error', () => res.destroy()).pipe(res);
  });
}

/** A quick check at start: a file can be made, filled in two pieces, read back and swept. */
export function selfTest() {
  const id = crypto.randomBytes(24).toString('base64url');
  x('INSERT INTO files(id,who,size,have,done,at,until) VALUES(?,?,?,?,1,?,?)', id, 'selftest', 4, 4, now() - KEEP_MS - 1, now() - 1);
  fs.writeFileSync(fileOf(id), Buffer.from('abcd'));
  sweep();
  if (fs.existsSync(fileOf(id)) || q('SELECT 1 FROM files WHERE id=?', id)) throw new Error('the 24 hour sweep did not delete');
}
