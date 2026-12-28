// End-to-end encryption for the private chat. The server only passes locked text and files on; there is no spare key.
// - Every browser or phone ("dev") makes its own P-256 key pair. The private half can't be read out, not even by this page.
// - A chat has one AES-256-GCM key. Whoever has it locks a copy for each phone that is allowed (ECDH, both sides' keys, HKDF).
// - The first keys seen are trusted, as in other messengers; the 60-digit number proves it. A phone that shows up later gets
//   nothing until someone in the chat allows it.
const te = new TextEncoder(); const td = new TextDecoder(); const S = crypto.subtle;
export const b64 = (b) => { const u = new Uint8Array(b); let s = ''; for (let i = 0; i < u.length; i += 8192) s += String.fromCharCode(...u.subarray(i, i + 8192)); return btoa(s).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, ''); };
export const un64 = (s) => Uint8Array.from(atob(s.replace(/-/g, '+').replace(/_/g, '/')), (c) => c.charCodeAt(0));
const hash = async (s, n) => b64(await S.digest('SHA-256', typeof s === 'string' ? te.encode(s) : s)).slice(0, n);
const EC = { name: 'ECDH', namedCurve: 'P-256' };
const enc = async (key, aad, bytes) => { const iv = crypto.getRandomValues(new Uint8Array(12)); const c = new Uint8Array(await S.encrypt({ name: 'AES-GCM', iv, additionalData: te.encode(aad) }, key, bytes)); const o = new Uint8Array(12 + c.length); o.set(iv); o.set(c, 12); return o; };
const dec = async (key, aad, b) => new Uint8Array(await S.decrypt({ name: 'AES-GCM', iv: b.subarray(0, 12), additionalData: te.encode(aad) }, key, b.subarray(12)));

export function e2(kv, role, api) {
  let me; const all = new Map();
  /** This phone's own key. */
  const dev = () => (me ||= (async () => {
    const make = async () => { let d = await kv('dev'); if (d) return d; const k = await S.generateKey(EC, false, ['deriveBits']); const pub = b64(await S.exportKey('raw', k.publicKey)); d = { id: await hash(pub, 12), pub, priv: k.privateKey }; await kv('dev', d); return d; };
    return navigator.locks ? navigator.locks.request('xg-dev', make) : make();
  })().catch((e) => { me = null; throw e; }));
  const st = (id) => { if (!all.has(id)) all.set(id, kv(`e2:${id}`).then((s) => ({ keys: {}, pins: {}, kid: '', from: 0, tidy: 0, ...s }))); return all.get(id); };
  const keep = (id, s) => kv(`e2:${id}`, { keys: s.keys, pins: s.pins, kid: s.kid, from: s.from, tidy: s.tidy });
  const kek = async (pub, chat, kid, from, to) => { const m = await dev(); const p = await S.importKey('raw', un64(pub), EC, false, []); const h = await S.importKey('raw', await S.deriveBits({ name: 'ECDH', public: p }, m.priv, 256), 'HKDF', false, ['deriveKey']); return S.deriveKey({ name: 'HKDF', hash: 'SHA-256', salt: new Uint8Array(32), info: te.encode(`xg1|${chat}|${kid}|${from}|${to}`) }, h, { name: 'AES-GCM', length: 256 }, false, ['encrypt', 'decrypt']); };
  const kidOf = (chat, raw) => { const p = te.encode(`xgk|${chat}|`); const a = new Uint8Array(p.length + raw.length); a.set(p); a.set(raw, p.length); return hash(a, 12); };
  const lock = async (chat, s, kid, to) => { const m = await dev(); const raw = new Uint8Array(await S.exportKey('raw', s.keys[kid])); return b64(await enc(await kek(to.pub, chat, kid, m.id, to.id), 'k', raw)); };
  const put = async (chat, s, kid, was, to) => { const m = await dev(); const w = {}; for (const [id, p] of to) w[id] = await lock(chat, s, kid, { id, pub: p.pub }); return api('POST', `chat/${chat}/keys`, { kid, was, by: m.id, w }); };
  const fresh = async (chat, s, was) => { const key = await S.generateKey({ name: 'AES-GCM', length: 256 }, true, ['encrypt', 'decrypt']); const kid = await kidOf(chat, new Uint8Array(await S.exportKey('raw', key))); const t = { ...s, keys: { ...s.keys, [kid]: key } }; await put(chat, t, kid, was, Object.entries(s.pins)); s.keys[kid] = key; s.kid = kid; await keep(chat, s); };
  const run = new Map(); const one = (id, f) => { const p = (run.get(id) || Promise.resolve()).catch(() => {}).then(f); run.set(id, p); return p; };

  /** After the server's answer for a chat: learn phones, take or make the key, hand it to allowed phones. */
  const sync = (id, r) => one(id, async () => {
    const m = await dev(); const s = await st(id); const c = r.chat; const devs = [];
    for (const d of c.devs || []) if ((d.r === 'o' || d.r === 'g') && await hash(d.pub, 12) === d.id) devs.push(d);   // a key under another's name is dropped
    if (!devs.some((d) => d.id === m.id)) { await api('POST', 'dev', { id: m.id, pub: m.pub }); devs.push({ id: m.id, pub: m.pub, r: role }); }
    const first = !Object.keys(s.pins).length; const other = (v) => Object.values(s.pins).some((p) => p.r === v); s.wait = [];
    const known = { o: other('o'), g: other('g') }; s.pins[m.id] = { r: role, pub: m.pub };
    for (const d of devs) if (!s.pins[d.id]) { if (first || (d.r !== role && !known[d.r])) s.pins[d.id] = { r: d.r, pub: d.pub }; else s.wait.push(d); }
    s.devs = devs;
    const had = !!s.kid;
    for (const w of c.wraps || []) { const p = s.pins[w.by]; if (!p || s.keys[w.kid]) continue; try { const raw = await dec(await kek(p.pub, id, w.kid, w.by, m.id), 'k', un64(w.w)); if (await kidOf(id, raw) === w.kid) s.keys[w.kid] = await S.importKey('raw', raw, 'AES-GCM', true, ['encrypt', 'decrypt']); } catch { /* not for this phone */ } }
    if (c.kid) { s.kid = c.kid; } else if (!s.kid && (devs.some((d) => d.r !== role && s.pins[d.id]) || (role === 'g' && !r.msgs.length))) {
      try { await fresh(id, s, ''); } catch (e) { if (e.s !== 409) throw e; s.kid = ''; }   // the other phone was a moment earlier: its key comes with the next answer
    }
    if (!had && s.kid) s.from = Math.max(0, ...r.msgs.map((v) => v.id));
    await keep(id, s);
    if (c.kid) for (const kid of Object.keys(s.keys)) { const need = Object.entries(s.pins).filter(([d]) => d !== m.id && devs.some((v) => v.id === d) && !(c.have || []).includes(`${kid}:${d}`)); if (need.length) await put(id, s, kid, c.kid, need).catch(() => {}); }
    return s;
  });
  const allow = (id) => one(id, async () => { const s = await st(id); for (const d of s.wait || []) s.pins[d.id] = { r: d.r, pub: d.pub }; s.wait = []; await keep(id, s); });
  /** Nobody has the old key any more: a new one, and the old messages stay locked. */
  const again = (id) => one(id, async () => { const s = await st(id); for (const d of s.wait || []) s.pins[d.id] = { r: d.r, pub: d.pub }; s.wait = []; await fresh(id, s, s.kid); });
  /** The same 60 digits on both phones, or someone is in between. */
  const number = async (id) => { const s = await st(id); const l = (s.devs || []).map((d) => `${d.r}:${d.id}:${d.pub}`).sort().join('|'); const h = new Uint8Array(await S.digest('SHA-512', te.encode(`xg1|${id}|${l}`))); return Array.from({ length: 12 }, (_, i) => String((h[i * 5] * 2 ** 32 + ((h[i * 5 + 1] << 24) >>> 0) + (h[i * 5 + 2] << 16) + (h[i * 5 + 3] << 8) + h[i * 5 + 4]) % 100000).padStart(5, '0')); };

  /** On once there has been a key. It never goes back to open text. */
  const on = async (id) => !!(await st(id)).kid;
  const has = async (id) => { const s = await st(id); return !!s.keys[s.kid]; };
  const need = async (id) => { const s = await st(id); const k = s.keys[s.kid]; if (!k) throw new Error('locked'); return [s.kid, k]; };
  const seal = async (id, aad, v) => { const [kid, k] = await need(id); return `e1.${kid}.${b64(await enc(k, `${id}|${aad}`, te.encode(JSON.stringify(v))))}`; };
  const open = async (id, aad, t) => { const [, kid, b] = String(t).split('.'); const k = (await st(id)).keys[kid]; if (!k) throw new Error('locked'); return JSON.parse(td.decode(await dec(k, `${id}|${aad}`, un64(b)))); };
  const sealFile = async (id, aad, blob) => { const [kid, k] = await need(id); const c = await enc(k, `${id}|${aad}`, new Uint8Array(await blob.arrayBuffer())); return new Blob([te.encode(kid), c]); };
  const openFile = async (id, aad, blob) => { const b = new Uint8Array(await blob.arrayBuffer()); const k = (await st(id)).keys[td.decode(b.subarray(0, 12))]; if (!k) throw new Error('locked'); return new Blob([await dec(k, `${id}|${aad}`, b.subarray(12))]); };
  const drop = async (id) => { all.delete(id); await kv(`e2:${id}`, null); };
  const reset = async () => { me = null; await kv('dev', null); };
  return { dev, st, keep, sync, allow, again, number, on, has, seal, open, sealFile, openFile, drop, reset };
}
