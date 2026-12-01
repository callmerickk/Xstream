// ntfy.sh phone ring. Errors are logged, never thrown.
// Messages carry only the account alias and provider id: never keys, never job text.

import { logEvent } from './db.js';

const recentlyRung = new Map();

function server() {
  return String(process.env.NTFY_SERVER || 'https://ntfy.sh').replace(/\/+$/, '');
}

export async function ring(title, message, urgent = false) {
  const topic = String(process.env.NTFY_TOPIC || '').trim();
  if (!topic) {
    logEvent('warn', 'ntfy: NTFY_TOPIC is not set, ring skipped');
    return false;
  }
  try {
    const res = await fetch(`${server()}/${encodeURIComponent(topic)}`, {
      method: 'POST',
      body: String(message),
      headers: {
        Title: String(title || 'xcoder hub'),
        Priority: urgent ? '5' : '3',
        Tags: urgent ? 'rotating_light' : 'robot',
      },
      signal: AbortSignal.timeout(10000),
    });
    if (!res.ok) {
      logEvent('warn', `ntfy: HTTP ${res.status}`);
      return false;
    }
    return true;
  } catch (err) {
    logEvent('warn', `ntfy: ${err.message}`);
    return false;
  }
}

/** Ring at most once per key per window. */
export function ringOnce(key, windowMs, title, message, urgent = false) {
  const now = Date.now();
  const last = recentlyRung.get(key) || 0;
  if (now - last < windowMs) return false;
  recentlyRung.set(key, now);
  void ring(title, message, urgent);
  return true;
}
