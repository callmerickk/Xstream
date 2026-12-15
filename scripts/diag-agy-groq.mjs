// 15 Dec: one-off diagnosis for Antigravity (geminicli) and Groq accounts. Writes results to the hub events. No secrets logged.
import fs from 'node:fs';
try { for (const line of fs.readFileSync(new URL('../.env', import.meta.url), 'utf8').split('\n')) { const m = line.match(/^([A-Z0-9_]+)=(.*)$/); if (m && !(m[1] in process.env)) process.env[m[1]] = m[2].replace(/^['"]|['"]$/g, ''); } } catch {}
const { all, logEvent } = await import('../src/db.js');
const { decrypt } = await import('../src/secrets.js');
const say = (s) => logEvent('info', `diag: ${String(s).slice(0, 380)}`);
for (const a of all("SELECT * FROM accounts WHERE provider IN ('geminicli','groq') ORDER BY provider, id")) {
  say(`${a.provider} ${a.alias} status=${a.status} reserve=${a.reserve} uses=${a.uses_today} cool=${a.cooldown_until ? new Date(Number(a.cooldown_until)).toISOString().slice(11, 16) : '-'} err=${String(a.last_error || '').replace(/\s+/g, ' ').slice(0, 220)}`);
  if (a.provider !== 'groq') continue;
  let key = null; try { key = a.secret_enc ? decrypt(a.secret_enc) : null; } catch (e) { say(`groq ${a.alias} decrypt failed: ${e.message}`); }
  if (!key) continue;
  key = String(key).trim();
  const shape = `${key.slice(0, 4)}… len=${key.length} ws=${/\s/.test(key)} json=${key.startsWith('{')}`;
  try {
    const r = await fetch('https://api.groq.com/openai/v1/models', { headers: { Authorization: `Bearer ${key}` } });
    const t = (await r.text()).replace(/\s+/g, ' ').slice(0, 200);
    say(`groq ${a.alias} key ${shape} · /models HTTP ${r.status} ${r.ok ? '' : t}`);
    const c = await fetch('https://api.groq.com/openai/v1/chat/completions', { method: 'POST', headers: { Authorization: `Bearer ${key}`, 'content-type': 'application/json' }, body: JSON.stringify({ model: 'llama-3.1-8b-instant', max_tokens: 3, messages: [{ role: 'user', content: 'ok' }] }) });
    say(`groq ${a.alias} chat HTTP ${c.status} ${c.ok ? '' : (await c.text()).replace(/\s+/g, ' ').slice(0, 200)}`);
  } catch (e) { say(`groq ${a.alias} fetch error ${e.message}`); }
}
// models the router may use
for (const m of all("SELECT provider, model, enabled, healthy FROM models WHERE provider IN ('groq','geminicli') ORDER BY provider, model")) say(`model ${m.provider}/${m.model} enabled=${m.enabled} healthy=${m.healthy}`);
