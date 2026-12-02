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

/**
 * Optional integration hook: POST the short JSON {id, status, verified, summary}.
 * Never carries keys, prompts or file contents. Errors are logged, not thrown.
 */
export async function postWebhook(payload) {
  const url = String(process.env.NOTIFY_WEBHOOK || '').trim();
  if (!url) return false;
  try {
    const res = await fetch(url, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({
        id: Number(payload?.id || 0),
        status: String(payload?.status || ''),
        verified: Boolean(payload?.verified),
        summary: String(payload?.summary || '').slice(0, 300),
      }),
      signal: AbortSignal.timeout(10000),
    });
    if (!res.ok) {
      logEvent('warn', `webhook: HTTP ${res.status}`);
      return false;
    }
    return true;
  } catch (err) {
    logEvent('warn', `webhook: ${err.message}`);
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
