// Brain tiers: seed loading, model discovery, tier lookups, health updates.

import fs from 'node:fs';
import path from 'node:path';
import { ROOT, all, get, run, logEvent } from './db.js';
import { PROVIDERS, getProvider } from './providers/index.js';
import { decrypt } from './secrets.js';

const SEED_PATH = path.join(ROOT, 'src', 'models.seed.json');

export const TIERS = ['worker', 'reviewer', 'supervisor', 'oracle'];

// Context defaults in tokens. Router providers route by themselves and are
// usually fed bigger prompts, so they get the larger default.
export const DEFAULT_CTX = 16000;
export const ROUTER_CTX = 32000;

/** Stage -> tier preference. Every stage falls back to all tiers except oracle.
 *  Oracle is never used automatically. */
const STAGE_TIERS = {
  write: ['worker', 'reviewer', 'supervisor'],
  review: ['reviewer', 'supervisor', 'worker'],
  supervise: ['supervisor', 'reviewer', 'worker'],
  plan: ['supervisor', 'reviewer', 'worker'],
  assemble: ['supervisor', 'reviewer', 'worker'],
  fix: ['supervisor', 'reviewer', 'worker'],
};

export function defaultCtx(providerId) {
  return PROVIDERS[String(providerId || '')]?.router ? ROUTER_CTX : DEFAULT_CTX;
}

export function stageTiers(stage) {
  return STAGE_TIERS[String(stage)] || STAGE_TIERS.write;
}

/** Insert seed models that are not in the table yet. Existing rows are kept. */
export function seedModels() {
  let seed;
  try {
    seed = JSON.parse(fs.readFileSync(SEED_PATH, 'utf8'));
  } catch (err) {
    logEvent('error', `models.seed.json unreadable: ${err.message}`);
    return 0;
  }
  let added = 0;
  for (const entry of seed.models || []) {
    if (!entry || !entry.provider || !entry.model) continue;
    if (!TIERS.includes(entry.tier)) continue;
    const exists = get('SELECT id FROM models WHERE provider = ? AND model = ?', entry.provider, entry.model);
    if (exists) continue;
    run(
      `INSERT INTO models (provider, model, tier, brain, ctx, enabled, healthy, last_test, last_ms, last_error)
       VALUES (?, ?, ?, ?, ?, 1, 0, 0, NULL, NULL)`,
      String(entry.provider), String(entry.model), String(entry.tier),
      Math.max(1, Math.min(100, Number(entry.brain) || 30)),
      Number(entry.ctx) > 0 ? Math.round(Number(entry.ctx)) : defaultCtx(entry.provider),
    );
    added += 1;
  }
  if (added) logEvent('info', `models: seeded ${added} rows`);
  return added;
}

/**
 * Guess a brain score from a model id.
 * Parses the first "<number>b" parameter count (e.g. '1.7b', '26b', '550b',
 * '397B-A17B' -> 397) and nudges it by size hints in the name.
 * Used only for newly discovered rows; existing rows are never touched.
 */
export function guessBrain(modelId) {
  const id = String(modelId || '').toLowerCase();
  const match = id.match(/(\d+(?:\.\d+)?)\s*b/);
  let brain = 30;
  if (match) {
    const params = Number(match[1]);
    if (params < 3) brain = 12;
    else if (params < 10) brain = 25;
    else if (params < 40) brain = 40;
    else if (params < 100) brain = 55;
    else if (params < 300) brain = 65;
    else brain = 72;
  }
  // Small/fast variants lean down, premium variants lean up.
  if (/(nano|mini|lite|lightning|flash)/.test(id)) brain = Math.max(10, brain - 8);
  if (/(ultra|pro|opus|sonnet|large)/.test(id)) brain = Math.min(80, brain + 6);
  return brain;
}

/**
 * Models discovered on a provider's /models endpoint get a guessed brain/tier.
 * Entries may be plain ids or { id, ctx } (ctx from the API's context_length).
 */
export function addDiscoveredModels(providerId, entries) {
  let added = 0;
  for (const raw of entries || []) {
    const entry = typeof raw === 'string' ? { id: raw } : raw || {};
    const id = String(entry.id || '').trim();
    if (!id) continue;
    if (get('SELECT id FROM models WHERE provider = ? AND model = ?', providerId, id)) continue;
    const brain = guessBrain(id);
    // Never auto-assign supervisor to a discovered model.
    const tier = brain >= 65 ? 'reviewer' : 'worker';
    run(
      'INSERT INTO models (provider, model, tier, brain, ctx, enabled, healthy, last_test, last_ms, last_error) VALUES (?, ?, ?, ?, ?, 1, 0, 0, NULL, NULL)',
      providerId, id, tier, brain,
      Number(entry.ctx) > 0 ? Math.round(Number(entry.ctx)) : defaultCtx(providerId),
    );
    added += 1;
  }
  return added;
}

export async function discoverAll() {
  let total = 0;
  for (const provider of Object.values(PROVIDERS)) {
    if (!provider.discover || !provider.wired) continue;
    const account = get(
      "SELECT * FROM accounts WHERE provider = ? AND status NOT IN ('disabled', 'needs_check') AND alias NOT IN ('cu-MUSE', 'cu-QWEN') ORDER BY uses_today ASC, id ASC LIMIT 1",   // the notebook models list themselves
      provider.id,
    );
    if (!account) continue;
    try {
      const secret = account.secret_enc ? decrypt(account.secret_enc) : null;
      const ids = await provider.discover({ account, secret });
      const added = addDiscoveredModels(provider.id, ids);
      total += added;
      if (added) logEvent('info', `models: discovered ${added} from ${provider.id}`);
    } catch (err) {
      logEvent('warn', `models: discovery failed for ${provider.id}: ${err.message}`);
    }
  }
  return total;
}

export function tierModels(tier) {
  // 0.5: Claude CLI (Pro) is the Manager only: never in the normal tiers.
  // 0.6.5: paid models (they use credit) never run automatically either.
  return all("SELECT * FROM models WHERE tier = ? AND provider <> 'claude' AND COALESCE(paid, 0) = 0 ORDER BY healthy DESC, brain DESC, id ASC", String(tier));
}

/**
 * Models of a `router: true` provider (FreeLLMAPI `auto`): they can serve any
 * stage because the provider routes by itself. Tried after the real tiers.
 */
export function routerModels() {
  const ids = Object.values(PROVIDERS).filter((p) => p.router && p.wired).map((p) => p.id);
  if (!ids.length) return [];
  // Only the self-routing entry point counts (`auto`), not every id the
  // provider happens to expose: those keep their tier.
  return all(
    `SELECT * FROM models WHERE provider IN (${ids.map(() => '?').join(',')}) AND lower(model) = 'auto' ORDER BY healthy DESC, brain DESC, id ASC`,
    ...ids,
  );
}

export function bestModelFor(providerId) {
  return get('SELECT * FROM models WHERE provider = ? ORDER BY healthy DESC, brain DESC, id ASC LIMIT 1', String(providerId));
}

export function listModels() {
  return all('SELECT * FROM models ORDER BY provider ASC, brain DESC, id ASC');
}

export function markModel(id, { healthy, ms = null, error = null }) {
  run(
    'UPDATE models SET healthy = ?, last_test = ?, last_ms = ?, last_error = ? WHERE id = ?',
    healthy ? 1 : 0, Date.now(), ms === null ? null : Number(ms), error === null ? null : String(error).slice(0, 300), Number(id),
  );
}

export function updateModel(id, { tier, brain }) {
  const model = get('SELECT * FROM models WHERE id = ?', Number(id));
  if (!model) return null;
  const nextTier = TIERS.includes(tier) ? tier : model.tier;
  const nextBrain = brain === undefined ? model.brain : Math.max(1, Math.min(100, Number(brain) || model.brain));
  run('UPDATE models SET tier = ?, brain = ? WHERE id = ?', nextTier, nextBrain, model.id);
  logEvent('info', `model ${model.provider}/${model.model} -> ${nextTier} brain ${nextBrain}`);
  return get('SELECT * FROM models WHERE id = ?', model.id);
}

/** Update one model row by provider+model (MCP set_model / dashboard edits). */
export function setModelByProvider(provider, model, { tier, brain, ctx, enabled } = {}) {
  const row = get(
    'SELECT * FROM models WHERE provider = ? AND model = ?',
    String(provider || ''), String(model || ''),
  );
  if (!row) return null;
  const nextTier = TIERS.includes(tier) ? tier : row.tier;
  const nextBrain = brain === undefined || brain === null || brain === ''
    ? row.brain
    : Math.max(1, Math.min(100, Number(brain) || row.brain));
  const nextCtx = ctx === undefined || ctx === null || ctx === ''
    ? Number(row.ctx || 0) || defaultCtx(row.provider)
    : Math.max(1000, Math.round(Number(ctx) || 0));
  const nextEnabled = enabled === undefined || enabled === null || enabled === ''
    ? (row.enabled === 0 ? 0 : 1)
    : (enabled === true || Number(enabled) !== 0 ? 1 : 0);
  run(
    'UPDATE models SET tier = ?, brain = ?, ctx = ?, enabled = ? WHERE id = ?',
    nextTier, nextBrain, nextCtx, nextEnabled, row.id,
  );
  logEvent('info', `model ${row.provider}/${row.model} -> ${nextTier} brain ${nextBrain} ctx ${nextCtx}${nextEnabled ? '' : ' (disabled)'}`);
  return get('SELECT * FROM models WHERE id = ?', row.id);
}

/** Model-level health note for a stage, used by the dashboard. */
export function tierSummary() {
  const out = {};
  for (const tier of TIERS) {
    const rows = tierModels(tier);
    out[tier] = {
      total: rows.length,
      healthy: rows.filter((r) => r.healthy).length,
      best: rows.find((r) => r.healthy)?.model || null,
    };
  }
  return out;
}

export function providerOf(model) {
  return getProvider(model.provider);
}
