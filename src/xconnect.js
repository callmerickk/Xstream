// Xconnect (15 Dec 2026): server side for the Xconnect app (inside Xstream / StreamX).
// Step 1: short-lived TURN passwords for calls. coturn runs on this server (deploy/once/127-coturn.sh) with a shared
// secret; a phone signed in to the app (Firebase ID token) gets a username "<expiry>:<uid>" and an HMAC password that
// coturn checks by itself (TURN REST API, use-auth-secret). Media through TURN stays DTLS-SRTP encrypted end to end:
// the relay only forwards packets it cannot read.
import crypto from 'node:crypto';
import { logEvent } from './db.js';

const FIREBASE_PROJECT = process.env.XCONNECT_FIREBASE_PROJECT || 'streamx-d976a';
const CERTS_URL = 'https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com';
const TURN_TTL_S = 12 * 3600;

let certs = { at: 0, maxAge: 0, keys: {} };
async function googleCerts() {
  if (Date.now() - certs.at < certs.maxAge * 1000 && Object.keys(certs.keys).length) return certs.keys;
  const r = await fetch(CERTS_URL, { signal: AbortSignal.timeout(10_000) });
  if (!r.ok) throw new Error(`google certs HTTP ${r.status}`);
  const maxAge = Number((r.headers.get('cache-control') || '').match(/max-age=(\d+)/)?.[1] || 3600);
  certs = { at: Date.now(), maxAge, keys: await r.json() };
  return certs.keys;
}

const b64url = (s) => Buffer.from(s.replace(/-/g, '+').replace(/_/g, '/'), 'base64');

/** Verify a Firebase ID token (RS256, Google's rotating certs). Returns the uid or throws. */
export async function verifyFirebase(token) {
  const parts = String(token || '').split('.');
  if (parts.length !== 3) throw new Error('not a token');
  const head = JSON.parse(b64url(parts[0]).toString('utf8'));
  const body = JSON.parse(b64url(parts[1]).toString('utf8'));
  if (head.alg !== 'RS256' || !head.kid) throw new Error('bad header');
  const keys = await googleCerts();
  const pem = keys[head.kid];
  if (!pem) { certs.at = 0; throw new Error('unknown key'); }
  const ok = crypto.verify('RSA-SHA256', Buffer.from(`${parts[0]}.${parts[1]}`), crypto.createPublicKey(pem), b64url(parts[2]));
  if (!ok) throw new Error('bad signature');
  const now = Math.floor(Date.now() / 1000);
  if (body.aud !== FIREBASE_PROJECT || body.iss !== `https://securetoken.google.com/${FIREBASE_PROJECT}`) throw new Error('wrong project');
  if (!(body.exp > now - 30) || !(body.iat < now + 300) || !body.sub) throw new Error('expired');
  return String(body.sub);
}

export async function signedIn(req) {
  const h = String(req.headers.authorization || '');
  const token = h.startsWith('Bearer ') ? h.slice(7) : '';
  return verifyFirebase(token);
}

// Simple per-uid limit for credential requests.
const asked = new Map();
function tooMany(uid) {
  const now = Date.now();
  const list = (asked.get(uid) || []).filter((t) => now - t < 60_000);
  list.push(now); asked.set(uid, list);
  if (asked.size > 5000) asked.clear();
  return list.length > 20;
}

export function mountXconnect(app) {
  app.get('/api/xconnect/turn', async (req, res) => {
    const secret = process.env.XCONNECT_TURN_SECRET;
    const host = process.env.XCONNECT_TURN_HOST || '130.210.108.240';
    if (!secret) { res.status(503).json({ error: 'calls relay not set up yet' }); return; }
    let uid;
    try { uid = await signedIn(req); } catch (e) { res.status(401).json({ error: `sign in again (${e.message})` }); return; }
    if (tooMany(uid)) { res.status(429).json({ error: 'slow down' }); return; }
    const username = `${Math.floor(Date.now() / 1000) + TURN_TTL_S}:${uid}`;
    const credential = crypto.createHmac('sha1', secret).update(username).digest('base64');
    res.json({
      ttl: TURN_TTL_S,
      iceServers: [
        { urls: [`stun:${host}:3478`] },
        { urls: [`turn:${host}:3478?transport=udp`, `turn:${host}:3478?transport=tcp`], username, credential },
      ],
    });
  });
  logEvent('info', `xconnect: TURN credentials endpoint ready${process.env.XCONNECT_TURN_SECRET ? '' : ' (waiting for coturn setup)'}`);
}
