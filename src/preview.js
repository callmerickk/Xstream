// Website previews (Xcoder AI 0.5.1). One self-contained page per website in a reply:
//  1. a complete HTML document in the reply → used as is, with the reply's CSS / JS blocks inlined;
//  2. anything else (React / Next / Vue / TSX / several files) → a strong code model turns it into ONE standalone
//     index.html (React 18 UMD + Babel standalone or plain JS, Tailwind CDN, inline mock data), cached by content.
// If the code can't be made to run, the model's short reason is kept instead of a blank page.
// Previews are stored with their chat, so the app lists every website made in a chat.

import crypto from 'node:crypto';
import { all, get, run, db, logEvent } from './db.js';
import { decrypt } from './secrets.js';
import { getProvider } from './providers/index.js';
import { modeModels } from './appapi2.js';
import { quickAsk } from './router.js';

db.exec(`CREATE TABLE IF NOT EXISTS app_previews (id TEXT PRIMARY KEY, chat_id TEXT, hash TEXT, title TEXT, status TEXT NOT NULL, html TEXT,
  reason TEXT, model TEXT, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)`);
db.exec('CREATE INDEX IF NOT EXISTS app_previews_chat ON app_previews(chat_id, created_at)');

const FENCE = /```([\w+#.-]*)[^\n]*\n([\s\S]*?)```/g;
export function blocks(text) {
  const out = [];
  for (const m of String(text || '').matchAll(FENCE)) {
    const code = m[2];
    const first = code.split('\n')[0];
    const file = (first.match(/^\s*(?:\/\/|#|<!--|\/\*)\s*(?:file:)?\s*([\w./@-]+\.\w+)/) || [])[1] || '';
    out.push({ lang: m[1].toLowerCase(), code, file });
  }
  return out;
}

const WEB_LANGS = new Set(['html', 'htm', 'css', 'js', 'javascript', 'jsx', 'tsx', 'ts', 'typescript', 'vue', 'svelte', 'scss']);
export function isWeb(text) {
  const b = blocks(text);
  return b.some((x) => ['html', 'htm', 'css', 'jsx', 'tsx', 'vue', 'svelte'].includes(x.lang)
    || /<!doctype html|<html[\s>]|<body[\s>]/i.test(x.code) || /"(next|react|vue|vite)"\s*:/.test(x.code) || /\.(tsx|jsx|vue|html|css)$/.test(x.file));
}

function directHtml(text) {
  const b = blocks(text);
  const doc = b.find((x) => /<!doctype html|<html[\s>]/i.test(x.code));
  if (!doc) return null;
  // Only a plain page: if the reply also carries a framework project, the model builds it instead.
  if (b.some((x) => ['jsx', 'tsx', 'vue', 'svelte'].includes(x.lang) || /\.(tsx|jsx|vue)$/.test(x.file))) return null;
  let html = doc.code;
  const css = b.filter((x) => x !== doc && ['css', 'scss'].includes(x.lang)).map((x) => x.code).join('\n');
  const js = b.filter((x) => x !== doc && ['js', 'javascript'].includes(x.lang)).map((x) => x.code).join('\n');
  if (css) html = /<\/head>/i.test(html) ? html.replace(/<\/head>/i, `<style>\n${css}\n</style>\n</head>`) : `<style>${css}</style>${html}`;
  if (js) html = /<\/body>/i.test(html) ? html.replace(/<\/body>(?![\s\S]*<\/body>)/i, `<script>\n${js}\n</script>\n</body>`) : `${html}<script>${js}</script>`;
  return html;
}

const CONVERT = `You convert a web project into ONE standalone, working index.html that opens directly in a phone browser with no build step and no server.
Rules:
- Keep the design, layout, colours, text and behaviour of the project as close as possible.
- React / Next.js / TSX / JSX: use React 18 and ReactDOM 18 UMD from unpkg plus @babel/standalone, put all components in ONE <script type="text/babel" data-presets="react,typescript">, remove imports/exports, replace next/link with <a>, next/image with <img>, and server code / API routes with inline mock data.
- Vue / Svelte or others: plain HTML + JS (or Vue 3 global build from unpkg).
- Tailwind: <script src="https://cdn.tailwindcss.com"></script> with the project's theme colours in tailwind.config inline.
- Images that don't exist: use https://picsum.photos placeholders.
Reply with ONLY one \`\`\`html code block containing the full page.
If the project is too broken to run at all, reply with one line: BROKEN: <short reason, max 20 words>.`;

async function convert(text) {
  const order = modeModels('code').filter((m) => !m.paid).slice(0, 6);
  let lastErr = 'no code model is free right now';
  for (const m of order) {
    const provider = getProvider(m.provider);
    const account = all("SELECT * FROM accounts WHERE provider = ? AND status NOT IN ('disabled','needs_check') AND (cooldown_until IS NULL OR cooldown_until < ?) ORDER BY uses_today ASC, id ASC", m.provider, Date.now())
      .find((a) => m.provider !== 'custom' || a.alias === String(m.model).split('|')[0]);
    if (!provider || !account) continue;
    try {
      const secret = account.secret_enc ? decrypt(account.secret_enc) : null;
      const out = await provider.run({ prompt: `PROJECT:\n\n${String(text).slice(0, 90_000)}`, system: CONVERT, account, secret, model: m.model,
        signal: AbortSignal.timeout(240_000), jobId: `preview-${Date.now()}` });
      const t = String(out?.text || '');
      const broken = t.match(/^\s*BROKEN:\s*(.+)$/m);
      const html = (t.match(/```html[^\n]*\n([\s\S]*?)```/i) || [])[1] || (/<html[\s>]/i.test(t) ? t : '');
      if (html && /<(html|body|div|script)/i.test(html)) return { html, model: m.name };
      if (broken) return { reason: broken[1].trim().slice(0, 200), model: m.name };
      lastErr = `${m.name} didn't return a page`;
    } catch (err) {
      lastErr = `${m.name}: ${String(err?.message || err).slice(0, 120)}`;
    }
  }
  throw new Error(lastErr);
}

async function nameFor(request, text) {
  const words = await quickAsk(`REQUEST: ${String(request || '').slice(0, 600)}\n\nPAGE (start): ${String(text || '').replace(/```[\s\S]*?```/g, ' ').slice(0, 400)}`,
    'Name this website in 2-5 words, like "Hotstar-style website" or "Portfolio landing page". Reply with the name only.',
    { tiers: ['worker', 'reviewer'], maxOut: 80, timeoutMs: 25_000 }).catch(() => '');
  const clean = String(words || '').split('\n')[0].replace(/["*#`]/g, '').trim();
  return clean.length >= 3 && clean.length <= 60 ? clean : (String(request || '').split(/\s+/).slice(0, 5).join(' ') || 'Website');
}

function out(r, withHtml = false) {
  if (!r) return null;
  return { id: r.id, chatId: r.chat_id, title: r.title, status: r.status, reason: r.reason || '', model: r.model || '', at: r.created_at,
    ...(withHtml && r.status === 'ready' ? { html: r.html } : {}) };
}

/** Start (or reuse) the preview for one reply. */
export function buildPreview({ chatId, text, request }) {
  const hash = crypto.createHash('sha256').update(String(text || '')).digest('hex').slice(0, 32);
  const have = get("SELECT * FROM app_previews WHERE hash = ? AND status <> 'failed' ORDER BY created_at DESC LIMIT 1", hash);
  if (have) {
    if (chatId && have.chat_id !== chatId && !get('SELECT 1 AS x FROM app_previews WHERE hash = ? AND chat_id = ?', hash, chatId)) {
      const id = crypto.randomBytes(8).toString('hex');
      run('INSERT INTO app_previews (id, chat_id, hash, title, status, html, reason, model, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)',
        id, chatId, hash, have.title, have.status, have.html, have.reason, have.model, Date.now(), Date.now());
      return out(get('SELECT * FROM app_previews WHERE id = ?', id));
    }
    return out(have);
  }
  const id = crypto.randomBytes(8).toString('hex');
  const now = Date.now();
  const direct = directHtml(text);
  run('INSERT INTO app_previews (id, chat_id, hash, title, status, html, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)',
    id, String(chatId || '').slice(0, 64), hash, 'Website', direct ? 'ready' : 'building', direct || null, now, now);
  void (async () => {
    const title = await nameFor(request, text);
    run('UPDATE app_previews SET title = ?, updated_at = ? WHERE id = ?', title, Date.now(), id);
    if (direct) return;
    try {
      const r = await convert(text);
      if (r.html) run("UPDATE app_previews SET status = 'ready', html = ?, model = ?, updated_at = ? WHERE id = ?", r.html, r.model, Date.now(), id);
      else run("UPDATE app_previews SET status = 'failed', reason = ?, model = ?, updated_at = ? WHERE id = ?", r.reason, r.model, Date.now(), id);
      logEvent('info', `preview ${id}: ${r.html ? 'built' : 'broken'} by ${r.model}`);
    } catch (err) {
      run("UPDATE app_previews SET status = 'failed', reason = ?, updated_at = ? WHERE id = ?", `Couldn't build the preview: ${err.message}`.slice(0, 240), Date.now(), id);
    }
  })();
  return out(get('SELECT * FROM app_previews WHERE id = ?', id));
}

export const getPreview = (id) => out(get('SELECT * FROM app_previews WHERE id = ?', id), true);
export const chatPreviews = (chatId) => all('SELECT * FROM app_previews WHERE chat_id = ? ORDER BY created_at DESC LIMIT 60', chatId).map((r) => out(r));

/** Chat names: 2-5 words from the first message (and once more after the first reply). */
export async function chatName(text, reply) {
  const n = await quickAsk(`MESSAGE: ${String(text || '').slice(0, 1200)}${reply ? `\n\nREPLY (start): ${String(reply).replace(/```[\s\S]*?```/g, ' ').slice(0, 600)}` : ''}`,
    'Give this chat a title of 2-5 words that says what it is about. No quotes, no punctuation at the end. Reply with the title only.',
    { tiers: ['worker', 'reviewer'], maxOut: 80, timeoutMs: 20_000 }).catch(() => '');
  const t = String(n || '').split('\n')[0].replace(/["*#`]/g, '').replace(/[.!]+$/, '').trim();
  return t.length >= 2 && t.length <= 60 ? t : '';
}
