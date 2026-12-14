// Concurrency slots (0.6.6, per model since 0.9.1). A CLI account runs one thing at a time (its HOME, keyring and
// session files are shared). An API key's limits are per MODEL, so each model on each key is its own slot.
// A run that finds no free slot WAITS in line (up to 10 minutes) instead of failing over at once.
import { logEvent } from './db.js';

const held = new Map();     // key -> running count; key = "<accountId>" (CLI) or "<accountId>|<model>" (API)
const waiting = new Map();  // key -> [resolve]
const keyOf = (id, model) => (model ? `${id}|${model}` : String(id));
let now = 0; let peak = 0; let loggedPeak = 0;

export async function withSlot(account, limit, fn, model = null) {
  const id = Number(account?.id || 0);
  if (!id) return fn();
  const key = keyOf(id, model);
  const t0 = Date.now();
  while ((held.get(key) || 0) >= limit) {
    if (Date.now() - t0 > 10 * 60_000) { const e = new Error(`account ${account.alias} busy for 10 minutes (queue)`); e.output = e.message; throw e; }
    await new Promise((resolve) => { const q = waiting.get(key) || []; q.push(resolve); waiting.set(key, q); setTimeout(resolve, 15_000); });
  }
  held.set(key, (held.get(key) || 0) + 1); now += 1; peak = Math.max(peak, now);
  try { return await fn(); } finally {
    held.set(key, Math.max(0, (held.get(key) || 1) - 1)); now -= 1;
    if (!held.get(key)) held.delete(key);
    const q = waiting.get(key); if (q?.length) q.shift()();
  }
}
/** Running count on an account (all its models), or on one account+model slot. */
export function busyCount(id, model = null) {
  if (model) return held.get(keyOf(id, model)) || 0;
  let n = held.get(String(id)) || 0;
  for (const [k, v] of held) if (k.startsWith(`${id}|`)) n += v;
  return n;
}
export const slotStats = () => ({ running: now, peak, keys: [...held.keys()] });
// the highest number of runs at the same time, in the events when it grows
setInterval(() => { if (peak > loggedPeak) { loggedPeak = peak; logEvent('info', `workers: peak ${peak} runs at the same time`); } }, 60_000).unref();
