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
import { mediaModels, mediaPlan, genImage, imageBytes, startVideo, pollOrVideo, noteUse } from './media.js';

const FILES = path.join(DATA_DIR, 'app-files');
const MEDIA = path.join(DATA_DIR, 'app-media');
fs.mkdirSync(FILES, { recursive: true });
fs.mkdirSync(MEDIA, { recursive: true });

db.exec(`CREATE TABLE IF NOT EXISTS app_chats (id TEXT PRIMARY KEY, title TEXT, pinned INTEGER DEFAULT 0, archived INTEGER DEFAULT 0,
  updated_at INTEGER NOT NULL, body TEXT)`);
try { db.exec('ALTER TABLE app_chats ADD COLUMN work INTEGER DEFAULT 0'); } catch { /* there */ }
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
  // 0.6.9: image and video models from every account, green only (a real generation passed on at least one key).
  if (mode === 'image') return mediaModels('image');
  if (mode === 'video') return mediaModels('video');
  const ranked = rankedModels({ listAll });
  const text = ranked.filter((m) => String(m.outMod || 'text').includes('text'));
  if (mode !== 'code') return text;
  const boost = (m) => CODE_BOOST.reduce((s, [re, b]) => s + (re.test(m.model) ? b : 0), 0);
  return text.map((m) => ({ ...m, strength: m.strength + boost(m) }))
    .sort((a, b) => a.paid - b.paid || (b.health === 'ok') - (a.health === 'ok') || b.strength - a.strength || (a.ms || 9e9) - (b.ms || 9e9));
}

// ---------- image ----------
// 0.6.9: image / video generation lives in media.js (every account, real tests, green first).

export function mountAppApi2(app) {
  // models for a mode (chat stays on /api/app/models without ?mode for the 0.1.x app)
  app.get('/api/app/models2', (req, res) => res.json({ mode: String(req.query.mode || 'chat'), models: modeModels(String(req.query.mode || 'chat'), { listAll: true }) }));

  app.post('/api/app/image', async (req, res) => {
    const prompt = String(req.body?.prompt || '').trim().slice(0, 4000);
    if (!prompt) { res.status(400).json({ error: 'no prompt' }); return; }
    // 0.6.9: the picked model first, then the other green ones, then untested ones (never red), each on its own keys.
    const plan = mediaPlan('image', String(req.body?.modelId || ''));
    const notes = []; let prev = null; let tries = 0;
    for (const step of plan) {
      for (const row of step.rows) {
        if (++tries > 8) break;
        const account = row.account_id ? get('SELECT * FROM accounts WHERE id = ?', row.account_id) : null;
        try {
          const { buf, ext } = await imageBytes(await genImage(row, account, prompt));
          noteUse(row, row.account_id, true);
          const file = crypto.randomBytes(9).toString('hex') + ext;
          fs.writeFileSync(path.join(MEDIA, file), buf);
          const label = `${row.name || row.model}${account ? ` · ${account.alias}` : ''}`;
          if (prev) notes.push(`${prev} didn't work — made with ${row.name || row.model}`);
          run('INSERT INTO app_requests (at, provider, model, ok, ms) VALUES (?, ?, ?, 1, 0)', Date.now(), 'image', row.model);
          logEvent('info', `app image: made with ${row.provider}/${row.model}${account ? ` on ${account.alias}` : ''}`);
          res.json({ ok: true, model: label, file, notes });
          return;
        } catch (err) {
          noteUse(row, row.account_id, false, err);
          logEvent('warn', `app image: ${row.provider}/${row.model}${account ? ` on ${account.alias}` : ''} ${String(err?.message || err).slice(0, 140)} → next`);
          prev = prev || row.name || row.model;
        }
      }
      if (tries > 8) break;
    }
    res.status(502).json({ error: 'No image model answered. Try again in a minute.' });
  });

  app.post('/api/app/video', async (req, res) => {
    const prompt = String(req.body?.prompt || '').trim().slice(0, 2000);
    if (!prompt) { res.status(400).json({ error: 'no prompt' }); return; }
    // 0.6.9: every video model found (Gemini Veo per key, OpenRouter video models), the picked one first.
    let tries = 0;
    for (const step of mediaPlan('video', String(req.body?.modelId || ''))) {
      for (const row of step.rows) {
        if (++tries > 6) break;
        const account = row.account_id ? get('SELECT * FROM accounts WHERE id = ?', row.account_id) : null;
        try {
          const s = await startVideo(row, account, prompt);
          noteUse(row, row.account_id, true);
          const id = crypto.randomBytes(8).toString('hex');
          run('INSERT INTO app_jobs (id, kind, status, model, op, key_id, at) VALUES (?, ?, ?, ?, ?, ?, ?)', id, 'video', 'running', row.model, s.op, row.account_id, Date.now());
          res.json({ ok: true, job: id, model: `${row.name || row.model}${account ? ` · ${account.alias}` : ''}` });
          return;
        } catch (err) {
          noteUse(row, row.account_id, false, err);
          logEvent('warn', `app video: ${row.provider}/${row.model}${account ? ` on ${account.alias}` : ''} ${String(err?.message || err).slice(0, 140)} → next`);
        }
      }
      if (tries > 6) break;
    }
    res.status(502).json({ error: 'No video model accepted the job (video needs a key with video access or credit).' });
  });

  app.get('/api/app/video/:id', async (req, res) => {
    const j = get('SELECT * FROM app_jobs WHERE id = ?', safeId(req.params.id));
    if (!j) { res.status(404).json({ error: 'not found' }); return; }
    if (j.status !== 'running') { res.json({ status: j.status, file: j.file, error: j.error, model: j.model }); return; }
    if (String(j.op || '').startsWith('or:')) {
      // 0.6.9: OpenRouter video job
      const p = await pollOrVideo(j.op, get('SELECT * FROM accounts WHERE id = ?', j.key_id)).catch((e) => ({ done: false, error: e.message }));
      if (!p.done) { res.json({ status: 'running', model: j.model }); return; }
      if (p.error || !p.buf) { run('UPDATE app_jobs SET status = ?, error = ? WHERE id = ?', 'failed', String(p.error || 'no video'), j.id); res.json({ status: 'failed', error: p.error || 'no video' }); return; }
      const f = crypto.randomBytes(9).toString('hex') + '.mp4';
      fs.writeFileSync(path.join(MEDIA, f), p.buf);
      run('UPDATE app_jobs SET status = ?, file = ? WHERE id = ?', 'done', f, j.id);
      res.json({ status: 'done', file: f, model: j.model }); return;
    }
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
    res.json({ chats: all('SELECT id, title, pinned, archived, updated_at, COALESCE(work, 0) AS work FROM app_chats ORDER BY pinned DESC, updated_at DESC LIMIT 500') });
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
    // 0.7.1: each chat keeps its mode (Casual / Work); a chat saved without the flag keeps the one it has.
    run(`INSERT INTO app_chats (id, title, pinned, archived, updated_at, body, work) VALUES (?, ?, ?, ?, ?, ?, ?)
      ON CONFLICT(id) DO UPDATE SET title = excluded.title, pinned = excluded.pinned, archived = excluded.archived, updated_at = excluded.updated_at, body = excluded.body,
        work = CASE WHEN ? IS NULL THEN app_chats.work ELSE excluded.work END`,
    id, String(c.title || 'New chat').slice(0, 200), c.pinned ? 1 : 0, c.archived ? 1 : 0, Number(c.updated_at) || Date.now(), body, c.work ? 1 : 0, c.work == null ? null : 1);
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
