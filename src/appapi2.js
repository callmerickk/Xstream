// Xcoder AI app API, part 2 (owner only, mounted after appapi.js which adds the owner check on /api/app):
//  - models per mode (chat / code / image / video), best first
//  - image generation with ordered fallback (Gemini key → OpenRouter → FreeLLMAPI → free FLUX), video via Gemini Veo (async)
//  - resumable chunked uploads of any file type, no size limit (8 MB pieces), and file text for the chat
//  - chat history sync (so chats survive a reinstall)
//  - a Gemini key for live voice (from the hub's own Gemini accounts)

import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import express from 'express';
import { execFileSync } from 'node:child_process';

import { all, get, run, db, logEvent, DATA_DIR } from './db.js';
import { decrypt } from './secrets.js';
import { rankedModels } from './appapi.js';

const FILES = path.join(DATA_DIR, 'app-files');
const MEDIA = path.join(DATA_DIR, 'app-media');
fs.mkdirSync(FILES, { recursive: true });
fs.mkdirSync(MEDIA, { recursive: true });

db.exec(`CREATE TABLE IF NOT EXISTS app_chats (id TEXT PRIMARY KEY, title TEXT, pinned INTEGER DEFAULT 0, archived INTEGER DEFAULT 0,
  updated_at INTEGER NOT NULL, body TEXT)`);
db.exec(`CREATE TABLE IF NOT EXISTS app_jobs (id TEXT PRIMARY KEY, kind TEXT, status TEXT, model TEXT, file TEXT, error TEXT, op TEXT, key_id INTEGER, at INTEGER)`);

const safeId = (s) => String(s || '').replace(/[^A-Za-z0-9_-]/g, '').slice(0, 64);
const safeName = (s) => (path.basename(String(s || 'file')).replace(/[^\w.\- ()]/g, '_').slice(0, 120) || 'file');

function keysOf(provider) {
  return all("SELECT * FROM accounts WHERE provider = ? AND status NOT IN ('disabled','needs_check') ORDER BY uses_today ASC, id ASC", provider)
    .map((a) => { try { return { id: a.id, key: decrypt(a.secret_enc) }; } catch { return null; } })
    .filter((k) => k && k.key);
}

// ---------- models per mode ----------
const CODE_BOOST = [[/codex|coder|devstral/i, 6], [/sonnet|opus|claude/i, 4], [/deepseek/i, 3], [/gpt-5/i, 2]];
export function modeModels(mode, { listAll = false } = {}) {
  if (mode === 'image') {
    const out = [];
    if (keysOf('gemini').length) out.push({ id: 'img:gemini', name: 'Gemini 2.5 Flash Image', providerLabel: 'Google key', strength: 95, health: 'ok' });
    if (keysOf('openrouter').length || process.env.OPENROUTER_KEY) out.push({ id: 'img:openrouter', name: 'Gemini Flash Image', providerLabel: 'OpenRouter', strength: 90, health: 'ok' });
    // 0.6.5: every working OpenRouter model that can draw (output modality "image"); paid ones last, marked.
    for (const m of rankedModels({ listAll }).filter((x) => x.provider === 'openrouter' && String(x.outMod || '').includes('image'))) {
      out.push({ id: `img:or:${m.model}`, name: m.name, providerLabel: 'OpenRouter', strength: m.strength, health: m.health, paid: m.paid });
    }
    out.push({ id: 'img:freellm', name: 'FLUX / SD', providerLabel: 'FreeLLMAPI', strength: 80, health: 'untested' });
    out.push({ id: 'img:flux', name: 'FLUX (free)', providerLabel: 'Pollinations', strength: 70, health: 'ok' });
    return out;
  }
  if (mode === 'video') {
    return keysOf('gemini').length
      ? [{ id: 'vid:veo3', name: 'Veo 3 Fast', providerLabel: 'Google key', strength: 95, health: 'untested' },
         { id: 'vid:veo2', name: 'Veo 2', providerLabel: 'Google key', strength: 85, health: 'untested' }]
      : [];
  }
  const ranked = rankedModels({ listAll });
  const text = ranked.filter((m) => String(m.outMod || 'text').includes('text'));
  if (mode !== 'code') return text;
  const boost = (m) => CODE_BOOST.reduce((s, [re, b]) => s + (re.test(m.model) ? b : 0), 0);
  return text.map((m) => ({ ...m, strength: m.strength + boost(m) }))
    .sort((a, b) => a.paid - b.paid || (b.health === 'ok') - (a.health === 'ok') || b.strength - a.strength || (a.ms || 9e9) - (b.ms || 9e9));
}

// ---------- image ----------
async function imgGemini(prompt) {
  for (const k of keysOf('gemini')) {
    for (const model of ['gemini-2.5-flash-image', 'gemini-2.5-flash-image-preview', 'gemini-2.0-flash-preview-image-generation']) {
      const r = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent?key=${encodeURIComponent(k.key)}`, {
        method: 'POST', headers: { 'content-type': 'application/json' }, signal: AbortSignal.timeout(120_000),
        body: JSON.stringify({ contents: [{ parts: [{ text: prompt }] }], generationConfig: { responseModalities: ['TEXT', 'IMAGE'] } }),
      }).catch((e) => ({ ok: false, status: 0, text: async () => String(e) }));
      if (!r.ok) { if (r.status === 404 || r.status === 400) continue; break; }
      const j = await r.json();
      const part = (j.candidates?.[0]?.content?.parts || []).find((p) => p.inlineData?.data);
      if (part) return { b64: part.inlineData.data, mime: part.inlineData.mimeType || 'image/png', model: 'Gemini 2.5 Flash Image' };
    }
  }
  throw new Error('gemini image: no key worked');
}
async function imgOpenRouter(prompt) {
  const keys = keysOf('openrouter').map((k) => k.key);
  if (process.env.OPENROUTER_KEY) keys.push(process.env.OPENROUTER_KEY);
  for (const key of keys) {
    for (const model of ['google/gemini-2.5-flash-image-preview:free', 'google/gemini-2.5-flash-image']) {
      const r = await fetch('https://openrouter.ai/api/v1/chat/completions', {
        method: 'POST', signal: AbortSignal.timeout(120_000),
        headers: { 'content-type': 'application/json', authorization: `Bearer ${key}`, 'HTTP-Referer': 'https://github.com/xcoder-hub', 'X-Title': 'xcoder hub' },
        body: JSON.stringify({ model, modalities: ['image', 'text'], messages: [{ role: 'user', content: prompt }] }),
      }).catch(() => null);
      if (!r?.ok) continue;
      const j = await r.json();
      const url = j.choices?.[0]?.message?.images?.[0]?.image_url?.url;
      if (url?.startsWith('data:')) return { b64: url.split(',')[1], mime: url.slice(5, url.indexOf(';')), model: 'Gemini Flash Image (OpenRouter)' };
      if (url) return { url, model: 'Gemini Flash Image (OpenRouter)' };
    }
  }
  throw new Error('openrouter image: none worked');
}
async function imgFreeLlm(prompt) {
  const base = process.env.FREELLMAPI_BASE || 'http://127.0.0.1:3001/v1';
  const r = await fetch(`${base}/images/generations`, {
    method: 'POST', signal: AbortSignal.timeout(90_000),
    headers: { 'content-type': 'application/json', ...(process.env.FREELLMAPI_KEY ? { authorization: `Bearer ${process.env.FREELLMAPI_KEY}` } : {}) },
    body: JSON.stringify({ prompt, n: 1, size: '1024x1024', response_format: 'b64_json' }),
  }).catch(() => null);
  if (!r?.ok) throw new Error('freellmapi image: unavailable');
  const j = await r.json();
  const d = j.data?.[0];
  if (d?.b64_json) return { b64: d.b64_json, mime: 'image/png', model: 'FLUX / SD (FreeLLMAPI)' };
  if (d?.url) return { url: d.url, model: 'FLUX / SD (FreeLLMAPI)' };
  throw new Error('freellmapi image: empty');
}
async function imgFlux(prompt) {
  const url = `https://image.pollinations.ai/prompt/${encodeURIComponent(prompt.slice(0, 900))}?width=1024&height=1024&nologo=true&model=flux&seed=${Math.floor(Math.random() * 1e6)}`;
  const r = await fetch(url, { signal: AbortSignal.timeout(120_000) });
  if (!r.ok) throw new Error(`flux ${r.status}`);
  const buf = Buffer.from(await r.arrayBuffer());
  return { b64: buf.toString('base64'), mime: r.headers.get('content-type') || 'image/jpeg', model: 'FLUX (free)' };
}
async function imgOpenRouterModel(prompt, model) {
  const keys = keysOf('openrouter').map((k) => k.key);
  for (const key of keys) {
    const r = await fetch('https://openrouter.ai/api/v1/chat/completions', {
      method: 'POST', signal: AbortSignal.timeout(120_000),
      headers: { 'content-type': 'application/json', authorization: `Bearer ${key}`, 'HTTP-Referer': 'https://github.com/xcoder-hub', 'X-Title': 'xcoder hub' },
      body: JSON.stringify({ model, modalities: ['image', 'text'], max_tokens: 1500, messages: [{ role: 'user', content: prompt }] }),
    }).catch(() => null);
    if (!r?.ok) continue;
    const j = await r.json();
    const url = j.choices?.[0]?.message?.images?.[0]?.image_url?.url;
    if (url?.startsWith('data:')) return { b64: url.split(',')[1], mime: url.slice(5, url.indexOf(';')), model: `${model} (OpenRouter)` };
    if (url) return { url, model: `${model} (OpenRouter)` };
  }
  throw new Error(`openrouter image ${model}: none worked`);
}
const IMG_BASE = { 'img:gemini': imgGemini, 'img:openrouter': imgOpenRouter, 'img:freellm': imgFreeLlm, 'img:flux': imgFlux };
const IMG = new Proxy(IMG_BASE, { get: (t, k) => t[k] || (String(k).startsWith('img:or:') ? (prompt) => imgOpenRouterModel(prompt, String(k).slice(7)) : undefined) });

function saveMedia(out, ext) {
  const id = crypto.randomBytes(9).toString('hex') + ext;
  if (out.b64) fs.writeFileSync(path.join(MEDIA, id), Buffer.from(out.b64, 'base64'));
  return id;
}

// ---------- video (Gemini Veo, long-running) ----------
async function veoStart(prompt, model) {
  for (const k of keysOf('gemini')) {
    const r = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${model}:predictLongRunning`, {
      method: 'POST', headers: { 'content-type': 'application/json', 'x-goog-api-key': k.key }, signal: AbortSignal.timeout(60_000),
      body: JSON.stringify({ instances: [{ prompt }], parameters: { aspectRatio: '16:9' } }),
    }).catch(() => null);
    if (!r) continue;
    const j = await r.json().catch(() => ({}));
    if (r.ok && j.name) return { op: j.name, keyId: k.id };
    logEvent('warn', `app video: ${model} ${r.status} ${String(j.error?.message || '').slice(0, 120)}`);
  }
  return null;
}

export function mountAppApi2(app) {
  // models for a mode (chat stays on /api/app/models without ?mode for the 0.1.x app)
  app.get('/api/app/models2', (req, res) => res.json({ mode: String(req.query.mode || 'chat'), models: modeModels(String(req.query.mode || 'chat'), { listAll: true }) }));

  app.post('/api/app/image', async (req, res) => {
    const prompt = String(req.body?.prompt || '').trim().slice(0, 4000);
    if (!prompt) { res.status(400).json({ error: 'no prompt' }); return; }
    let order = modeModels('image');
    const want = String(req.body?.modelId || '');
    if (want) { const i = order.findIndex((m) => m.id === want); if (i > 0) order = [order[i], ...order.slice(0, i), ...order.slice(i + 1)]; }
    const notes = []; let prev = null;
    for (const m of order) {
      try {
        const out = await IMG[m.id](prompt);
        if (prev) notes.push(`${prev} wasn't available — made with ${out.model}`);
        let file = null;
        if (out.b64) file = saveMedia(out, out.mime?.includes('png') ? '.png' : '.jpg');
        else if (out.url) {
          const r = await fetch(out.url, { signal: AbortSignal.timeout(60_000) });
          file = saveMedia({ b64: Buffer.from(await r.arrayBuffer()).toString('base64') }, '.png');
        }
        run('INSERT INTO app_requests (at, provider, model, ok, ms) VALUES (?, ?, ?, 1, 0)', Date.now(), 'image', out.model);
        res.json({ ok: true, model: out.model, file, notes });
        return;
      } catch (err) {
        logEvent('warn', `app image: ${m.id} ${String(err?.message || err).slice(0, 120)} → next`);
        prev = m.name;
      }
    }
    res.status(502).json({ error: 'No image model answered. Try again in a minute.' });
  });

  app.post('/api/app/video', async (req, res) => {
    const prompt = String(req.body?.prompt || '').trim().slice(0, 2000);
    if (!prompt) { res.status(400).json({ error: 'no prompt' }); return; }
    const models = String(req.body?.modelId || '') === 'vid:veo2' ? ['veo-2.0-generate-001'] : ['veo-3.0-fast-generate-001', 'veo-3.0-generate-001', 'veo-2.0-generate-001'];
    for (const model of models) {
      const s = await veoStart(prompt, model);
      if (!s) continue;
      const id = crypto.randomBytes(8).toString('hex');
      run('INSERT INTO app_jobs (id, kind, status, model, op, key_id, at) VALUES (?, ?, ?, ?, ?, ?, ?)', id, 'video', 'running', model, s.op, s.keyId, Date.now());
      res.json({ ok: true, job: id, model });
      return;
    }
    res.status(502).json({ error: keysOf('gemini').length ? 'Video needs a Google key with Veo access (Veo is not on the free tier).' : 'Add a Google (Gemini) key to make videos.' });
  });

  app.get('/api/app/video/:id', async (req, res) => {
    const j = get('SELECT * FROM app_jobs WHERE id = ?', safeId(req.params.id));
    if (!j) { res.status(404).json({ error: 'not found' }); return; }
    if (j.status !== 'running') { res.json({ status: j.status, file: j.file, error: j.error, model: j.model }); return; }
    const acc = get('SELECT secret_enc FROM accounts WHERE id = ?', j.key_id);
    let key = ''; try { key = decrypt(acc.secret_enc); } catch { /* key gone */ }
    const r = await fetch(`https://generativelanguage.googleapis.com/v1beta/${j.op}`, { headers: { 'x-goog-api-key': key }, signal: AbortSignal.timeout(30_000) }).catch(() => null);
    const o = r ? await r.json().catch(() => ({})) : {};
    if (!o.done) { res.json({ status: 'running', model: j.model }); return; }
    const uri = o.response?.generateVideoResponse?.generatedSamples?.[0]?.video?.uri;
    if (!uri) { run('UPDATE app_jobs SET status = ?, error = ? WHERE id = ?', 'failed', String(o.error?.message || 'no video'), j.id); res.json({ status: 'failed', error: o.error?.message || 'no video' }); return; }
    const v = await fetch(uri, { headers: { 'x-goog-api-key': key }, redirect: 'follow', signal: AbortSignal.timeout(120_000) });
    const file = crypto.randomBytes(9).toString('hex') + '.mp4';
    fs.writeFileSync(path.join(MEDIA, file), Buffer.from(await v.arrayBuffer()));
    run('UPDATE app_jobs SET status = ?, file = ? WHERE id = ?', 'done', file, j.id);
    res.json({ status: 'done', file, model: j.model });
  });

  app.get('/api/app/media/:file', (req, res) => {
    const f = path.join(MEDIA, path.basename(req.params.file));
    if (!fs.existsSync(f)) { res.status(404).end(); return; }
    res.sendFile(f);
  });

  // ---------- uploads: any file, any size, 8 MB pieces, resumable ----------
  app.get('/api/app/upload/:id', (req, res) => {
    const dir = path.join(FILES, safeId(req.params.id));
    const meta = (() => { try { return JSON.parse(fs.readFileSync(path.join(dir, 'meta.json'), 'utf8')); } catch { return null; } })();
    if (!meta) { res.json({ received: 0 }); return; }
    const size = fs.existsSync(path.join(dir, meta.name)) ? fs.statSync(path.join(dir, meta.name)).size : 0;
    res.json({ received: size, total: meta.total, name: meta.name });
  });
  app.post('/api/app/upload', express.raw({ type: '*/*', limit: '9mb' }), (req, res) => {
    const id = safeId(req.query.id); const name = safeName(req.query.name);
    const offset = Number(req.query.offset || 0); const total = Number(req.query.total || 0);
    if (!id || !Buffer.isBuffer(req.body)) { res.status(400).json({ error: 'bad upload' }); return; }
    const dir = path.join(FILES, id); fs.mkdirSync(dir, { recursive: true });
    const file = path.join(dir, name);
    const have = fs.existsSync(file) ? fs.statSync(file).size : 0;
    if (offset !== have) { res.status(409).json({ error: 'offset', received: have }); return; }
    fs.appendFileSync(file, req.body);
    fs.writeFileSync(path.join(dir, 'meta.json'), JSON.stringify({ name, total, mime: String(req.query.mime || ''), at: Date.now() }));
    const received = have + req.body.length;
    if (received >= total) logEvent('info', `app upload: ${name} (${received} bytes)`);
    res.json({ received, done: received >= total });
  });

  // ---------- chats ----------
  app.get('/api/app/chats', (req, res) => {
    res.json({ chats: all('SELECT id, title, pinned, archived, updated_at FROM app_chats ORDER BY pinned DESC, updated_at DESC LIMIT 500') });
  });
  app.get('/api/app/chats/:id', (req, res) => {
    const c = get('SELECT * FROM app_chats WHERE id = ?', safeId(req.params.id));
    if (!c) { res.status(404).json({ error: 'not found' }); return; }
    res.json({ ...c, body: c.body ? JSON.parse(c.body) : [] });
  });
  app.post('/api/app/chats', (req, res) => {
    const c = req.body || {};
    const id = safeId(c.id); if (!id) { res.status(400).json({ error: 'no id' }); return; }
    const body = JSON.stringify(Array.isArray(c.body) ? c.body : []).slice(0, 900_000);
    run(`INSERT INTO app_chats (id, title, pinned, archived, updated_at, body) VALUES (?, ?, ?, ?, ?, ?)
      ON CONFLICT(id) DO UPDATE SET title = excluded.title, pinned = excluded.pinned, archived = excluded.archived, updated_at = excluded.updated_at, body = excluded.body`,
    id, String(c.title || 'New chat').slice(0, 200), c.pinned ? 1 : 0, c.archived ? 1 : 0, Number(c.updated_at) || Date.now(), body);
    res.json({ ok: true });
  });
  app.delete('/api/app/chats/:id', (req, res) => { run('DELETE FROM app_chats WHERE id = ?', safeId(req.params.id)); res.json({ ok: true }); });

  // ---------- voice: a Gemini key from the hub (owner only) ----------
  app.get('/api/app/voicekey', (req, res) => {
    const k = keysOf('gemini')[0];
    res.json({ key: k ? k.key : '' });
  });
}

/** Text of uploaded files for the model (text/code directly, PDFs via pdftotext; others are named only). */
export function filesText(ids) {
  const parts = [];
  for (const raw of (Array.isArray(ids) ? ids : []).slice(0, 10)) {
    const dir = path.join(FILES, safeId(raw));
    let meta; try { meta = JSON.parse(fs.readFileSync(path.join(dir, 'meta.json'), 'utf8')); } catch { continue; }
    const f = path.join(dir, meta.name);
    if (!fs.existsSync(f)) continue;
    const size = fs.statSync(f).size;
    let text = '';
    try {
      if (/\.pdf$/i.test(meta.name)) text = execFileSync('pdftotext', ['-layout', f, '-'], { encoding: 'utf8', maxBuffer: 64 << 20, timeout: 60_000 });
      else {
        const buf = fs.readFileSync(f).subarray(0, 400_000);
        const s = buf.toString('utf8');
        if (!s.includes('\u0000') && (s.match(/�/g) || []).length < s.length / 50) text = s;
      }
    } catch { text = ''; }
    parts.push(text
      ? `File: ${meta.name} (${size} bytes)\n\`\`\`\n${text.slice(0, 120_000)}\n\`\`\``
      : `File: ${meta.name} (${size} bytes, ${meta.mime || 'binary'}) — saved on the server at app-files/${safeId(raw)}/${meta.name}`);
  }
  return parts.join('\n\n');
}
