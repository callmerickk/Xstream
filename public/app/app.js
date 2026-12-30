// Xcoder AI web app (0.6): the same hub API as the phone app, so both stay in sync; live updates come over /api/app/live.
'use strict';
const $ = (s, el = document) => el.querySelector(s);
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const ago = (t) => { if (!t) return ''; const s = (Date.now() - t) / 1000; return s < 60 ? 'just now' : s < 3600 ? `${Math.floor(s / 60)}m ago` : s < 86400 ? `${Math.floor(s / 3600)}h ago` : `${Math.floor(s / 86400)}d ago`; };
const newId = () => (crypto.randomUUID ? crypto.randomUUID() : String(Math.random()).slice(2) + Date.now()).replace(/-/g, '').slice(0, 20);

async function api(path, opts = {}) {
  const r = await fetch(`/api/app${path}`, { credentials: 'same-origin', ...opts,
    headers: { ...(opts.body && !(opts.body instanceof Blob) ? { 'content-type': 'application/json' } : {}), ...(opts.headers || {}) },
    body: opts.body && !(opts.body instanceof Blob) && typeof opts.body !== 'string' ? JSON.stringify(opts.body) : opts.body });
  if (r.status === 401) { showLogin(); throw new Error('Signed out'); }
  const j = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(j.error || `Hub answered ${r.status}`);
  return j;
}
const post = (p, body = {}) => api(p, { method: 'POST', body });
const autoLine = (t) => !t ? '' : t.paused ? 'Auto-test: paused' : `Auto-test: ${t.running ? 'running now' : t.lastRun ? `last run ${ago(t.lastRun)}` : 'not run yet'}${t.working != null ? ` · ${t.working} working` : ''} · next in ${Math.max(0, Math.round((t.nextAt - Date.now()) / 60000))} min`;
const del = (p) => api(p, { method: 'DELETE' });

// ---------------- markdown (light, safe) ----------------
const FENCE = /```([\w+#.-]*)[^\n]*\n([\s\S]*?)(```|$)/g;
function inline(t) {
  return esc(t).replace(/`([^`]+)`/g, '<code>$1</code>').replace(/\*\*([^*]+)\*\*/g, '<b>$1</b>').replace(/(^|\W)\*([^*\n]+)\*/g, '$1<i>$2</i>')
    .replace(/\[([^\]]+)\]\((https?:[^)\s]+)\)/g, '<a href="$2" target="_blank" rel="noopener">$1</a>');
}
function mdText(t) {
  const out = []; let list = null;
  for (const raw of t.split('\n')) {
    const l = raw.trimEnd(); const s = l.trim();
    const li = s.match(/^([-*+]|\d+[.)])\s+(.*)$/);
    if (li) { if (!list) { list = /\d/.test(li[1]) ? 'ol' : 'ul'; out.push(`<${list}>`); } out.push(`<li>${inline(li[2])}</li>`); continue; }
    if (list) { out.push(`</${list}>`); list = null; }
    if (!s) continue;
    const h = s.match(/^(#{1,3})\s+(.*)$/);
    out.push(h ? `<h${h[1].length}>${inline(h[2])}</h${h[1].length}>` : s.startsWith('>') ? `<p class="sub"><i>${inline(s.replace(/^>\s?/, ''))}</i></p>` : `<p>${inline(s)}</p>`);
  }
  if (list) out.push(`</${list}>`);
  return out.join('');
}
function md(text) {
  let html = ''; let pos = 0; let m; FENCE.lastIndex = 0;
  while ((m = FENCE.exec(text))) {
    if (m.index > pos) html += mdText(text.slice(pos, m.index));
    const lang = m[1] || 'code'; const code = m[2].replace(/\n$/, '');
    const web = isWebBlock(lang, code);
    html += `<div class="code"><div class="h"><span class="grow">${esc(lang)}</span>${web ? '<button class="btn sm" data-act="pv">▶ Preview</button>' : ''}<button class="btn sm" data-act="copy">Copy</button></div><pre>${lang === 'diff' ? code.split('\n').map((l) => `<span style="color:${/^(\+\+\+|---)/.test(l) ? '#fff' : l[0] === '+' ? '#6ee7a0' : l[0] === '-' ? '#ff7a80' : '#8a8f99'}">${esc(l)}</span>`).join('\n') : esc(code)}</pre></div>`;
    pos = m.index + m[0].length; if (!m[0].length) break;
  }
  if (pos < text.length) html += mdText(text.slice(pos));
  return html;
}
const isWebBlock = (l, c) => /^(html?|svg)$/i.test(l) || /<!doctype html|<html[\s>]/i.test(c);
const isWebReply = (t) => { FENCE.lastIndex = 0; let m; while ((m = FENCE.exec(t))) { const l = m[1].toLowerCase(); if (['html', 'htm', 'css', 'jsx', 'tsx', 'vue', 'svelte'].includes(l) || /<!doctype html|<html[\s>]|"(next|react|vue|vite)"\s*:/i.test(m[2])) return true; if (!m[0].length) break; } return false; };

// ---------------- shell ----------------
const S = { page: 'chat', chats: [], chatId: null, chatMode: 'chat', msgs: [], work: localStorage.getItem('xwork') === '1', streams: new Map(), models: [] };
function showLogin() { $('#shell').classList.add('hidden'); $('#login').classList.remove('hidden'); }
$('#loginForm').onsubmit = async (e) => {
  e.preventDefault(); $('#loginErr').textContent = '';
  const r = await fetch('/api/app-login', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ key: $('#loginKey').value.trim() }), credentials: 'same-origin' });
  if (!r.ok) { $('#loginErr').textContent = (await r.json().catch(() => ({}))).error || 'Not accepted'; return; }
  $('#loginKey').value = ''; start();
};
document.querySelectorAll('#nav [data-go]').forEach((b) => { b.onclick = () => go(b.dataset.go); });
function go(p) { S.page = p; document.querySelectorAll('#nav [data-go]').forEach((b) => b.classList.toggle('on', b.dataset.go === p)); render(); }
function modal(html, onMount) { $('#modalBody').innerHTML = html; $('#modal').classList.remove('hidden'); onMount?.($('#modalBody')); }
function closeModal() { $('#modal').classList.add('hidden'); }
$('#modalX').onclick = closeModal; $('#modal').onclick = (e) => { if (e.target.id === 'modal') closeModal(); };
const copy = (t) => navigator.clipboard?.writeText(t);

async function start() {
  try { await api('/models2?mode=chat').then((j) => { S.models = j.models || []; }); } catch { return; }
  $('#login').classList.add('hidden'); $('#shell').classList.remove('hidden');
  loadAvatar(); live(); await loadChats(); render();
}
async function loadAvatar() {
  const r = await fetch('/api/app/avatar', { credentials: 'same-origin' });
  $('#avatar').innerHTML = r.ok ? `<img src="${URL.createObjectURL(await r.blob())}" alt="">` : 'R';
}
$('#avatar').onclick = () => go('settings');

// Live updates: the phone and this page refresh each other.
let es = null;
function live() {
  es?.close(); es = new EventSource('/api/app/live', { withCredentials: true });
  es.onopen = () => $('#live').className = 'dot ok';
  es.onerror = () => { $('#live').className = 'dot bad'; };
  let t = null;
  es.onmessage = (e) => {
    const ev = JSON.parse(e.data || '{}');
    if (ev.type === 'chats') { clearTimeout(t); t = setTimeout(async () => { await loadChats(); if (S.page === 'chat') { renderChatList(); if (ev.id === S.chatId && !busy()) openChat(S.chatId, true); } }, 250); }
    else if (ev.type === 'profile') loadAvatar();
    else if (['accounts', 'roles', 'claude', 'plate', 'job', 'jobs'].includes(ev.type) && S.page !== 'chat' && $('#modal').classList.contains('hidden')) {
      if ((ev.type === 'accounts' && ['accounts', 'cli'].includes(S.page)) || (ev.type === 'roles' && S.page === 'roles') || (ev.type === 'claude' && S.page === 'claude') || (['plate', 'job', 'jobs'].includes(ev.type) && S.page === 'activity')) render();
    }
  };
}

function render() {
  const p = S.page; const m = $('#main');
  if (p === 'chat') return renderChat(m);
  const f = { accounts: pAccounts, cli: pCli, roles: pRoles, activity: pActivity, dash: pDash, claude: pClaude, settings: pSettings }[p];
  m.innerHTML = '<div class="page"><p class="sub">Loading…</p></div>';
  f(m).catch((e) => { m.innerHTML = `<div class="page"><div class="glass card err">${esc(e.message)}</div></div>`; });
}

// ---------------- chat ----------------
async function loadChats() { S.chats = (await api('/chats')).chats || []; }
const busy = () => S.msgs.some((x) => x.role === 'ai' && x.jobStatus === 'running');
function renderChat(m) {
  m.innerHTML = `<div class="chat"><div class="chats glass"><button class="btn white" id="newChat" style="width:100%;margin-bottom:8px">+ New chat</button><div id="chatList"></div></div>
  <div class="thread glass"><div class="ttop"><b id="chatTitle" class="grow">New chat</b>
   <div class="seg" id="workSeg"><button data-w="0">Casual</button><button data-w="1">Work</button></div><span id="plate" class="chip hidden"></span>
   <select id="modeSel" style="width:auto"><option value="chat">Chat</option><option value="code">Code</option><option value="image">Image</option><option value="video">Video</option></select>
   <button class="btn sm" id="sites" title="Websites in this chat">🌐 Websites</button></div>
   <div class="msgs" id="msgs"></div>
   <div class="composer glass"><textarea id="draft" placeholder="Ask Xcoder…" rows="2"></textarea><div class="row"><span class="sub grow" id="hint" style="font-size:12px">Enter to send · Shift+Enter for a new line</span><button class="send" id="sendBtn">➤</button></div></div></div></div>`;
  $('#newChat').onclick = () => { S.chatId = null; S.msgs = []; renderMsgs(); $('#chatTitle').textContent = 'New chat'; renderChatList(); };
  $('#workSeg').onclick = (e) => { const w = e.target.dataset.w; if (w == null) return; S.work = w === '1'; localStorage.setItem('xwork', w); syncSeg(); renderChatList(); };
  $('#modeSel').value = S.chatMode; $('#modeSel').onchange = (e) => { S.chatMode = e.target.value; };
  $('#sites').onclick = sitesSheet;
  $('#draft').onkeydown = (e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); send(); } };
  $('#sendBtn').onclick = () => (busy() ? stop() : send());
  syncSeg(); renderChatList(); renderMsgs();
  if (S.chatId) openChat(S.chatId, true);
}
async function syncSeg() {
  document.querySelectorAll('#workSeg button').forEach((b) => b.classList.toggle('on', (b.dataset.w === '1') === S.work));
  const pl = $('#plate'); if (!pl) return;
  if (!S.work) { pl.classList.add('hidden'); return; }
  const n = (await api('/plate/count').catch(() => ({ ready: 0 }))).ready || 0;
  pl.textContent = `Plate: ${n} ready`; pl.classList.remove('hidden'); pl.onclick = plateSheet;
}
function renderChatList() {
  const el = $('#chatList'); if (!el) return;
  // 0.7.1: Casual chats in Casual, Work chats in Work
  el.innerHTML = S.chats.filter((c) => !c.archived && Boolean(Number(c.work)) === S.work).map((c) => `<div class="c ${c.id === S.chatId ? 'on' : ''}" data-id="${esc(c.id)}">${c.pinned ? '📌' : ''}<span>${esc(c.title)}</span><em>${ago(c.updated_at)}</em></div>`).join('') || '<p class="sub">No chats yet.</p>';
  el.querySelectorAll('.c').forEach((d) => { d.onclick = () => openChat(d.dataset.id); });
}
async function openChat(id, quiet) {
  S.chatId = id;
  const c = await api(`/chats/${id}`).catch(() => null); if (!c) return;
  S.msgs = Array.isArray(c.body) ? c.body : [];
  S.chatMode = S.msgs[0]?.mode || 'chat'; if ($('#modeSel')) $('#modeSel').value = S.chatMode;
  $('#chatTitle') && ($('#chatTitle').textContent = c.title || 'Chat');
  if (!quiet) renderChatList(); else renderChatList();
  renderMsgs();
  for (const msg of S.msgs) if (msg.job && (msg.jobStatus === 'running')) follow(msg.job);
}
function renderMsgs() {
  const el = $('#msgs'); if (!el) return;
  const atBottom = el.scrollHeight - el.scrollTop - el.clientHeight < 60;
  el.innerHTML = S.msgs.map((m, i) => msgHtml(m, i)).join('') || '<div class="sub" style="text-align:center;margin-top:20vh"><div class="logo big" style="margin:0 auto 14px">X</div>What\'s the plan?</div>';
  bindMsgs(el);
  if (atBottom) el.scrollTop = el.scrollHeight;
  const b = $('#sendBtn'); if (b) b.innerHTML = busy() ? '<span class="sq"></span>' : '➤';
}
function msgHtml(m, i) {
  if (m.role === 'user') return `<div class="msg user">${esc(m.text)}</div>`;
  if (m.role === 'note') return `<div class="msg note">${esc(m.text)}</div>`;
  let body = '';
  if (m.mediaKind === 'image' && m.media) body = `<img class="zoomable" data-src="/api/app/media/${esc(m.media)}" src="/api/app/media/${esc(m.media)}" style="max-width:320px;border-radius:18px;cursor:zoom-in">`;
  else if (m.mediaKind === 'video' && m.media) body = `<video src="/api/app/media/${esc(m.media)}" controls loop style="max-width:420px;border-radius:14px"></video>`;
  else body = m.text ? md(m.text) : (m.jobStatus === 'running' || !m.job ? '<span class="sub">Thinking…</span>' : '');
  const paused = m.job && (m.jobStatus === 'paused' || m.jobStatus === 'cancelled');
  const working = m.jobStatus === 'running' && !m.text;
  if (working) body = '';
  return `<div class="msg ai" data-i="${i}"><div class="who">● ${esc(m.model || 'Xcoder')}</div><div class="actrow" data-i="${i}">${actHtml(m, i)}</div><div class="body md">${body}</div>
   ${paused ? `<div class="cont sub">${m.jobStatus === 'paused' ? 'Paused: every model is out of limits. It carries on by itself when one frees up.' : 'Stopped.'} <button class="btn sm white" data-act="cont">▶ Continue</button></div>` : ''}
   ${m.jobStatus !== 'running' && m.text ? `<div class="acts"><button data-act="copyall">Copy</button>${isWebReply(m.text) ? '<button data-act="eye">👁 Preview</button>' : ''}<button data-act="claude">Send to Claude</button><button data-act="task">Add to tasks</button></div>` : ''}</div>`;
}
// 0.6.1 live activity: a shimmering verb + detail + timer while working; "Worked for 38s · 6 steps" after.
const GENERIC = ['Thinking…', 'Sleuthing…', 'Pondering…', 'Working on it…', 'Connecting the dots…'];
const ICON = { think: '✦', plan: '☰', read: '📄', search: '🔎', run: '⌘', write: '✎', build: '⚙', review: '✓', fix: '🔧', hand: '➜', wait: '⏳', switch: '⇄', tool: '🛠' };
const openActs = new Set();
const secs = (ms) => (ms < 60000 ? `${Math.max(0, Math.round(ms / 1000))}s` : `${Math.floor(ms / 60000)}m ${Math.round((ms % 60000) / 1000)}s`);
function actHtml(m, i) {
  const steps = m.steps || [];
  if (!m.job || (!steps.length && m.jobStatus !== 'running')) return '';
  const start = steps[0]?.at || m.at || Date.now();
  const working = m.jobStatus === 'running' && !m.text;
  const list = openActs.has(m.job) ? `<div class="steps">${steps.map((x) => `<div><span>${ICON[x.phase] || '•'}</span> ${esc(x.text)}${x.detail ? ` <i>${esc(x.detail)}</i>` : ''} <em>${secs(x.at - start)}</em></div>`).join('')}</div>` : '';
  if (working) {
    const last = steps[steps.length - 1] || { phase: 'think', text: 'Thinking…' };
    const idle = Date.now() - (last.at || start);
    const verb = last.phase === 'think' && idle > 3000 ? GENERIC[Math.floor(Date.now() / 3000) % GENERIC.length] : last.text;
    return `<div class="act live" data-job="${esc(m.job)}"><span class="verb" data-v="${esc(verb)}">${esc(verb)}</span>${last.detail ? `<span class="det">${esc(last.detail)}</span>` : ''}<span class="tm" data-start="${start}">${secs(Date.now() - start)}</span></div>${list}`;
  }
  const end = m.workedMs ? start + m.workedMs : (steps[steps.length - 1]?.at || start);
  return `<div class="act done" data-job="${esc(m.job)}">Worked for ${secs(end - start)} · ${steps.length} step${steps.length === 1 ? '' : 's'} ▾</div>${list}`;
}
function updateAct(m) {
  const i = S.msgs.indexOf(m); const row = document.querySelector(`.actrow[data-i="${i}"]`);
  if (!row) return renderMsgs();
  const old = row.querySelector('.verb')?.dataset.v;
  row.innerHTML = actHtml(m, i);
  const v = row.querySelector('.verb'); if (v && v.dataset.v !== old) v.classList.add('swap');
  row.querySelectorAll('.act').forEach((a) => { a.onclick = () => { const j = a.dataset.job; openActs.has(j) ? openActs.delete(j) : openActs.add(j); updateAct(m); }; });
}
setInterval(() => {
  document.querySelectorAll('.act.live').forEach((a) => {
    const t = a.querySelector('.tm'); if (t) t.textContent = secs(Date.now() - Number(t.dataset.start));
    const m = S.msgs.find((x) => x.job === a.dataset.job); const last = m?.steps?.[m.steps.length - 1];
    if (m && (!last || last.phase === 'think') && Date.now() - (last?.at || m.at) > 3000) updateAct(m);
  });
}, 1000);

function bindMsgs(el) {
  el.querySelectorAll('.act').forEach((a) => { a.onclick = () => { const j = a.dataset.job; openActs.has(j) ? openActs.delete(j) : openActs.add(j); const m = S.msgs.find((x) => x.job === j); if (m) updateAct(m); }; });
  el.querySelectorAll('.msg.ai').forEach((d) => {
    const m = S.msgs[Number(d.dataset.i)];
    d.querySelectorAll('[data-act]').forEach((b) => {
      b.onclick = () => {
        const a = b.dataset.act;
        if (a === 'copy') copy(b.closest('.code').querySelector('pre').textContent);
        if (a === 'pv') openPreviewHtml(b.closest('.code').querySelector('pre').textContent, 'Preview');
        if (a === 'copyall') copy(m.text);
        if (a === 'eye') buildPreview(m, Number(d.dataset.i));
        if (a === 'cont') continueJob(m);
        if (a === 'claude') toClaude(m.text);
        if (a === 'task') addTask(m, b);
      };
    });
  });
}
/** 0.9.3: nothing goes to the team by itself; this button (or saying "add this to tasks") does it. */
async function addTask(m, b) {
  if (b.disabled) return;
  const i = S.msgs.indexOf(m); const said = S.msgs.slice(0, i).filter((x) => x.role === 'user' || (x.role === 'ai' && x.text));
  let q = said.length - 1; while (q >= 0 && said[q].role !== 'user') q -= 1;
  const out = (x) => ({ role: x.role === 'user' ? 'user' : 'assistant', content: String(x.text || '').slice(0, 3000) });
  b.disabled = true; b.textContent = 'Adding…';
  try { const r = await post('/tasks', { ask: q >= 0 ? said[q].text : '', reply: m.text, before: said.slice(Math.max(0, q - 6), Math.max(0, q)).map(out) }); b.textContent = `Added · task #${r.id}`; }
  catch (e) { b.disabled = false; b.textContent = 'Add to tasks'; modal(`<h3>Not added</h3><p class="sub">${esc(e.message)}</p>`); }
}
async function saveChat() {
  if (!S.msgs.length) return;
  const old = S.chats.find((c) => c.id === S.chatId);
  const first = S.msgs.find((x) => x.role === 'user');
  const title = old?.title || (first?.text || 'New chat').replace(/\s+/g, ' ').slice(0, 48);
  const work = old ? Boolean(Number(old.work)) : S.work;
  if (!old) S.chats.unshift({ id: S.chatId, title, updated_at: Date.now(), work: work ? 1 : 0 });
  await post('/chats', { id: S.chatId, title, work, pinned: old?.pinned || 0, archived: old?.archived || 0, updated_at: Date.now(), body: S.msgs.map((x) => ({ ...x, mode: S.chatMode })) }).catch(() => {});
}
async function send() {
  const q = $('#draft').value.trim(); if (!q || busy()) return;
  $('#draft').value = '';
  const isNew = !S.chatId; if (isNew) S.chatId = newId();
  S.msgs.push({ role: 'user', text: q, at: Date.now(), mode: S.chatMode });
  if (!S.work && /\b(discuss|talk|share|send|pass|hand)\b[^.?!\n]{0,40}\b(manager\s+claude|claude\s*\(?backup|to\s+claude|with\s+claude)/i.test(q)) { renderMsgs(); await saveChat(); return toClaude(q); }
  const ai = { role: 'ai', text: '', model: '', at: Date.now() + 1, mode: S.chatMode };
  S.msgs.push(ai); renderMsgs();
  if (isNew) { api('/chatname', { method: 'POST', body: { text: q } }).then(async (r) => { if (r.name) { await saveChatTitle(r.name); } }).catch(() => {}); }
  try {
    if (S.chatMode === 'image') {
      const r = await post('/image', { prompt: q }); Object.assign(ai, { model: r.model, media: r.file, mediaKind: 'image' });
    } else if (S.chatMode === 'video') {
      const r = await post('/video', { prompt: q }); ai.model = r.model; ai.text = 'Making your video… this takes a minute or two.'; renderMsgs();
      for (;;) { await new Promise((z) => setTimeout(z, 6000)); const p = await api(`/video/${r.job}`).catch(() => null); if (!p || p.status === 'running') continue; if (p.status === 'done') Object.assign(ai, { text: '', media: p.file, mediaKind: 'video' }); else ai.text = `The video didn't finish: ${p.error}`; break; }
    } else {
      const hist = S.msgs.filter((x) => (x.role === 'user' || x.role === 'ai') && x !== ai).map((x) => ({ role: x.role === 'user' ? 'user' : 'assistant', content: x.text || '(files)' }));
      const r = await post('/chatjobs', { chatId: S.chatId, messages: hist, mode: S.chatMode, work: S.work });
      ai.job = r.id; ai.jobStatus = 'running';
      await saveChat(); await loadChats(); renderChatList();
      return follow(r.id);
    }
  } catch (e) { ai.text = e.message; }
  renderMsgs(); await saveChat(); await loadChats(); renderChatList();
}
async function saveChatTitle(name) {
  const c = S.chats.find((x) => x.id === S.chatId);
  if (c) c.title = name; else S.chats.unshift({ id: S.chatId, title: name, updated_at: Date.now() });
  $('#chatTitle') && ($('#chatTitle').textContent = name);
  await post('/chats', { id: S.chatId, title: name, pinned: c?.pinned || 0, archived: c?.archived || 0, updated_at: Date.now(), body: S.msgs.map((x) => ({ ...x, mode: S.chatMode })) }).catch(() => {});
  renderChatList();
}
function follow(jobId) {
  if (S.streams.has(jobId)) return;
  const src = new EventSource(`/api/app/chatjobs/${jobId}/stream`, { withCredentials: true });
  S.streams.set(jobId, src);
  const msg = () => S.msgs.find((x) => x.job === jobId);
  let pending = false;
  const paint = () => { if (pending) return; pending = true; requestAnimationFrame(() => { pending = false; renderMsgs(); }); };
  src.onmessage = async (e) => {
    const ev = JSON.parse(e.data || '{}'); const m = msg(); if (!m) return;
    if (ev.model) m.model = ev.model;
    if (ev.steps) { m.steps = ev.steps; }
    if (ev.act) { (m.steps ||= []).push(ev.act); if (m.steps.length > 60) m.steps.shift(); if (!ev.t && ev.sync == null && !ev.status && !ev.note) { updateAct(m); return; } }
    if ((ev.t || ev.sync) && !m.text && !m.workedMs && m.steps?.length) m.workedMs = Date.now() - m.steps[0].at;
    if (ev.note) { const i = S.msgs.indexOf(m); S.msgs.splice(i, 0, { role: 'note', text: ev.note, at: Date.now() }); }
    if (ev.sync != null) m.text = ev.sync;
    if (ev.t) m.text += ev.t;
    if (ev.status) m.jobStatus = ev.status;
    paint();
    if (ev.done) { src.close(); S.streams.delete(jobId); await saveChat(); syncSeg(); }
  };
  src.onerror = () => { src.close(); S.streams.delete(jobId); setTimeout(async () => { const j = await api(`/chatjobs/${jobId}`).catch(() => null); const m = msg(); if (!j || !m) return; m.text = j.text; m.jobStatus = j.status; renderMsgs(); if (j.status === 'running') follow(jobId); else saveChat(); }, 1500); };
}
async function stop() { const m = S.msgs.find((x) => x.jobStatus === 'running' && x.job); if (m) await post(`/chatjobs/${m.job}/cancel`).catch(() => {}); }
async function continueJob(m) { const r = await post(`/chatjobs/${m.job}/continue`).catch(() => ({})); if (r.ok) { m.jobStatus = 'running'; renderMsgs(); follow(m.job); } }

// previews / websites
function openPreviewHtml(html, title) {
  $('#preview').classList.remove('hidden'); $('#pTitle').textContent = title; $('#pState').classList.add('hidden');
  const f = $('#pFrame'); f.classList.remove('hidden'); f.srcdoc = html;
  $('#pReload').onclick = () => { f.srcdoc = html; };
  $('#pOpen').onclick = () => { const u = URL.createObjectURL(new Blob([html], { type: 'text/html' })); window.open(u, '_blank', 'noopener'); };
}
$('#pClose').onclick = () => { $('#preview').classList.add('hidden'); $('#pFrame').srcdoc = ''; };
async function followPreview(id, title) {
  $('#preview').classList.remove('hidden'); $('#pFrame').classList.add('hidden'); $('#pTitle').textContent = title || 'Building preview…';
  $('#pState').classList.remove('hidden'); $('#pState').innerHTML = '<b>Building preview…</b><br>Turning the code into one page you can open here.';
  for (;;) {
    const p = await api(`/previews/${id}`).catch(() => null);
    if (p?.status === 'ready') return openPreviewHtml(p.html, p.title);
    if (p?.status === 'failed') { $('#pTitle').textContent = p.title; $('#pState').innerHTML = `<b>Couldn't show this website</b><br><span class="err">${esc(p.reason)}</span>`; return; }
    await new Promise((z) => setTimeout(z, 1500));
  }
}
async function buildPreview(m, i) {
  const req = S.msgs.slice(0, i).reverse().find((x) => x.role === 'user')?.text || '';
  const r = await post('/previews', { chatId: S.chatId || '', text: m.text, request: req }).catch((e) => ({ error: e.message }));
  if (r.id) followPreview(r.id, r.title);
}
async function sitesSheet() {
  const list = S.chatId ? (await api(`/previews?chat=${S.chatId}`).catch(() => ({ previews: [] }))).previews : [];
  modal(`<h3>Websites in this chat</h3><div class="list">${list.map((p) => `<div class="item" data-id="${esc(p.id)}" style="cursor:pointer"><div class="logo">🌐</div><div class="grow"><b>${esc(p.title)}</b><div class="sub" style="font-size:12px">${p.status === 'ready' ? 'Ready' : p.status === 'building' ? 'Building…' : "Couldn't build"} · ${ago(p.at)}</div></div></div>`).join('') || '<p class="sub">No websites yet.</p>'}</div>`,
    (b) => b.querySelectorAll('[data-id]').forEach((d) => { d.onclick = () => { closeModal(); followPreview(d.dataset.id, d.querySelector('b').textContent); }; }));
}
async function plateSheet() {
  const list = (await api('/plate')).plate || [];
  modal(`<h3>Plate</h3><p class="sub">Finished work from the team. Collect puts it in this chat.</p><div class="list">${list.map((p) => `<div class="item"><div class="grow"><b>#${p.taskId} ${esc(p.title)}</b><div class="sub" style="font-size:12px">${esc(String(p.summary).slice(0, 220))}</div></div><button class="btn sm" data-id="${p.id}">Collect</button></div>`).join('') || '<p class="sub">Nothing waiting.</p>'}</div>`,
    (b) => b.querySelectorAll('[data-id]').forEach((x) => { x.onclick = async () => { const r = await post(`/plate/${x.dataset.id}/collect`); if (!S.chatId) S.chatId = newId(); S.msgs.push({ role: 'ai', text: `**Task #${r.taskId}** (from the plate)\n\n${r.text || r.summary}`, model: 'Plate', at: Date.now() }); renderMsgs(); saveChat(); closeModal(); syncSeg(); }; }));
}
async function toClaude(note) {
  const hist = S.msgs.filter((x) => x.role === 'user' || x.role === 'ai').map((x) => ({ role: x.role === 'user' ? 'user' : 'assistant', content: x.text }));
  const r = await post('/claude/handoff', { chatId: S.chatId || '', messages: hist, note }).catch((e) => ({ error: e.message }));
  const h = r.handoff;
  if (!h) return alert(r.error || 'No message');
  if (h.status === 'handed') return modal(`<h3>Sent to the next Manager</h3><p class="sub">Claude (backup) is switched off, so the work went to task #${h.handedTask}.</p>`);
  claudeSheet(h);
}
function claudeSheet(h) {
  const url = `https://claude.ai/new?q=${encodeURIComponent(h.message)}`;
  modal(`<h3>Message for Claude (backup)</h3><p class="sub">Check it and press send in Claude. Nothing is sent for you. If nothing happens in 5 minutes, the next Manager takes over.</p><pre class="box">${esc(h.message)}</pre>
   <div class="row wrap"><a class="btn white" href="${esc(url)}" target="_blank" rel="noopener">Open in Claude</a><button class="btn" id="cCopy">Copy</button><button class="btn danger" id="cLimit">Limit reached</button></div>`,
  (b) => { $('#cCopy', b).onclick = () => copy(h.message); $('#cLimit', b).onclick = async () => { await post(`/claude/handoff/${h.id}/limit`); closeModal(); }; });
}

// ---------------- accounts ----------------
async function pAccounts(m) {
  const j = await api('/accounts');
  m.innerHTML = `<div class="page"><h2>Accounts</h2>
   <div class="glass card"><div class="lbl">Add an API key (any provider; the host is only needed for custom ones)</div>
    <div class="row wrap"><input id="kKey" type="password" placeholder="Key" style="flex:2;min-width:220px"><input id="kHost" placeholder="Host (optional, e.g. api.example.com/v1)" style="flex:1;min-width:180px"><button class="btn white" id="kAdd">Add</button></div><div id="kMsg" class="err"></div></div>
   <div class="grid">${(j.providers || []).map((p) => `<div class="glass card"><div class="row"><b class="grow">${esc(p.label)}</b>${p.id === 'kaggle' ? '<button class="btn sm" id="omni">Open OmniRouter settings</button>' : ''}${p.inUse ? '<span class="chip"><span class="dot ok"></span>in use</span>' : ''}<span class="chip">${p.requestsToday} today</span></div><div class="sub auto" data-prov="${esc(p.id)}" style="font-size:12px;margin-top:4px"></div>
     <div class="list" style="margin-top:8px">${p.accounts.map((a) => `<div class="item"><span class="dot ${a.status === 'ready' ? 'ok' : a.status === 'cooldown' ? 'warn' : a.status === 'disabled' ? 'off' : 'bad'}"></span><div class="grow" style="cursor:pointer" data-models="${a.id}" title="Models this account can use"><b>${esc(a.alias)}</b> <span class="chip" style="font-size:11px">models ›</span> <span class="sub">${esc(a.masked || '')}</span>${a.friend ? ' <span class="chip" style="font-size:11px" title="Only Aiden / June in Xstream use this account">kept for Aiden</span>' : ''}<div class="bar" style="margin-top:4px"><i style="width:${a.limitPct}%"></i></div></div>
       ${p.id === 'groq' ? `<button class="sw ${a.friend ? 'on' : ''}" data-friend="${a.id}" title="${a.friend ? 'Kept for Aiden: tap to give it back to the workers' : 'Keep for Aiden'}"></button>` : ''}${a.hasKey ? `<button class="btn sm" data-copy="${a.id}">Copy</button>` : ''}<button class="btn sm" data-test="${a.id}">Test</button><button class="btn sm" data-tog="${a.id}">${a.status === 'disabled' ? 'Enable' : 'Disable'}</button><button class="btn sm danger" data-del="${a.id}">✕</button></div>`).join('') || '<p class="sub">No accounts.</p>'}</div></div>`).join('')}</div></div>`;
  const om = $('#omni'); if (om) om.onclick = async () => { const r = await api('/omnirouter'); const a = (r.accounts || []).find((x) => x.dashboard); if (a) window.open(a.dashboard, '_blank', 'noopener'); else alert('No OmniRouter address saved yet.'); };
  $('#kAdd').onclick = async () => { $('#kMsg').textContent = 'Testing the key…'; try { await post('/keys', { key: $('#kKey').value.trim(), host: $('#kHost').value.trim() }); render(); } catch (e) { $('#kMsg').textContent = e.message; } };
  m.querySelectorAll('.auto[data-prov]').forEach(async (d) => { if (!(j.providers.find((p) => p.id === d.dataset.prov)?.accounts || []).length) return; const t = await api(`/autotest?provider=${d.dataset.prov}`).catch(() => null); d.textContent = autoLine(t); });
  m.querySelectorAll('[data-models]').forEach((d) => { d.onclick = () => modelBrowser(Number(d.dataset.models)); });
  m.querySelectorAll('[data-copy]').forEach((b) => { b.onclick = async () => { const r = await post(`/keys/${b.dataset.copy}/reveal`); copy(r.key); b.textContent = 'Copied'; }; });
  m.querySelectorAll('[data-test]').forEach((b) => { b.onclick = async () => { b.textContent = '…'; const r = await post(`/accounts/${b.dataset.test}/test`).catch((e) => ({ ok: false, error: e.message })); b.textContent = r.ok ? '✅' : '❌'; b.title = r.error || ''; }; });
  m.querySelectorAll('[data-tog]').forEach((b) => { b.onclick = async () => { await post(`/accounts/${b.dataset.tog}/toggle`); render(); }; });
  m.querySelectorAll('[data-friend]').forEach((b) => { b.onclick = async () => { await post(`/accounts/${b.dataset.friend}/friend`, { on: !b.classList.contains('on') }).catch((e) => alert(e.message)); render(); }; });
  m.querySelectorAll('[data-del]').forEach((b) => { b.onclick = async () => { if (confirm('Delete this account?')) { await del(`/accounts/${b.dataset.del}`); render(); } }; });
}

// 0.6.2: every model one account can use, with live tests and a "send your own text" box.
const mOpen = { untested: false, failing: false, paid: false };
async function modelBrowser(id, rescan = false) {
  if (!$('#mList')) modal('<p class="sub">Loading the model list from the provider…</p>');
  let j; try { j = await api(`/accounts/${id}/models${rescan ? '?rescan=1' : ''}`); } catch (e) { return modal(`<p class="err">${esc(e.message)}</p>`); }
  const groups = { working: j.models.filter((x) => x.status === 'ok' && !x.paid), untested: j.models.filter((x) => x.status === 'untested' && !x.paid),
    failing: j.models.filter((x) => (x.status === 'fail' || x.status === 'limited') && !x.paid), paid: j.models.filter((x) => x.paid) };
  const rowHtml = (x) => `<div class="item col" data-m="${esc(x.id)}" style="align-items:stretch"><div class="row"><div class="grow"><b>${esc(x.model)}</b> ${x.paid || x.priceOut > 0 ? `<span class="chip" style="font-size:11px;color:var(--warn)">$${(x.priceIn || 0).toFixed(2)} / $${(x.priceOut || 0).toFixed(2)} per 1M${x.affordable != null ? ` · credit ≈ ${x.affordable} tokens` : ''}</span>` : '<span class="chip" style="font-size:11px">free</span>'} ${x.inHub ? '<span class="chip" style="font-size:11px">in Xcoder</span>' : ''}
      <div class="sub" style="font-size:12px">${x.ms ? `${(x.ms / 1000).toFixed(1)} s` : ''}${x.lastTest ? ` · ${ago(x.lastTest)}` : ''}${x.ctx && x.status === 'ok' ? ` · up to ${x.ctx} tokens` : ''}${x.reason && x.status !== 'ok' ? ` · <span class="err">${esc(x.reason)}</span>` : ''}</div></div>
      <button class="btn sm" data-t="${esc(x.id)}">Test</button><button class="btn sm" data-ask="${esc(x.id)}">Ask</button></div></div>`;
  const sect = (key, label, list) => !list.length ? '' : `<div style="margin-top:10px"><a href="#" class="sub" data-sec="${key}" style="font-size:13px">${mOpen[key] ? '▾' : '▸'} ${label} (${list.length})</a>${mOpen[key] ? `<div class="list" style="margin-top:6px">${list.map(rowHtml).join('')}</div>` : ''}</div>`;
  const t = j.testing;
  modal(`<h3>${esc(j.account.label)} · ${esc(j.account.alias)}</h3><div class="row"><span class="sub grow" style="font-size:12.5px">${esc(autoLine(j.autotest))}</span><button class="sw ${j.autotest && !j.autotest.paused ? 'on' : ''}" id="mAuto" title="Automatic testing on / off"></button></div>
   ${j.account.credit && j.account.credit.remaining != null ? `<p class="sub" style="color:var(--warn)">Credit left: $${Number(j.account.credit.remaining).toFixed(2)}</p>` : ''}
   <p class="sub">${groups.working.length} working${t ? ` · <b>Testing ${t.done}/${t.total}…</b>` : ''}${j.scannedAt ? ` · listed ${ago(j.scannedAt)}` : ''}${j.scanError ? ` · <span class="err">${esc(j.scanError)}</span>` : ''}</p>
   <div class="row wrap"><button class="btn white" id="mUntested">Test untested (${groups.untested.length})</button><button class="btn" id="mAll">Re-test all free</button><button class="btn" id="mScan">Re-scan list</button><input id="mFilter" placeholder="Filter" style="max-width:180px"></div>
   <div class="list" id="mList" style="margin-top:10px">${groups.working.map(rowHtml).join('') || '<p class="sub">No working models yet — tap "Test untested".</p>'}</div>
   ${sect('untested', 'Show untested', groups.untested)}${sect('failing', 'Show failing', groups.failing)}${sect('paid', 'Paid — not used (the keys have no credit)', groups.paid)}`,
  (b) => {
    $('#mAuto', b).onclick = async () => { await post('/autotest', { paused: !(j.autotest && j.autotest.paused) ? true : false, provider: j.account.provider }); modelBrowser(id); };
    $('#mAll', b).onclick = async () => { await post(`/accounts/${id}/models/test`, { all: true }); setTimeout(() => modelBrowser(id), 1500); };
    $('#mUntested', b).onclick = async () => { await post(`/accounts/${id}/models/test`, { all: true, onlyUntested: true }); setTimeout(() => modelBrowser(id), 1500); };
    $('#mScan', b).onclick = () => modelBrowser(id, true);
    b.querySelectorAll('[data-sec]').forEach((a) => { a.onclick = (e) => { e.preventDefault(); mOpen[a.dataset.sec] = !mOpen[a.dataset.sec]; modelBrowser(id); }; });
    $('#mFilter', b).oninput = (e) => { const q = e.target.value.toLowerCase(); b.querySelectorAll('[data-m]').forEach((r) => { r.style.display = r.dataset.m.toLowerCase().includes(q) ? '' : 'none'; }); };
    b.querySelectorAll('[data-t]').forEach((x) => { x.onclick = async () => { x.textContent = '…'; const r = await post(`/accounts/${id}/models/test`, { model: x.dataset.t }).catch((e) => ({ status: 'fail', reason: e.message })); x.textContent = r.status === 'ok' ? `✅ ${(r.ms / 1000).toFixed(1)}s` : r.status === 'paid' ? '💳 paid' : r.status === 'quota' || r.status === 'retry' ? '⏳ limit' : '❌'; x.title = r.reason || ''; }; });
    b.querySelectorAll('[data-ask]').forEach((x) => { x.onclick = () => {
      const row = x.closest('[data-m]'); if (row.querySelector('.askbox')) return;
      row.insertAdjacentHTML('beforeend', '<div class="askbox col" style="margin-top:6px"><div class="row"><input placeholder="Send your own text to this model"><button class="btn sm white">Send</button></div><pre class="box hidden"></pre></div>');
      const box = row.querySelector('.askbox'); const out = box.querySelector('pre');
      box.querySelector('button').onclick = async () => { out.classList.remove('hidden'); out.textContent = 'Waiting for the reply…'; const r = await post(`/accounts/${id}/models/ask`, { model: x.dataset.ask, text: box.querySelector('input').value }).catch((e) => ({ text: `Error: ${e.message}` })); out.textContent = `${r.text}${r.ms ? `\n\n(${(r.ms / 1000).toFixed(1)} s)` : ''}`; };
    }; });
  });
  if (t) setTimeout(() => { if (!$('#modal').classList.contains('hidden') && $('#mList')) modelBrowser(id); }, 4000);
}

// ---------------- CLI ----------------
async function pCli(m) {
  const j = await api('/cli');
  m.innerHTML = `<div class="page"><h2>CLI accounts</h2><div class="glass card sub">Sign in from here: the hub starts the sign-in and shows the link and code. Claude CLI needs a Pro/Max plan (or an API key); the free plan isn't supported.</div>
   ${(j.clis || []).map((c) => `<div class="glass card"><div class="row"><b class="grow">${esc(c.label)}</b>${c.installed ? '' : '<span class="chip"><span class="dot warn"></span>installing</span>'}</div><p class="sub" style="margin:4px 0 8px">${esc(c.note)}</p>
    <div class="list">${c.accounts.map((a) => `<div class="item"><span class="dot ${esc(a.health || 'warn')}"></span><div class="grow"><b>${esc(a.label)} · ${esc(a.alias)}</b><div class="sub" style="font-size:12px">${a.loggedIn ? 'Logged in' : 'Not logged in'} · ${a.lastCheck ? `checked ${ago(a.lastCheck)}` : 'not checked yet'}${a.health !== 'ok' && a.detail ? ` · <span class="err">${esc(a.detail)}</span>` : ''}</div></div>
      ${a.loggedIn ? `<button class="btn sm" data-check="${a.id}">Check</button>` : `<button class="btn sm white" data-sign="${c.kind}" data-acc="${a.id}">Sign in</button>`}</div>`).join('') || '<p class="sub">Not logged in.</p>'}</div>
    <div class="row wrap"><button class="btn" data-sign="${c.kind}" data-acc="0">Add ${esc(c.name)} CLI account</button>${c.kind === 'geminicli' ? '<button class="btn" id="useKey">Use my saved Gemini key</button>' : ''}</div></div>`).join('')}</div>`;
  m.querySelectorAll('[data-check]').forEach((b) => { b.onclick = async () => { b.textContent = 'Checking…'; await post(`/cli/account/${b.dataset.check}/check`).catch(() => {}); render(); }; });
  m.querySelectorAll('[data-sign]').forEach((b) => { b.onclick = () => cliSignIn(b.dataset.sign, Number(b.dataset.acc)); });
  const uk = $('#useKey'); if (uk) uk.onclick = async () => { uk.textContent = 'Checking…'; const r = await post('/cli/geminicli/usekey').catch((e) => ({ ok: false, detail: e.message })); uk.textContent = r.ok ? `✅ ${r.alias} uses your key` : `❌ ${r.detail || r.error}`; };
}
async function cliSignIn(kind, accountId) {
  if (kind === 'mistral') {
    return modal('<h3>Mistral Vibe</h3><p class="sub">Paste a Mistral API key. It is stored on the hub, encrypted.</p><input id="mk" type="password" placeholder="Mistral API key"><p></p><button class="btn white" id="ms">Save key</button><div id="mm" class="err"></div>',
      (b) => { $('#ms', b).onclick = async () => { try { await post('/cli/mistral/login', { key: $('#mk', b).value.trim(), accountId }); closeModal(); render(); } catch (e) { $('#mm', b).textContent = e.message; } }; });
  }
  let s; try { s = await post(`/cli/${kind}/login`, { accountId }); } catch (e) { return modal(`<p class="err">${esc(e.message)}</p>`); }
  modal('<h3>Sign in</h3><div id="ss"></div>');
  const paint = () => {
    const el = $('#ss'); if (!el) return;
    if (s.state === 'done') { el.innerHTML = '<p style="color:var(--ok)"><b>✅ Signed in</b></p>'; return; }
    if (s.state === 'failed') { el.innerHTML = `<p class="err">❌ ${esc(s.message || "The sign-in didn't finish.")}</p><pre class="box">${esc(s.tail)}</pre>`; return; }
    el.innerHTML = `${s.url ? `<p>1. Open the sign-in page and approve:</p><div class="row wrap"><a class="btn white" href="${esc(s.url)}" target="_blank" rel="noopener">Open sign-in page</a><button class="btn" id="cl">Copy link</button></div>` : '<p class="sub">Waiting for the sign-in link…</p>'}
     ${s.code ? `<p>2. Enter this code on the page:</p><h2 style="font-family:monospace">${esc(s.code)}</h2>` : ''}
     ${s.needsInput && s.url ? `<p>If the page shows a code, paste it here:</p><div class="row"><input id="ci" placeholder="Code from the page"><button class="btn white" id="cs">Send</button></div>` : ''}<p class="sub" style="font-size:12px">This updates by itself.</p>`;
    const cl = $('#cl'); if (cl) cl.onclick = () => copy(s.url);
    const cs = $('#cs'); if (cs) cs.onclick = async () => { s = await post(`/cli/login/${s.id}/input`, { text: $('#ci').value.trim() }).catch((e) => ({ ...s, message: e.message })); paint(); };
  };
  paint();
  while (s.state === 'waiting' && !$('#modal').classList.contains('hidden')) {
    await new Promise((z) => setTimeout(z, 1500));
    const n = await api(`/cli/login/${s.id}`).catch(() => null);
    if (n && (n.state !== s.state || n.url !== s.url || n.needsInput !== s.needsInput || n.code !== s.code)) { s = n; paint(); } else if (n) s = n;
  }
}

// ---------------- roles ----------------
async function pRoles(m) {
  const j = await api('/roles');
  const roles = j.roles || [];
  m.innerHTML = `<div class="page"><div class="row"><h2 class="grow">Roles</h2><span class="sub">${j.plannedAt ? `auto-planned ${ago(j.plannedAt)}` : ''}</span><button class="btn white" id="replan">Re-plan now</button></div><div class="glass card">${roles.map((r) => `<div class="row"><span class="dot ${r.active?.index >= 0 ? (r.active.backup ? 'warn' : 'ok') : r.id === 'workers' ? 'ok' : 'bad'}"></span><b>${esc(r.line)}</b></div>`).join('')}</div>
   <div class="tree">${roles.map((r, d) => `<div class="node" style="--d:${d}"><div class="glass card"><div class="row"><b class="grow">${esc(r.label)}</b><span class="sub" style="font-size:12px">${r.locked ? 'Locked (your choice)' : 'Auto'}</span><button class="sw ${r.locked ? 'on' : ''}" data-lock="${r.id}" title="Lock this role"></button></div><p class="sub" style="margin:2px 0 8px">${esc(r.about)}</p>
    <div class="list">${(r.list || []).map((e, i) => `<div class="item" style="${r.active?.index === i ? 'outline:1px solid rgba(229,9,20,.6)' : ''}"><b class="sub">${i + 1}</b><div class="grow"><b>${esc(e.name)}</b><div class="sub" style="font-size:12px"><span class="dot ${esc(e.health || (e.available ? 'ok' : 'warn'))}"></span> ${esc(e.provider)}${e.available ? '' : ` · ${esc(e.why)}`}${e.reason ? ` · <i>${esc(e.reason)}</i>` : ''}</div></div>
      ${r.id === 'manager' ? `<button class="sw ${e.on !== false ? 'on' : ''}" data-sw="${esc(e.key)}" data-role="${r.id}" title="On / off"></button>` : ''}
      <button class="btn sm" data-mv="-1" data-i="${i}" data-role="${r.id}" ${i === 0 ? 'disabled' : ''}>↑</button><button class="btn sm" data-mv="1" data-i="${i}" data-role="${r.id}" ${i === r.list.length - 1 ? 'disabled' : ''}>↓</button><button class="btn sm danger" data-rm="${i}" data-role="${r.id}">✕</button></div>`).join('') || `<p class="sub">${r.id === 'workers' ? 'Automatic: every healthy model, best first.' : 'Empty: the hub picks the best free model.'}</p>`}</div>
    <button class="btn sm" data-add="${r.id}">+ Add model</button></div></div>`).join('')}</div></div>`;
  const keys = (rid) => roles.find((r) => r.id === rid).list.map((e) => e.key);
  const save = async (rid, list) => { await post('/roles', { role: rid, list }); render(); };
  $('#replan').onclick = async () => { $('#replan').textContent = 'Planning…'; await post('/roles/replan'); render(); };
  m.querySelectorAll('[data-lock]').forEach((b) => { b.onclick = async () => { await post('/roles/lock', { role: b.dataset.lock, locked: !b.classList.contains('on') }); render(); }; });
  m.querySelectorAll('[data-sw]').forEach((b) => { b.onclick = async () => { await post('/roles/toggle', { role: b.dataset.role, key: b.dataset.sw, on: !b.classList.contains('on') }); render(); }; });
  m.querySelectorAll('[data-mv]').forEach((b) => { b.onclick = () => { const k = keys(b.dataset.role); const i = Number(b.dataset.i); const t = i + Number(b.dataset.mv); [k[i], k[t]] = [k[t], k[i]]; save(b.dataset.role, k); }; });
  m.querySelectorAll('[data-rm]').forEach((b) => { b.onclick = () => save(b.dataset.role, keys(b.dataset.role).filter((_, i) => i !== Number(b.dataset.rm))); });
  m.querySelectorAll('[data-add]').forEach((b) => { b.onclick = () => {
    const r = roles.find((x) => x.id === b.dataset.add); const opts = (r.options || []);
    modal(`<h3>Add to ${esc(r.label)}</h3><div class="list">${opts.map((o) => `<div class="item" data-k="${esc(o.key)}" style="cursor:pointer"><span class="dot ${esc(o.health || (o.available ? 'ok' : 'warn'))}"></span><div class="grow"><b>${esc(o.name)}</b><div class="sub" style="font-size:12px">${esc(o.provider)} · strength ${o.strength}</div></div></div>`).join('') || '<p class="sub">Nothing else to add.</p>'}</div>`,
      (bb) => bb.querySelectorAll('[data-k]').forEach((d) => { d.onclick = () => { closeModal(); save(r.id, [...keys(r.id), d.dataset.k]); }; }));
  }; });
}

// ---------------- activity / dashboard / claude / settings ----------------
async function pActivity(m) {
  const [t, p, e] = await Promise.all([api('/tasks'), api('/plate'), api('/events')]);
  m.innerHTML = `<div class="page"><h2>Activity</h2><div class="grid">
   <div class="glass card"><div class="lbl">Tasks</div><div class="list">${(t.tasks || []).map((x) => `<div class="item"><span class="dot ${x.status === 'ready' || x.status === 'done' ? 'ok' : x.status === 'failed' ? 'bad' : 'warn'}"></span><div class="grow">#${x.id} ${esc(x.title)}</div><span class="sub">${esc(x.status)}</span></div>`).join('')}</div></div>
   <div class="glass card"><div class="lbl">Plate</div><div class="list">${(p.plate || []).map((x) => `<div class="item"><div class="grow"><b>#${x.taskId} ${esc(x.title)}</b><div class="sub" style="font-size:12px">${esc(String(x.summary).slice(0, 200))}</div></div><button class="btn sm" data-col="${x.id}">Collect</button></div>`).join('') || '<p class="sub">Nothing waiting.</p>'}</div></div></div>
   <div class="glass card"><div class="lbl">Events</div>${(e.events || []).map((x) => `<div style="font-size:13px"><span class="dot ${x.level === 'error' ? 'bad' : x.level === 'warn' ? 'warn' : 'ok'}"></span> <span class="sub">${new Date(x.at).toLocaleTimeString()}</span> ${esc(x.msg)}</div>`).join('')}</div></div>`;
  m.querySelectorAll('[data-col]').forEach((b) => { b.onclick = async () => { const r = await post(`/plate/${b.dataset.col}/collect`); modal(`<h3>Task #${r.taskId}</h3><div class="md">${md(r.text || r.summary)}</div>`); }; });
}
async function pDash(m) {
  const [s, sv] = await Promise.all([api('/stats'), api('/server')]);
  const gb = (b) => (b / 1073741824).toFixed(0);
  m.innerHTML = `<div class="page"><h2>Dashboard</h2><div class="grid">
   <div class="glass card"><div class="lbl">Models up</div><h2>${s.modelsUp} / ${s.modelsTotal}</h2></div>
   <div class="glass card"><div class="lbl">Answers today</div><h2>${s.answers?.ok || 0} / ${s.answers?.total || 0}</h2></div>
   <div class="glass card"><div class="lbl">Server</div>CPU ${sv.cpu?.pct}% · ${sv.cpu?.cores} cores<br>Memory ${gb(sv.mem?.used)} / ${gb(sv.mem?.total)} GB<br>Disk ${gb(sv.disk?.used)} / ${gb(sv.disk?.total)} GB</div></div>
   <div class="glass card"><div class="lbl">CLI speed (last 7 days, median)</div>${(s.cliSpeed || []).map((c) => `<div class="row"><b style="width:170px">${esc(c.label)}</b><span class="grow sub">${c.runs ? `first words ${c.ttftMs != null ? (c.ttftMs / 1000).toFixed(1) + ' s' : '—'} · full answer ${(c.totalMs / 1000).toFixed(1)} s · ${c.runs} runs${c.warmRuns ? ` (${c.warmRuns} warm)` : ''}` : 'no runs yet'}</span></div>`).join('')}</div>
   <div class="glass card"><div class="lbl">Limits used today</div>${(s.limits || []).map((l) => `<div class="row"><span style="width:150px">${esc(l.name)}</span><div class="bar grow"><i style="width:${l.pct}%"></i></div><span class="sub">${l.pct}%</span></div>`).join('')}</div>
   <div class="glass card"><div class="lbl">Health</div>${(s.health || []).map((h) => `<div class="row"><span class="dot ${h.health === 'ok' ? 'ok' : h.health === 'down' ? 'bad' : 'warn'}"></span><span class="grow">${esc(h.name)}</span><span class="sub">${h.ms ? `${h.ms} ms` : esc(h.health)}</span></div>`).join('')}</div></div>`;
}
async function pClaude(m) {
  const j = await api('/claude/handoff');
  const h = j.handoff;
  m.innerHTML = `<div class="page"><h2>Claude (backup)</h2><div class="glass card"><p class="sub">Your free Claude account, with you pressing send. The hub writes the message; Claude's work comes back through the Xcoder connector (tasks and the plate). ${j.enabled ? '' : '<b class="err">Switched off in Roles.</b>'}</p>
   ${h ? `<div class="row"><span class="chip">${esc(h.status)}</span><span class="sub">${ago(h.at)}</span></div><pre class="box">${esc(h.status === 'results' ? h.resultsMessage : h.message)}</pre>
     <div class="row wrap"><a class="btn white" target="_blank" rel="noopener" href="https://claude.ai/new?q=${encodeURIComponent(h.status === 'results' ? h.resultsMessage : h.message)}">Open in Claude</a><button class="btn" id="hc">Copy</button>${['waiting', 'active'].includes(h.status) ? '<button class="btn danger" id="hl">Limit reached</button>' : ''}${h.status === 'results' ? '<button class="btn" id="hd">Done</button>' : ''}</div>` : '<p>No handoff right now. In a chat, say "discuss this with manager Claude" or use Send to Claude on a reply.</p>'}</div></div>`;
  if (h) {
    $('#hc').onclick = () => copy(h.status === 'results' ? h.resultsMessage : h.message);
    const hl = $('#hl'); if (hl) hl.onclick = async () => { await post(`/claude/handoff/${h.id}/limit`); render(); };
    const hd = $('#hd'); if (hd) hd.onclick = async () => { await post(`/claude/handoff/${h.id}/done`); render(); };
  }
}
async function kaggleCard() {
  const el = $('#kg'); if (!el) return;
  const j = await api('/llm').catch(() => null);
  if (!j) { el.textContent = "Couldn't load the links."; return; }
  el.innerHTML = j.links.map((l, i) => `<div style="margin:10px 0 16px"><div class="row"><b class="grow" style="color:#fff">${esc(l.label)}</b><span class="chip">${l.online ? '🟢 On' : '⚪ Off'} · about ${l.hoursThisWeek} h this week</span></div>
    <div style="margin:6px 0;word-break:break-all">${esc(l.base)}</div>
    <div class="row wrap"><button class="btn sm white" data-kg="linkKey" data-i="${i}">Copy notebook key</button><button class="btn sm" data-kg="base" data-i="${i}">Copy address</button><button class="btn sm" data-kg="appKey" data-i="${i}">Copy API key</button><button class="btn sm" data-kg="model" data-i="${i}">Copy model name</button></div></div>`).join('')
    + '<div>The notebook key goes into Kaggle → Add-ons → Secrets as XCODER_LINK_KEY. The address, API key and model name are for other apps.</div>';
  el.querySelectorAll('[data-kg]').forEach((b) => { b.onclick = async () => { const t = b.textContent; try { await navigator.clipboard.writeText(j.links[Number(b.dataset.i)][b.dataset.kg]); b.textContent = 'Copied'; } catch { b.textContent = 'Copy failed'; } setTimeout(() => { b.textContent = t; }, 1500); }; });
}
async function pSettings(m) {
  const g = await api('/gemini').catch(() => ({}));
  const u = await api('/update?current=web').catch(() => ({}));
  m.innerHTML = `<div class="page"><h2>Settings</h2>
   <div class="glass card"><div class="lbl">Gemini key · chat, image, video and voice</div><p class="sub">${g.has ? `Saved on the hub: ${esc(g.masked)} (${esc(g.alias)})` : 'No Gemini key on the hub yet.'}</p>
    <div class="row"><input id="gk" type="password" placeholder="Gemini API key (AIza… or AQ.…)"><button class="btn white" id="gs">Save</button><button class="btn" id="gt">Test</button></div><div id="gm" style="margin-top:8px"></div></div>
   <div class="glass card"><div class="lbl">Parallel chat (swarm) · Code mode</div><p class="sub">Auto: bigger Code requests are split into parts that free workers write at the same time, then one strong model merges them. Small requests still go to one fast model.</p>
    <div class="seg" id="swarm"><button data-s="auto">Auto</button><button data-s="off">Off</button></div></div>
   <div class="glass card"><div class="lbl">Kaggle models · permanent links</div><div id="kg" class="sub">Loading…</div></div>
   <div class="glass card"><div class="lbl">Profile picture</div><div class="row wrap"><div class="avatar" id="av2" style="width:64px;height:64px">${$('#avatar').innerHTML}</div><input type="file" id="af" accept="image/*" style="max-width:260px"><input id="al" placeholder="…or paste an image / GIF link" style="max-width:320px"><button class="btn" id="as">Use link</button><button class="btn danger" id="ar">Remove</button></div><div id="am" class="err"></div></div>
   <div class="glass card"><div class="lbl">Phone app</div><p>Newest on the hub: ${u.version ? `Xcoder AI ${esc(u.version)}` : 'none'}</p>${u.notes ? `<div class="md sub">${md(u.notes)}</div>` : ''}</div>
   <div class="glass card"><button class="btn danger" id="so">Sign out of this browser</button></div></div>`;
  void kaggleCard();
  const sw = await api('/settings/swarm').catch(() => ({ mode: 'auto' }));
  const paintSw = (mode) => document.querySelectorAll('#swarm button').forEach((b) => b.classList.toggle('on', b.dataset.s === mode));
  paintSw(sw.mode); $('#swarm').onclick = async (e) => { const v = e.target.dataset.s; if (!v) return; const r = await post('/settings/swarm', { mode: v }); paintSw(r.mode); };
  $('#gs').onclick = async () => { try { const r = await post('/gemini', { key: $('#gk').value.trim() }); $('#gm').innerHTML = `<span style="color:var(--ok)">✅ Saved as ${esc(r.alias)}</span>`; } catch (e) { $('#gm').innerHTML = `<span class="err">${esc(e.message)}</span>`; } };
  $('#gt').onclick = async () => { $('#gm').textContent = 'Testing…'; try { const r = await post('/gemini/test'); $('#gm').innerHTML = ['chat', 'image', 'video', 'voice'].map((k) => `<div>${r[k]?.ok ? '✅' : '❌'} <b>${k}</b> <span class="sub">${esc(r[k]?.detail || '')}</span></div>`).join(''); } catch (e) { $('#gm').innerHTML = `<span class="err">${esc(e.message)}</span>`; } };
  $('#af').onchange = async (e) => { const f = e.target.files[0]; if (!f) return; await api('/avatar', { method: 'POST', body: f, headers: { 'content-type': f.type || 'image/jpeg' } }); loadAvatar(); render(); };
  $('#as').onclick = async () => {
    const url = $('#al').value.trim(); if (!/^https?:\/\//.test(url)) { $('#am').textContent = 'Paste a link that starts with http'; return; }
    try { const r = await fetch(url); const b = await r.blob(); if (!b.type.startsWith('image/')) throw new Error('That link didn\'t give an image.'); await api(`/avatar?url=${encodeURIComponent(url)}`, { method: 'POST', body: b, headers: { 'content-type': b.type } }); loadAvatar(); render(); }
    catch (err) { $('#am').textContent = `${err.message} (some sites block downloads from other pages; use the phone app or a file)`; }
  };
  $('#ar').onclick = async () => { await del('/avatar'); loadAvatar(); render(); };
  $('#so').onclick = async () => { await fetch('/api/app-logout', { method: 'POST', credentials: 'same-origin' }); showLogin(); };
}

start();

// ---------- 0.7.1: full-screen image viewer (wheel / pinch / double-click zoom, drag to pan, Download HD) ----------
document.addEventListener('click', (e) => {
  const img = e.target.closest('img.zoomable'); if (!img) return;
  const src = img.dataset.src; const ov = document.createElement('div'); ov.className = 'viewer';
  ov.innerHTML = `<div class="vbar"><button class="btn sm" data-x>✕</button><a class="btn sm red" href="${src}" download="xcoder-${Date.now()}">Download HD</a></div><img src="${src}" alt="">`;
  document.body.appendChild(ov);
  const im = ov.querySelector('img'); let s = 1; let x = 0; let y = 0; let drag = null;
  const put = () => { im.style.transform = `translate(${x}px, ${y}px) scale(${s})`; };
  ov.querySelector('[data-x]').onclick = () => ov.remove();
  ov.addEventListener('keydown', (k) => { if (k.key === 'Escape') ov.remove(); });
  im.addEventListener('wheel', (w) => { w.preventDefault(); s = Math.min(6, Math.max(1, s * (w.deltaY < 0 ? 1.15 : 0.87))); if (s === 1) { x = 0; y = 0; } put(); }, { passive: false });
  im.addEventListener('dblclick', (d) => { if (s > 1) { s = 1; x = 0; y = 0; } else { s = 2.5; const r = im.getBoundingClientRect(); x = (r.width / 2 - (d.clientX - r.left)) * 1.5; y = (r.height / 2 - (d.clientY - r.top)) * 1.5; } put(); });
  im.addEventListener('pointerdown', (p) => { drag = { px: p.clientX, py: p.clientY, x, y }; im.setPointerCapture(p.pointerId); });
  im.addEventListener('pointermove', (p) => { if (!drag || s === 1) return; x = drag.x + p.clientX - drag.px; y = drag.y + p.clientY - drag.py; put(); });
  im.addEventListener('pointerup', () => { drag = null; });
});
// ---------- 0.7.1: the background glows while a reply is being made (off with reduced motion) ----------
(() => {
  const g = document.createElement('div'); g.id = 'glow'; g.innerHTML = '<i></i><i></i><i></i>'; document.body.prepend(g);
  setInterval(() => { g.classList.toggle('on', S.streams && S.streams.size > 0); }, 500);
})();
