// testAll(): at most one "Reply with the single word OK" per model per run,
// never more than 30 requests per run, models rotate round-robin across runs and
// each provider keeps at most 3 requests in flight. Remote workers are
// health-checked by their heartbeat instead.

import { all, get, run, logEvent, setting, setSetting } from './db.js';
import { getProvider } from './providers/index.js';
import { decrypt } from './secrets.js';
import { markModel } from './models.js';
import { perKey } from './keymodels.js';

const TEST_TIMEOUT_MS = 30_000;
const MAX_REQUESTS = 30;
const PER_PROVIDER = 3;
const PROMPT = 'Reply with the single word OK';
const SYSTEM = 'You are a health check. Reply with the single word OK.';

let running = false;

export function isTesting() {
  return running;
}

function testAccount(provider) {
  return get(
    `SELECT * FROM accounts
      WHERE provider = ? AND status NOT IN ('disabled', 'needs_check') AND reserve = 0
      ORDER BY (status = 'ready') DESC, uses_today ASC, last_used ASC, id ASC LIMIT 1`,
    provider.id,
  );
}

async function testOne(model) {
  const provider = getProvider(model.provider);
  if (!provider) {
    markModel(model.id, { healthy: false, error: 'unknown provider' });
    return;
  }
  if (!provider.wired) {
    markModel(model.id, { healthy: false, error: 'not wired yet' });
    return;
  }
  if (provider.id === 'claude') return;
  if (Number(model.paid)) return;
  if (perKey(provider.id, model.model)) return;   // 0.6.8: tested per key by the model browser (credit is per key)   // 0.6.5: never spend credit on health checks   // 0.5: the Manager's Claude Pro is checked from the app, never by the sweep
  if (provider.kind === 'remote') {
    // No local execution path: a PC worker answers for this provider.
    return;
  }
  const account = testAccount(provider) || get(
    `SELECT * FROM accounts
      WHERE provider = ? AND status NOT IN ('disabled', 'needs_check')
      ORDER BY (status = 'ready') DESC, uses_today ASC, id ASC LIMIT 1`,
    provider.id,
  );
  if (!account) {
    markModel(model.id, { healthy: false, error: 'no ready account' });
    return;
  }

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(new Error('test timeout')), TEST_TIMEOUT_MS);
  const started = Date.now();
  try {
    const secret = account.secret_enc ? decrypt(account.secret_enc) : null;
    const out = await provider.run({
      prompt: PROMPT,
      system: SYSTEM,
      account,
      secret,
      model: model.model,
      signal: controller.signal,
      jobId: `test-${model.id}`,
    });
    const text = String(out?.text || '').trim();
    if (!/ok/i.test(text)) throw new Error(`unexpected reply: ${text.slice(0, 80)}`);
    markModel(model.id, { healthy: true, ms: Date.now() - started, error: null });
  } catch (err) {
    const detail = String(err?.body || err?.output || err?.message || 'error').slice(0, 200);
    const kind = provider.classify ? provider.classify(err) : 'other';
    if (['rate', 'limit', 'quota'].includes(kind) || /rate limit|per[- ]day|quota|429|too many requests/i.test(detail)) {
      // 0.6.6: a limit says nothing about whether the model works — it rests, it doesn't turn red (this hid the
      // working OpenRouter models from the picker once a key's free daily allowance was used up).
      run('UPDATE models SET cooldown_until = ?, last_error = ? WHERE id = ?', Date.now() + 30 * 60_000, `resting: ${detail}`.slice(0, 300), model.id);
    } else markModel(model.id, { healthy: false, ms: Date.now() - started, error: detail });
  } finally {
    clearTimeout(timer);
  }
}

/** Models for this run: a rotating window of at most 30, one row per model. */
function pickModels(onlyUnhealthy) {
  const rows = onlyUnhealthy
    ? all('SELECT * FROM models WHERE healthy = 0 ORDER BY provider ASC, brain DESC, id ASC')
    : all('SELECT * FROM models ORDER BY provider ASC, brain DESC, id ASC');
  const unique = [];
  const seen = new Set();
  for (const row of rows) {
    if (/^cu-(MUSE|QWEN)\|/.test(row.model)) continue;   // on/off comes from the notebook itself, and a test would hold up a chat
    const key = `${row.provider}/${row.model}`;
    if (seen.has(key)) continue;
    seen.add(key);
    unique.push(row);
  }
  if (!unique.length) return [];
  const cursor = Number(setting('testall_cursor', '0')) || 0;
  const start = cursor % unique.length;
  const ordered = unique.slice(start).concat(unique.slice(0, start));
  const picked = ordered.slice(0, MAX_REQUESTS);
  setSetting('testall_cursor', String((start + picked.length) % unique.length));
  return picked;
}

export async function testAll({ onlyUnhealthy = false } = {}) {
  if (running) return { started: false, reason: 'already running' };
  running = true;
  try {
    const models = pickModels(onlyUnhealthy);

    // One worker queue per provider, each with at most 3 requests in flight.
    const byProvider = new Map();
    for (const model of models) {
      if (!byProvider.has(model.provider)) byProvider.set(model.provider, []);
      byProvider.get(model.provider).push(model);
    }
    await Promise.all([...byProvider.values()].map(async (queue) => {
      let cursor = 0;
      const worker = async () => {
        while (cursor < queue.length) {
          const model = queue[cursor];
          cursor += 1;
          await testOne(model);
        }
      };
      const workers = Math.min(PER_PROVIDER, queue.length);
      await Promise.all(Array.from({ length: workers }, worker));
    }));

    logEvent(
      'info',
      `testAll: ${models.length} request(s)${onlyUnhealthy ? ' (unhealthy only)' : ''}, max ${MAX_REQUESTS}/run`,
    );
    return { started: true, count: models.length };
  } finally {
    running = false;
  }
}

/** Fire and forget: the HTTP/MCP callers answer immediately. */
export function testAllInBackground(options) {
  if (running) return false;
  void testAll(options).catch((err) => logEvent('error', `testAll: ${err.message}`));
  return true;
}

export function testScheduler() {
  const fast = setInterval(() => {
    void testAll({ onlyUnhealthy: true }).catch(() => {});
  }, 30 * 60 * 1000);
  fast.unref?.();
  const full = setInterval(() => {
    void testAll({ onlyUnhealthy: false }).catch(() => {});
  }, 6 * 60 * 60 * 1000);
  full.unref?.();
  return () => {
    clearInterval(fast);
    clearInterval(full);
  };
}
