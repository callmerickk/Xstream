// Remote PC browser workers (Phase 2). Accounts on these providers are
// `channel: 'remote'`; the router hands jobs over and only when that account's
// worker heartbeat was seen in the last 2 minutes. Workers use
// /api/worker/{pull,push,progress,fail,heartbeat} (see src/server.js).

const seen = new Map(); // alias -> unix ms

export const HEARTBEAT_MS = 2 * 60 * 1000;

export function remoteHeartbeat(alias) {
  const key = String(alias || '');
  if (!key) return;
  seen.set(key, Date.now());
}

export function remoteAlive(alias) {
  const at = seen.get(String(alias || '')) || 0;
  return at > 0 && Date.now() - at < HEARTBEAT_MS;
}

export function remoteLastSeen(alias) {
  return seen.get(String(alias || '')) || 0;
}

export function remoteSnapshot() {
  const out = {};
  for (const [alias, at] of seen) out[alias] = at;
  return out;
}

function placeholder(id, label, short) {
  return {
    id,
    kind: 'remote',
    label,
    short,
    needsSecret: false,
    wired: true, // dispatchable; the PC worker does the actual work
    channels: ['remote'],
    phase: 2,
    async run() {
      throw new Error('not wired yet');
    },
    classify() {
      return 'other';
    },
  };
}

export const arena = placeholder('arena', 'Arena', 'ar');
export const duck = placeholder('duck', 'Duck.ai', 'dk');
export const v0 = placeholder('v0', 'v0', 'v0');
export const freebuffweb = placeholder('freebuffweb', 'Freebuff (browser)', 'fw');
