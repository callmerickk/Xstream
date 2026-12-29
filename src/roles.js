// Role tree (Xcoder AI 0.4): Manager → Assistant → Supervisor → Workers. Each role has an ordered fallback list
// (smartest first) of models, optionally pinned to one account ("<modelId>@<accountId>"). The router tries the
// role's list first for that role's stages; the heartbeat (every minute) works out who is active and logs a
// handover when the first choice errors or hits a limit, and the switch back when it recovers.

import { isLinkModel } from './llmlinks.js';
import { all, get, logEvent, setting, setSetting } from './db.js';
import { getProvider } from './providers/index.js';
import { strength } from './appapi.js';
import { bus } from './bus.js';

export const ROLES = [
  { id: 'manager', label: 'Manager', stages: ['plan'], about: 'Plans the work and splits it into parts.' },
  { id: 'assistant', label: 'Assistant', stages: ['assemble', 'fix'], about: 'Merges the parts, runs the checks and fixes what fails.' },
  { id: 'supervisor', label: 'Supervisor', stages: ['supervise'], about: 'Signs off the final version of every piece.' },
  { id: 'reviewer', label: 'Reviewer', stages: ['review'], about: 'Reviews each piece and fixes what is wrong.' },
  { id: 'workers', label: 'Workers', stages: ['write'], about: 'Write the code and text. Empty = every healthy model, best first.' },
];
export const roleOfStage = (stage) => ROLES.find((r) => r.stages.includes(String(stage)))?.id || null;

const CLI_NAMES = { claude: 'Claude', geminicli: 'Antigravity', chatgpt: 'ChatGPT', mistral: 'Mistral' };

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
  return { ...d, on: !off, available: d.available && !off, why: off ? 'switched off' : d.why, reason: reasonOf(role, key), health: off ? 'off' : d.available ? 'ok' : (d.why === 'last check failed' || d.why === 'signed out' ? 'bad' : 'warn') };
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

/** May this model be given work? (the same filter for the role lists and for workers_list) */
export function pickable(m, role = '') {
  if (!getProvider(m.provider) || ['freebuff', 'freebuffweb', 'arena'].includes(m.provider)) return false;
  if (Number(m.paid)) return false;   // 0.6.5: paid (credit) models are never assigned to a role
  if (isLinkModel(m.model)) return false;   // 0.9.3: notebook models answer one request at a time: kept free for the owner's chats
  // 0.5: Claude CLI only for the Manager, only Opus.
  return !isClaude(m) || (role === 'manager' && m.model === 'claude-opus');
}

/** Every pickable entry: CLI models once per CLI account, other models once (any account). Smartest first. */
export function options(role = '') {
  const out = [];
  for (const m of all('SELECT * FROM models WHERE enabled = 1')) {
    if (!pickable(m, role)) continue;
    const p = getProvider(m.provider);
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
export function setRoleList(role, keys, { auto = false } = {}) {
  if (!ROLES.some((r) => r.id === role)) throw new Error('unknown role');
  // 0.6: a list the owner edits is locked, so the auto-planner leaves it alone (unlock to hand it back).
  if (!auto) setSetting(`role_lock_${role}`, '1');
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
    return { id: r.id, label: r.label, about: r.about, list, active: act, locked: isLocked(r.id), options: options(r.id).filter((o) => !list.some((e) => e.key === o.key)),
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


// ---------- 0.6: auto-assign planner ----------
// Fills every unlocked role from all accounts and models: strongest to Manager backups and Assistant, the next tier
// to Supervisor and Reviewer, everything else (and every free provider) to Workers. Many accounts of one CLI are
// spread over the roles so their limits are used evenly. Re-runs when accounts change and every 10 minutes.
const FREE = new Set(['openrouter', 'freellmapi', 'nara', 'kaggle', 'freemodel', 'duck', 'v0', 'arena', 'freebuff', 'freebuffweb']);
const CLI_TITLE = { geminicli: 'Antigravity', chatgpt: 'Codex', mistral: 'Mistral' };

export const isLocked = (role) => setting(`role_lock_${role}`, '') === '1';
export function setLocked(role, on) { setSetting(`role_lock_${role}`, on ? '1' : ''); if (!on) planRoles('unlocked'); }
function reasonOf(role, key) { try { return (JSON.parse(setting(`role_why_${role}`, '{}')) || {})[key] || ''; } catch { return ''; } }

function freeAccounts(provider) {
  const now = Date.now();
  return all("SELECT status, cooldown_until FROM accounts WHERE provider = ? AND status NOT IN ('disabled','needs_check')", provider)
    .filter((a) => !(Number(a.cooldown_until) > now)).length;
}

export function planRoles(why = 'manual') {
  const lists = { manager: [], assistant: [], supervisor: [], reviewer: [], workers: [] };
  const reasons = { manager: {}, assistant: {}, supervisor: {}, reviewer: {}, workers: {} };
  const put = (role, key, reason, score) => { if (!lists[role].some((e) => e.key === key)) { lists[role].push({ key, score }); reasons[role][key] = reason; } };
  const opts = options('workers').filter((o) => o.key !== WEB_CLAUDE);
  // CLI accounts, grouped per CLI (its strongest model), spread over the roles.
  const groups = new Map();
  for (const o of opts.filter((x) => x.accountId)) {
    const m = get('SELECT provider FROM models WHERE id = ?', o.modelId);
    const g = groups.get(m.provider) || new Map();
    const cur = g.get(o.accountId);
    if (!cur || o.strength > cur.strength) g.set(o.accountId, o);
    groups.set(m.provider, g);
  }
  for (const [prov, g] of groups) {
    const accs = [...g.values()].sort((a, b) => b.available - a.available || a.accountId - b.accountId);
    const n = accs.length; const title = CLI_TITLE[prov] || prov;
    const nA = n >= 8 ? 2 : n >= 3 ? 1 : 0; const nS = n >= 4 ? 1 : 0; const nR = n >= 4 ? 1 : 0;
    accs.forEach((o, i) => {
      const tag = `${title} account ${i + 1} of ${n}${o.available ? '' : ` (${o.why})`}`;
      const sc = o.strength + (o.available ? 3 : -20);
      if (n <= 2) {
        const tier = o.strength >= 90 ? 'assistant' : o.strength >= 80 ? 'supervisor' : 'workers';
        put(tier, o.key, `strong (${o.strength}), ${tag}`, sc);
        if (tier === 'supervisor') put('reviewer', o.key, `strong (${o.strength}), ${tag}`, sc);
        put('workers', o.key, `${tag}: also writes so its limit is used`, sc - 10);
      } else if (i < nA) put('assistant', o.key, `${tag}: spread for even limits`, sc);
      else if (i < nA + nS) put('supervisor', o.key, `${tag}: spread for even limits`, sc);
      else if (i < nA + nS + nR) put('reviewer', o.key, `${tag}: spread for even limits`, sc);
      else put('workers', o.key, `${tag}: spread for even limits`, sc);
    });
  }
  // API models: by strength and how many accounts are free.
  for (const o of opts.filter((x) => !x.accountId)) {
    const m = get('SELECT provider FROM models WHERE id = ?', o.modelId);
    const free = freeAccounts(m.provider);
    const sc = o.strength + Math.min(free, 5) + (o.available ? 0 : -30);
    const note = `${o.strength >= 90 ? 'strong' : o.strength >= 80 ? 'good' : 'light'} (${o.strength}), ${free} account${free === 1 ? '' : 's'} free`;
    if (FREE.has(m.provider)) { put('workers', o.key, `free model (${o.provider}) → Workers`, sc); continue; }
    if (o.strength >= 90) { put('assistant', o.key, note, sc); put('manager', o.key, `${note}: Manager backup`, sc); put('supervisor', o.key, `${note}: fallback`, sc - 15); put('reviewer', o.key, `${note}: fallback`, sc - 15); }
    else if (o.strength >= 80) { put('supervisor', o.key, note, sc); put('reviewer', o.key, note, sc); put('workers', o.key, `${note}: fallback`, sc - 15); }
    else put('workers', o.key, note, sc);
  }
  const sorted = (r, max) => lists[r].sort((a, b) => b.score - a.score).slice(0, max).map((e) => e.key);
  const changed = [];
  for (const r of ['assistant', 'supervisor', 'reviewer', 'workers']) {
    if (isLocked(r)) continue;
    setRoleList(r, sorted(r, r === 'workers' ? 20 : 8), { auto: true });
    setSetting(`role_why_${r}`, JSON.stringify(reasons[r]));
    changed.push(r);
  }
  if (!isLocked('manager')) {
    // Manager: Claude CLI (Opus) accounts first, the browser Claude, then the strongest backups.
    const opus = get("SELECT id FROM models WHERE provider = 'claude' AND model = 'claude-opus'");
    const claude = opus ? all("SELECT id FROM accounts WHERE provider = 'claude' ORDER BY id ASC").map((a) => `${opus.id}@${a.id}`) : [];
    const why = Object.fromEntries(claude.map((k, i) => [k, i ? 'Claude Pro backup' : 'Claude Pro (Opus)']));
    for (const k of sorted('manager', 3)) why[k] = reasons.manager[k];
    setRoleList('manager', [...claude, WEB_CLAUDE, ...sorted('manager', 3)], { auto: true });
    setSetting('role_why_manager', JSON.stringify(why));
    changed.push('manager');
  }
  setSetting('roles_planned_at', String(Date.now()));
  if (changed.length) logEvent('info', `roles: auto-planned ${changed.join(', ')} (${why})`);
  return changed;
}
export const plannedAt = () => Number(setting('roles_planned_at', '0')) || 0;

// One-time: lists the owner saved before 0.6 count as the owner's choice (locked); the new Reviewer and Workers are planned.
if (!setting('roles_lock_migrated', '')) {
  for (const r of ['manager', 'assistant', 'supervisor']) if (setting(`role_list_${r}`, null)) setSetting(`role_lock_${r}`, '1');
  setSetting('roles_lock_migrated', '1');
}
let planTimer = null;
bus.on('ev', (ev) => { if (ev.type === 'accounts') { clearTimeout(planTimer); planTimer = setTimeout(() => { try { planRoles('accounts changed'); } catch (e) { logEvent('warn', `roles plan: ${e.message}`); } }, 10_000); } });
setInterval(() => { try { planRoles('limits check'); } catch (e) { logEvent('warn', `roles plan: ${e.message}`); } }, 10 * 60_000).unref();
setTimeout(() => { try { planRoles('start'); } catch (e) { logEvent('warn', `roles plan: ${e.message}`); } }, 20_000).unref();
