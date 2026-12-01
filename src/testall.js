// testAll(): one "Reply with the single word OK" per model, max 3 in parallel.
// Remote workers are health-checked by their heartbeat instead.

import { all, get, run, logEvent } from './db.js';
import { getProvider } from './providers/index.js';
import { decrypt } from './secrets.js';
import { markModel } from './models.js';

const TEST_TIMEOUT_MS = 30_000;
const CONCURRENCY = 3;
const PROMPT = 'Reply with the single word OK';
const SYSTEM = 'You are a health check. Reply with the single word OK.';

let running = false;

export function isTesting() {
  return running;
}

function testAccount(provider) {
  return get(
    `SELECT * FROM accounts
      WHERE provider = ? AND status NOT IN ('disabled', 'needs_check')
      ORDER BY (status = 'ready') DESC, uses_today ASC, id ASC LIMIT 1`,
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
  if (provider.kind === 'remote') {
    // No local execution path: a PC worker answers for this provider.
    return;
  }
  const account = testAccount(provider);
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
    markModel(model.id, { healthy: false, ms: Date.now() - started, error: detail });
  } finally {
    clearTimeout(timer);
  }
}

export async function testAll({ onlyUnhealthy = false } = {}) {
  if (running) return { started: false, reason: 'already running' };
  running = true;
  try {
    const models = onlyUnhealthy
      ? all('SELECT * FROM models WHERE healthy = 0 ORDER BY provider ASC, brain DESC, id ASC')
      : all('SELECT * FROM models ORDER BY provider ASC, brain DESC, id ASC');

    let cursor = 0;
    const runner = async () => {
      while (cursor < models.length) {
        const model = models[cursor];
        cursor += 1;
        await testOne(model);
      }
    };
    await Promise.all(Array.from({ length: Math.min(CONCURRENCY, models.length) }, runner));
    logEvent('info', `testAll: checked ${models.length} models${onlyUnhealthy ? ' (unhealthy only)' : ''}`);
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
