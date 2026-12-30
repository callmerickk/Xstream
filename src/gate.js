// Xcoder AI 0.9.1: the gatekeeper. Everything sent to an outside AI passes here. Secrets are masked by CODE, never by
// an AI: (1) every secret the hub stores (account keys, tokens, the hub's own env secrets) is replaced wherever it
// appears, (2) a pattern scanner catches keys, tokens, private keys, emails and passwords. A model the owner approved
// on the phone (provider + model, for a few hours) gets the text unmasked, for a build that needs the real files.
import { all, get, run, db, logEvent, setting, setSetting } from './db.js';
import { decrypt } from './secrets.js';
import { scrubSecrets } from './kb.js';

let known = { at: 0, list: [] };
function knownSecrets() {
  if (Date.now() - known.at < 5 * 60_000) return known.list;
  const out = new Set();
  for (const r of all('SELECT secret_enc FROM main.accounts WHERE secret_enc IS NOT NULL')) {
    let v = ''; try { v = decrypt(r.secret_enc); } catch { continue; }
    try { const j = JSON.parse(v); for (const x of Object.values(j)) if (typeof x === 'string' && x.length >= 12 && !/^https?:\/\//.test(x)) out.add(x); } catch { if (v.length >= 12) out.add(v); }
  }
  for (const [k, v] of Object.entries(process.env)) if (/KEY|TOKEN|SECRET|PASS/i.test(k) && String(v).length >= 12) out.add(String(v));
  known = { at: Date.now(), list: [...out].sort((a, b) => b.length - a.length) };
  return known.list;
}

/** Mask every secret in a text (code only). */
export function mask(text) {
  let t = String(text ?? '');
  if (!t) return t;
  for (const s of knownSecrets()) if (t.includes(s)) t = t.split(s).join('[secret]');
  return scrubSecrets(t);
}

const approvals = () => { try { return JSON.parse(setting('gate_approved', '{}')) || {}; } catch { return {}; } };
export function approve(provider, model, hours = 6) {
  const a = approvals(); a[`${provider}|${model}`] = Date.now() + Math.min(48, Math.max(1, Number(hours) || 6)) * 3600_000;
  setSetting('gate_approved', JSON.stringify(a)); logEvent('info', `gatekeeper: ${provider}/${model} approved for full files (${hours} h)`);
}
export function revoke(provider, model) { const a = approvals(); delete a[`${provider}|${model}`]; setSetting('gate_approved', JSON.stringify(a)); }
export function approved(provider, model) { return (approvals()[`${provider}|${model}`] || 0) > Date.now(); }
export const approvedList = () => Object.entries(approvals()).filter(([, u]) => u > Date.now()).map(([k, u]) => ({ key: k, until: u }));

/** Wrap a provider so every run goes through the gate. */
export function gateProvider(p) {
  if (!p || p.__gated || typeof p.run !== 'function') return p;
  const orig = p.run.bind(p);
  p.run = (opts = {}) => {
    if (approved(p.id, opts.model)) return orig(opts);
    const o = { ...opts };
    if (o.prompt) o.prompt = mask(o.prompt);
    if (o.system) o.system = mask(o.system);
    if (Array.isArray(o.messages)) o.messages = o.messages.map((m) => ({ ...m, content: typeof m.content === 'string' ? mask(m.content) : m.content }));
    return orig(o);
  };
  p.__gated = true;
  return p;
}
