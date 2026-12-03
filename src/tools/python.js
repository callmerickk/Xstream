import { saveFile } from './pages.js';
import { logEvent } from '../db.js';

const ALLOWED_EXTS = new Set(['png', 'jpg', 'webp', 'gif', 'svg', 'csv', 'txt', 'json', 'pdf']);
const PORT = process.env.XRUN_PORT || '8790';
const TOKEN = process.env.XRUN_TOKEN;
const BASE = `http://127.0.0.1:${PORT}`;

export async function runPython({ code, timeout_s = 60, stdin = '' }) {
  if (!TOKEN) return 'python runner not set up yet';
  const controller = new AbortController();
  const id = setTimeout(() => controller.abort(), (timeout_s + 15) * 1000);
  try {
    const res = await fetch(`${BASE}/run`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'Authorization': `Bearer ${TOKEN}`
      },
      body: JSON.stringify({ code, timeout_s, stdin }),
      signal: controller.signal
    });
    clearTimeout(id);
    if (res.status === 429) return 'runner busy, try again shortly';
    if (!res.ok) return `runner error ${res.status}: ${await res.text()}`;
    const data = await res.json();
    const { exit, timed_out, ms, stdout, stderr, files = [], skipped = [] } = data;
    const kept = [];
    const notKept = [...skipped];
    for (const f of files) {
      const ext = extname(f.name).slice(1).toLowerCase();
      if (ALLOWED_EXTS.has(ext)) {
        const buf = Buffer.from(f.b64, 'base64');
        const url = saveFile(buf, ext, f.name);
        kept.push(`${f.name}: ${url}`);
      } else {
        notKept.push(f.name);
      }
    }
    let out = `exit ${exit}${timed_out ? ' (timed out)' : ''} · ${ms} ms`;
    const so = stdout.length > 3500 ? '[…]' + stdout.slice(-3500) : stdout;
    out += `\n--- stdout\n${so || '(empty)'}`;
    if (stderr) {
      const se = stderr.length > 1500 ? '[…]' + stderr.slice(-1500) : stderr;
      out += `\n--- stderr\n${se}`;
    }
    if (kept.length || notKept.length) {
      out += '\n--- files';
      for (const k of kept) out += `\n${k}`;
      for (const n of notKept) out += `\n${n}: not kept`;
    }
    logEvent('info', `python run exit ${exit} ${ms}ms`);
    return out.slice(0, 6000);
  } catch (e) {
    clearTimeout(id);
    if (e.name === 'AbortError') return 'runner timeout';
    return `runner offline: ${e.message}`;
  }
}
