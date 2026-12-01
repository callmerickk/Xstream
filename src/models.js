// Brain tiers: seed loading, model discovery, tier lookups, health updates.

import fs from 'node:fs';
import path from 'node:path';
import { ROOT, all, get, run, logEvent } from './db.js';
import { PROVIDERS, getProvider } from './providers/index.js';
import { decrypt } from './secrets.js';

const SEED_PATH = path.join(ROOT, 'src', 'models.seed.json');

export const TIERS = ['worker', 'reviewer', 'supervisor', 'oracle'];

// Stage -> tier preference. Oracle is never used automatically.
const STAGE_TIERS = {
  write: ['worker', 'reviewer'],
  review: ['reviewer', 'supervisor'],
  supervise: ['supervisor', 'reviewer'],
  plan: ['supervisor', 'reviewer'],
  assemble: ['supervisor', 'reviewer'],
};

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
      `INSERT INTO models (provider, model, tier, brain, healthy, last_test, last_ms, last_error)
       VALUES (?, ?, ?, ?, 0, 0, NULL, NULL)`,
      String(entry.provider), String(entry.model), String(entry.tier),
      Math.max(1, Math.min(100, Number(entry.brain) || 30)),
    );
    added += 1;
  }
  if (added) logEvent('info', `models: seeded ${added} rows`);
  return added;
}

/** Models discovered on a provider's /models endpoint become worker/30. */
export function addDiscoveredModels(providerId, modelIds) {
  let added = 0;
  for (const modelId of modelIds) {
    const id = String(modelId || '').trim();
    if (!id) continue;
    if (get('SELECT id FROM models WHERE provider = ? AND model = ?', providerId, id)) continue;
    run(
      "INSERT INTO models (provider, model, tier, brain, healthy, last_test, last_ms, last_error) VALUES (?, ?, 'worker', 30, 0, 0, NULL, NULL)",
      providerId, id,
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
      "SELECT * FROM accounts WHERE provider = ? AND status NOT IN ('disabled', 'needs_check') ORDER BY uses_today ASC, id ASC LIMIT 1",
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
  return all('SELECT * FROM models WHERE tier = ? ORDER BY healthy DESC, brain DESC, id ASC', String(tier));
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
