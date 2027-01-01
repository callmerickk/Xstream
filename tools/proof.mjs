// Duet proof for the 0.9.84 review (points 7 and 8). Two made-up test accounts, no real people. Prints only answers and
// codes, never tokens, ids or keys. Cleans up after itself.
import fs from 'node:fs';
import crypto from 'node:crypto';
const g = JSON.parse(fs.readFileSync('app/google-services.json', 'utf8'));
const KEY = g.client[0].api_key[0].current_key; const DB = g.project_info.firebase_url;
const HUB = 'https://130-210-108-240.sslip.io';
const out = (...a) => console.log(...a);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function account(tag) {
  let r = await fetch(`https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=${KEY}`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ returnSecureToken: true }) });
  let j = await r.json();
  let how = 'anonymous';
  if (!r.ok) {
    how = `email (anonymous refused: ${j.error?.message})`;
    r = await fetch(`https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=${KEY}`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ email: `duet-proof-${tag}-${crypto.randomBytes(4).toString('hex')}@example.com`, password: crypto.randomBytes(18).toString('base64url'), returnSecureToken: true }) });
    j = await r.json();
    if (!r.ok) throw new Error(`test account ${tag}: ${j.error?.message}`);
  }
  out(`test account ${tag}: made (${how})`);
  return { uid: j.localId, t: j.idToken, tag };
}
async function db(u, method, path, body) {
  const r = await fetch(`${DB}/social/${path}.json?auth=${u.t}`, { method, headers: { 'content-type': 'application/json' }, body: body === undefined ? undefined : JSON.stringify(body) });
  let j = null; try { j = await r.json(); } catch {}
  return { code: r.status, j };
}
const show = (what, r) => out(`${r.code >= 200 && r.code < 300 ? 'OK     ' : 'REFUSED'} ${r.code}  ${what}`);

const A = await account('A'); const B = await account('B');
const chat = 'dm_' + [A.uid, B.uid].sort().join('_');
const P = (p) => p.replace(A.uid, '<A>').replace(B.uid, '<B>').replace(chat, '<chat>');
out('\n== 7. chat rules, as the app writes them ==');
let r = await db(A, 'PUT', `chats/${chat}`, { members: { [A.uid]: { n: 'Test A' }, [B.uid]: { n: 'Test B' } }, group: false, ttl: 72, by: A.uid }); show('A makes the chat (chats/<chat>)', r);
r = await db(A, 'PUT', `mychats/${A.uid}/${chat}`, true); show('A lists it (mychats/<A>/<chat>)', r);
r = await db(B, 'PUT', `mychats/${B.uid}/${chat}`, true); show('B lists it (mychats/<B>/<chat>)', r);
r = await db(B, 'POST', `msgs/${chat}`, { from: B.uid, n: 'Test B', text: 'test message from B', at: Date.now() }); show('B writes a message (msgs/<chat>)', r);
const mid = r.j?.name;
if (mid) {
  r = await db(A, 'PATCH', `msgs/${chat}/${mid}`, { pin: Date.now() }); show("A pins B's message (PATCH msgs/<chat>/<msg> {pin})", r);
  r = await db(B, 'GET', `msgs/${chat}/${mid}/pin`); out(`        B sees the pin: ${r.code === 200 && typeof r.j === 'number' ? 'yes' : 'no'} (${r.code})`);
  r = await db(A, 'GET', `msgs/${chat}/${mid}/pin`); out(`        A sees the pin: ${r.code === 200 && typeof r.j === 'number' ? 'yes' : 'no'} (${r.code})`);
  r = await db(B, 'PATCH', `msgs/${chat}/${mid}`, { pin: Date.now() }); show('B pins their own message', r);
  r = await db(A, 'DELETE', `msgs/${chat}/${mid}/pin`); show("A unpins B's message (DELETE .../pin)", r);
  r = await db(B, 'PATCH', `msgs/${chat}/${mid}`, { text: 'test message from B, changed', ed: true, eda: Date.now() }); show('B edits with the time (PATCH {text, ed, eda})', r);
  if (r.code >= 300) { r = await db(B, 'PATCH', `msgs/${chat}/${mid}`, { text: 'changed', ed: true }); show('  B edits without eda (PATCH {text, ed})', r); }
  r = await db(A, 'GET', `msgs/${chat}/${mid}/eda`); out(`        A sees the edit time: ${typeof r.j === 'number' ? 'yes' : 'no'} (${r.code})`);
  r = await db(A, 'PUT', `msgs/${chat}/${mid}/r/${A.uid}`, '❤️ 👍'); show('A leaves two kinds in one value (PUT .../r/<A> "❤️ 👍")', r);
  r = await db(B, 'GET', `msgs/${chat}/${mid}/r/${A.uid}`); out(`        B sees both kinds: ${r.j === '❤️ 👍' ? 'yes' : 'no (' + JSON.stringify(r.j) + ')'} (${r.code})`);
  r = await db(A, 'PUT', `msgs/${chat}/${mid}/r/${A.uid}`, '❤️'); show('A takes one kind back (PUT "❤️")', r);
}
r = await db(A, 'PATCH', `chats/${chat}/rc/${A.uid}`, { o: Date.now() }); show('A online (PATCH chats/<chat>/rc/<A> {o})', r);
r = await db(B, 'GET', `chats/${chat}/rc/${A.uid}/o`); out(`        B sees A online: ${typeof r.j === 'number' && r.j > 0 ? 'yes' : 'no'} (${r.code})`);
r = await db(A, 'PATCH', `chats/${chat}/rc/${A.uid}`, { o: -Date.now() }); show('A leaves (o = minus the time)', r);
r = await db(A, 'PATCH', `chats/${chat}/rc/${A.uid}`, { o: 0 }); show('A hides online (o = 0)', r);
r = await db(A, 'PATCH', `chats/${chat}/rc/${B.uid}`, { o: Date.now() }); show("A writes B's online (must be refused)", r);

out('\n== 8. files through the live hub ==');
async function hub(u, method, path, body, extra = {}) {
  const r = await fetch(HUB + path, { method, headers: { authorization: `Bearer ${u.t}`, ...(body && !(body instanceof Uint8Array) && typeof body === 'object' ? { 'content-type': 'application/json' } : {}), ...(extra.headers || {}) }, body: body && !(body instanceof Uint8Array) && typeof body === 'object' ? JSON.stringify(body) : body, signal: extra.signal });
  return r;
}
async function send(u, size, cut) {
  const data = crypto.randomBytes(size);
  let r = await hub(u, 'POST', '/api/xconnect/files', { size }); if (!r.ok) throw new Error(`new file ${r.status}`);
  const { id, until } = await r.json();
  let have = 0; let cuts = 0; const PIECE = 4 * 1024 * 1024;
  while (have < size) {
    const piece = data.subarray(have, Math.min(size, have + PIECE));
    if (cut && !cuts && have >= PIECE) {
      // cut the connection in the middle of a piece
      cuts = 1; const ac = new AbortController(); setTimeout(() => ac.abort(), 150);
      try { await hub(u, 'PUT', `/api/xconnect/files/${id}?at=${have}`, piece, { signal: ac.signal, headers: { 'content-type': 'application/octet-stream' } }); } catch { out('        (upload cut in the middle)'); }
      await sleep(1500);
      r = await hub(u, 'GET', `/api/xconnect/files/${id}/have`); have = (await r.json()).have; out(`        after the cut the hub has ${have} bytes; going on from there`);
      continue;
    }
    r = await hub(u, 'PUT', `/api/xconnect/files/${id}?at=${have}`, piece, { headers: { 'content-type': 'application/octet-stream' } });
    const j = await r.json().catch(() => ({})); if (!(r.ok || r.status === 409) || typeof j.have !== 'number') throw new Error(`piece ${r.status}`);
    have = j.have;
  }
  r = await hub(u, 'POST', `/api/xconnect/files/${id}/done`); const d = await r.json().catch(() => ({}));
  out(`        sent ${size} bytes, done ${r.status}, hub end time ${d.until ? Math.round((d.until - Date.now()) / 3_600_000) + ' h from now' : 'missing'}`);
  return { id, sum: crypto.createHash('sha256').update(data).digest('hex'), size };
}
async function fetchFile(u, f, cut) {
  const parts = []; let got = 0; let cuts = 0;
  while (got < f.size) {
    const ac = new AbortController();
    const r = await hub(u, 'GET', `/api/xconnect/files/${f.id}`, undefined, { signal: ac.signal, headers: got ? { range: `bytes=${got}-` } : {} });
    if (!(r.status === 200 || r.status === 206)) throw new Error(`get ${r.status}`);
    try {
      const rd = r.body.getReader();
      while (true) { const { done, value } = await rd.read(); if (done) break; parts.push(Buffer.from(value)); got += value.length; if (cut && !cuts && got > f.size / 2) { cuts = 1; ac.abort(); out(`        (download cut at ${got} bytes)`); break; } }
    } catch { /* cut */ }
  }
  const sum = crypto.createHash('sha256').update(Buffer.concat(parts)).digest('hex');
  out(`        got ${got} bytes, same as sent: ${sum === f.sum ? 'yes' : 'NO'}`);
}
for (const [from, to] of [[A, B], [B, A]]) {
  out(`-- ${from.tag} to ${to.tag}: small file`); const s = await send(from, 1024, false); await fetchFile(to, s, false);
  out(`-- ${from.tag} to ${to.tag}: 20 MB file, cut in the middle both ways`); const big = await send(from, 20 * 1024 * 1024, true); await fetchFile(to, big, true);
}
let r2 = await hub(A, 'GET', '/api/xconnect/files/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA/have'); out(`unknown file: ${r2.status}`);
r2 = await fetch(HUB + '/api/xconnect/files', { method: 'POST', headers: { 'content-type': 'application/json' }, body: '{"size":5}' }); out(`not signed in: ${r2.status}`);

out('\n== clean up ==');
show('chat messages removed', await db(A, 'DELETE', `msgs/${chat}`));
show('chat removed', await db(A, 'DELETE', `chats/${chat}`));
show('A list removed', await db(A, 'DELETE', `mychats/${A.uid}/${chat}`));
show('B list removed', await db(B, 'DELETE', `mychats/${B.uid}/${chat}`));
for (const u of [A, B]) { const r = await fetch(`https://identitytoolkit.googleapis.com/v1/accounts:delete?key=${KEY}`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ idToken: u.t }) }); out(`test account ${u.tag} deleted: ${r.status}`); }
out('test files on the hub are deleted by its own 24-hour sweep');
