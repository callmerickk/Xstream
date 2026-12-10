// Per-account concurrency (Xcoder AI 0.6.6). Every run on an account takes a slot: 1 for a CLI account (two agy /
// claude / codex processes on one HOME fight over its keyring, locks and session files), a few for an API key.
// A run that finds no free slot WAITS in line (up to 10 minutes) instead of failing over at once.
const held = new Map();     // accountId -> running count
const waiting = new Map();  // accountId -> [resolve]

export async function withSlot(account, limit, fn) {
  const id = Number(account?.id || 0);
  if (!id) return fn();
  const t0 = Date.now();
  while ((held.get(id) || 0) >= limit) {
    if (Date.now() - t0 > 10 * 60_000) { const e = new Error(`account ${account.alias} busy for 10 minutes (queue)`); e.output = e.message; throw e; }
    await new Promise((resolve) => {
      const q = waiting.get(id) || []; q.push(resolve); waiting.set(id, q);
      setTimeout(resolve, 15_000);   // re-check now and then
    });
  }
  held.set(id, (held.get(id) || 0) + 1);
  try { return await fn(); } finally {
    held.set(id, Math.max(0, (held.get(id) || 1) - 1));
    const q = waiting.get(id); if (q?.length) q.shift()();
  }
}
export const busyCount = (id) => held.get(Number(id)) || 0;
