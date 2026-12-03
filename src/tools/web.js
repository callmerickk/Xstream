// Gateway web tools: search (Tavily / Brave / DuckDuckGo lite) and safe page fetch,
// each summarised by a free worker model through quickAsk.
import dns from 'node:dns/promises';
import net from 'node:net';
import { quickAsk } from '../router.js';
import { logEvent } from '../db.js';

const UA = 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36';
const ENTITIES = { '&amp;': '&', '&lt;': '<', '&gt;': '>', '&quot;': '"', '&#39;': "'", '&#x27;': "'", '&nbsp;': ' ' };
const decode = (s) => String(s || '')
  .replace(/&(?:amp|lt|gt|quot|#39|#x27|nbsp);/g, (m) => ENTITIES[m])
  .replace(/&#(\d+);/g, (_, n) => String.fromCodePoint(Number(n) || 32));
const strip = (s) => decode(String(s || '').replace(/<[^>]+>/g, ' ')).replace(/\s+/g, ' ').trim();

async function getJson(url, opts = {}) {
  const res = await fetch(url, { ...opts, signal: AbortSignal.timeout(15_000) });
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  return res.json();
}

export async function webSearch(query, { count = 6 } = {}) {
  const q = String(query || '').slice(0, 400);
  if (process.env.TAVILY_API_KEY) {
    const data = await getJson('https://api.tavily.com/search', {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ api_key: process.env.TAVILY_API_KEY, query: q, max_results: count }),
    });
    return { engine: 'tavily', results: (data.results || []).map((r) => ({ title: strip(r.title), url: r.url, snippet: strip(r.content) })) };
  }
  if (process.env.BRAVE_API_KEY) {
    const data = await getJson(`https://api.search.brave.com/res/v1/web/search?q=${encodeURIComponent(q)}&count=${count}`, {
      headers: { 'X-Subscription-Token': process.env.BRAVE_API_KEY, accept: 'application/json' },
    });
    return { engine: 'brave', results: (data.web?.results || []).map((r) => ({ title: strip(r.title), url: r.url, snippet: strip(r.description) })) };
  }
  const res = await fetch(`https://html.duckduckgo.com/html/?q=${encodeURIComponent(q)}`, {
    headers: { 'user-agent': UA }, signal: AbortSignal.timeout(15_000),
  });
  const html = await res.text();
  // A challenge page means stop: we never try to get around bot checks.
  if (!res.ok || /anomaly|captcha|challenge/i.test(html)) return { engine: 'ddg-blocked', results: [] };
  const links = [...html.matchAll(/class="result__a"[^>]*href="([^"]+)"[^>]*>([\s\S]*?)<\/a>/g)];
  const snippets = [...html.matchAll(/class="result__snippet"[^>]*>([\s\S]*?)<\/a>/g)];
  const results = links.slice(0, count).map((m, i) => {
    let href = decode(m[1]);
    const uddg = href.match(/[?&]uddg=([^&]+)/);
    if (uddg) href = decodeURIComponent(uddg[1]);
    if (href.startsWith('//')) href = `https:${href}`;
    return { title: strip(m[2]), url: href, snippet: strip(snippets[i]?.[1] || '') };
  }).filter((r) => /^https?:\/\//.test(r.url) && !/duckduckgo\.com\/y\.js/.test(r.url));
  return { engine: 'ddg', results };
}

export async function searchSummary(query) {
  let found;
  try {
    found = await webSearch(query);
  } catch (err) {
    return `search failed: ${String(err?.message || err).slice(0, 200)}`;
  }
  const { results, engine } = found;
  if (!results.length) return `no results (${engine})`;
  const list = results.map((r, i) => `[${i + 1}] ${r.title} — ${r.url}\n${r.snippet}`).join('\n\n');
  const summary = await quickAsk(
    `Question: ${query}\n\nSearch results:\n${list}\n\nWrite at most 5 short bullet points answering the question, each ending with its source number like [2]. No intro.`,
    'You summarise search results briefly and only from the given results.',
    { maxOut: 1200 },
  );
  logEvent('info', `search via ${engine}: ${results.length} results`);
  const sources = results.map((r, i) => `[${i + 1}] ${r.url}`).join('\n');
  return `${summary || list.slice(0, 1000)}\n\nSources:\n${sources}`.slice(0, 1800);
}

function privateIp(ip) {
  if (net.isIPv4(ip)) {
    const [a, b, c] = ip.split('.').map(Number);
    return a === 0 || a === 10 || a === 127 || a >= 224
      || (a === 169 && b === 254) || (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168)
      || (a === 100 && b >= 64 && b <= 127) || (a === 192 && b === 0 && (c === 0 || c === 2))
      || (a === 198 && (b === 18 || b === 19));
  }
  if (net.isIPv6(ip)) {
    const v = ip.toLowerCase();
    const mapped = v.match(/^::ffff:(\d+\.\d+\.\d+\.\d+)$/);
    if (mapped) return privateIp(mapped[1]);
    return v === '::' || v === '::1' || /^f[cd]/.test(v) || /^fe[89ab]/.test(v) || v.startsWith('ff') || v.startsWith('::ffff:') || v.startsWith('64:ff9b');
  }
  return true;
}

export async function isPublicUrl(raw) {
  let u;
  try { u = new URL(String(raw)); } catch { return { ok: false, reason: 'invalid url' }; }
  if (!['http:', 'https:'].includes(u.protocol)) return { ok: false, reason: 'only http/https' };
  if (u.username || u.password) return { ok: false, reason: 'no credentials in urls' };
  if (u.port && !['80', '443'].includes(u.port)) return { ok: false, reason: 'only ports 80/443' };
  const host = u.hostname.replace(/^\[|\]$/g, '');
  let addrs;
  try {
    addrs = net.isIP(host) ? [{ address: host }] : await dns.lookup(host, { all: true });
  } catch {
    return { ok: false, reason: 'host not found' };
  }
  if (!addrs.length) return { ok: false, reason: 'host not found' };
  for (const { address } of addrs) if (privateIp(address)) return { ok: false, reason: 'private address refused' };
  return { ok: true, url: u.href };
}

function htmlToText(html) {
  return decode(String(html)
    .replace(/<(script|style|noscript|svg|head|template)[^>]*>[\s\S]*?<\/\1>/gi, ' ')
    .replace(/<\/(p|div|li|tr|h[1-6]|section|article)>|<br\s*\/?>/gi, '\n')
    .replace(/<[^>]+>/g, ' '))
    .replace(/[ \t\f\v]+/g, ' ')
    .replace(/ *\n */g, '\n')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}

export async function fetchText(raw, { maxBytes = 2_000_000 } = {}) {
  let check = await isPublicUrl(raw);
  if (!check.ok) throw new Error(check.reason);
  let url = check.url;
  for (let hop = 0; hop <= 3; hop += 1) {
    const res = await fetch(url, { headers: { 'user-agent': UA }, redirect: 'manual', signal: AbortSignal.timeout(20_000) });
    if (res.status >= 300 && res.status < 400) {
      const loc = res.headers.get('location');
      if (!loc) throw new Error('redirect without location');
      check = await isPublicUrl(new URL(loc, url).href);
      if (!check.ok) throw new Error(`redirect refused: ${check.reason}`);
      url = check.url;
      continue;
    }
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const type = String(res.headers.get('content-type') || '').toLowerCase();
    if (!/text\/html|text\/plain|application\/json|application\/xml|text\/xml|application\/xhtml/.test(type)) {
      throw new Error(`unsupported type ${type.split(';')[0] || 'unknown'}`);
    }
    const chunks = [];
    let size = 0;
    const reader = res.body.getReader();
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      chunks.push(value);
      size += value.length;
      if (size >= maxBytes) { await reader.cancel().catch(() => {}); break; }
    }
    const text = Buffer.concat(chunks).toString('utf8');
    if (/html/.test(type)) {
      const title = strip((text.match(/<title[^>]*>([\s\S]*?)<\/title>/i) || [])[1] || '');
      return { url, title, text: htmlToText(text) };
    }
    return { url, title: '', text };
  }
  throw new Error('too many redirects');
}

export async function pageSummary(raw, question = '') {
  let page;
  try {
    page = await fetchText(raw);
  } catch (err) {
    return `fetch failed: ${String(err?.message || err).slice(0, 200)}`;
  }
  const { url, title, text } = page;
  logEvent('info', `fetch ${new URL(url).host} ${text.length} chars`);
  const ask = question
    ? `Question: ${question}\n\nPage: ${title}\n${url}\n\n${text.slice(0, 20000)}\n\nAnswer the question from this page in at most 8 short lines.`
    : `Page: ${title}\n${url}\n\n${text.slice(0, 20000)}\n\nSummarise this page in at most 8 short lines.`;
  const summary = await quickAsk(ask, 'You summarise web pages briefly and only from the given text.', { maxOut: 1500 });
  return `${title}\n${url}\n\n${summary || text.slice(0, 1200)}`.slice(0, 1800);
}
