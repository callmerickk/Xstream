// Hub client for the locked-down Python runner (runner/runner.mjs, user xrun).
import path from 'node:path';
import { saveFile } from './pages.js';
import { logEvent } from '../db.js';

const KEEP = new Set(['png', 'jpg', 'jpeg', 'webp', 'gif', 'svg', 'csv', 'txt', 'json', 'pdf']);
const tail = (text, max) => (text.length > max ? `[…]${text.slice(-max)}` : text);

export async function runPython({ code, timeout_s: timeoutS = 60, stdin = '', home = '', no_mem_limit: noMemLimit = false }) {
  const token = process.env.XRUN_TOKEN;
  if (!token) return 'python runner not set up yet';
  const t = Math.min(Math.max(Number(timeoutS) || 60, 1), home ? 900 : 120);
  let data;
  try {
    const res = await fetch(`http://127.0.0.1:${process.env.XRUN_PORT || 8790}/run`, {
      method: 'POST',
      headers: { 'content-type': 'application/json', authorization: `Bearer ${token}` },
      body: JSON.stringify({ code: String(code || ''), timeout_s: t, stdin: String(stdin || ''), home: String(home || ''), no_mem_limit: noMemLimit === true }),
      signal: AbortSignal.timeout((t + 15) * 1000),
    });
    if (res.status === 429) return 'runner busy, try again shortly';
    if (!res.ok) return `runner error HTTP ${res.status}`;
    data = await res.json();
  } catch (err) {
    return `runner offline: ${String(err?.message || err).slice(0, 200)}`;
  }
  const lines = [`exit ${data.exit}${data.timed_out ? ' (timed out)' : ''} · ${data.ms} ms`];
  lines.push('--- stdout', tail(String(data.stdout || ''), 3500) || '(empty)');
  if (data.stderr) lines.push('--- stderr', tail(String(data.stderr), 1500));
  const files = Array.isArray(data.files) ? data.files : [];
  const skipped = Array.isArray(data.skipped) ? data.skipped : [];
  if (files.length || skipped.length) {
    lines.push('--- files');
    for (const f of files) {
      const ext = path.extname(String(f.name || '')).slice(1).toLowerCase();
      if (!KEEP.has(ext)) { lines.push(`${f.name}: not kept`); continue; }
      try {
        lines.push(`${f.name}: ${saveFile(Buffer.from(String(f.b64 || ''), 'base64'), ext, f.name)}`);
      } catch (err) {
        lines.push(`${f.name}: not kept (${String(err?.message || err).slice(0, 60)})`);
      }
    }
    for (const name of skipped) lines.push(`${name}: not kept (limit)`);
  }
  logEvent('info', `python run exit ${data.exit} ${data.ms}ms`);
  return lines.join('\n').slice(0, 6000);
}
