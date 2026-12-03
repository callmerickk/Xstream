// Hosted pages and files at /p/<24-hex>.<ext>. Served with a sandbox CSP, so a page
// gets an opaque origin and can never read the hub's cookies or call its API.
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { DATA_DIR, logEvent } from '../db.js';

const PAGES_DIR = path.join(DATA_DIR, 'pages');
fs.mkdirSync(PAGES_DIR, { recursive: true });

const base = () => `https://${process.env.HUB_HOST || 'localhost'}`;
const newId = () => crypto.randomBytes(12).toString('hex');
const TYPES = {
  html: 'text/html; charset=utf-8',
  svg: 'image/svg+xml',
  csv: 'text/csv; charset=utf-8',
  txt: 'text/plain; charset=utf-8',
  json: 'application/json',
  pdf: 'application/pdf',
  png: 'image/png',
  jpg: 'image/jpeg',
  webp: 'image/webp',
  gif: 'image/gif',
};
const FILE_EXT = new Set(['png', 'jpg', 'webp', 'gif', 'svg', 'csv', 'txt', 'json', 'pdf']);
const NAME_RE = /^[a-f0-9]{24}\.(html|png|jpg|webp|gif|svg|csv|txt|json|pdf)$/;
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

function writeMeta(id, title) {
  fs.writeFileSync(path.join(PAGES_DIR, `${id}.meta`), JSON.stringify({ title: String(title || '').slice(0, 200), at: Date.now() }));
}

export function publishPage({ title, html }) {
  const t = String(title ?? '');
  let body = String(html ?? '');
  if (!body.trim()) return 'page is empty';
  if (body.length > 2_000_000) return 'page too big (max 2 MB)';
  if (!/<html/i.test(body)) {
    body = `<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>${esc(t)}</title></head><body>${body}</body></html>`;
  }
  const id = newId();
  fs.writeFileSync(path.join(PAGES_DIR, `${id}.html`), body, 'utf8');
  writeMeta(id, t);
  return `${base()}/p/${id}.html`;
}

/** Store a file and return its public URL. ext: png jpg webp gif svg csv txt json pdf. */
export function saveFile(buffer, ext, label) {
  const e = String(ext || '').toLowerCase().replace(/^jpeg$/, 'jpg');
  if (!FILE_EXT.has(e)) throw new Error(`unsupported file type ${e}`);
  const id = newId();
  fs.writeFileSync(path.join(PAGES_DIR, `${id}.${e}`), buffer);
  writeMeta(id, label);
  return `${base()}/p/${id}.${e}`;
}

export function savePng(buffer, label) {
  return saveFile(buffer, 'png', label);
}

const MAX_IMAGE = 8 * 1024 * 1024;

export async function makeImage({ prompt, width = 1024, height = 1024 }) {
  const p = String(prompt ?? '').trim().slice(0, 1000);
  if (!p) return 'image failed: empty prompt';
  const w = Math.max(256, Math.min(1536, Number(width) || 1024));
  const h = Math.max(256, Math.min(1536, Number(height) || 1024));
  try {
    if (process.env.CF_ACCOUNT_ID && process.env.CF_AI_TOKEN) {
      const res = await fetch(
        `https://api.cloudflare.com/client/v4/accounts/${process.env.CF_ACCOUNT_ID}/ai/run/@cf/black-forest-labs/flux-1-schnell`,
        {
          method: 'POST',
          headers: { authorization: `Bearer ${process.env.CF_AI_TOKEN}`, 'content-type': 'application/json' },
          body: JSON.stringify({ prompt: p }),
          signal: AbortSignal.timeout(90_000),
        },
      );
      if (!res.ok) throw new Error(`cloudflare HTTP ${res.status}`);
      const data = await res.json();
      if (!data?.result?.image) throw new Error('cloudflare sent no image');
      const buf = Buffer.from(data.result.image, 'base64');
      if (buf.length > MAX_IMAGE) throw new Error('image too large');
      logEvent('info', 'image via cloudflare');
      return saveFile(buf, 'jpg', p);
    }
    const seed = Math.floor(Math.random() * 1e9);
    const url = `https://image.pollinations.ai/prompt/${encodeURIComponent(p)}?width=${w}&height=${h}&nologo=true&seed=${seed}`;
    const res = await fetch(url, { signal: AbortSignal.timeout(90_000) });
    if (!res.ok) throw new Error(`pollinations HTTP ${res.status}`);
    const ct = String(res.headers.get('content-type') || '').split(';')[0].trim().toLowerCase();
    if (!ct.startsWith('image/')) throw new Error('not an image');
    const ext = ct.slice(6).replace('jpeg', 'jpg');
    if (!FILE_EXT.has(ext)) throw new Error(`unsupported type ${ct}`);
    const buf = Buffer.from(await res.arrayBuffer());
    if (buf.length > MAX_IMAGE) throw new Error('image too large');
    logEvent('info', 'image via pollinations');
    return saveFile(buf, ext, p);
  } catch (err) {
    return `image failed: ${String(err?.message || err).slice(0, 200)}`;
  }
}

function when(ms) {
  return new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Asia/Kolkata', hour: '2-digit', minute: '2-digit', day: '2-digit', month: '2-digit', hour12: false,
  }).format(new Date(ms));
}

export function listPages(limit = 15) {
  const names = fs.readdirSync(PAGES_DIR);
  const items = [];
  for (const name of names) {
    if (!name.endsWith('.meta')) continue;
    const id = name.slice(0, -5);
    const file = names.find((n) => n.startsWith(`${id}.`) && NAME_RE.test(n));
    if (!file) continue;
    let meta = {};
    try { meta = JSON.parse(fs.readFileSync(path.join(PAGES_DIR, name), 'utf8')); } catch { meta = {}; }
    items.push({ file, title: meta.title || '(untitled)', at: Number(meta.at) || 0 });
  }
  items.sort((a, b) => b.at - a.at);
  return items.slice(0, limit).map((i) => `${base()}/p/${i.file} · ${i.title.slice(0, 60)} · ${when(i.at)}`).join('\n');
}

export function deletePage(id) {
  const clean = String(id || '');
  if (!/^[a-f0-9]{24}$/.test(clean)) return 'not found';
  let found = false;
  for (const name of fs.readdirSync(PAGES_DIR)) {
    if (name.startsWith(`${clean}.`)) {
      fs.unlinkSync(path.join(PAGES_DIR, name));
      found = true;
    }
  }
  return found ? 'deleted' : 'not found';
}

export function mountPages(app) {
  app.get('/p/:name', (req, res) => {
    const name = String(req.params.name || '');
    if (!NAME_RE.test(name)) return res.sendStatus(404);
    const abs = path.join(PAGES_DIR, name);
    if (!fs.existsSync(abs)) return res.sendStatus(404);
    res.set({
      'Content-Security-Policy': 'sandbox allow-scripts allow-forms allow-popups allow-modals allow-downloads',
      'X-Content-Type-Options': 'nosniff',
      'Referrer-Policy': 'no-referrer',
      'Cache-Control': 'public, max-age=300',
      'Content-Type': TYPES[name.split('.').pop()] || 'application/octet-stream',
    });
    return res.sendFile(abs);
  });
}
