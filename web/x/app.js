// The private chat, for both people. Her browser opens it with a username; his app opens it inside the private space
// (window.XG is the app's bridge). Everything a chat can do lives here once. What is written here is locked in e2.js before it leaves.
import { e2 } from './e2.js';
const $ = (i) => document.getElementById(i);
const APP = window.XG || null;                    // his side
const IOS = /iP(hone|ad|od)/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
const ALONE = matchMedia('(display-mode: standalone)').matches || navigator.standalone === true;
const P = (d, e = '') => `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${d}"/>${e}</svg>`;
const I = {
  tack: P('M9 4h6l-1 6 3 3H7l3-3zM12 13v7'),
  back: P('M15 5l-7 7 7 7'), cam: P('M3 7h11v10H3zM14 11l7-4v10l-7-4'), camx: P('M3 7h7M14 11l7-4v10l-7-4M3 7v10h11v-3M3 3l18 18'), call: P('M6 3h3l2 5-2.500 1.500a11 11 0 0 0 6 6L16 13l5 2v3a3 3 0 0 1-3 3A15 15 0 0 1 3 6a3 3 0 0 1 3-3'), more: P('M12 5.500v.01M12 12v.01M12 18.500v.01'),
  smile: P('M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18M8.500 14.500q3.500 3.500 7 0M9 9.500v.01M15 9.500v.01'), clip: P('M20 11l-8.500 8.500a5 5 0 0 1-7-7L13 4a3.500 3.500 0 0 1 5 5l-8.500 8.500a1.800 1.800 0 0 1-2.500-2.500L15 7'), photo: P('M4 8h3l2-3h6l2 3h3v11H4z', '<circle cx="12" cy="13" r="3.500"/>'), mic: P('M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3M5.500 11a6.500 6.500 0 0 0 13 0M12 17.500V21'), micx: P('M9 9v2a3 3 0 0 0 5 2.200M15 11V6a3 3 0 0 0-5.800-1M5.500 11a6.500 6.500 0 0 0 10.500 5M12 17.500V21M3 3l18 18'),
  send: P('M4 12l16-8-6 16-3-7z'), x: P('M6 6l12 12M18 6L6 18'), end: P('M3 14q9-8 18 0l-2 3.500-4-1.500v-3q-3-1-6 0v3l-4 1.500z'), flip: P('M5 9a7 7 0 0 1 12-3l2 2M19 15a7 7 0 0 1-12 3l-2-2M19 4v4h-4M5 20v-4h4'), scr: P('M3 5h18v11H3zM9 20h6M12 13V8.500M10 10.500l2-2 2 2'),
  edit: P('M4 20l1-4L16 5l3 3L8 19zM14 7l3 3'), plus: P('M12 6v12M6 12h12'), full: P('M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5'), small: P('M9 4v5H4M15 4v5h5M9 20v-5H4M15 20v-5h5'),
  play: P('M8 6l10 6-10 6z'), pause: P('M9 6v12M15 6v12'), file: P('M6 3h8l4 4v14H6zM14 3v4h4'), reply: P('M10 7l-5 5 5 5M5 12h9a5 5 0 0 1 5 5v1'), copy: P('M8 8h12v12H8zM16 8V4H4v12h4'), del: P('M5 7h14M10 7V4h4v3M7 7l1 13h8l1-13'), save: P('M12 4v11M7.500 11l4.500 4.500 4.500-4.500M5 20h14'), names: P('M12 4a4 4 0 1 0 0 8 4 4 0 0 0 0-8M4.500 20a7.500 7.500 0 0 1 15 0'), clock: P('M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18M12 7.500V12l3 2'), wall: P('M4 4h16v16H4zM4 16l5-5 4 4 3-3 4 4'), pin: P('M6 11h12v9H6zM8.500 11V8a3.500 3.500 0 0 1 7 0v3'), bell: P('M6 16V11a6 6 0 0 1 12 0v5l2 2H4zM10 21h4'),
  lock: P('M6 11h12v9H6zM8.500 11V8a3.500 3.500 0 0 1 7 0v3M12 14.500v2'),
  t1: '<svg viewBox="0 0 18 12" aria-label="Sent"><path d="M3 6.500l3.500 3.500L14 2"/></svg>', t2: '<svg viewBox="0 0 20 12" aria-label="Delivered"><path d="M2 6.500l3.500 3.500L12 2.500M9.500 9l1 1L18 2"/></svg>', t3: '<svg class="r" viewBox="0 0 20 12" aria-label="Read"><path d="M2 6.500l3.500 3.500L12 2.500M9.500 9l1 1L18 2"/></svg>', t0: '<svg viewBox="0 0 14 12" aria-label="Sending"><circle cx="7" cy="6" r="4.500"/><path d="M7 3.500V6l2 1"/></svg>',
};
const set = (i, h) => { $(i).innerHTML = h; };
let tt; const toast = (t) => { const e = $('ts'); e.textContent = t; e.classList.add('on'); clearTimeout(tt); tt = setTimeout(() => e.classList.remove('on'), 2600); };
const el = (tag, cls, txt) => { const e = document.createElement(tag); if (cls) e.className = cls; if (txt != null) e.textContent = txt; return e; };
const clockOf = (s) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`;
const sizeOf = (n) => (n > 1e6 ? `${(n / 1e6).toFixed(1)} MB` : `${Math.max(1, Math.round(n / 1000))} KB`);

/* ── small store: the token also goes to IndexedDB, where the alert worker can read it ── */
const db = new Promise((ok) => { try { const r = indexedDB.open('xg', 1); r.onupgradeneeded = () => r.result.createObjectStore('kv'); r.onsuccess = () => ok(r.result); r.onerror = () => ok(null); } catch { ok(null); } });
const kv = async (k, v) => { const d = await db; if (!d) return null; return new Promise((ok) => { const s = d.transaction('kv', v === undefined ? 'readonly' : 'readwrite').objectStore('kv'); const r = v === undefined ? s.get(k) : v === null ? s.delete(k) : s.put(v, k); r.onsuccess = () => ok(r.result); r.onerror = () => ok(null); }); };
const ls = { get: (k) => { try { return localStorage.getItem(k); } catch { return null; } }, set: (k, v) => { try { v == null ? localStorage.removeItem(k) : localStorage.setItem(k, v); } catch { /* private window */ } } };
// iPhone: a page added to the home screen starts with an empty store, but it is given the page's cookies.
const cookie = (v) => { if (IOS && !APP) document.cookie = `xg=${v || ''}; path=/; max-age=${v ? 34_560_000 : 0}; secure; samesite=strict`; };

let T = APP ? APP.token() : null; let ID = APP ? APP.chat() : null; let C = null;
const remember = (r) => { T = r.token; ID = r.id; ls.set('xg', JSON.stringify(r)); kv('token', r.token); cookie(`${r.id}.${r.token}`); };
const forget = () => { if (ID) E.drop(ID); E.reset(); T = null; ID = null; C = null; ls.set('xg', null); kv('token', null); cookie(''); };
class Err extends Error { constructor(s, m) { super(m); this.s = s; } }
async function api(method, path, body, opt = {}) {
  const r = await fetch(`api/${path}`, { method, headers: { ...(T ? { Authorization: `Bearer ${T}` } : {}), ...(body && !opt.raw ? { 'Content-Type': 'application/json' } : opt.raw ? { 'Content-Type': 'application/octet-stream' } : {}) }, body: opt.raw ? body : body ? JSON.stringify(body) : undefined, signal: opt.signal });
  if (!r.ok) { let m = ''; try { m = (await r.json()).error; } catch { /* no text */ } throw new Err(r.status, m || `error ${r.status}`); }
  return opt.blob ? r.blob() : r.json();
}
const E = e2(kv, APP ? 'o' : 'g', (...a) => api(...a)); const locked = (e) => e?.message === 'locked';
const say = (e) => (locked(e) ? 'Not allowed on this phone yet' : e instanceof Err ? (e.s === 429 ? 'Too fast. Wait a little' : e.message[0].toUpperCase() + e.message.slice(1)) : 'No internet. Try again');

/* ── first pages ── */
const step = (s) => { for (const k of ['s1', 's2', 's3']) $(k).hidden = k !== s; };
let toName = '';
const shake = (id) => { const e = $(id); e.classList.remove('no'); void e.offsetWidth; e.classList.add('no'); };
$('f1').onsubmit = async (e) => { e.preventDefault(); const v = $('to').value.trim().replace(/^@/, '').toLowerCase(); $('e1').textContent = ''; $('d1').className = 'fd'; if (!v) return;
  const b = e.target.querySelector('.pri'); b.disabled = true;
  try { await api('GET', `who/${encodeURIComponent(v)}`); toName = v; $('d1').classList.add('ok'); setTimeout(() => { step('s2'); $('nm').focus(); }, 380); } catch (x) { shake('d1'); $('e1').textContent = x.s === 404 ? 'No one here has that username' : say(x); } b.disabled = false; };
$('f2').onsubmit = async (e) => { e.preventDefault(); $('e2').textContent = ''; if (!$('nm').value.trim()) { $('e2').textContent = 'Type a name first'; return; } if (!$('ad').checked) { $('e2').textContent = 'You must be 18 or older to chat here'; return; }
  const b = e.target.querySelector('.pri'); b.disabled = true; try { remember(await api('POST', 'guest/new', { to: toName, name: $('nm').value, adult: true })); await openChat(); } catch (x) { $('e2').textContent = x.message === 'busy' ? 'They have too many requests right now' : say(x); } b.disabled = false; };
$('f3').onsubmit = async (e) => { e.preventDefault(); $('e3').textContent = ''; const b = e.target.querySelector('.pri'); b.disabled = true; try { remember(await api('POST', 'guest/back', { to: $('b1').value, name: $('b2').value, pin: $('b3').value })); $('b3').value = ''; await openChat(); } catch (x) { $('e3').textContent = x.s === 403 ? "That doesn't match a chat" : say(x); } b.disabled = false; };
$('ad').onchange = $('nm').oninput = () => { $('e2').textContent = ''; };
$('back1').onclick = () => { $('b1').value = $('to').value; step('s3'); };
document.querySelectorAll('[data-s]').forEach((b) => { b.onclick = () => step(b.dataset.s); });
const startPage = () => { $('chat').hidden = true; $('start').hidden = false; step('s1'); const n = decodeURIComponent(location.pathname.split('/').pop() || ''); if (/^[a-z0-9._]{3,20}$/i.test(n) && n !== 'x') $('to').value = n; };

/* ── messages ── */
const M = new Map(); let lastSent = 0; let replyTo = null; let more = true; let lastRead = 0;
const mine = (m) => m.who === (APP ? 'o' : 'g');
const line = (m) => ({ text: m.text, gif: 'GIF', sticker: 'Sticker', photo: 'Photo', video: 'Video', voice: 'Voice message', file: m.meta?.name || 'File', call: 'Call' }[m.kind] || m.text);
/* ── locking and opening: a message is bound to its chat, its writer, its kind and its own number ── */
const WHO = APP ? 'o' : 'g'; const OTHER = APP ? 'g' : 'o'; const aad = (m) => `m|${m.who}|${m.kind}|${m.cid || ''}`; const fad = (m) => `f|${m.who}|${m.cid || ''}`;
const kindsOf = (v) => String(v || '').split(' ').filter(Boolean); const kindsOk = (t) => kindsOf(t).length > 0 && kindsOf(t).length <= 6 && kindsOf(t).every((k) => FACE.test(k));   // 0.9.83 (C8)
const FACE = /^(?:\p{Extended_Pictographic}|\p{Emoji_Modifier}|\u200d|\ufe0f|[\u{1f1e6}-\u{1f1ff}]|[#*0-9]\u20e3?){1,12}$/u;
async function faces(id, mid, react, re) { const o = { ...react }; for (const [w, v] of Object.entries(re || {})) { try { const t = await E.open(id, `r|${mid}|${w}`, v); if (typeof t === 'string' && kindsOk(t)) o[w] = t; } catch { /* another key */ } } return o; }
async function clear(id, m) {
  const o = { ...m, meta: { ...m.meta }, react: await faces(id, m.id, m.react, m.re) };
  if (m.e) { try { const p = await E.open(id, aad(m), m.e); if (m.meta.f) Object.assign(o.meta, { name: String(p.name || 'file'), type: String(p.type || ''), size: Number(p.size) || 0, ms: Number(p.ms) || 0, wave: String(p.wave || '').replace(/[^a-z]/g, '').slice(0, 48) || undefined }); else o.text = String(p.t ?? ''); } catch { Object.assign(o, { kind: 'text', lock: true, text: '🔒 Can’t be opened on this phone', meta: { ed: m.meta.ed } }); } }
  else if (!['note', 'call'].includes(m.kind) && m.id) { const s = await E.st(id); if (s.kid && m.id > s.from) o.open = true; }   // came without a lock although the chat has one
  return o;
}
/** What to send: locked as soon as the chat has a key. Never open again after that. */
const pack = async (id, m, v) => (await E.on(id) ? { e: await E.seal(id, aad(m), v) } : null);
const blobs = new Map();
const blobOf = (m) => { const k = m.meta.f; if (!k) return Promise.resolve(m.local); if (!blobs.has(k)) blobs.set(k, m.local ? Promise.resolve(m.local) : fetchOf(ID, m).then((b) => URL.createObjectURL(new Blob([b], { type: SAFE.test(m.meta.type) ? m.meta.type : 'application/octet-stream' }))).catch((e) => { blobs.delete(k); throw e; })); return blobs.get(k); };
const fetchOf = async (id, m) => { const b = await api('GET', `chat/${id}/file/${m.meta.f}`, null, { blob: true }); return m.e ? E.openFile(id, fad(m), b) : b; };
// Only pictures, films and sounds get their real type; anything else stays a plain download.
const SAFE = /^(image\/(png|jpe?g|gif|webp|avif|heic|heif)|video\/[\w.+-]+|audio\/[\w.+-]+)$/;
const EMO = /^(?:\p{Extended_Pictographic}|\p{Emoji_Modifier}|\u200d|\ufe0f|[\u{1f1e6}-\u{1f1ff}]|\s){1,14}$/u;
const near = () => { const l = $('ls'); return l.scrollHeight - l.scrollTop - l.clientHeight < 160; };
const down = () => { const l = $('ls'); l.scrollTop = l.scrollHeight; };
const dayOf = (t) => { const d = new Date(t); const n = new Date(); const y = new Date(n - 864e5); return d.toDateString() === n.toDateString() ? 'Today' : d.toDateString() === y.toDateString() ? 'Yesterday' : d.toLocaleDateString(undefined, { day: 'numeric', month: 'long' }); };
const tick = (m) => (!mine(m) ? '' : m.tmp ? I.t0 : C.read >= m.id ? I.t3 : C.got >= m.id ? I.t2 : I.t1);
const seen = new IntersectionObserver((l) => l.forEach((e) => { if (e.isIntersecting) { seen.unobserve(e.target); e.target._load?.(); } }), { root: $('ls'), rootMargin: '500px' });

function body(m, b) {
  const lazy = (n, f) => { n._load = f; seen.observe(n); };
  if (m.kind === 'gif' || m.kind === 'sticker') { b.classList.add('md'); if (m.kind === 'sticker') b.classList.add('bare', 'st'); const i = el('img'); i.alt = m.kind === 'gif' ? 'GIF' : 'Sticker'; i.referrerPolicy = 'no-referrer'; i.onload = () => { if (i._n) down(); }; i._n = near(); if (/^https:\/\/media\d*\.tenor\.com\//.test(m.text)) i.src = m.text; b.append(i); return; }
  if (m.kind === 'photo' || m.kind === 'video') { b.classList.add('md'); const h = el('div', 'ph', m.kind === 'photo' ? 'Photo' : 'Video'); b.append(h); lazy(h, async () => { try { const u = await blobOf(m); const n = near(); if (m.kind === 'photo') { const i = el('img'); i.alt = 'Photo'; i.onload = () => { if (n) down(); }; i.src = u; h.replaceWith(i); i.onclick = () => view(u, 'photo'); } else { const w = el('div', 'pl'); const v = el('video', 'th'); v.muted = true; v.playsInline = true; v.preload = 'metadata'; v.src = `${u}#t=0.1`; w.append(v); h.replaceWith(w); w.onclick = () => view(u, 'video'); } } catch { h.textContent = "Couldn't load. Tap to try again"; h.onclick = () => { h.onclick = null; h._load(); }; } }); return; }
  if (m.kind === 'voice') { const w = el('div', 'vo'); const p = el('button'); p.innerHTML = I.play; p.setAttribute('aria-label', 'Play voice message'); const u = el('u'); const wave = (m.meta.wave || 'hmrvtqkfjosuyxtphdglqtsmiejnrpkg').split('').map((c) => 14 + 86 * ((c.charCodeAt(0) - 97) / 25)); const bars = wave.map((h) => { const i = el('i'); i.style.height = `${h}%`; u.append(i); return i; }); const s = el('small', '', clockOf((m.meta.ms || 0) / 1000)); const sp = el('button', 'sp', '1×'); w.append(p, u, s, sp); b.append(w);
    let a; const draw = () => { const k = a && a.duration > 0 && Number.isFinite(a.duration) ? a.currentTime / a.duration : a ? a.currentTime / ((m.meta.ms || 1) / 1000) : 0; bars.forEach((i, n) => i.classList.toggle('d', n / bars.length < k)); if (a && !a.paused) { s.textContent = clockOf(a.currentTime); requestAnimationFrame(draw); } };
    p.onclick = async () => { if (!a) { try { a = new Audio(await blobOf(m)); } catch { toast("Couldn't load the voice message"); return; } a.onended = () => { p.innerHTML = I.play; s.textContent = clockOf((m.meta.ms || 0) / 1000); a.currentTime = 0; draw(); bars.forEach((i) => i.classList.remove('d')); }; a.onpause = () => { p.innerHTML = I.play; }; a.onplay = () => { if (body.now && body.now !== a) body.now.pause(); body.now = a; p.innerHTML = I.pause; draw(); }; } if (a.paused) { a.playbackRate = parseFloat(sp.textContent); a.play().catch(() => toast("This phone can't play it")); } else a.pause(); };
    u.onclick = (e) => { if (a && Number.isFinite(a.duration)) { const r = u.getBoundingClientRect(); a.currentTime = a.duration * (e.clientX - r.left) / r.width; draw(); } };
    sp.onclick = () => { const n = { '1×': '1.5×', '1.5×': '2×', '2×': '1×' }[sp.textContent]; sp.textContent = n; if (a) a.playbackRate = parseFloat(n); }; return; }
  if (m.kind === 'file') { const f = el('button', 'fl'); f.innerHTML = `<i>${I.file}</i><span><span></span><small></small></span>`; f.querySelector('span span').textContent = m.meta.name; const left = m.meta.until ? m.meta.until - Date.now() : 0; const gone = m.meta.gone || (m.meta.until && left <= 0);   // 0.9.83 (C2): 24 hours
    f.querySelector('small').textContent = gone ? 'Expired' : m.meta.until ? `${sizeOf(m.meta.size || 0)} · ${left >= 3_600_000 ? `${Math.floor(left / 3_600_000)} h` : `${Math.max(1, Math.ceil(left / 60_000))} min`} left · tap to save` : `${sizeOf(m.meta.size || 0)} · tap to save`; if (gone) f.disabled = true; else f.onclick = () => save(m); b.append(f); return; }
  if (m.reply) { const r = M.get(m.reply); const q = el('div', 'q'); q.append(el('b', '', r ? (mine(r.m) ? 'You' : C.peer) : 'Earlier message'), document.createTextNode(r ? line(r.m).slice(0, 90) : '')); q.onclick = () => r?.e.scrollIntoView({ block: 'center', behavior: 'smooth' }); b.append(q); }
  const p = el('p'); const big = !m.reply && m.text.length < 24 && EMO.test(m.text); if (big) { b.classList.add('bare'); p.className = 'big'; }
  // Links are made from text nodes, so nothing in a message can become part of the page.
  m.text.split(/(https?:\/\/[^\s<>"]+)/g).forEach((s, i) => { if (i % 2) { const a = el('a', '', s); a.href = s; a.target = '_blank'; a.rel = 'noopener noreferrer nofollow'; p.append(a); } else p.append(s); }); b.append(p);
}
function node(m) {
  if (m.kind === 'note') return el('div', 'dy', m.text);
  if (m.kind === 'call') { const v = m.meta.video ? 'video' : 'voice'; return el('div', 'dy', m.meta.missed ? (mine(m) ? `No answer to your ${v} call` : `Missed ${v} call`) : `${v === 'video' ? 'Video' : 'Voice'} call, ${clockOf(m.meta.ms / 1000)}`); }
  const e = el('div', `m${mine(m) ? ' o' : ''}`); const b = el('div', 'b'); body(m, b); const t = el('time'); t.innerHTML = `<span>${m.open ? 'not encrypted · ' : ''}${m.meta?.ed ? (m.meta.eda ? `edited ${new Date(m.meta.eda).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit', hour12: true })} · ` : 'edited · ') : ''}${new Date(m.at).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}</span><span class="tk">${tick(m)}</span>`; b.append(t); e.append(b); react(e, m); swipe(e, m); return e;
}
const react = (e, m) => { e.querySelector('.re')?.remove(); const v = Object.values(m.react || {}).flatMap(kindsOf); if (v.length) { const r = el('button', 're', [...new Set(v)].join('') + (v.length > 1 ? ` ${v.length}` : '')); r.onclick = () => { if (!pick.size) menu(m); }; e.append(r); } };
function swipe(e, m) { // hold: menu, double tap: heart, pull right: reply
  let x0; let y0; let t; let dx = 0; let at = 0; const b = e.querySelector('.b');
  e.onpointerdown = (v) => { if (pick.size) { x0 = null; return; } x0 = v.clientX; y0 = v.clientY; dx = 0; t = setTimeout(() => { t = 0; navigator.vibrate?.(12); menu(m); }, 430); };
  e.onpointermove = (v) => { if (x0 == null) return; const a = v.clientX - x0; if (Math.abs(a) > 8 || Math.abs(v.clientY - y0) > 8) clearTimeout(t); if (a > 14 && Math.abs(v.clientY - y0) < 40 && !m.tmp) { dx = Math.min(72, a * 0.6); e.style.transition = 'none'; e.style.transform = `translateX(${dx}px)`; } };
  const up = () => { clearTimeout(t); e.style.transition = ''; e.style.transform = ''; if (dx > 50) answer(m); x0 = null; }; e.onpointerup = up; e.onpointercancel = up; e.oncontextmenu = (v) => { v.preventDefault(); if (matchMedia('(pointer:fine)').matches && !pick.size) menu(m); };
  e.addEventListener('click', () => { if (pick.size && Date.now() - pickAt > 350) menu(m); });
  b.addEventListener('click', (v) => { if (pick.size || v.target.closest('a,button,.md')) return; if (Date.now() - at < 320) sendReact(m, '❤️'); at = Date.now(); });
}
const canTalk = () => C?.state === 'ok';
const answer = (m) => { if (!canTalk()) return; if (editing) endEdit(); replyTo = m; $('rp').hidden = false; $('rp').firstElementChild.textContent = `${mine(m) ? 'You' : C.peer}: ${line(m)}`; $('tx').focus(); };
let editing = null; const endEdit = () => { editing = null; tx.value = ''; $('rp').hidden = true; modes(); };
$('rp').lastElementChild.onclick = () => { if (editing) { endEdit(); return; } replyTo = null; $('rp').hidden = true; };
const sendReact = (m, e) => { if (m.tmp || !canTalk()) return; const id = ID; (async () => { const k = kindsOf(m.react?.[WHO]); const nx = (k.includes(e) ? k.filter((v) => v !== e) : [...k, e]).slice(-6).join(' '); await api('POST', `chat/${id}/react/${m.id}`, { set: 1, e: !nx ? '' : await E.on(id) ? await E.seal(id, `r|${m.id}|${WHO}`, nx) : nx }); })().catch((x) => toast(say(x))); };

let hid = new Set(); const hide = (id) => { hid.add(id); kv(`hid:${ID}`, [...hid].slice(-500)); };
function place(m, fresh) {
  const l = $('ls'); if (hid.has(m.id) || (m.id && M.has(m.id))) return; if (m.cid && M.has(m.cid)) { const o = M.get(m.cid); M.delete(m.cid); if (o.m.local) { m.local = o.m.local; blobs.set(m.meta.f, Promise.resolve(o.m.local)); } o.m = Object.assign(o.m, m, { tmp: false }); M.set(m.id, o); marks(); return; }
  const e = node(m); if (!e.classList.contains('dy')) { const p = [...l.children].reverse().find((c) => c._m); if (!p || p._m.who !== m.who || p.classList.contains('dy')) e.classList.add('g'); if (fresh) e.classList.add('n'); }
  e._m = m; const prev = [...l.children].reverse().find((c) => c._m); if (!prev || dayOf(prev._m.at) !== dayOf(m.at)) l.append(el('div', 'dy', dayOf(m.at)));
  const stick = near() || mine(m); l.append(e); M.set(m.id || m.cid, { m, e }); if (stick) down();
}
const marks = () => { for (const { m, e } of M.values()) { const k = e.querySelector('.tk'); if (k && mine(m)) { const h = tick(m); if (k._h !== h) { k._h = h; k.innerHTML = h; } } } };
const redraw = (list) => { $('ls').textContent = ''; M.clear(); list.forEach((m) => place(m)); note(); down(); pinBar(); bubble(); };
/* 0.9.83 (H6, C9): the newest pinned message, in a bar under the top; a tap goes to it */
function pinBar() { const b = $('pnb'); if (!b) return; let best = null; for (const { m } of M.values()) if (m.meta?.pin && (!best || m.meta.pin > best.meta.pin)) best = m; b.hidden = !best; if (!best) return; b.innerHTML = `<i>${I.tack}</i><span><b>Pinned</b><small></small></span>`; b.querySelector('small').textContent = line(best).slice(0, 120); b.onclick = () => M.get(best.id)?.e.scrollIntoView({ block: 'center', behavior: 'smooth' }); }
/* 0.9.83 (H6, C10): your bubbles' colour in this chat, only on this phone */
const BUB = ['#8A3D4C', '#7A4FB0', '#2F6FB5', '#1F7F78', '#B0612A', '#4A4450'];
function bubble() { const v = ID && localStorage.getItem(`xg-bub-${ID}`); const c = $('chat'); if (v) { c.dataset.bub = '1'; c.style.setProperty('--bub', v); } else { delete c.dataset.bub; c.style.removeProperty('--bub'); } }
const bubSheet = () => open_((s) => { s.append(el('h2', '', 'Bubble colour'), el('p', '', 'Your messages in this chat, only on this phone.')); const w = el('div', 'bub'); [null, ...BUB].forEach((v) => { const k = el('button', '', v ? '' : 'Default'); k.setAttribute('aria-label', v || 'Default'); if (v) k.style.background = v; if ((localStorage.getItem(`xg-bub-${ID}`) || null) === v) k.classList.add('on'); k.onclick = () => { if (v) localStorage.setItem(`xg-bub-${ID}`, v); else localStorage.removeItem(`xg-bub-${ID}`); bubble(); shut(); }; w.append(k); }); s.append(w); });
/* 0.9.83 (H6, C4): works both ways: hide yours and you don't see theirs */
const onlineSheet = () => open_((s) => { s.append(el('h2', '', 'Show when I’m online'), el('p', '', 'If you hide it, you don’t see when they are online either.')); rows(s, [[I.names, `Show it${C.hide ? '' : ' ✓'}`, () => setOnline(true)], [I.x, `Hide it${C.hide ? ' ✓' : ''}`, () => setOnline(false)]]); });
const setOnline = (show) => { C.hide = !show; if (!show) C.online = false; status(); api('POST', `chat/${ID}/online`, { show }).catch((e) => toast(say(e))); };
let noteEl; const note = () => { noteEl?.remove(); noteEl = null; if (!C) return; const t = C.state === 'new' ? (APP ? null : M.size ? `${C.peer === 'Friend' ? 'They' : C.peer} will see this when they accept your chat` : 'Say hello. They choose whether to accept your chat') : C.state === 'no' ? "This chat isn't available" : null; if (t) { noteEl = el('div', 'dy', t); $('ls').append(noteEl); down(); } };
$('ls').onscroll = async () => { if ($('ls').scrollTop > 120 || !more || !M.size || $('ls')._b) return; const first = [...M.values()].map((v) => v.m.id).filter(Boolean).reduce((a, b) => Math.min(a, b), Infinity); $('ls')._b = 1; try { const id = ID; const r = await api('GET', `chat/${id}?before=${first}`); r.msgs = await Promise.all(r.msgs.map((m) => clear(id, m))); if (id !== ID) { $('ls')._b = 0; return; } if (r.msgs.length < 60) more = false; if (r.msgs.length) { const l = $('ls'); const h = l.scrollHeight; const y = l.scrollTop; const all = [...r.msgs, ...[...M.values()].map((v) => v.m)]; const stop = near; redraw(all); l.scrollTop = l.scrollHeight - h + y; void stop; } } catch { /* next scroll */ } $('ls')._b = 0; };
const isFront = () => document.visibilityState === 'visible';
const readUp = () => { const top = Math.max(0, ...[...M.values()].filter((v) => v.m.id && !mine(v.m)).map((v) => v.m.id)); if (top > lastRead && isFront() && !$('chat').hidden) { lastRead = top; api('POST', `chat/${ID}/read`, { id: top }).catch(() => { lastRead = 0; }); } };

async function head_() {
  $('pn').textContent = C.peer; $('av').textContent = (C.peer || '?')[0].toUpperCase(); $('cn').textContent = C.peer; $('cav').textContent = $('av').textContent; status();
  document.body.classList.toggle('off', C.state === 'no'); $('ca').hidden = $('cv').hidden = !canTalk(); $('at').hidden = $('ph').hidden = $('em').hidden = !canTalk(); modes(); tip();
}
let typing = 0; const status = () => { const s = $('ps'); const on = Date.now() < typing; s.textContent = on ? 'typing…' : C.state === 'new' ? (APP ? 'new request' : 'waiting for them') : C.state === 'no' ? '' : C.online ? 'online' : sec.on ? '🔒 end-to-end encrypted' : APP ? `sees you as ${C.me}` : 'Only you two are here'; s.className = on || (C.online && canTalk()) ? 'on' : ''; const n = near(); $('ty').hidden = !on; if (on && n) down(); };

/* this chat's encryption, as it is shown */
let sec = { wait: [] }; const look = async (id) => { const s = await E.st(id); if (id === ID) sec = { on: !!s.kid, has: !!s.keys[s.kid], wait: s.wait || [] }; };
async function get(id) { const d = await E.dev(); const ask = () => api('GET', `chat/${id}?dev=${d.id}`); let r = await ask(); const was = JSON.stringify([r.chat.kid, r.chat.wraps?.length]); try { await E.sync(id, r); const s = await E.st(id); if (!r.chat.kid || (s.kid && !s.keys[s.kid])) { const n = await ask(); if (JSON.stringify([n.chat.kid, n.chat.wraps?.length]) !== was) { r = n; await E.sync(id, r); } } } catch (e) { if (e instanceof TypeError) throw e; console.warn(e); } r.msgs = await Promise.all(r.msgs.map((m) => clear(id, m))); return r; }
/* messages from before the encryption: each phone locks its own, quietly, once */
async function tidy(id) {
  const s = await E.st(id); if (s.tidy || s.busy || !s.keys[s.kid]) return; s.busy = true;
  try { for (let before = 0; ;) { const { msgs } = await api('GET', `chat/${id}${before ? `?before=${before}` : ''}`); for (const m of msgs.reverse()) { if (ID !== id || K) { s.busy = false; return; }
    const b = {}; if (!m.e && m.who === WHO && ['text', 'gif', 'sticker'].includes(m.kind)) b.e = await E.seal(id, aad(m), { t: m.text }); if (m.react?.[WHO]) b.re = await E.seal(id, `r|${m.id}|${WHO}`, m.react[WHO]);
    if (b.e || b.re) await api('POST', `chat/${id}/seal/${m.id}`, b);
    if (!m.e && m.who === WHO && m.meta.f) { const f = await api('GET', `chat/${id}/file/${m.meta.f}`, null, { blob: true }); const e = await E.seal(id, aad(m), { name: m.meta.name, type: m.meta.type, size: m.meta.size, ms: m.meta.ms, wave: m.meta.wave }); await api('POST', `chat/${id}/sealfile/${m.id}?${new URLSearchParams({ e })}`, await E.sealFile(id, fad(m), f), { raw: true }); }
    if (b.e || b.re || m.meta.f) await new Promise((ok) => { setTimeout(ok, 120); }); } if (msgs.length < 60) break; before = msgs.at(-1).id; } s.tidy = 1; await E.keep(id, s); } catch (e) { console.warn(e); } s.busy = false;
}
async function load() { const id = ID; if (!id) return; const r = await get(id); if (id !== ID) return; await look(id); if (id !== ID) return; C = r.chat; setTimeout(() => { if (id === ID) tidy(id); }, 4000); if (C.wall) wall(); more = r.msgs.length >= 60; const wait = [...M.values()].filter((v) => v.m.tmp).map((v) => v.m); await head_(); const all = [...r.msgs, ...wait.filter((w) => !r.msgs.some((m) => m.cid === w.cid))]; const key = JSON.stringify(all.map((m) => [m.id, m.cid, m.text, m.react, m.meta?.ed])); const old = JSON.stringify([...M.values()].map(({ m }) => [m.id, m.cid, m.text, m.react, m.meta?.ed])); if (key !== old || !M.size) redraw(all); else marks(); readUp(); if (r.ring && !K) ringing(r.ring); }
async function openChat() {
  $('start').hidden = true; $('chat').hidden = false; set('bk', I.back); set('cv', I.cam); set('ca', I.call); set('mo', I.more); set('em', I.smile); set('at', I.clip); set('ph', I.photo); $('bk').hidden = !APP; $('rp').lastElementChild.innerHTML = I.x; $('vw').firstElementChild.innerHTML = I.x; wall(); modes();
  hid = new Set(await kv(`hid:${ID}`) || []); try { await load(); } catch (e) { if (e.s === 401 || e.s === 404) { gone(); return; } toast(say(e)); }
  if (!link) listen();
}
const gone = () => { if (APP) { APP.back(); return; } forget(); stop(); startPage(); toast('That chat was deleted'); };

/* ── live link ── */
let link; let tries = 0; const stop = () => { link?.abort(); link = null; };
async function listen() {
  stop(); const me = link = new AbortController();
  while (link === me) {
    try {
      const r = await fetch('api/events', { headers: { Authorization: `Bearer ${T}` }, signal: me.signal }); if (r.status === 401) { gone(); return; } if (!r.ok) throw new Error();
      if (tries++) load().catch(() => {}); tries = 1; flush(); const rd = r.body.pipeThrough(new TextDecoderStream()).getReader(); let buf = ''; let dead;
      const alive = () => { clearTimeout(dead); dead = setTimeout(() => rd.cancel().catch(() => {}), 60_000); }; alive();
      for (;;) { const { done, value } = await rd.read(); if (done) break; alive(); buf += value; let i; while ((i = buf.indexOf('\n\n')) >= 0) { const s = buf.slice(0, i); buf = buf.slice(i + 2); if (s.startsWith('data:')) { try { heard(JSON.parse(s.slice(5))); } catch (e) { console.error(e); } } } } clearTimeout(dead);
    } catch { if (link !== me) return; }
    await new Promise((ok) => { const t = setTimeout(ok, Math.min(15_000, 800 * 2 ** Math.min(tries, 5))); listen.now = () => { clearTimeout(t); ok(); }; }); tries++;
  }
}
addEventListener('online', () => { listen.now?.(); setTimeout(flush, 300); }); setInterval(() => { if (T && C && navigator.onLine) flush(); }, 6000); document.addEventListener('visibilitychange', () => { if (isFront()) { listen.now?.(); readUp(); } });
let line_ = Promise.resolve(); const heard = (e) => { line_ = line_.then(() => heard_(e)).catch((x) => console.error(x)); };
let kt; async function heard_(e) {
  if (e.chat !== ID || !C) return; const id = ID;
  if (e.t === 'keys') { clearTimeout(kt); kt = setTimeout(() => load().catch(() => {}), 250); return; }
  if (e.t === 'msg') { e.m = await clear(id, e.m); if (e.m.lock) { clearTimeout(kt); kt = setTimeout(() => load().catch(() => {}), 250); } }
  else if (e.t === 'react') e.react = await faces(id, e.id, e.react, e.re);
  else if (e.t === 'edit') { const o = M.get(e.id); if (o) { const v = await clear(id, { ...o.m, text: e.text, e: e.e }); e.text = v.text; } }
  else if (e.t === 'call' && ['offer', 'answer', 'ice'].includes(e.a) && await E.on(id)) { try { e.d = await E.open(id, `c|${e.a}|${OTHER}`, e.d.e); } catch { return; } }   // a call set up by someone in between is refused
  if (id !== ID || !C) return;
  if (e.t === 'msg') { place(e.m, true); note(); if (!mine(e.m)) { typing = 0; status(); if (isFront()) { readUp(); if (e.m.kind !== 'note') beep(740, 560); } else api('POST', `chat/${ID}/read`, { id: e.m.id, got: 1 }).catch(() => {}); } }
  else if (e.t === 'read') { C.read = Math.max(C.read, e.id); C.got = Math.max(C.got, e.id); marks(); } else if (e.t === 'got') { C.got = Math.max(C.got, e.id); marks(); }
  else if (e.t === 'typing') { typing = e.on ? Date.now() + 7000 : 0; status(); if (e.on) setTimeout(status, 7100); } else if (e.t === 'online') { C.online = e.on; if (!e.on) typing = 0; status(); }
  else if (e.t === 'react') { const o = M.get(e.id); if (o) { o.m.react = e.react; const n = near(); react(o.e, o.m); if (n) down(); } } else if (e.t === 'edit') { const o = M.get(e.id); if (o) { o.m.text = e.text; o.m.meta = { ...o.m.meta, ed: 1, ...(e.eda ? { eda: e.eda } : {}) }; const n = node(o.m); n._m = o.m; if (o.e.classList.contains('g')) n.classList.add('g'); o.e.replaceWith(n); o.e = n; } pinBar(); } else if (e.t === 'del') { const o = M.get(e.id); if (o) { o.e.remove(); M.delete(e.id); } pinBar(); } else if (e.t === 'meta') { const o = M.get(e.id); if (o) { o.m.meta = { ...o.m.meta, ...e.meta }; if (!e.meta.pin) delete o.m.meta.pin; const n = node(o.m); n._m = o.m; if (o.e.classList.contains('g')) n.classList.add('g'); o.e.replaceWith(n); o.e = n; } pinBar(); }
  else if (e.t === 'wall') { C.wall = e.wall; wall(); } else if (e.t === 'cleared' || e.t === 'chat') load().catch(() => {}); else if (e.t === 'gone') { hang(true); gone(); } else if (e.t === 'call') signal(e.a, e.d, e);
}

/* ── writing ── */
const tx = $('tx'); const cid = () => crypto.randomUUID?.() || `${Date.now()}-${Math.random()}`;
const put = (m) => { place({ id: 0, who: APP ? 'o' : 'g', react: {}, meta: {}, text: '', at: Date.now(), tmp: true, cid: cid(), ...m }, true); note(); const o = [...M.values()].at(-1); return o.m; };
async function push(m, go) { if (m.busy) return; m.go = go; m.busy = true; const id = ID; try { const r = await clear(id, await go()); if (id !== ID) return; place(r); if (m.local) blobs.set(r.meta.f, Promise.resolve(m.local)); } catch (e) { if (e instanceof Err || locked(e)) { M.get(m.cid)?.e.remove(); M.delete(m.cid); toast(e.s === 403 && !canTalk() ? 'Wait until they accept your chat' : say(e)); if (m.kind === 'text' && !tx.value) { tx.value = m.text; modes(); } note(); } /* else: no internet, it stays with a clock and goes when the link is back */ } m.busy = false; }
const flush = () => { for (const { m } of [...M.values()]) if (m.tmp && m.go && Date.now() - m.at > 3000) push(m, m.go); };
function sendText(text, kind = 'text') { const r = kind === 'text' ? replyTo : null; const m = put({ kind, text, reply: r?.id || null }); if (r) { replyTo = null; $('rp').hidden = true; } beep(620, 880); const id = ID; push(m, async () => api('POST', `chat/${id}/send`, { ...(await pack(id, m, { t: text }) || { text }), kind, reply: r?.id, cid: m.cid })); }
const modes = () => { const t = tx.value.trim(); const m = t || !canTalk() ? 'send' : 'mic'; if ($('sd')._m !== m) { $('sd')._m = m; set('sd', I[m]); $('sd').setAttribute('aria-label', m === 'send' ? 'Send' : 'Hold to record a voice note'); } $('ph').hidden = !!t || !canTalk(); tx.style.height = 'auto'; tx.style.height = `${Math.min(132, tx.scrollHeight)}px`; };
let tAt = 0; tx.oninput = () => { modes(); if (!canTalk()) return; const on = !!tx.value.trim(); if (on && Date.now() - tAt < 4000) return; if (!on && !tAt) return; tAt = on ? Date.now() : 0; api('POST', `chat/${ID}/typing`, { on }).catch(() => {}); };
const go = () => { const t = tx.value.trim(); if (!t) return; if (editing) { const m = editing; endEdit(); const id = ID; if (t !== m.text) pack(id, m, { t }).then((p) => api('POST', `chat/${id}/edit/${m.id}`, p || { text: t })).catch((e) => toast(say(e))); return; } tx.value = ''; tAt = 0; modes(); sendText(t); };
tx.onkeydown = (e) => { if (e.key === 'Enter' && !e.shiftKey && matchMedia('(pointer:fine)').matches) { e.preventDefault(); go(); } }; tx.onfocus = () => panel(false);
async function shrink(f) { // smaller, and without the place where it was taken
  if (!/^image\/(jpeg|png|webp|heic|heif)$/.test(f.type)) return f; try { const b = await createImageBitmap(f, { imageOrientation: 'from-image' }); const k = Math.min(1, 2048 / Math.max(b.width, b.height)); const c = el('canvas'); c.width = Math.round(b.width * k); c.height = Math.round(b.height * k); const g = c.getContext('2d'); g.fillStyle = '#fff'; g.fillRect(0, 0, c.width, c.height); g.drawImage(b, 0, 0, c.width, c.height); return await new Promise((ok) => { c.toBlob((o) => ok(o || f), 'image/jpeg', 0.86); }); } catch { return f; } }
async function sendFile(f, kind, extra = {}) { if (kind === 'photo') f = await shrink(f); if (f.size > 20 * 1024 * 1024) { toast('That file is over 20 MB'); return; } const name = f.name || (kind === 'photo' ? 'photo.jpg' : 'file'); const m = put({ kind, meta: { name, size: f.size, type: f.type, ...extra }, local: URL.createObjectURL(f) }); const type = (f.type || '').split(';')[0]; const id = ID; push(m, async () => { const p = await pack(id, m, { name, type, size: f.size, ...extra }); return api('POST', `chat/${id}/file?${new URLSearchParams(p ? { kind, cid: m.cid, ...p } : { kind, name, type, cid: m.cid, ...extra })}`, p ? await E.sealFile(id, fad(m), f) : f, { raw: true }); }); }
const pickKind = (f) => (/^image\//.test(f.type) && f.type !== 'image/svg+xml' ? 'photo' : /^video\//.test(f.type) ? 'video' : 'file');
$('fi').onchange = $('fc').onchange = async (e) => { const l = [...e.target.files].slice(0, 10); e.target.value = ''; for (const f of l) await sendFile(f, pickKind(f)); };
$('at').onclick = () => sheet([[I.photo, 'Photo or video', () => { $('fi').accept = 'image/*,video/*'; $('fi').click(); }], [I.file, 'File, up to 20 MB', () => { $('fi').accept = ''; $('fi').click(); }]]); $('ph').onclick = () => $('fc').click();
tx.onpaste = (e) => { const f = [...(e.clipboardData?.files || [])]; if (f.length && canTalk()) { e.preventDefault(); f.forEach((v) => sendFile(v, pickKind(v))); } };

/* voice notes: hold, slide left to cancel */
let rec = null; const sd = $('sd');
sd.onclick = () => { if (sd._m === 'send') go(); };
sd.onpointerdown = async (e) => { if (sd._m !== 'mic' || rec) return; e.preventDefault(); sd.setPointerCapture(e.pointerId); const r = rec = { x: e.clientX, up: false, no: false }; let s; try { s = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true } }); } catch { rec = null; toast('Allow the microphone to record'); return; }
  if (r.up) { s.getTracks().forEach((t) => t.stop()); rec = null; toast('Hold the microphone to record'); return; }
  const type = ['audio/mp4', 'audio/webm;codecs=opus', 'audio/webm'].find((t) => window.MediaRecorder?.isTypeSupported(t)); const mr = r.mr = new MediaRecorder(s, type ? { mimeType: type, audioBitsPerSecond: 32_000 } : {}); const parts = []; const ac = new AudioContext(); const an = ac.createAnalyser(); an.fftSize = 512; ac.createMediaStreamSource(s).connect(an); const buf = new Uint8Array(512); const lv = []; r.t0 = Date.now(); $('rc').hidden = false; sd.classList.add('rec'); navigator.vibrate?.(15);
  const iv = setInterval(() => { an.getByteTimeDomainData(buf); lv.push(Math.max(...buf.map((v) => Math.abs(v - 128))) / 100); $('rc').querySelector('b').textContent = clockOf((Date.now() - r.t0) / 1000); if (Date.now() - r.t0 > 300_000) end(); }, 90);
  mr.ondataavailable = (v) => { if (v.data.size) parts.push(v.data); }; mr.onstop = () => { clearInterval(iv); s.getTracks().forEach((t) => t.stop()); ac.close(); $('rc').hidden = true; sd.classList.remove('rec'); sd.style.transform = ''; rec = null; const ms = r.ms; if (r.no) { toast('Voice note deleted'); return; } if (ms < 700) { toast('Hold the microphone to record'); return; } const n = 32; const wave = Array.from({ length: n }, (_, i) => { const p = lv.slice(Math.floor(i * lv.length / n), Math.max(Math.floor((i + 1) * lv.length / n), Math.floor(i * lv.length / n) + 1)); return String.fromCharCode(97 + Math.min(25, Math.round(25 * Math.min(1, Math.max(0.05, ...p) * 1.4)))); }).join(''); const o = new Blob(parts, { type: (mr.mimeType || 'audio/webm').split(';')[0] }); o.name = `voice.${/mp4/.test(mr.mimeType) ? 'm4a' : 'webm'}`; sendFile(o, 'voice', { ms, wave }); }; mr.start(250); };
const end = () => { const r = rec; if (!r) return; r.up = true; if (r.mr?.state === 'recording') { r.ms = Date.now() - r.t0; r.mr.stop(); } };
sd.onpointermove = (e) => { if (!rec?.mr) return; const d = Math.min(0, e.clientX - rec.x); sd.style.transform = `translateX(${d}px) scale(1.35)`; if (d < -110) { rec.no = true; end(); } }; sd.onpointerup = end; sd.onpointercancel = () => { if (rec) { rec.no = true; end(); } }; sd.oncontextmenu = (e) => e.preventDefault();

/* emoji, GIFs, stickers */
const EM = '😂❤️😍😭😊🔥🥰👍😘🙏😅😁😉🤔😎😢😡🤣🥺😴🤗😏🙄😜🤩😳😇🥳🤯😱😋😌🤤😬🤭🫣🫶💕💖💔💋💯✨🎉🌹🌙☕🍕🍿🎬🎵🎧🎮⚽🚗✈️🏖️🌧️☀️🌈⭐👀👏🙌👌✌️🤞🤙💪👋🤝🫂💃🕺🐱🐶🐼🦋🌸🍫🍷🍻🎂🎁📸💤💬✅❌'; const emos = [...new Intl.Segmenter(undefined, { granularity: 'grapheme' }).segment(EM)].map((s) => s.segment);
let pn = null; let gt; const panel = (p) => { pn = p; if (!p) reactFor = null; $('pn2').hidden = !p; if (!p) return; const n = near(); document.querySelectorAll('#pn2 nav button').forEach((b) => b.setAttribute('aria-pressed', b.dataset.p === p)); const b = $('pb'); b.className = p; b.textContent = ''; $('gq').hidden = p === 'e'; if (p === 'e') epanel(b); else find(); if (n) down(); };
const favs = () => { try { return JSON.parse(ls.get('xg-fav') || '[]'); } catch { return []; } };
const fav = (e) => { const l = favs(); const had = l.includes(e); ls.set('xg-fav', JSON.stringify(had ? l.filter((v) => v !== e) : [e, ...l].slice(0, 12))); toast(had ? `${e} removed from favourites` : `${e} added to favourites`); };
let reactFor = null;
function epanel(b) { b.textContent = ''; const f = favs(); const part = (t, l) => { b.append(el('h4', '', t)); l.forEach(key); }; const key = (e) => { const k = el('button', '', e); let t; let held = 0; const off = () => clearTimeout(t); k.onpointerdown = () => { t = setTimeout(() => { held = Date.now(); k.classList.add('hd'); navigator.vibrate?.(12); fav(e); setTimeout(() => { if (pn === 'e') { const y = b.scrollTop; epanel(b); b.scrollTop = y; } }, 300); }, 420); }; k.onpointerup = k.onpointercancel = k.onpointerleave = off; k.oncontextmenu = (v) => v.preventDefault(); k.onclick = () => { if (Date.now() - held < 600) return; if (reactFor) { const m = reactFor; panel(false); sendReact(m, e); return; } const a = tx.selectionStart ?? tx.value.length; tx.value = tx.value.slice(0, a) + e + tx.value.slice(tx.selectionEnd ?? a); tx.selectionStart = tx.selectionEnd = a + e.length; modes(); }; b.append(k); }; part(f.length ? 'Favourites' : 'Hold an emoji to add it to your favourites', f); if (f.length) part('Emojis', emos); else emos.forEach(key); }
async function find() { const p = pn; const v = $('gq').value.trim(); const b = $('pb'); b.innerHTML = '<p>Searching…</p>'; try { const r = await api('GET', `gifs?s=${p === 's' ? 1 : 0}&q=${encodeURIComponent(v)}`); if (p !== pn || v !== $('gq').value.trim()) return; b.textContent = ''; if (!r.l.length) b.append(el('p', '', 'Nothing found. Try another word')); r.l.forEach((g) => { const i = el('img'); i.loading = 'lazy'; i.referrerPolicy = 'no-referrer'; i.src = g.p; i.alt = p === 's' ? 'Send this sticker' : 'Send this GIF'; i.tabIndex = 0; i.onclick = () => { panel(false); sendText(g.f, p === 's' ? 'sticker' : 'gif'); }; b.append(i); }); } catch { if (p === pn) b.innerHTML = "<p>Search isn't answering. Try again in a moment</p>"; } }
$('gq').oninput = () => { clearTimeout(gt); gt = setTimeout(find, 450); }; document.querySelectorAll('#pn2 nav button').forEach((b) => { b.onclick = () => panel(b.dataset.p); }); $('em').onclick = () => { tx.blur(); panel(pn ? false : 'e'); };

/* ── sheets ── */
const shut = () => { $('sh').hidden = $('dim').hidden = true; }; $('dim').onclick = shut;
const open_ = (f) => { const s = $('sh'); s.textContent = ''; f(s); s.hidden = $('dim').hidden = false; s.style.animation = 'none'; void s.offsetWidth; s.style.animation = ''; };
const rows = (s, l) => l.filter(Boolean).forEach(([i, t, f, c]) => { const b = el('button', `rw${c ? ' rd' : ''}`); b.innerHTML = i; const w = el('span'); const [a, d] = t.split('|'); w.append(a); if (d) w.append(el('small', '', d)); b.append(w); b.onclick = () => { shut(); f(); }; s.append(b); });
const sheet = (l) => open_((s) => rows(s, l));
const sure = (t, d, yes, f) => open_((s) => { s.append(el('h2', '', t), el('p', '', d)); const b = el('button', 'pri', yes); b.onclick = () => { shut(); f(); }; const n = el('button', 'lnk', 'Cancel'); n.onclick = shut; s.append(b, n); });
/* a held message: reactions beside it, everything else in the bar on top; more can be added with a tap */
const pick = new Set(); let pickAt = 0; const unpick = () => { pick.clear(); picks(); };
const menu = (m) => { if (m.tmp) return; pickAt = Date.now(); if (pn) panel(false); tx.blur(); if (pick.has(m)) pick.delete(m); else pick.add(m); picks(); };
function picks() {
  $('chat').classList.toggle('pick', !!pick.size); const q = $('qr'); q.hidden = true; for (const { m, e } of M.values()) e.classList.toggle('on', pick.has(m)); if (!pick.size) return;
  const all = [...pick]; const m = all[0]; const one = all.length === 1; const h = $('hs'); h.textContent = '';
  const add = (i, l, f) => { const b = el('button', 'ic'); b.innerHTML = i; b.setAttribute('aria-label', l); b.onclick = () => { unpick(); f(); }; h.append(b); };
  add(I.x, 'Stop choosing', () => {}); h.append(el('b', '', String(all.length)));
  if (one && canTalk()) add(I.reply, 'Reply', () => answer(m));
  if (all.every((v) => v.kind === 'text')) add(I.copy, 'Copy', () => navigator.clipboard?.writeText(all.map((v) => v.text).join('\n')).then(() => toast('Copied'), () => toast("Couldn't copy")));
  if (one && m.meta.f && m.kind !== 'voice') add(I.save, 'Save', () => save(m));
  if (one && mine(m) && m.kind === 'text' && !m.lock && canTalk()) add(I.edit, 'Edit', () => { replyTo = null; editing = m; $('rp').hidden = false; $('rp').firstElementChild.textContent = 'Editing your message'; tx.value = m.text; modes(); tx.focus(); });
  if (one && canTalk() && !m.tmp) add(I.tack, m.meta.pin ? 'Unpin' : 'Pin', () => api('POST', `chat/${ID}/pinmsg/${m.id}`, { on: !m.meta.pin }).then(() => toast(m.meta.pin ? 'Unpinned' : 'Pinned'), (x) => toast(say(x))));   // 0.9.83 (C9)
  add(I.del, 'Delete', () => sheetDel(all));
  if (!one || !canTalk()) return;
  const e = M.get(m.id)?.e; if (!e) return; const w = el('div'); const f = favs(); [...f, ...['❤️', '😂', '😮', '😢', '🙏', '👍'].filter((v) => !f.includes(v))].forEach((v) => { const b = el('button', '', v); b.onclick = () => { unpick(); sendReact(m, v); }; w.append(b); });
  const p = el('button', 'pl_'); p.innerHTML = I.plus; p.setAttribute('aria-label', 'Any emoji'); p.onclick = () => { unpick(); panel('e'); reactFor = m; toast('Pick any emoji to react'); };
  q.textContent = ''; q.append(w, p); q.hidden = false; const c = $('chat').getBoundingClientRect(); const r = e.querySelector('.b').getBoundingClientRect(); const top = $('hs').parentElement.getBoundingClientRect().bottom - c.top + 8;
  let y = r.top - c.top - q.offsetHeight - 7; if (y < top) { y = r.bottom - c.top + 7; if (y > c.height * 0.72) y = top; } q.style.top = `${y}px`; q.style.left = `${Math.max(10, Math.min(mine(m) ? r.right - c.left - q.offsetWidth : r.left - c.left, c.width - q.offsetWidth - 10))}px`;
}
const sheetDel = (l) => open_((s) => { s.append(el('h2', '', l.length > 1 ? `Delete ${l.length} messages?` : 'Delete this message?')); rows(s, [l.every(mine) && [I.del, 'Delete for both', () => later_(l), 1], [I.del, 'Delete only for me', () => { l.forEach((m) => { hide(m.id); M.get(m.id)?.e.remove(); M.delete(m.id); }); toast('Deleted for you'); }]]); const n = el('button', 'lnk', 'Cancel'); n.onclick = shut; s.append(n); });
/* deleted for both after 5 seconds, unless it's undone */
let und = null; const undDo = () => { const u = und; if (!u) return; und = null; clearTimeout(u.t); $('ud').hidden = true; u.l.forEach((m) => api('DELETE', `chat/${u.id}/msg/${m.id}`).then(() => { if (u.id === ID) { M.get(m.id)?.e.remove(); M.delete(m.id); } }, (e) => { const o = M.get(m.id); if (o) o.e.hidden = false; toast(say(e)); })); };
const later_ = (l) => { undDo(); l.forEach((m) => { const o = M.get(m.id); if (o) o.e.hidden = true; }); und = { l, id: ID, t: setTimeout(undDo, 5000) }; $('ud').hidden = false; };
$('ud').onclick = () => { const u = und; und = null; clearTimeout(u?.t); $('ud').hidden = true; u?.l.forEach((m) => { const o = M.get(m.id); if (o) o.e.hidden = false; }); };
addEventListener('pagehide', () => { if (und && T) und.l.forEach((m) => { fetch(`api/chat/${und.id}/msg/${m.id}`, { method: 'DELETE', keepalive: true, headers: { Authorization: `Bearer ${T}` } }).catch(() => {}); }); });
$('ls').addEventListener('click', (e) => { if (pick.size && Date.now() - pickAt > 350 && !e.target.closest('.m')) unpick(); }); $('ls').addEventListener('scroll', () => { $('qr').hidden = true; }, { passive: true });
/* the messages end above the floating box, whatever its height */
new ResizeObserver(() => { const n = near(); $('chat').style.setProperty('--bh', `${$('bt').offsetHeight}px`); if (n) down(); }).observe($('bt'));
async function save(m) { try { toast('Getting it…'); const u = await blobOf(m); if (APP) { const b = await (await fetch(u)).blob(); const r = new FileReader(); r.onload = () => APP.save(m.meta.name, m.meta.type || 'application/octet-stream', String(r.result).split(',')[1] || ''); r.readAsDataURL(b); return; } const a = el('a'); a.href = u; a.download = m.meta.name; a.click(); } catch { toast("Couldn't get the file"); } }
const view = (u, k) => { const w = $('vw').lastElementChild; w.textContent = ''; const e = el(k === 'photo' ? 'img' : 'video'); e.src = u; if (k === 'video') { e.controls = true; e.autoplay = true; e.playsInline = true; } w.append(e); $('vw').hidden = false; }; $('vw').firstElementChild.onclick = () => { $('vw').hidden = true; $('vw').lastElementChild.textContent = ''; };
const inp = (s, l, v, o = {}) => { const a = el('label', '', l); const i = el('input', 'tx'); Object.assign(i, { value: v, maxLength: 20, ...o }); a.append(i); s.append(a); return i; };
const nameSheet = () => open_((s) => { s.append(el('h2', '', 'Names in this chat'), el('p', '', 'Only for this chat.')); const a = inp(s, `${C.guest} sees you as`, C.me); const b = inp(s, 'You see them as', C.peer); const k = el('button', 'pri', 'Save'); k.onclick = () => { shut(); api('POST', `chat/${ID}/names`, { me: a.value, her: b.value }).catch((e) => toast(say(e))); }; s.append(k); });
const pinSheet = () => open_((s) => { s.append(el('h2', '', C.pin ? 'Change your PIN' : 'Set a PIN'), el('p', '', `If you change phone or clear your browser, open this page, tap "I was here before" and use your name (${C.me}) and this PIN. Then ${C.peer} taps Allow once, and your messages open.`)); const a = inp(s, '4 to 8 digits', '', { maxLength: 8, inputMode: 'numeric', type: 'password', autocomplete: 'off' }); const k = el('button', 'pri', 'Save PIN'); k.onclick = async () => { if (!/^\d{4,8}$/.test(a.value)) { a.focus(); return; } try { await api('POST', `chat/${ID}/pin`, { pin: a.value }); C.pin = true; shut(); toast('PIN saved'); tip(); } catch (e) { toast(say(e)); } }; s.append(k); });
/* what the encryption is, the number to compare, and phones that wait to be let in */
const whoIs = (d) => (d.r === WHO ? 'You' : C.peer);
const encSheet = async () => { const id = ID; const n = await E.number(id); await look(id); if (id !== ID) return; const w = [...new Set(sec.wait.map(whoIs))]; open_((s) => {
  s.append(el('h2', '', w.length ? 'A new phone or browser' : sec.on && !sec.has ? 'Not allowed yet' : 'End-to-end encrypted'));
  s.append(el('p', '', w.length ? `${w.join(' and ')} opened this chat on a new phone or browser. It can’t read anything until you allow it. If you didn’t expect this, ask first.` : sec.on && !sec.has ? `${C.peer} has to open this chat and tap Allow. Then your messages open here.` : sec.on ? 'Messages, photos, files and calls are locked on your phones. The server can’t open them.' : `It turns on by itself when ${C.peer} opens this chat with the newest version.`));
  if (sec.on || w.length) { const g = el('div', 'num'); n.forEach((v) => g.append(el('span', '', v))); g.setAttribute('aria-label', 'Safety number'); s.append(g, el('p', '', `${C.peer} sees the same number. If it’s different, someone is in between.`)); }
  if (w.length) { const b = el('button', 'pri', 'Allow'); b.onclick = () => { shut(); E.allow(id).then(load).then(() => { tip(); toast('Allowed'); }, (e) => toast(say(e))); }; s.append(b); }
  else if (sec.on && !sec.has) { const b = el('button', 'lnk', 'We both lost the old messages'); b.onclick = () => sure('Start with a new lock?', 'Older messages stay closed for good, for both of you, unless a phone that can open them comes back.', 'Start new', () => E.again(id).then(load).then(() => toast('You can write again'), (e) => toast(say(e)))); s.append(b); }
  const c = el('button', 'lnk', w.length ? 'Not now' : 'Close'); c.onclick = shut; s.append(c); }); };
const clearSheet = () => open_((s) => { s.append(el('h2', '', 'Clear messages'), el('p', '', 'For both of you, after the time you pick.')); const g = el('div', 'seg'); [[0, 'Never'], [24, 'After a day'], [168, 'After a week']].forEach(([h, t]) => { const b = el('button', '', t); b.setAttribute('aria-pressed', C.clear === h); b.onclick = () => { shut(); api('POST', `chat/${ID}/clear`, { h }).catch((e) => toast(say(e))); }; g.append(b); }); s.append(g); });
$('mo').onclick = $('hd').onclick = () => { if (!C) return; sheet([[I.lock, `Encryption|${sec.wait.length ? 'Someone waits to be allowed' : sec.on && !sec.has ? 'This phone isn’t allowed yet' : sec.on ? 'On. Tap to check it' : 'Turns on when you both use the newest version'}`, encSheet], APP && canTalk() && [I.names, `Names|${C.guest} sees you as ${C.me}`, nameSheet], canTalk() && [I.wall, 'Chat background|For both of you, or only on this phone', wallSheet], canTalk() && [I.edit, 'Bubble colour|Your messages, only on this phone', bubSheet], [I.names, `Show when I’m online|${C.hide ? 'Hidden, theirs too' : 'On'}`, onlineSheet], canTalk() && [I.clock, `Clear messages|${{ 0: 'Never', 24: 'After a day', 168: 'After a week' }[C.clear]}`, clearSheet], !APP && [I.pin, C.pin ? 'Change my PIN' : 'Set a PIN|To get back in later', pinSheet], !APP && canTalk() && window.Notification && Notification.permission !== 'granted' && [I.bell, 'Turn on alerts', alerts], [I.del, 'Delete chat for both|Messages, photos and files', () => sure('Delete this chat?', 'Everything in it goes for both of you. This can’t be undone.', 'Delete for both', () => api('DELETE', `chat/${ID}`).then(() => { if (APP) E.drop(ID); gone(); }, (e) => toast(say(e)))), 1]]); };

/* background: a picture, GIF or short film, kept on this phone */
async function wall() { const w = $('wall'); const id = ID; let v = await kv(`wall:${id}`); if (id !== ID) return;
  // The one set for both: taken when it's newer than what this phone has.
  const s = C?.wall; if (s && s.at > (v?.at || 0) && s.at > ((await kv(`wallat:${id}`)) || 0)) { try { if (s.f) { let b = await api('GET', `chat/${id}/file/${s.f}`, null, { blob: true }); const i = s.e ? await E.open(id, `w|${s.by}`, s.e) : s; if (s.e) b = await E.openFile(id, `w|${s.by}`, b); v = { blob: new Blob([b], { type: SAFE.test(i.type) ? i.type : 'image/jpeg' }), dim: Math.min(0.85, Math.max(0, Number(i.dim) || 0)), at: s.at }; await kv(`wall:${id}`, v); } else { v = null; await kv(`wall:${id}`, null); } await kv(`wallat:${id}`, s.at); } catch { /* next time */ } if (id !== ID) return; } w.textContent = ''; w.style.setProperty('--dim', v ? v.dim : 0); if (!v) return; const u = URL.createObjectURL(v.blob); const e = el(/^video/.test(v.blob.type) ? 'video' : 'img'); if (e.tagName === 'VIDEO') Object.assign(e, { muted: true, loop: true, autoplay: true, playsInline: true }); else e.alt = ''; e.src = u; w.append(e); }
$('fw').onchange = async (e) => { const f = e.target.files[0]; e.target.value = ''; if (!f) return; if (f.size > 25 * 1024 * 1024) { toast('That file is over 25 MB'); return; } const b = /^image\/(jpeg|png|heic|heif)$/.test(f.type) ? await shrink(f) : f; await kv(`wall:${ID}`, { blob: b, dim: 0.35, at: Date.now() }); await wall(); if (forBoth()) await shareWall(); wallSheet(); };
const forBoth = () => ls.get('xg-wall') !== '0';
async function shareWall() { const v = await kv(`wall:${ID}`); const id = ID; if (v && v.blob.size > 20 * 1024 * 1024) { toast('Over 20 MB, so only you see it'); return; } try { const i = v && { type: v.blob.type.split(';')[0], dim: v.dim }; const s = v && await E.on(id); const r = await api('POST', `chat/${id}/wall?${new URLSearchParams(s ? { e: await E.seal(id, `w|${WHO}`, i) } : i || {})}`, s ? await E.sealFile(id, `w|${WHO}`, v.blob) : v ? v.blob : new Blob([]), { raw: true }); await kv(`wallat:${id}`, r.wall.at); if (v) await kv(`wall:${id}`, { ...v, at: r.wall.at }); if (C && id === ID) C.wall = r.wall; toast(v ? 'You both see it now' : 'Removed for both of you'); } catch (e) { toast(say(e)); } }
const wallSheet = async () => { const v = await kv(`wall:${ID}`); open_((s) => { s.append(el('h2', '', 'Chat background'), el('p', '', 'A picture, GIF or silent video.')); const g = el('div', 'seg'); [[1, 'For both'], [0, 'Only me']].forEach(([n, t]) => { const b = el('button', '', t); b.setAttribute('aria-pressed', forBoth() === !!n); b.onclick = () => { ls.set('xg-wall', String(n)); shut(); if (n && v) shareWall(); wallSheet(); }; g.append(b); }); s.append(g); if (v) { const l = el('label', '', 'Darker'); const r = el('input'); r.type = 'range'; r.max = 85; r.value = v.dim * 100; r.oninput = () => $('wall').style.setProperty('--dim', r.value / 100); r.onchange = () => kv(`wall:${ID}`, { ...v, dim: r.value / 100 }); l.append(r); s.append(l); } rows(s, [[I.wall, 'From gallery', () => $('fw').click()], v && [I.del, 'Remove background', async () => { await kv(`wall:${ID}`, null); if (forBoth()) await shareWall(); else await kv(`wallat:${ID}`, Date.now()); wall(); }]]); }); };

/* ── add to home screen and alerts (her side) ── */
let inst; addEventListener('beforeinstallprompt', (e) => { e.preventDefault(); inst = e; tip(); }); addEventListener('appinstalled', () => { inst = null; tip(); });
const b64 = (s) => Uint8Array.from(atob(s.replace(/-/g, '+').replace(/_/g, '/')), (c) => c.charCodeAt(0));
async function subscribe() { const g = await navigator.serviceWorker.ready; const { key } = await api('GET', 'push/key'); const s = await g.pushManager.getSubscription() || await g.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: b64(key) }); await api('POST', 'push', { endpoint: s.endpoint }); }
async function alerts() { if (!('PushManager' in window)) { toast(IOS ? 'Add this page to your home screen first' : "This browser can't show alerts"); return; } if (await Notification.requestPermission() !== 'granted') { toast('Alerts are off in your browser settings'); return; } try { await subscribe(); toast('Alerts are on'); } catch { toast("Couldn't turn alerts on"); } tip(); }
function tip() {
  const t = $('tip'); t.hidden = true; if (!C) return;
  if (sec.wait?.length || (sec.on && !sec.has)) { const [a, b, c] = t.children; a.textContent = sec.wait.length ? `${whoIs(sec.wait[0])} opened this chat on a new phone or browser` : `Waiting for ${C.peer} to allow this phone`; b.textContent = sec.wait.length ? 'Check' : 'More'; b.onclick = encSheet; c.innerHTML = I.x; c.onclick = () => { t.hidden = true; }; t.hidden = false; return; }
  if (APP || !canTalk()) return; const no = (ls.get('xg-no') || '').split(','); const show = (k, text, label_, f) => { if (no.includes(k)) return false; const [a, b, c] = t.children; a.textContent = text; b.textContent = label_; b.onclick = f; c.innerHTML = I.x; c.onclick = () => { ls.set('xg-no', [...no, k].join(',')); tip(); }; t.hidden = false; return true; };
  if (!ALONE && inst && show('add', 'Keep this chat like an app', 'Add', async () => { inst.prompt(); await inst.userChoice; inst = null; tip(); })) return;
  if (!ALONE && IOS && show('ios', 'Keep this chat like an app and get alerts', 'How', () => open_((s) => { s.append(el('h2', '', 'Add to your home screen'), el('p', '', 'In Safari, tap the Share button, then "Add to Home Screen", then "Add". Open Xconnect from the new icon and turn on alerts there.')); const k = el('button', 'pri', 'OK'); k.onclick = shut; s.append(k); }))) return;
  if ('PushManager' in window && Notification.permission === 'default' && show('push', 'Get messages and calls when this is closed', 'Turn on', alerts)) return;
  if (!C.pin) show('pin', 'Set a PIN so you can always get back in', 'Set PIN', pinSheet);
}

/* ── sounds ── */
let ac; const audio = () => { ac ||= new AudioContext(); ac.resume().catch(() => {}); return ac; }; document.addEventListener('pointerdown', audio, { once: true });
const tone = (f, at, d, v = 0.07) => { if (!ac || ac.state !== 'running') return; const o = ac.createOscillator(); const g = ac.createGain(); o.frequency.value = f; g.gain.setValueAtTime(0, ac.currentTime + at); g.gain.linearRampToValueAtTime(v, ac.currentTime + at + 0.02); g.gain.exponentialRampToValueAtTime(0.0001, ac.currentTime + at + d); o.connect(g).connect(ac.destination); o.start(ac.currentTime + at); o.stop(ac.currentTime + at + d); };
const beep = (a, b) => { tone(a, 0, 0.09, 0.035); tone(b, 0.07, 0.12, 0.035); };

/* ── calls: always through our relay, so neither side learns the other's internet address ── */
let K = null; const me_ = Math.random().toString(36).slice(2);
const sig = async (a, d, again = 3) => { const id = ID; return sig_(id, a, ['offer', 'answer', 'ice'].includes(a) && await E.on(id) ? { e: await E.seal(id, `c|${a}|${WHO}`, d) } : d, again); };
const sig_ = (id, a, d, again) => api('POST', `chat/${id}/call`, { a, d, from: me_ }).catch(async (e) => { if (e instanceof Err || !again) throw e; await new Promise((ok) => { setTimeout(ok, 700); }); return sig_(id, a, d, again - 1); });
const quiet = (p) => p.catch(() => {});
async function media(v) { const a = { echoCancellation: true, noiseSuppression: true, autoGainControl: true }; if (v) { try { return await navigator.mediaDevices.getUserMedia({ audio: a, video: { width: { ideal: 1280 }, height: { ideal: 720 }, frameRate: { ideal: 30 }, facingMode: 'user' } }); } catch { toast('Your camera stays off'); } } return navigator.mediaDevices.getUserMedia({ audio: a }); }
const FS = document.fullscreenEnabled || document.webkitFullscreenEnabled; const isFs = () => document.fullscreenElement || document.webkitFullscreenElement; const outFs = () => { if (isFs()) (document.exitFullscreen || document.webkitExitFullscreen).call(document)?.catch?.(() => {}); };
const full = () => { if (isFs()) { outFs(); return; } const d = document.documentElement; Promise.resolve((d.requestFullscreen || d.webkitRequestFullscreen).call(d, { navigationUI: 'hide' })).then(() => bars(false), () => toast("This browser can't show it full screen")); };
document.addEventListener('fullscreenchange', () => { if (K) { $('call')._k = ''; ui(); } });
/* only the two videos stay; a tap brings the name and the buttons back for a few seconds */
let bt; const bars = (on) => { if (!K) return; clearTimeout(bt); K.bars = on; if (on) bt = setTimeout(() => { if (K && K.ph === 'live' && K.rcam) { K.bars = false; ui(); } }, 3500); ui(); };
function ui() {
  const c = $('call'); if (!K) { c.hidden = true; c.className = ''; $('vr').srcObject = $('vl').srcObject = null; $('vl').style.cssText = $('vr').style.cssText = ''; outFs(); return; } c.hidden = false; const live = K.ph === 'live'; const rv = K.rcam && live; const both = rv && K.cam; if (!both) K.swap = false; if (rv && !K.seen) { K.seen = true; bars(true); return; }
  c.className = [live && 'live', rv && 'rv', K.cam && 'lv', (rv || K.cam) && 'pic', rv && !K.bars && 'cl'].filter(Boolean).join(' '); $('vl').classList.toggle('mi', K.face !== 'environment' && !K.scr);
  const sm = both ? (K.swap ? $('vr') : $('vl')) : null; [$('vr'), $('vl')].forEach((v) => { v.classList.toggle('sm', v === sm); if (v !== sm) v.style.cssText = ''; }); if (sm && K.at_) Object.assign(sm.style, { left: `${K.at_[0]}px`, top: `${K.at_[1]}px`, right: 'auto' });
  // A weak or changing line never blanks the call: the picture gets smaller and the time runs on; only a small note after 6 s.
  $('cm').hidden = !(live && K.rmute); $('cm').lastChild.textContent = `${C.peer} is muted`; $('vr').classList.toggle('whole', !!K.rscr);
  $('ck').hidden = !(live && K.lost && Date.now() - K.lost > 6000);
  $('cs').textContent = K.ph === 'in' ? (K.video ? 'Video call' : 'Voice call') : K.ph === 'out' ? (K.there ? 'Ringing…' : 'Calling…') : K.ph === 'link' ? 'Connecting…' : `${clockOf((Date.now() - K.t0) / 1000)}${sec.on ? ' · end-to-end encrypted' : ''}`;
  const b = K.ph === 'in' ? [['rd', I.end, 'Decline', () => { quiet(sig('decline')); hang(true); }], K.video && ['', I.call, 'Answer without video', () => take(false)], ['gn', K.video ? I.cam : I.call, 'Answer', () => take(K.video)]]
    : [[K.cam ? 'on' : '', K.cam ? I.cam : I.camx, K.cam ? 'Turn video off' : 'Turn video on', cam], K.cam && !K.scr && matchMedia('(pointer:coarse)').matches && ['', I.flip, 'Flip the camera', flip], live && !APP && navigator.mediaDevices.getDisplayMedia && [K.scr ? 'on' : '', I.scr, 'Share your screen', screen_], [K.mute ? 'on' : '', K.mute ? I.micx : I.mic, K.mute ? 'Unmute' : 'Mute', () => { K.mute = !K.mute; K.s?.getAudioTracks().forEach((t) => { t.enabled = !K.mute; }); if (K.ph === 'live') quiet(sig('mic', { on: !K.mute })); ui(); }], live && FS && !APP && !ALONE && ['', isFs() ? I.small : I.full, isFs() ? 'Leave full screen' : 'Full screen', full], ['rd', I.end, 'End call', () => hang()]];
  const key = b.filter(Boolean).map((v) => v[0] + v[2]).join(); if (c._k !== key) { c._k = key; $('cb').textContent = ''; b.filter(Boolean).forEach(([k, i, l, f]) => { const e = el('button', k); e.innerHTML = i; e.setAttribute('aria-label', l); e.onclick = () => { if (K?.ph === 'live') bars(true); f(); }; $('cb').append(e); }); }
}
/* tap the small video: it grows from where it is and the other takes its place; drag it to any side */
const calm = matchMedia('(prefers-reduced-motion:reduce)').matches;
function swap() { const s = $('call').querySelector('video.sm'); if (!s) return; const l = s === $('vl') ? $('vr') : $('vl'); const r = s.getBoundingClientRect(); K.swap = !K.swap; ui(); const o = { duration: calm ? 1 : 420, easing: 'cubic-bezier(.3,1.12,.4,1)' }; const mir = s.classList.contains('mi'); const L = mir ? innerWidth - r.right : r.left; const R = mir ? r.left : innerWidth - r.right; s.animate([{ clipPath: `inset(${r.top}px ${R}px ${innerHeight - r.bottom}px ${L}px round 20px)`, zIndex: 2 }, { clipPath: 'inset(0px 0px 0px 0px round 0px)', zIndex: 2 }], o); const m = l.classList.contains('mi') ? ' scaleX(-1)' : ''; l.animate([{ opacity: 0, transform: `scale(1.7)${m}` }, { opacity: 1, transform: m || 'none' }], o); }
let dg = null; ['vr', 'vl'].forEach((i) => { const v = $(i); v.addEventListener('pointerdown', (e) => { dg = { v, x: e.clientX, y: e.clientY, l: v.offsetLeft, t: v.offsetTop, m: false }; v.setPointerCapture(e.pointerId); }); v.addEventListener('pointermove', (e) => { if (dg?.v !== v || !v.classList.contains('sm')) return; const dx = e.clientX - dg.x; const dy = e.clientY - dg.y; if (Math.hypot(dx, dy) > 7) dg.m = true; if (dg.m) Object.assign(v.style, { right: 'auto', left: `${dg.l + dx}px`, top: `${dg.t + dy}px` }); });
  v.addEventListener('pointerup', () => { const d = dg; dg = null; if (!d || !K) return; if (!v.classList.contains('sm')) { if (K.ph === 'live' && K.rcam) bars(!K.bars); return; } if (!d.m) { swap(); return; } const a = [v.offsetLeft, v.offsetTop]; K.at_ = [a[0] + v.offsetWidth / 2 < innerWidth / 2 ? 14 : innerWidth - v.offsetWidth - 14, Math.max(16, Math.min(innerHeight - v.offsetHeight - 110, a[1]))]; ui(); v.animate([{ left: `${a[0]}px`, top: `${a[1]}px` }, { left: `${K.at_[0]}px`, top: `${K.at_[1]}px` }], { duration: calm ? 1 : 300, easing: 'cubic-bezier(.2,1.25,.4,1)' }); }); v.addEventListener('pointercancel', () => { dg = null; }); });
$('call').addEventListener('mousemove', () => { if (K?.ph === 'live' && K.rcam && !dg && matchMedia('(pointer:fine)').matches && !K.bars && !isFs()) bars(true); }); addEventListener('resize', () => { if (K) { K.at_ = null; ['vl', 'vr'].forEach((i) => { $(i).style.cssText = ''; }); ui(); } });
const start = (o) => { K = { cam: false, rcam: false, ice: [], face: 'user', ...o }; $('call')._k = ''; APP?.calling(true, !!o.video); K.iv = setInterval(() => { if (!K) return; if (K.ph === 'in') { navigator.vibrate?.([500, 300]); tone(660, 0, 0.35, 0.12); tone(880, 0.4, 0.5, 0.12); } else if (K.ph === 'out' && K.there) { tone(440, 0, 0.9, 0.03); tone(480, 0, 0.9, 0.03); } else if (K.ph === 'out') { tone(523, 0, 0.14, 0.05); tone(659, 0.16, 0.16, 0.05); } }, 2400); K.tk = setInterval(() => { if (!K) return; rate(K); ui(); }, 1000); navigator.wakeLock?.request('screen').then((w) => { if (K) K.wl = w; else w.release(); }, () => {}); ui(); };
const local = (s) => { K.s = s; const v = s.getVideoTracks()[0]; K.cam = !!v; $('vl').srcObject = v ? new MediaStream([v]) : null; };
async function dial(video) { if (K || !canTalk()) return; audio(); start({ ph: 'out', dir: 'out', video }); const k = K; try { const s = await media(video); if (K !== k) { s.getTracks().forEach((t) => t.stop()); return; } local(s); ui(); const r = await sig('ring', { video }); if (K === k) { k.there = r.there; ui(); } } catch (e) { if (K === k) { hang(true); toast(e instanceof Err ? say(e) : e.name === 'NotAllowedError' ? 'Allow the microphone to call' : "Couldn't start the call"); } } }
$('ca').onclick = () => dial(false); $('cv').onclick = () => dial(true);
const ringing = (d) => { if (K) return; start({ ph: 'in', dir: 'in', video: !!d?.video }); const k = K; setTimeout(() => { if (K === k && K.ph === 'in') hang(true); }, 42_000); };
async function take(video) { const k = K; audio(); k.ph = 'link'; ui(); try { const s = await media(video); if (K !== k) { s.getTracks().forEach((t) => t.stop()); return; } local(s); await peer(); await sig('accept'); late(k); ui(); } catch (e) { if (K === k) { quiet(sig('decline')); hang(true); toast(e.name === 'NotAllowedError' ? 'Allow the microphone to answer' : "Couldn't answer the call"); } } }
const late = (k) => setTimeout(() => { if (K === k && k.ph === 'link') { hang(); toast("Couldn't connect the call"); } }, 25_000);
async function peer() { const k = K; const { iceServers } = await api('GET', `chat/${ID}/turn`); if (K !== k) throw new Error('over'); const pc = k.pc = new RTCPeerConnection({ iceServers, iceTransportPolicy: 'relay', bundlePolicy: 'max-bundle' });
  const st = new MediaStream(); $('vr').srcObject = st; pc.ontrack = (e) => { st.addTrack(e.track); $('vr').play().catch(() => {}); }; pc.onicecandidate = (e) => { if (e.candidate) quiet(sig('ice', e.candidate.toJSON())); };
  pc.onconnectionstatechange = () => { if (K !== k) return; const s = pc.connectionState; if (s === 'connected') { if (k.ph !== 'live') { k.ph = 'live'; k.t0 = Date.now(); quiet(sig('cam', { on: k.cam })); } k.lost = 0; k.healAt = 0; if (k.mute) quiet(sig('mic', { on: false })); if (k.scr) quiet(sig('scr', { on: true })); } else if ((s === 'disconnected' || s === 'failed') && k.ph === 'live') { k.lost ||= Date.now(); heal(k); } ui(); };
  // Both a sound and a picture lane from the start: turning video on or off later needs no new set-up.
  if (k.dir === 'out') { k.at = pc.addTransceiver('audio', { direction: 'sendrecv' }); k.vt = pc.addTransceiver('video', { direction: 'sendrecv' }); await lanes(); } }
/* the same connection finds a new way (nothing is taken off the screen), every 3 s for a minute */
function heal(k, now) {
  if (K !== k || !k.pc || k.ph !== 'live') return; const t = Date.now(); if (k.lost && t - k.lost > 60_000) { hang(); toast('The connection was lost'); return; }
  if (!k.healing) { k.healing = setInterval(() => { if (K !== k) { clearInterval(k.healing); return; } if (k.lost) heal(k); }, 1000); }
  if (t - (k.healAt || 0) < (now ? 1000 : k.pc.iceConnectionState === 'checking' ? 8000 : 3000)) return; k.healAt = t;
  if (k.dir !== 'out') { quiet(sig('heal', null, 0)); return; }
  if (k.pc.signalingState === 'have-local-offer') quiet(sig('offer', k.pc.localDescription.toJSON(), 0)); else offer(true);
}
const moved = () => { if (K?.ph === 'live') { K.healAt = 0; heal(K, true); } }; navigator.connection?.addEventListener?.('change', () => setTimeout(moved, 400)); addEventListener('online', () => setTimeout(moved, 400));
/* what my picture is sent at, by what the line carries: down at once, up a step after 4 good seconds; the sound goes first */
const STEPS = [[1, 30, 2_000_000, 700_000], [1.5, 30, 1_200_000, 380_000], [2, 24, 600_000, 200_000], [3, 20, 300_000, 100_000], [4, 15, 150_000, 0]];
const stepOf = (can, now) => { const f = STEPS.findIndex((v) => can >= v[3]); return f >= now ? f : can >= STEPS[now - 1][3] * 1.3 ? now - 1 : now; };
async function rate(k) { if (K !== k || k.ph !== 'live' || k.lost || !k.vt?.sender.track || k.rating) return; k.rating = true; try { let can = 0; (await k.pc.getStats()).forEach((v) => { if (v.type === 'candidate-pair' && v.nominated && v.state === 'succeeded') can = v.availableOutgoingBitrate || can; }); const now = k.step || 0; const w = can ? stepOf(can, now) : now; if (w > now) { k.step = w; k.up = 0; await size(k); } else if (w < now) { k.up ||= Date.now(); if (Date.now() - k.up > 4000) { k.step = now - 1; k.up = 0; await size(k); } } else k.up = 0; } catch { /* next second */ } k.rating = false; }
async function size(k) { const [scale, fps, max] = STEPS[k.step || 0]; try { const p = k.vt.sender.getParameters(); if (!p.encodings?.length) return; Object.assign(p.encodings[0], { maxBitrate: max, scaleResolutionDownBy: scale, maxFramerate: fps }); await k.vt.sender.setParameters(p); } catch { /* the browser decides */ } }
const lanes = async () => { const k = K; await k.at.sender.replaceTrack(k.s?.getAudioTracks()[0] || null); await k.vt.sender.replaceTrack(k.s?.getVideoTracks()[0] || null); await size(k); try { const a = k.at.sender.getParameters(); if (a.encodings?.length) { a.encodings[0].priority = 'high'; a.encodings[0].networkPriority = 'high'; await k.at.sender.setParameters(a); } } catch { /* not in every browser */ } };
const offer = async (restart) => { const k = K; try { await k.pc.setLocalDescription(await k.pc.createOffer({ iceRestart: !!restart })); await sig('offer', k.pc.localDescription.toJSON()); } catch (e) { console.error(e); } };
const drain = async (k) => { const l = k.ice; k.ice = []; for (const c of l) await k.pc.addIceCandidate(c).catch(() => {}); };
async function signal(a, d, e) {
  if (a === 'ring') { ringing(d); return; } if (!K) return; const k = K;
  if (a === 'taken') { if (e.from !== me_ && k.ph === 'in') hang(true); return; }
  if (a === 'accept' && k.ph === 'out') { k.ph = 'link'; ui(); late(k); try { await peer(); await offer(); } catch { if (K === k) { hang(); toast("Couldn't connect the call"); } } }
  else if (a === 'offer' && k.pc) { try { await k.pc.setRemoteDescription(d); if (!k.vt) { const l = k.pc.getTransceivers(); k.at = l.find((t) => t.receiver.track.kind === 'audio'); k.vt = l.find((t) => t.receiver.track.kind === 'video'); l.forEach((t) => { t.direction = 'sendrecv'; }); await lanes(); } await k.pc.setLocalDescription(await k.pc.createAnswer()); await sig('answer', k.pc.localDescription.toJSON()); size(k); await drain(k); } catch (x) { console.error(x); } }
  else if (a === 'answer' && k.pc) { try { await k.pc.setRemoteDescription(d); await drain(k); } catch (x) { console.error(x); } }
  else if (a === 'ice') { if (k.pc?.remoteDescription) k.pc.addIceCandidate(d).catch(() => {}); else k.ice.push(d); }
  else if (a === 'heal') { if (k.dir === 'out') heal(k, true); }
  else if (a === 'mic') { k.rmute = !d?.on; ui(); } else if (a === 'scr') { k.rscr = !!d?.on; ui(); }
  else if (a === 'cam') { k.rcam = !!d?.on; ui(); if (d?.on && !k.cam) toast(`${C.peer} turned on video. Yours stays off`); }
  else if (a === 'decline') { hang(true); toast(`${C.peer} can't talk now`); } else if (a === 'end') { hang(true); } else if (a === 'missed') { if (k.ph === 'out') toast('No answer'); if (k.ph !== 'live' && k.ph !== 'link') hang(true); }
}
function hang(silent) { const k = K; if (!k) return; K = null; clearInterval(k.iv); clearInterval(k.tk); clearInterval(k.healing); k.pc?.close(); k.s?.getTracks().forEach((t) => t.stop()); k.scr?.getTracks().forEach((t) => t.stop()); k.wl?.release().catch(() => {}); navigator.vibrate?.(0); if (!silent) { quiet(sig('end', k.t0 ? { ms: Date.now() - k.t0, video: k.video, by: APP ? (k.dir === 'out' ? 'o' : 'g') : (k.dir === 'out' ? 'g' : 'o') } : null)); tone(480, 0, 0.18); tone(360, 0.18, 0.25); } APP?.calling(false, false); ui(); }
async function newCam(face) { const v = (await navigator.mediaDevices.getUserMedia({ video: { width: { ideal: 1280 }, height: { ideal: 720 }, facingMode: face } })).getVideoTracks()[0]; const k = K; if (!k) { v.stop(); return; } k.s.getVideoTracks().forEach((t) => { t.stop(); k.s.removeTrack(t); }); k.s.addTrack(v); k.face = face; k.cam = true; $('vl').srcObject = new MediaStream([v]); await k.vt?.sender.replaceTrack(v); }
async function cam() { const k = K; if (k.busy) return; k.busy = true; try { if (k.scr) await unshare(); else if (k.cam) { k.s.getVideoTracks().forEach((t) => { t.stop(); k.s.removeTrack(t); }); k.cam = false; $('vl').srcObject = null; await k.vt?.sender.replaceTrack(null); } else { await newCam(k.face); APP?.calling(true, true); } if (k.ph === 'live') quiet(sig('cam', { on: k.cam })); } catch { toast('Allow the camera to turn on video'); } k.busy = false; if (K) ui(); }
const flip = async () => { if (K.busy) return; K.busy = true; try { const f = K.face === 'user' ? 'environment' : 'user'; K.s.getVideoTracks().forEach((t) => t.stop()); await newCam(f); } catch { toast("Couldn't switch the camera"); } if (K) { K.busy = false; ui(); } };
const unshare = async () => { const k = K; k.scr?.getTracks().forEach((t) => t.stop()); k.scr = null; quiet(sig('scr', { on: false })); const v = k.s.getVideoTracks()[0] || null; k.cam = !!v; await k.vt.sender.replaceTrack(v); $('vl').srcObject = v ? new MediaStream([v]) : null; quiet(sig('cam', { on: k.cam })); if (K) ui(); };
const screen_ = async () => { const k = K; if (k.scr) { await unshare(); return; } try { const s = await navigator.mediaDevices.getDisplayMedia({ video: { frameRate: 30 } }); if (K !== k) { s.getTracks().forEach((t) => t.stop()); return; } k.scr = s; const v = s.getVideoTracks()[0]; v.onended = () => { if (K === k) unshare(); }; await k.vt.sender.replaceTrack(v); $('vl').srcObject = s; k.cam = true; quiet(sig('scr', { on: true })); quiet(sig('cam', { on: true })); ui(); } catch { /* cancelled */ } };
addEventListener('pagehide', () => { if (K && T) { try { fetch(`api/chat/${ID}/call`, { method: 'POST', keepalive: true, headers: { Authorization: `Bearer ${T}`, 'Content-Type': 'application/json' }, body: JSON.stringify({ a: K.ph === 'in' ? 'decline' : 'end', d: null }) }); } catch { /* closing */ } } });

/* ── the app's own back button ── */
window.xgBack = () => { if (!$('vw').hidden) $('vw').firstElementChild.click(); else if (!$('sh').hidden) shut(); else if (pick.size) unpick(); else if (editing) endEdit(); else if (pn) panel(false); else if (K) toast('End the call first'); else return false; return true; };
$('bk').onclick = () => APP?.back();

/* ── begin ── */
if (!APP) { try { const r = JSON.parse(ls.get('xg') || 'null') || (() => { const c = document.cookie.match(/(?:^|; )xg=([\w-]+)\.([\w-]+)/); return c ? { id: c[1], token: c[2] } : null; })(); if (r?.token) { T = r.token; ID = r.id; remember(r); } } catch { /* start fresh */ } if ('serviceWorker' in navigator) navigator.serviceWorker.register('sw.js').then(() => { if (T && window.Notification?.permission === 'granted') subscribe().catch(() => {}); }, () => {}); }
/* his app keeps this page ready behind the list and only tells it which chat: xgGo(id, name). '' = back in the list */
const kept = new Map();
if (APP) {
  window.xgPad = (t, b) => { document.documentElement.style.setProperty('--st', `${t}px`); document.documentElement.style.setProperty('--sb', `${b}px`); };
  window.xgGo = (id, name) => {
    if (K || id === ID) { if (id) APP.shown?.(); return true; }
    undDo(); if (ID && C) kept.set(ID, { C, l: [...M.values()].map((v) => v.m) }); if (pick.size) unpick(); if (editing) endEdit(); panel(false); shut(); replyTo = null; $('rp').hidden = true; tx.value = ''; sec = { wait: [] }; lastRead = 0; typing = 0; more = true; hid = new Set();
    ID = id || null; const k = kept.get(ID); C = k?.C || null; M.clear(); $('ls').textContent = ''; $('wall').textContent = ''; $('ps').textContent = ''; $('ty').hidden = true; $('pn').textContent = name || ''; $('av').textContent = (name || '?')[0].toUpperCase();
    if (!id) { $('chat').hidden = true; return true; }
    if (k) { head_(); redraw(k.l); } openChat(); APP.shown?.(); return true;
  };
}
if (T && APP) E.dev().then((d) => api('POST', 'dev', { id: d.id, pub: d.pub })).catch(() => {});   // so that a new person's first words are already locked for him
if (T && ID) { openChat(); APP?.shown?.(); } else if (APP) { $('chat').hidden = true; if (T) listen(); } else startPage();
