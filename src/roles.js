// Role tree (Xcoder AI 0.4): Manager → Assistant → Supervisor → Workers. Each role has an ordered fallback list
// (smartest first) of models, optionally pinned to one account ("<modelId>@<accountId>"). The router tries the
// role's list first for that role's stages; the heartbeat (every minute) works out who is active and logs a
// handover when the first choice errors or hits a limit, and the switch back when it recovers.

import { all, get, logEvent, setting, setSetting } from './db.js';
import { getProvider } from './providers/index.js';
import { strength } from './appapi.js';

export const ROLES = [
  { id: 'manager', label: 'Manager', stages: ['plan'], about: 'Plans the work and splits it into parts.' },
  { id: 'assistant', label: 'Assistant', stages: ['assemble', 'fix'], about: 'Merges the parts, runs the checks and fixes what fails.' },
  { id: 'supervisor', label: 'Supervisor', stages: ['review', 'supervise'], about: 'Reviews every piece and signs off the final version.' },
  { id: 'workers', label: 'Workers', stages: ['write'], about: 'Write the code and text. Empty = every healthy model, best first.' },
];
const roleOfStage = (stage) => ROLES.find((r) => r.stages.includes(String(stage)))?.id || null;

const CLI_NAMES = { claude: 'Claude', geminicli: 'Gemini', chatgpt: 'ChatGPT', mistral: 'Mistral' };

function cliLabel(account) {
  if (!account || !CLI_NAMES[account.provider]) return account?.alias || '';
  const ids = all('SELECT id FROM accounts WHERE provider = ? ORDER BY id ASC', account.provider).map((r) => Number(r.id));
  return `${CLI_NAMES[account.provider]} ${ids.indexOf(Number(account.id)) + 1}`;
}

function parseKey(key) {
  const [m, a] = String(key || '').split('@');
  return { modelId: Number(m) || 0, accountId: Number(a) || 0 };
}

function accountUsable(a, now = Date.now()) {
  if (!a) return false;
  if (a.status === 'cooling' && Number(a.cooldown_until) > now) return false;
  if (Number(a.cooldown_until) > now) return false;
  return a.status === 'ready' || (a.status === 'cooling' && Number(a.cooldown_until) <= now);
}

/** One list entry with everything the app shows. */
export function describe(key) {
  const { modelId, accountId } = parseKey(key);
  const m = get('SELECT * FROM models WHERE id = ?', modelId);
  if (!m) return { key, name: 'Removed model', provider: '', available: false, why: 'gone' };
  const p = getProvider(m.provider);
  const now = Date.now();
  const acc = accountId ? get('SELECT * FROM accounts WHERE id = ?', accountId) : null;
  const model = String(m.model || '').split('|').pop();
  const name = acc ? `${cliLabel(acc)} · ${model}` : model;
  let why = '';
  if (!p?.wired) why = 'not set up';
  else if (!Number(m.enabled)) why = 'off';
  else if (Number(m.cooldown_until) > now) why = 'resting (limit)';
  else if (accountId && !acc) why = 'account removed';
  else if (accountId && !accountUsable(acc, now)) why = acc.status === 'disabled' ? 'signed out' : 'resting (limit)';
  else if (!accountId && !all("SELECT * FROM accounts WHERE provider = ? AND status IN ('ready','cooling')", m.provider).some((a) => accountUsable(a, now))) why = 'no free account';
  else if (!Number(m.healthy) && !(p?.kind === 'cli')) why = 'unhealthy';
  return { key, modelId, accountId, name, provider: p?.label || m.provider, strength: strength(m), available: !why, why };
}

/** Every pickable entry: CLI models once per CLI account, other models once (any account). Smartest first. */
export function options() {
  const out = [];
  for (const m of all('SELECT * FROM models WHERE enabled = 1')) {
    const p = getProvider(m.provider);
    if (!p || ['freebuff', 'freebuffweb', 'arena'].includes(m.provider)) continue;
    if (p.kind === 'cli') {
      for (const a of all('SELECT id FROM accounts WHERE provider = ? ORDER BY id ASC', m.provider)) out.push(describe(`${m.id}@${a.id}`));
    } else if (all('SELECT 1 AS x FROM accounts WHERE provider = ? LIMIT 1', m.provider).length) out.push(describe(String(m.id)));
  }
  return out.sort((a, b) => b.available - a.available || b.strength - a.strength);
}

function defaults(role) {
  if (role === 'workers') return [];
  const opts = options();
  const smart = opts.filter((o) => o.available && !o.accountId).slice(0, 4).map((o) => o.key);
  if (role === 'manager') {
    // The Pro Claude CLI account first, the second Claude account as backup, then the smartest models.
    const opus = get("SELECT id FROM models WHERE provider = 'claude' AND model = 'claude-opus'");
    const claude = opus ? all("SELECT id FROM accounts WHERE provider = 'claude' ORDER BY id ASC LIMIT 2").map((a) => `${opus.id}@${a.id}`) : [];
    return [...claude, ...smart];
  }
  return opts.filter((o) => o.available).slice(0, 5).map((o) => o.key);
}

export function roleList(role) {
  const raw = setting(`role_list_${role}`, null);
  if (raw) { try { const v = JSON.parse(raw); if (Array.isArray(v)) return v.map(String); } catch { /* default */ } }
  return defaults(role);
}
export function setRoleList(role, keys) {
  if (!ROLES.some((r) => r.id === role)) throw new Error('unknown role');
  const clean = [...new Set((Array.isArray(keys) ? keys : []).map(String).filter((k) => /^\d+(@\d+)?$/.test(k)))].slice(0, 20);
  setSetting(`role_list_${role}`, JSON.stringify(clean));
  lastActive.delete(role);
  return clean;
}

export function activeOf(role) {
  const list = roleList(role).map(describe);
  const i = list.findIndex((e) => e.available);
  if (i < 0) return { index: -1, name: role === 'workers' ? 'Automatic' : 'Nobody free (waiting)', backup: false };
  return { index: i, name: list[i].name, key: list[i].key, backup: i > 0 };
}

export function rolesView() {
  return ROLES.map((r) => {
    const list = roleList(r.id).map(describe);
    const act = activeOf(r.id);
    return { id: r.id, label: r.label, about: r.about, list, active: act,
      line: `${r.label}: ${act.name}${act.backup ? ' (backup)' : ''}` };
  });
}

/** For the router: the role's entries for this stage, in order, that can run now. */
export function roleCandidates(stage) {
  const role = roleOfStage(stage);
  if (!role) return [];
  const out = [];
  for (const key of roleList(role)) {
    const d = describe(key);
    if (!d.available) continue;
    const model = get('SELECT * FROM models WHERE id = ?', d.modelId);
    if (model) out.push({ model, accountId: d.accountId || 0 });
  }
  return out;
}

// Heartbeat: log handovers and switch-backs.
const lastActive = new Map();
function heartbeat() {
  for (const r of ROLES) {
    if (r.id === 'workers') continue;
    let act; try { act = activeOf(r.id); } catch { continue; }
    const prev = lastActive.get(r.id);
    if (prev && prev.key !== act.key) {
      if (act.index < 0) logEvent('warn', `${r.label}: nobody free right now (all in the list are resting)`);
      else if (act.backup && (prev.index < 0 || act.index > prev.index)) logEvent('warn', `${r.label}: ${act.name} (backup) took over from ${prev.name}`);
      else logEvent('info', `${r.label}: back on ${act.name}${act.backup ? ' (backup)' : ''}`);
    }
    lastActive.set(r.id, act);
  }
}
setInterval(heartbeat, 60_000).unref();
setTimeout(heartbeat, 5_000).unref();
