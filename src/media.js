// Image and video models from every account (Xcoder AI 0.6.9).
//  - discovery: OpenRouter models whose output modalities include image / video (chat-completions image models, the
//    Images API and the Videos API), Gemini key models (gemini-*-image via generateContent, imagen via predict, veo via
//    predictLongRunning), image models of OpenAI-compatible accounts (OmniRouter, custom hosts) via /images/generations,
//    plus the free fallbacks (FreeLLMAPI images, FLUX on Pollinations).
//  - tests are REAL generations: an image test asks for a small red circle and checks that image bytes came back; a
//    video test checks that the model accepts the job (start). Same three states as text: ok (green), limited
//    (yellow: credit / quota), fail (red). Free OpenRouter results count for every key; everything else is per key, and
//    a paid or video model stops testing at the first key that passes (no needless spend).
//  - generation tries green models first (the picked one first), on keys where they passed, then falls back.

import { all, get, run, db, logEvent } from './db.js';
import { decrypt } from './secrets.js';
import { parseKaggleSecret } from './providers/kaggle.js';
import { parseCustom } from './providers/index.js';

db.exec(`CREATE TABLE IF NOT EXISTS app_media_models (account_id INTEGER NOT NULL, kind TEXT NOT NULL, model TEXT NOT NULL,
  provider TEXT, via TEXT, name TEXT, free INTEGER DEFAULT 0, out_text INTEGER DEFAULT 0, status TEXT DEFAULT 'untested', reason TEXT,
  last_test INTEGER, ms INTEGER, seen_at INTEGER, PRIMARY KEY (account_id, kind, model))`);

const OR = 'https://openrouter.ai/api/v1';
const GEM = 'https://generativelanguage.googleapis.com/v1beta';
const OR_HEADERS = { 'HTTP-Referer': 'https://github.com/xcoder-hub', 'X-Title': 'xcoder hub' };
const IMG_RE = /(^|[\/\-_.])(image|imagen|flux|sdxl|sd-?3|stable-?diffusion|dall-?e|gpt-image|seedream|recraft|ideogram|hidream|playground|kolors|cogview|qwen-image|nano-banana)/i;
const TEST_PROMPT = 'A simple flat red circle in the middle of a plain white background.';
const PROVIDER_LABEL = { openrouter: 'OpenRouter', gemini: 'Google key', kaggle: 'OmniRouter', custom: 'Custom host', freellmapi: 'FreeLLMAPI', pollinations: 'Pollinations' };

const secretOf = (a) => { try { return a?.secret_enc ? decrypt(a.secret_enc) : null; } catch { return null; } };
const accountsOf = (provider) => all("SELECT * FROM accounts WHERE provider = ? AND status NOT IN ('disabled','needs_check') ORDER BY uses_today ASC, id ASC", provider);
const nice = (model) => String(model).split('|').pop().split('/').pop().replace(/:free$/, ' (free)').replace(/[-_]/g, ' ');

function upsert(accountId, kind, model, f) {
  run(`INSERT INTO app_media_models (account_id, kind, model, provider, via, name, free, out_text, seen_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(account_id, kind, model) DO UPDATE SET provider = excluded.provider, via = excluded.via, name = excluded.name, free = excluded.free,
      out_text = excluded.out_text, seen_at = excluded.seen_at`,
  accountId, kind, model, f.provider, f.via, f.name || nice(model), f.free ? 1 : 0, f.outText ? 1 : 0, Date.now());
}

async function getJson(url, headers = {}) {
  const r = await fetch(url, { headers, signal: AbortSignal.timeout(30_000) });
  if (!r.ok) throw new Error(`${r.status} from ${url.split('?')[0]}`);
  return r.json();
}

// ---------- discovery ----------
export async function discoverMedia() {
  const found = { image: 0, video: 0 };
  // OpenRouter: one catalogue, rows for every key (availability of non-free models is per key).
  const orAccs = accountsOf('openrouter');
  if (orAccs.length) {
    const auth = { authorization: `Bearer ${secretOf(orAccs[0])}` };
    const entries = new Map();   // `${kind}|${id}` -> fields
    try {
      for (const m of (await getJson(`${OR}/models`, auth)).data || []) {
        const out = m.architecture?.output_modalities || [];
        const free = /:free$/.test(m.id) || (Number(m.pricing?.prompt) === 0 && Number(m.pricing?.completion) === 0 && !(Number(m.pricing?.image) > 0));
        if (out.includes('image')) entries.set(`image|${m.id}`, { kind: 'image', id: m.id, via: 'or-chat', free, outText: out.includes('text'), name: m.name });
        if (out.includes('video')) entries.set(`video|${m.id}`, { kind: 'video', id: m.id, via: 'or-video', free, name: m.name });
      }
    } catch (e) { logEvent('warn', `media: OpenRouter models ${String(e.message).slice(0, 100)}`); }
    // Models served only by the Images API / Videos API.
    try {
      for (const m of (await getJson(`${OR}/images/models`, auth)).data || []) {
        const k = `image|${m.id}`;
        if (!entries.has(k)) entries.set(k, { kind: 'image', id: m.id, via: 'or-images', free: false, name: m.name });
      }
    } catch { /* older API */ }
    try {
      for (const m of (await getJson(`${OR}/videos/models`, auth)).data || []) entries.set(`video|${m.id}`, { kind: 'video', id: m.id, via: 'or-video', free: false, name: m.name });
    } catch { /* no video API on this key */ }
    for (const a of orAccs) for (const e of entries.values()) upsert(a.id, e.kind, e.id, { provider: 'openrouter', via: e.via, name: e.name, free: e.free, outText: e.outText });
    for (const e of entries.values()) found[e.kind] += 1;
  }
  // Gemini keys: each key lists its own models.
  for (const a of accountsOf('gemini')) {
    const key = secretOf(a); if (!key) continue;
    try {
      const j = await getJson(`${GEM}/models?pageSize=1000&key=${encodeURIComponent(key)}`);
      for (const m of j.models || []) {
        const id = String(m.name || '').replace(/^models\//, ''); const how = m.supportedGenerationMethods || [];
        if (/veo/i.test(id) && how.includes('predictLongRunning')) { upsert(a.id, 'video', id, { provider: 'gemini', via: 'gem-veo', name: m.displayName, free: false }); found.video += 1; }
        else if (/imagen/i.test(id) && how.includes('predict')) { upsert(a.id, 'image', id, { provider: 'gemini', via: 'gem-imagen', name: m.displayName, free: false }); found.image += 1; }
        else if (/image/i.test(id) && how.includes('generateContent')) { upsert(a.id, 'image', id, { provider: 'gemini', via: 'gem-content', name: m.displayName, free: true }); found.image += 1; }
      }
    } catch (e) { logEvent('warn', `media: Gemini models on ${a.alias} ${String(e.message).slice(0, 100)}`); }
  }
  // OpenAI-compatible accounts (OmniRouter, custom hosts): image models by name, generated via /images/generations.
  for (const provider of ['kaggle', 'custom']) {
    for (const a of accountsOf(provider)) {
      const { base, key } = provider === 'kaggle' ? parseKaggleSecret(secretOf(a)) : parseCustom(secretOf(a));
      if (!base) continue;
      try {
        const j = await getJson(`${String(base).replace(/\/+$/, '')}/models`, key ? { authorization: `Bearer ${key}` } : {});
        for (const m of j.data || []) {
          const id = String(m.id || ''); const out = m.architecture?.output_modalities || m.output_modalities || [];
          if (out.includes('image') || m.type === 'image' || IMG_RE.test(id)) { upsert(a.id, 'image', id, { provider, via: 'compat-images', free: true }); found.image += 1; }
        }
      } catch (e) { logEvent('warn', `media: ${provider} models on ${a.alias} ${String(e.message).slice(0, 100)}`); }
    }
  }
  // Free fallbacks (no account).
  upsert(0, 'image', 'flux', { provider: 'pollinations', via: 'flux', name: 'FLUX (free)', free: true });
  // FreeLLMAPI images with each FreeLLMAPI account's own key (the hub-wide key alone was refused: 401).
  const fl = accountsOf('freellmapi');
  if (fl.length) { run("DELETE FROM app_media_models WHERE account_id = 0 AND model = 'freellmapi-image'"); for (const a of fl) upsert(a.id, 'image', 'freellmapi-image', { provider: 'freellmapi', via: 'freellm', name: 'FLUX / SD (FreeLLMAPI)', free: true }); }
  else upsert(0, 'image', 'freellmapi-image', { provider: 'freellmapi', via: 'freellm', name: 'FLUX / SD (FreeLLMAPI)', free: true });
  run("UPDATE app_media_models SET status = 'untested' WHERE model = 'freellmapi-image' AND status = 'fail' AND reason LIKE '%Invalid API key%'");
  logEvent('info', `media: found ${found.image} image and ${found.video} video model entries`);
  return found;
}

// ---------- generation ----------
function httpError(status, body, where) {
  const e = new Error(`${where}: HTTP ${status} ${String(body).replace(/\s+/g, ' ').slice(0, 200)}`);
  e.status = status; e.body = String(body).slice(0, 1000); return e;
}
async function post(url, body, headers = {}, ms = 120_000) {
  const r = await fetch(url, { method: 'POST', headers: { 'content-type': 'application/json', ...headers }, body: JSON.stringify(body), signal: AbortSignal.timeout(ms) });
  const text = await r.text();
  if (!r.ok) throw httpError(r.status, text, url.replace(/\?.*$/, '').replace(/^https?:\/\//, '').split('/').slice(0, 4).join('/'));
  try { return JSON.parse(text); } catch { throw httpError(r.status, text.slice(0, 200), 'non-JSON reply'); }
}
const fromDataUrl = (url) => ({ b64: url.split(',')[1], mime: url.slice(5, url.indexOf(';')) || 'image/png' });

/** One image from one model on one account. Returns { b64, mime } or { url }. */
export async function genImage(row, account, prompt, { small = false } = {}) {
  const secret = secretOf(account);
  switch (row.via) {
    case 'or-chat': {
      const j = await post(`${OR}/chat/completions`, { model: row.model, modalities: row.out_text ? ['image', 'text'] : ['image'], max_tokens: 1500,
        messages: [{ role: 'user', content: prompt }], ...(small ? { image_config: { aspect_ratio: '1:1' } } : {}) }, { authorization: `Bearer ${secret}`, ...OR_HEADERS });
      const url = j.choices?.[0]?.message?.images?.[0]?.image_url?.url;
      if (!url) throw httpError(200, `no image in the answer: ${String(j.choices?.[0]?.message?.content || JSON.stringify(j.error || {})).slice(0, 150)}`, 'openrouter');
      return url.startsWith('data:') ? fromDataUrl(url) : { url };
    }
    case 'or-images': {
      const j = await post(`${OR}/images`, { model: row.model, prompt, response_format: 'b64_json', n: 1, ...(small ? { aspect_ratio: '1:1' } : {}) }, { authorization: `Bearer ${secret}`, ...OR_HEADERS });
      const d = j.data?.[0];
      if (d?.b64_json) return { b64: d.b64_json, mime: d.media_type || 'image/png' };
      if (d?.url) return d.url.startsWith('data:') ? fromDataUrl(d.url) : { url: d.url };
      throw httpError(200, 'no image in the answer', 'openrouter images');
    }
    case 'gem-content': {
      const j = await post(`${GEM}/models/${row.model}:generateContent`, { contents: [{ parts: [{ text: prompt }] }], generationConfig: { responseModalities: ['TEXT', 'IMAGE'] } }, { 'x-goog-api-key': secret });
      const part = (j.candidates?.[0]?.content?.parts || []).find((p) => p.inlineData?.data);
      if (!part) throw httpError(200, 'no image in the answer', 'gemini');
      return { b64: part.inlineData.data, mime: part.inlineData.mimeType || 'image/png' };
    }
    case 'gem-imagen': {
      const j = await post(`${GEM}/models/${row.model}:predict`, { instances: [{ prompt }], parameters: { sampleCount: 1 } }, { 'x-goog-api-key': secret });
      const p = j.predictions?.[0];
      if (!p?.bytesBase64Encoded) throw httpError(200, 'no image in the answer', 'imagen');
      return { b64: p.bytesBase64Encoded, mime: p.mimeType || 'image/png' };
    }
    case 'compat-images': {
      const { base, key } = row.provider === 'kaggle' ? parseKaggleSecret(secret) : parseCustom(secret);
      const j = await post(`${String(base).replace(/\/+$/, '')}/images/generations`, { model: String(row.model).split('|').pop(), prompt, n: 1, size: small ? '256x256' : '1024x1024', response_format: 'b64_json' },
        key ? { authorization: `Bearer ${key}` } : {});
      const d = j.data?.[0];
      if (d?.b64_json) return { b64: d.b64_json, mime: 'image/png' };
      if (d?.url) return { url: d.url };
      throw httpError(200, 'no image in the answer', row.provider);
    }
    case 'freellm': {
      const base = process.env.FREELLMAPI_BASE || 'http://127.0.0.1:3001/v1';
      const j = await post(`${base}/images/generations`, { prompt, n: 1, size: small ? '256x256' : '1024x1024', response_format: 'b64_json' },
        (secret || process.env.FREELLMAPI_KEY) ? { authorization: `Bearer ${secret || process.env.FREELLMAPI_KEY}` } : {}, 90_000);
      const d = j.data?.[0];
      if (d?.b64_json) return { b64: d.b64_json, mime: 'image/png' };
      if (d?.url) return { url: d.url };
      throw httpError(200, 'no image in the answer', 'freellmapi');
    }
    case 'flux': {
      const px = small ? 256 : 1024;
      const r = await fetch(`https://image.pollinations.ai/prompt/${encodeURIComponent(prompt.slice(0, 900))}?width=${px}&height=${px}&nologo=true&model=flux&seed=${Math.floor(Math.random() * 1e6)}`, { signal: AbortSignal.timeout(120_000) });
      if (!r.ok) throw httpError(r.status, await r.text().catch(() => ''), 'pollinations');
      return { b64: Buffer.from(await r.arrayBuffer()).toString('base64'), mime: r.headers.get('content-type') || 'image/jpeg' };
    }
    default: throw new Error(`no image path for ${row.via}`);
  }
}

/** Real image bytes (PNG / JPEG / WebP / GIF) of a result, fetching a URL when needed. */
export async function imageBytes(out) {
  let buf;
  if (out.b64) buf = Buffer.from(out.b64, 'base64');
  else if (out.url) { const r = await fetch(out.url, { signal: AbortSignal.timeout(60_000) }); if (!r.ok) throw new Error(`image download ${r.status}`); buf = Buffer.from(await r.arrayBuffer()); }
  const h = buf?.subarray(0, 12).toString('hex') || '';
  const kind = h.startsWith('89504e47') ? 'png' : h.startsWith('ffd8') ? 'jpg' : (h.startsWith('52494646') && buf.subarray(8, 12).toString() === 'WEBP') ? 'webp' : h.startsWith('47494638') ? 'gif' : '';
  if (!kind || buf.length < 200) throw new Error('the answer was not an image');
  return { buf, ext: `.${kind}` };
}

/** Start a video on one model/account. Returns { op } (Gemini operation name or `or:<id>`). */
export async function startVideo(row, account, prompt) {
  const secret = secretOf(account);
  if (row.via === 'gem-veo') {
    const j = await post(`${GEM}/models/${row.model}:predictLongRunning`, { instances: [{ prompt }], parameters: { aspectRatio: '16:9' } }, { 'x-goog-api-key': secret }, 60_000);
    if (!j.name) throw httpError(200, 'no operation returned', 'veo');
    return { op: j.name };
  }
  if (row.via === 'or-video') {
    const j = await post(`${OR}/videos`, { model: row.model, prompt }, { authorization: `Bearer ${secret}`, ...OR_HEADERS }, 60_000);
    if (!j.id) throw httpError(200, 'no job id returned', 'openrouter videos');
    return { op: `or:${j.id}` };
  }
  throw new Error(`no video path for ${row.via}`);
}

/** Poll an OpenRouter video job: { done, buf?, error? }. */
export async function pollOrVideo(op, account) {
  const id = op.slice(3); const auth = { authorization: `Bearer ${secretOf(account)}` };
  const j = await getJson(`${OR}/videos/${id}`, auth);
  if (j.status === 'failed') return { done: true, error: String(j.error?.message || j.error || 'failed') };
  if (j.status !== 'completed') return { done: false };
  const r = await fetch(j.unsigned_urls?.[0] || `${OR}/videos/${id}/content?index=0`, { headers: auth, signal: AbortSignal.timeout(180_000) });
  if (!r.ok) return { done: true, error: `download ${r.status}` };
  return { done: true, buf: Buffer.from(await r.arrayBuffer()) };
}

// ---------- states ----------
function verdict(err) {
  const t = `${err?.status || ''} ${err?.body || ''} ${err?.message || ''}`;
  if (err?.status === 402 || /insufficient credits|more credits|can only afford|settings\/credits|billing|payment|quota|RESOURCE_EXHAUSTED|requires a paid|free tier/i.test(t)) return 'limited';
  if (err?.status === 429 || /rate.?limit|too many requests|temporarily/i.test(t)) return 'retry';
  return 'fail';
}
function mark(accountId, kind, model, status, reason, ms = null) {
  run('UPDATE app_media_models SET status = ?, reason = ?, last_test = ?, ms = COALESCE(?, ms) WHERE account_id = ? AND kind = ? AND model = ?',
    status, reason ? String(reason).slice(0, 300) : null, Date.now(), ms, accountId, kind, model);
}
const sharedResult = (row) => row.provider === 'openrouter' && Number(row.free) === 1 && row.kind === 'image';

/** Record the outcome of a real use (generation from the app) so the lists stay honest. */
export function noteUse(row, accountId, ok, err = null) {
  const status = ok ? 'ok' : verdict(err);
  if (status === 'retry') return;
  const reason = ok ? null : String(err?.message || err).slice(0, 300);
  if (sharedResult(row) && (ok || status === 'fail')) run('UPDATE app_media_models SET status = ?, reason = ?, last_test = ? WHERE kind = ? AND model = ? AND provider = ?', status, reason, Date.now(), row.kind, row.model, row.provider);
  else mark(accountId, row.kind, row.model, status, reason);
}

/** Test one model (kind + model id) with a real generation, key by key. */
export async function testMediaModel(kind, model) {
  const rows = all("SELECT * FROM app_media_models WHERE kind = ? AND model = ? ORDER BY (status = 'ok') DESC, account_id ASC", kind, model);
  if (!rows.length) return { status: 'missing' };
  const stopAtFirst = kind === 'video' || !Number(rows[0].free);   // paid / video: no needless spend
  let best = 'fail';
  for (const row of rows) {
    const account = row.account_id ? get("SELECT * FROM accounts WHERE id = ? AND status NOT IN ('disabled','needs_check')", row.account_id) : null;
    if (row.account_id && !account) continue;
    const t0 = Date.now();
    try {
      if (kind === 'image') await imageBytes(await genImage(row, account, TEST_PROMPT, { small: true }));
      else await startVideo(row, account, 'A red ball slowly rolling across a white floor.');
      if (sharedResult(row)) run("UPDATE app_media_models SET status = 'ok', reason = NULL, last_test = ?, ms = ? WHERE kind = ? AND model = ? AND provider = 'openrouter'", Date.now(), Date.now() - t0, kind, model);
      else mark(row.account_id, kind, model, 'ok', kind === 'video' ? 'accepted a video job' : null, Date.now() - t0);
      best = 'ok';
      if (stopAtFirst || sharedResult(row)) break;
    } catch (err) {
      const v = verdict(err);
      if (v === 'retry') { run('UPDATE app_media_models SET reason = ? WHERE account_id = ? AND kind = ? AND model = ?', `waits: ${String(err.message).slice(0, 200)}`, row.account_id, kind, model); continue; }
      mark(row.account_id, kind, model, v, err.message, Date.now() - t0);
      if (v === 'limited' && best === 'fail') best = 'limited';
      if (sharedResult(row) && v === 'fail') { run("UPDATE app_media_models SET status = 'fail', reason = ?, last_test = ? WHERE kind = ? AND model = ? AND provider = 'openrouter'", String(err.message).slice(0, 300), Date.now(), kind, model); break; }
    }
  }
  return { status: best };
}

// ---------- lists ----------
/** Green image / video models for the app's picker: passed on at least one ready key (or a keyless fallback). */
export function mediaModels(kind) {
  const rows = all(`SELECT m.*, a.alias FROM app_media_models m LEFT JOIN accounts a ON a.id = m.account_id
    WHERE m.kind = ? AND m.status = 'ok' AND (m.account_id = 0 OR (a.status NOT IN ('disabled','needs_check') AND COALESCE(a.cooldown_until, 0) < ?))`, kind, Date.now());
  const by = new Map();
  for (const r of rows) {
    const g = by.get(r.model) || { r, keys: [], ms: r.ms };
    if (r.alias) g.keys.push(r.alias);
    g.ms = Math.min(g.ms || 9e9, r.ms || 9e9);
    by.set(r.model, g);
  }
  return [...by.values()].map(({ r, keys, ms }) => ({
    id: `${kind === 'image' ? 'img' : 'vid'}:m:${r.model}`, model: r.model, name: r.name || nice(r.model), provider: r.provider,
    providerLabel: PROVIDER_LABEL[r.provider] || r.provider, strength: r.account_id === 0 ? 40 : Number(r.free) ? 70 : 85, health: 'ok',
    ms: ms < 9e9 ? ms : null, free: Boolean(Number(r.free)), keys: r.provider === 'openrouter' && !Number(r.free) ? keys.sort() : [],
  })).sort((a, b) => b.strength - a.strength || (a.ms || 9e9) - (b.ms || 9e9) || a.name.localeCompare(b.name));
}

/** Everything to try for a generation: green first (picked first), then untested, never red. Each with its accounts. */
export function mediaPlan(kind, pickedId = '') {
  const picked = String(pickedId).replace(/^(img|vid):m:/, '');
  const rows = all("SELECT * FROM app_media_models WHERE kind = ? AND status IN ('ok','untested')", kind);
  const by = new Map();
  for (const r of rows) {
    if (r.account_id && !get("SELECT 1 FROM accounts WHERE id = ? AND status NOT IN ('disabled','needs_check')", r.account_id)) continue;
    const g = by.get(r.model) || { model: r.model, ok: [], untested: [] };
    (r.status === 'ok' ? g.ok : g.untested).push(r);
    by.set(r.model, g);
  }
  const rank = (g) => (g.model === picked ? 0 : g.ok.length ? (g.ok[0].account_id === 0 ? 2 : 1) : 3);
  return [...by.values()].sort((a, b) => rank(a) - rank(b)).map((g) => ({ model: g.model,
    // a model that passed somewhere runs on its passing keys; an untested one gets one try (a paid one only on one key)
    rows: g.ok.length ? g.ok : g.untested.slice(0, 1) }));
}

// ---------- auto-test ----------
let sweeping = false;
async function sweep() {
  if (sweeping) return; sweeping = true;
  try {
    const day = Date.now() - 24 * 3600_000;
    // untested first, then images that failed or were limited more than a day ago (videos are never re-run automatically once green)
    // Likely-useful first: free fallbacks and Google keys, then free OpenRouter, then other accounts; AI Horde (slow
    // volunteer queue behind OmniRouter) last. One queue per provider, run side by side.
    const todo = all(`SELECT kind, model, MIN(provider) AS provider, MIN(CASE WHEN status = 'untested' THEN 0 ELSE 1 END) AS pri,
      MIN(CASE WHEN account_id = 0 THEN 0 WHEN provider = 'gemini' THEN 1 WHEN provider = 'openrouter' AND free = 1 THEN 2
        WHEN provider = 'openrouter' THEN 4 WHEN model LIKE 'aihorde/%' THEN 6 ELSE 3 END) AS src
      FROM app_media_models WHERE status = 'untested' OR (kind = 'image' AND status IN ('fail','limited') AND COALESCE(last_test, 0) < ?)
      GROUP BY kind, model ORDER BY pri ASC, src ASC, kind ASC, model ASC LIMIT 24`, day);
    if (!todo.length) return;
    const counts = { ok: 0, limited: 0, fail: 0 };
    const why = [];
    const queues = new Map();
    for (const t of todo) { const q = queues.get(t.provider) || []; q.push(t); queues.set(t.provider, q); }
    await Promise.all([...queues.values()].map(async (q) => { for (const t of q) {
      const r = await testMediaModel(t.kind, t.model).catch((e) => ({ status: 'fail', error: e.message }));
      counts[r.status] = (counts[r.status] || 0) + 1;
      if (r.status !== 'ok') why.push(`${t.model}: ${String(r.error || get('SELECT reason FROM app_media_models WHERE kind = ? AND model = ? AND reason IS NOT NULL ORDER BY last_test DESC', t.kind, t.model)?.reason || '?').replace(/\s+/g, ' ').slice(0, 90)}`);
    } }));
    if (why.length) logEvent('info', `media auto-test reasons: ${why.slice(0, 6).join(' | ')}`.slice(0, 900));
    logEvent('info', `media auto-test: ${todo.length} model(s) · ${counts.ok} green, ${counts.limited} limited, ${counts.fail} failing · now ${mediaModels('image').length} image / ${mediaModels('video').length} video green: ${[...mediaModels('image'), ...mediaModels('video')].map((m) => `${m.provider}/${m.model}${m.keys.length ? ` (${m.keys.join(',')})` : ''}`).slice(0, 10).join(', ')}`.slice(0, 900));
  } finally { sweeping = false; }
}
let lastDiscover = 0;
async function tick() {
  if (Date.now() - lastDiscover > 6 * 3600_000) { lastDiscover = Date.now(); await discoverMedia().catch((e) => logEvent('warn', `media: discovery ${String(e.message).slice(0, 120)}`)); }
  await sweep().catch((e) => logEvent('warn', `media auto-test ${String(e.message).slice(0, 120)}`));
}
setTimeout(() => { void tick(); }, 2 * 60_000).unref();
setInterval(() => { void tick(); }, 15 * 60_000).unref();
