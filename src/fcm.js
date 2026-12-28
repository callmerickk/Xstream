// Firebase Cloud Messaging (28 Dec 2026): wakes a friend's phone when Xstream is closed. The message carries one word
// ("call", "msg" or "test") and nothing else; the phone then reads its own inbox. The key is the owner's service account
// file, uploaded on /calls-key.html (Xcoder AI login needed) and kept only here, readable by this program alone.
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { DATA_DIR, logEvent } from './db.js';

const FILE = path.join(DATA_DIR, 'firebase-key.json');
const PROJECT = process.env.XCONNECT_FIREBASE_PROJECT || 'streamx-d976a';
let key; let access = { t: '', till: 0 };

function load() {
  if (key !== undefined) return key;
  try { key = JSON.parse(fs.readFileSync(FILE, 'utf8')); } catch { key = null; }
  return key;
}
export const fcmReady = () => !!load();

/** Null = it's a usable key, else why not. */
export function keyProblem(k) {
  if (!k || k.type !== 'service_account' || !k.private_key || !k.client_email) return "That isn't a Firebase key file. Take the one from Service accounts, Generate new private key.";
  if (k.project_id !== PROJECT) return `That key is for another Firebase project (${String(k.project_id).slice(0, 40)}). Pick ${PROJECT}.`;
  if (!/^[\w.-]+@[\w.-]+\.gserviceaccount\.com$/.test(k.client_email)) return "That key file doesn't look right.";
  try { crypto.createPrivateKey(k.private_key); } catch { return 'The key inside that file is damaged. Download it again.'; }
  return null;
}
async function token(k) {
  if (key === k && access.till > Date.now() + 60_000) return access.t;
  const b = (o) => Buffer.from(JSON.stringify(o)).toString('base64url'); const n = Math.floor(Date.now() / 1000);
  const body = `${b({ alg: 'RS256', typ: 'JWT' })}.${b({ iss: k.client_email, scope: 'https://www.googleapis.com/auth/firebase.messaging', aud: 'https://oauth2.googleapis.com/token', iat: n, exp: n + 3600 })}`;
  const r = await fetch('https://oauth2.googleapis.com/token', { method: 'POST', signal: AbortSignal.timeout(10_000), body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: `${body}.${crypto.sign('sha256', Buffer.from(body), k.private_key).toString('base64url')}` }) });
  const j = await r.json().catch(() => ({})); if (!r.ok || !j.access_token) throw new Error(`Google didn't accept the key (${r.status})`);
  access = { t: j.access_token, till: Date.now() + (j.expires_in || 3600) * 1000 }; return access.t;
}
/** Tries the key with Google and keeps it. Null = done, else why not. */
export async function saveKey(k) {
  const why = keyProblem(k); if (why) return why;
  try { access = { t: '', till: 0 }; await token(k); } catch (e) { return e.message; }
  const tmp = `${FILE}.new`; fs.writeFileSync(tmp, JSON.stringify({ type: k.type, project_id: k.project_id, client_email: k.client_email, private_key: k.private_key }), { mode: 0o600 }); fs.renameSync(tmp, FILE);
  key = undefined; access = { t: '', till: 0 }; load(); logEvent('info', 'xconnect: calls when the app is closed are on'); return null;
}
/** 'ok' · 'gone' (that phone's address no longer exists) · 'no'. */
export async function push(address, what) {
  const k = load(); if (!k) return 'no';
  try {
    const r = await fetch(`https://fcm.googleapis.com/v1/projects/${k.project_id}/messages:send`, { method: 'POST', signal: AbortSignal.timeout(10_000), headers: { Authorization: `Bearer ${await token(k)}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ message: { token: address, data: { k: what }, android: { priority: 'HIGH', ttl: what === 'msg' ? '86400s' : '35s' } } }) });
    if (r.ok) return 'ok';
    const j = await r.json().catch(() => ({})); const code = j.error?.details?.find((d) => d.errorCode)?.errorCode || j.error?.status || r.status;
    if (r.status === 401) access = { t: '', till: 0 };
    if (code === 'UNREGISTERED' || r.status === 404) return 'gone';
    logEvent('warn', `xconnect push: ${code}`); return 'no';
  } catch (e) { logEvent('warn', `xconnect push: ${e.message}`); return 'no'; }
}
