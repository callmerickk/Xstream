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
export const roleOfStage = (stage) => ROLES.find((r) => r.stages.includes(String(stage)))?.id || null;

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

// 0.5: the free Claude account in the app's browser, as a Manager backup (the owner presses send; see claude.js).
export const WEB_CLAUDE = 'web:claude';
const isClaude = (m) => m?.provider === 'claude';

function offList(role) { try { return JSON.parse(setting(`role_off_${role}`, '[]')) || []; } catch { return []; } }
export function isOff(role, key) { return offList(role).includes(String(key)); }
export function setOff(role, key, off) {
  const cur = new Set(offList(role));
  if (off) cur.add(String(key)); else cur.delete(String(key));
  setSetting(`role_off_${role}`, JSON.stringify([...cur]));
  lastActive.delete(role);
}

/** One list entry with everything the app shows. */
export function describe(key, role = '') {
  if (key === WEB_CLAUDE) {
    const off = role && isOff(role, key);
    return { key, modelId: 0, accountId: 0, name: 'Claude (backup, in the app)', provider: 'Free Claude account · you press send', strength: 90,
      available: false, web: true, on: !off, why: off ? 'switched off' : 'used when you send work to Claude', health: off ? 'off' : 'warn' };
  }
  const d = describeModel(key);
  const off = role && isOff(role, key);
  return { ...d, on: !off, available: d.available && !off, why: off ? 'switched off' : d.why, health: off ? 'off' : d.available ? 'ok' : (d.why === 'last check failed' || d.why === 'signed out' ? 'bad' : 'warn') };
}

function describeModel(key) {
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
  else if (accountId && Number(get('SELECT ok FROM app_cli WHERE account_id = ?', accountId)?.ok ?? 1) === 0) why = 'last check failed';
  else if (!accountId && !all("SELECT * FROM accounts WHERE provider = ? AND status IN ('ready','cooling')", m.provider).some((a) => accountUsable(a, now))) why = 'no free account';
  else if (!Number(m.healthy) && !(p?.kind === 'cli')) why = 'unhealthy';
  return { key, modelId, accountId, name, provider: p?.label || m.provider, strength: strength(m), available: !why, why };
}

/** Every pickable entry: CLI models once per CLI account, other models once (any account). Smartest first. */
export function options(role = '') {
  const out = [];
  for (const m of all('SELECT * FROM models WHERE enabled = 1')) {
    const p = getProvider(m.provider);
    if (!p || ['freebuff', 'freebuffweb', 'arena'].includes(m.provider)) continue;
    // 0.5: Claude CLI only for the Manager, only Opus.
    if (isClaude(m) && (role !== 'manager' || m.model !== 'claude-opus')) continue;
    if (p.kind === 'cli') {
      for (const a of all('SELECT id FROM accounts WHERE provider = ? ORDER BY id ASC', m.provider)) out.push(describe(`${m.id}@${a.id}`));
    } else if (all('SELECT 1 AS x FROM accounts WHERE provider = ? LIMIT 1', m.provider).length) out.push(describe(String(m.id)));
  }
  if (role === 'manager') out.push(describe(WEB_CLAUDE, role));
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
    return [...claude, WEB_CLAUDE, ...smart];
  }
  return opts.filter((o) => o.available).slice(0, 5).map((o) => o.key);
}

/** Keys allowed in a role: Claude CLI only in the Manager and only with Opus; the browser Claude only in the Manager. */
function allowed(role, key) {
  if (key === WEB_CLAUDE) return role === 'manager';
  const m = get('SELECT provider, model FROM models WHERE id = ?', parseKey(key).modelId);
  if (!m) return true;
  return !isClaude(m) || (role === 'manager' && m.model === 'claude-opus');
}

export function roleList(role) {
  const raw = setting(`role_list_${role}`, null);
  let list = null;
  if (raw) { try { const v = JSON.parse(raw); if (Array.isArray(v)) list = v.map(String); } catch { /* default */ } }
  const out = (list || defaults(role)).filter((k) => allowed(role, k));
  // The browser Claude always sits in the Manager list (after the Claude CLI accounts); switch it off to skip it.
  if (role === 'manager' && !out.includes(WEB_CLAUDE)) {
    let at = 0;
    out.forEach((k, i) => { const m = get('SELECT provider FROM models WHERE id = ?', parseKey(k).modelId); if (isClaude(m)) at = i + 1; });
    out.splice(at, 0, WEB_CLAUDE);
  }
  return out;
}
export function setRoleList(role, keys) {
  if (!ROLES.some((r) => r.id === role)) throw new Error('unknown role');
  const clean = [...new Set((Array.isArray(keys) ? keys : []).map(String).filter((k) => (/^\d+(@\d+)?$/.test(k) || k === WEB_CLAUDE) && allowed(role, k)))].slice(0, 20);
  setSetting(`role_list_${role}`, JSON.stringify(clean));
  lastActive.delete(role);
  return clean;
}

export function activeOf(role) {
  const list = roleList(role).map((k) => describe(k, role));
  const i = list.findIndex((e) => e.available);
  if (i < 0) return { index: -1, name: role === 'workers' ? 'Automatic' : 'Nobody free (waiting)', backup: false };
  return { index: i, name: list[i].name, key: list[i].key, backup: i > 0 };
}

export function rolesView() {
  return ROLES.map((r) => {
    const list = roleList(r.id).map((k) => describe(k, r.id));
    const act = activeOf(r.id);
    return { id: r.id, label: r.label, about: r.about, list, active: act, options: options(r.id).filter((o) => !list.some((e) => e.key === o.key)),
      line: `${r.label}: ${act.name}${act.backup ? ' (backup)' : ''}` };
  });
}

/** For the router: the role's entries for this stage, in order, that can run now. */
export function roleCandidates(stage) {
  const role = roleOfStage(stage);
  if (!role) return [];
  const out = [];
  for (const key of roleList(role)) {
    if (key === WEB_CLAUDE) continue;
    const d = describe(key, role);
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
