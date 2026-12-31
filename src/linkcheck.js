// Link check (H2, 31 Dec 2026): where an address really leads, and whether it is known as bad.
// - POST /api/xconnect/friend/link {url}  -> {final, hops, bad, why}   (also /x/api/xc/friend/link, the Cloudflare door)
// The phone shows "Nothing bad known" or "Known as bad", never "safe". Only http(s) on the usual ports is followed, at most
// 5 steps, with HEAD (GET when HEAD is refused) and no body read. Every step's name is looked up first and refused when it
// points inside a private network (this server's own included). "Known bad" comes from the public URLhaus list of pages that
// spread harmful files (abuse.ch, free to use), loaded once a day. Same sign-in check and limits as the other doors; logs hold
// only counts and times, never an address.
import dns from 'node:dns/promises';
import dnsCb from 'node:dns';
import http from 'node:http';
import https from 'node:https';
import net from 'node:net';
import { logEvent } from './db.js';
import { signedIn } from './xconnect.js';

const LIST = 'https://urlhaus.abuse.ch/downloads/text_online/';
let bad = { urls: new Set(), hosts: new Set(), at: 0 };

export function privateIp(ip) {
  if (net.isIPv4(ip)) {
    const [a, b] = ip.split('.').map(Number);
    return a === 0 || a === 10 || a === 127 || (a === 100 && b >= 64 && b <= 127) || (a === 169 && b === 254) || (a === 172 && b >= 16 && b <= 31)
      || (a === 192 && b === 168) || (a === 192 && b === 0) || (a === 198 && (b === 18 || b === 19)) || a >= 224;
  }
  if (net.isIPv6(ip)) {
    const v = ip.toLowerCase();
    if (v === '::' || v === '::1') return true;
    const m = v.match(/^::ffff:(\d+\.\d+\.\d+\.\d+)$/); if (m) return privateIp(m[1]);
    return /^(fc|fd|fe8|fe9|fea|feb|ff)/.test(v);
  }
  return true;
}

/** Null when the address may be followed, else why not. */
export async function mayFollow(u, lookup = dns.lookup) {
  if (!['http:', 'https:'].includes(u.protocol)) return 'not a web address';
  if (u.username || u.password) return 'has a password in it';
  if (u.port && !['80', '443'].includes(u.port)) return 'unusual port';
  const host = u.hostname.replace(/^\[|\]$/g, '');
  if (net.isIP(host)) return privateIp(host) ? 'inside a private network' : null;
  if (!/\./.test(host) || /\.(local|internal|lan|home|corp|localhost)$/i.test(host)) return 'inside a private network';
  let all;
  try { all = await lookup(host, { all: true }); } catch { return 'no such site'; }
  if (!all.length || all.some((a) => privateIp(a.address))) return 'inside a private network';
  return null;
}

async function loadList() {
  try {
    const r = await fetch(LIST, { signal: AbortSignal.timeout(30_000) });
    if (!r.ok) throw new Error(`list ${r.status}`);
    const urls = new Set(); const hosts = new Set();
    for (const line of (await r.text()).split('\n')) {
      const l = line.trim(); if (!l || l.startsWith('#')) continue;
      urls.add(l); try { hosts.add(new URL(l).hostname.toLowerCase()); } catch { /* skip */ }
    }
    if (urls.size) { bad = { urls, hosts, at: Date.now() }; logEvent('info', `link check: ${urls.size} known bad pages loaded`); }
  } catch (e) { logEvent('warn', `link check: list not loaded (${String(e.message).slice(0, 40)})`); }
}
export const _setList = (urls) => { bad = { urls: new Set(urls), hosts: new Set(urls.map((x) => new URL(x).hostname)), at: Date.now() }; };

export function knownBad(u) {
  const s = u.toString();
  return bad.urls.has(s) || bad.urls.has(s.replace(/\/$/, '')) || bad.hosts.has(u.hostname.toLowerCase());
}

/** The name is looked up again for the real connection, and refused there too if it now points inside (no switch in between). */
function safeLookup(host, opts, cb) {
  dnsCb.lookup(host, { ...opts, all: true }, (err, all) => {
    if (err) { cb(err); return; }
    const ok = all.filter((a) => !privateIp(a.address));
    if (!ok.length || ok.length !== all.length) { cb(new Error('inside a private network')); return; }
    if (opts && opts.all) cb(null, ok); else cb(null, ok[0].address, ok[0].family);
  });
}
/** One request, no body read. */
function ask(u, method) {
  return new Promise((resolve, reject) => {
    const lib = u.protocol === 'https:' ? https : http;
    const req = lib.request(u, { method, lookup: safeLookup, timeout: 6_000, headers: { 'user-agent': 'Mozilla/5.0 (link check)' } }, (res) => {
      res.destroy(); resolve({ status: res.statusCode || 0, headers: { get: (k) => res.headers[k.toLowerCase()] || null } });
    });
    req.on('timeout', () => req.destroy(new Error('timeout'))); req.on('error', reject); req.end();
  });
}
const nodeFetch = async (u, o) => ask(u, o.method);

/** Follows the address one step at a time. */
export async function check(raw, { lookup, fetchFn = nodeFetch } = {}) {
  let u; try { u = new URL(String(raw).trim()); } catch { return { error: 'not an address' }; }
  const hops = [u.toString()];
  for (let i = 0; i < 5; i++) {
    if (knownBad(u)) return { final: u.toString(), hops, bad: true, why: 'known bad' };
    const no = await mayFollow(u, lookup);
    if (no) return { final: u.toString(), hops, bad: false, stopped: no };
    let r;
    try {
      r = await fetchFn(u, { method: 'HEAD', redirect: 'manual', signal: AbortSignal.timeout(6_000), headers: { 'user-agent': 'Mozilla/5.0 (link check)' } });
      if (r.status === 405 || r.status === 501) r = await fetchFn(u, { method: 'GET', redirect: 'manual', signal: AbortSignal.timeout(6_000), headers: { 'user-agent': 'Mozilla/5.0 (link check)' } });
      try { await r.body?.cancel(); } catch { /* nothing to read */ }
    } catch { return { final: u.toString(), hops, bad: false, stopped: 'no answer' }; }
    const to = r.status >= 300 && r.status < 400 ? r.headers.get('location') : null;
    if (!to) return { final: u.toString(), hops, bad: false };
    try { u = new URL(to, u); } catch { return { final: u.toString(), hops, bad: false, stopped: 'broken redirect' }; }
    hops.push(u.toString());
  }
  return { final: u.toString(), hops, bad: knownBad(u), stopped: 'too many redirects' };
}

const hits = new Map();
function limited(k, max, ms) {
  const t = Date.now(); const h = hits.get(k);
  if (!h || t - h.at > ms) { hits.set(k, { at: t, n: 1 }); return false; }
  h.n += 1; return h.n > max;
}

export function mountLinkCheck(app, { auth = signedIn, list = true } = {}) {
  if (list) { loadList(); setInterval(loadList, 24 * 3_600_000).unref(); }
  setInterval(() => { const t = Date.now(); for (const [k, h] of hits) if (t - h.at > 3_600_000) hits.delete(k); }, 600_000).unref();
  const doors = ['/api/xconnect/friend/link', '/x/api/xc/friend/link'];
  app.post(doors, async (req, res) => {
    res.set('Cache-Control', 'no-store');
    let uid; try { uid = await auth(req); } catch { res.status(401).json({ error: 'sign in again' }); return; }
    if (limited(`lk:${uid}`, 20, 60_000) || limited(`lkd:${uid}`, 300, 86_400_000)) { res.status(429).json({ error: 'slow down' }); return; }
    const url = typeof req.body?.url === 'string' ? req.body.url.slice(0, 2000) : '';
    if (!url) { res.status(400).json({ error: 'what address?' }); return; }
    const t0 = Date.now();
    try {
      const r = await check(url);
      if (r.error) { res.status(400).json(r); return; }
      logEvent('info', `link check: ${r.hops.length} step(s), ${r.bad ? 'known bad' : 'nothing bad known'} in ${Date.now() - t0} ms`);
      res.json({ final: r.final, hops: r.hops.length, bad: !!r.bad, ...(r.stopped ? { stopped: r.stopped } : {}), listed: bad.at > 0 });
    } catch { res.status(503).json({ error: 'busy' }); }
  });
}
