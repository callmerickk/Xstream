// Other MCP servers behind Xcoder: stored here, listed and called through the hub,
// so a chat that only has Xcoder can still use them. Secrets are stored encrypted.
import { Client } from '@modelcontextprotocol/sdk/client/index.js';
import { StreamableHTTPClientTransport } from '@modelcontextprotocol/sdk/client/streamableHttp.js';
import { SSEClientTransport } from '@modelcontextprotocol/sdk/client/sse.js';
import { StdioClientTransport } from '@modelcontextprotocol/sdk/client/stdio.js';
import { db, all, get, run, logEvent } from '../db.js';
import { encrypt, decrypt } from '../secrets.js';

db.exec(`CREATE TABLE IF NOT EXISTS connectors (
  name TEXT PRIMARY KEY,
  kind TEXT NOT NULL,
  target TEXT NOT NULL,
  args TEXT DEFAULT '[]',
  secret_enc TEXT,
  guest INTEGER DEFAULT 0,
  enabled INTEGER DEFAULT 1,
  tools_cache TEXT,
  cached_at INTEGER DEFAULT 0,
  created_at INTEGER NOT NULL
)`);

const NAME_RE = /^[a-z0-9-]{2,30}$/;
const STDIO_CMDS = new Set(['npx', 'node', 'uvx', 'python3']);
const CACHE_MS = 6 * 60 * 60 * 1000;
const short = (err) => String(err?.message || err).slice(0, 200);

function withTimeout(promise, ms, msg) {
  let id;
  const t = new Promise((_, rej) => { id = setTimeout(() => rej(new Error(msg)), ms); });
  return Promise.race([promise, t]).finally(() => clearTimeout(id));
}

function targetError(kind, target) {
  if (kind === 'stdio') return STDIO_CMDS.has(target) ? '' : `stdio target must be one of ${[...STDIO_CMDS].join(', ')}`;
  let u;
  try { u = new URL(target); } catch { return 'target must be a URL'; }
  if (u.protocol === 'https:') return '';
  if (u.protocol === 'http:' && ['127.0.0.1', 'localhost'].includes(u.hostname)) return '';
  return 'http/sse target must be https:// (or http://localhost)';
}

function rowFor(name, role) {
  if (!NAME_RE.test(String(name))) return { error: `invalid name: ${name}` };
  const row = get('SELECT * FROM connectors WHERE name = ?', String(name));
  if (!row || (role === 'guest' && !Number(row.guest))) return { error: `connector ${name} not found` };
  if (!Number(row.enabled)) return { error: `connector ${name} is off` };
  return { row };
}

async function withClient(row, fn) {
  let secrets = {};
  if (row.secret_enc) {
    try { secrets = JSON.parse(decrypt(row.secret_enc)) || {}; } catch { throw new Error('stored secret unreadable'); }
  }
  let transport;
  if (row.kind === 'http') {
    transport = new StreamableHTTPClientTransport(new URL(row.target), { requestInit: { headers: secrets } });
  } else if (row.kind === 'sse') {
    transport = new SSEClientTransport(new URL(row.target), { requestInit: { headers: secrets } });
  } else {
    let args = [];
    try { args = JSON.parse(row.args || '[]'); } catch { args = []; }
    // Never hand the hub's own environment (keys) to a child server.
    const env = { PATH: process.env.PATH || '/usr/bin:/bin', HOME: process.env.HOME || '/tmp', ...secrets };
    transport = new StdioClientTransport({ command: row.target, args, env });
  }
  const client = new Client({ name: 'xcoder-hub', version: '1.0.0' });
  try {
    await withTimeout(client.connect(transport), 30_000, 'connect timeout');
    return await withTimeout(fn(client), 60_000, 'call timeout');
  } finally {
    await client.close().catch(() => {});
  }
}

function formatTools(tools) {
  const lines = tools.map((t) => {
    const props = Object.keys(t?.inputSchema?.properties || {});
    const required = new Set(t?.inputSchema?.required || []);
    const args = props.map((p) => (required.has(p) ? `${p}*` : p)).join(', ');
    return `${t.name} — ${String(t.description || '').replace(/\s+/g, ' ').slice(0, 100)} · args: ${args || 'none'}`;
  });
  const out = lines.join('\n');
  return out.length > 3500 ? `${out.slice(0, 3490)}\n[clipped]` : out;
}

async function loadTools(row) {
  const tools = await withClient(row, async (client) => (await client.listTools())?.tools || []);
  run('UPDATE connectors SET tools_cache = ?, cached_at = ? WHERE name = ?', JSON.stringify(tools), Date.now(), row.name);
  return tools;
}

export async function addConnector({ name, kind, target, args = [], secrets = {}, guest = false }) {
  const n = String(name || '');
  if (!NAME_RE.test(n)) return 'name must be 2-30 of a-z 0-9 -';
  if (!['http', 'sse', 'stdio'].includes(kind)) return 'kind must be http, sse or stdio';
  const bad = targetError(kind, String(target || ''));
  if (bad) return bad;
  if (!Array.isArray(args) || args.length > 20 || args.some((a) => typeof a !== 'string')) return 'args must be up to 20 strings';
  const entries = Object.entries(secrets || {});
  if (entries.some(([, v]) => typeof v !== 'string')) return 'secrets must be text values';
  const secretEnc = entries.length ? encrypt(JSON.stringify(Object.fromEntries(entries))) : null;
  run(
    `INSERT INTO connectors (name, kind, target, args, secret_enc, guest, enabled, tools_cache, cached_at, created_at)
     VALUES (?, ?, ?, ?, ?, ?, 1, NULL, 0, ?)
     ON CONFLICT(name) DO UPDATE SET kind = excluded.kind, target = excluded.target, args = excluded.args,
       secret_enc = excluded.secret_enc, guest = excluded.guest, tools_cache = NULL, cached_at = 0`,
    n, kind, String(target), JSON.stringify(args), secretEnc, guest ? 1 : 0, Date.now(),
  );
  logEvent('info', `connector ${n} saved (${kind})`);
  try {
    const tools = await loadTools(get('SELECT * FROM connectors WHERE name = ?', n));
    return `connector ${n} saved · ${tools.length} tools`;
  } catch (err) {
    logEvent('warn', `connector ${n} tools failed: ${short(err)}`);
    return `connector ${n} saved · tools failed: ${short(err)}`;
  }
}

export function removeConnector(name) {
  const res = run('DELETE FROM connectors WHERE name = ?', String(name || ''));
  return Number(res.changes) ? `connector ${name} removed` : `connector ${name} not found`;
}

export function setConnector(name, { enabled, guest } = {}) {
  const sets = [];
  const vals = [];
  if (typeof enabled === 'boolean') { sets.push('enabled = ?'); vals.push(enabled ? 1 : 0); }
  if (typeof guest === 'boolean') { sets.push('guest = ?'); vals.push(guest ? 1 : 0); }
  if (!sets.length) return 'nothing to change';
  const res = run(`UPDATE connectors SET ${sets.join(', ')} WHERE name = ?`, ...vals, String(name || ''));
  return Number(res.changes) ? `connector ${name} updated` : `connector ${name} not found`;
}

export function listConnectors(role) {
  const rows = role === 'guest'
    ? all('SELECT * FROM connectors WHERE guest = 1 AND enabled = 1 ORDER BY name')
    : all('SELECT * FROM connectors ORDER BY name');
  if (!rows.length) return 'no connectors yet';
  return rows.map((r) => {
    let count = '?';
    try { if (r.tools_cache) count = JSON.parse(r.tools_cache).length; } catch { /* keep ? */ }
    const extra = role === 'guest' ? '' : ` · guest ${Number(r.guest) ? 'yes' : 'no'} · ${Number(r.enabled) ? 'on' : 'off'}`;
    return `${r.name} (${r.kind}) · ${count} tools${extra}`;
  }).join('\n');
}

export async function connectorTools(name, role, { refresh = false } = {}) {
  const { row, error } = rowFor(name, role);
  if (error) return error;
  try {
    if (!refresh && row.tools_cache && Date.now() - Number(row.cached_at) < CACHE_MS) {
      return formatTools(JSON.parse(row.tools_cache)) || 'no tools';
    }
    return formatTools(await loadTools(row)) || 'no tools';
  } catch (err) {
    logEvent('warn', `connector ${row.name} tools failed: ${short(err)}`);
    return `connector ${row.name} failed: ${short(err)}`;
  }
}

export async function callConnector(name, tool, args, role) {
  const { row, error } = rowFor(name, role);
  if (error) return error;
  if (!tool || typeof tool !== 'string') return 'tool name required';
  if (!args || typeof args !== 'object' || Array.isArray(args)) return 'args must be an object';
  try {
    const result = await withClient(row, (client) => client.callTool({ name: tool, arguments: args }));
    logEvent('info', `connector ${row.name}.${tool} (${role})`);
    const parts = (result?.content || []).map((c) => {
      if (c.type === 'text') return c.text;
      if (c.type === 'image') return '[image]';
      if (c.type === 'resource') return c.resource?.uri || '[resource]';
      return '';
    }).filter(Boolean);
    let text = parts.join('\n') || '(empty result)';
    if (result?.isError) text = `ERROR: ${text}`;
    return text.length > 6000 ? `${text.slice(0, 5990)}\n[clipped]` : text;
  } catch (err) {
    logEvent('warn', `connector ${row.name}.${tool} failed: ${short(err)}`);
    return `connector ${row.name} failed: ${short(err)}`;
  }
}
