// Xcoder AI 0.9.0: Work-mode answers with real access. The model may call tools on the hub (up to 6 per answer):
// app logs, memory, bank, knowledge cards, hub events and GitHub (releases, files, commits, with the server's token).
// One text protocol for every model: a line "TOOL: name {json}" → the hub runs it and returns the result.
// Facts (versions, status, what the logs say) must come from tools, never from memory notes.

import { OWNER_TOOLS, registerTools } from './mcp.js';
import { ghToken } from './appapi4.js';
import { kbContext } from './kb.js';
import { logEvent } from './db.js';
import { mask } from './gate.js';

// Fill OWNER_TOOLS without an MCP session (handlers only).
try { registerTools({ registerTool: () => {}, tool: () => {} }, 'owner'); } catch (e) { logEvent('warn', `agent tools: ${e.message}`); }

const USE = ['logs_read', 'memory_search', 'memory_read', 'bank_read', 'events', 'models_list', 'accounts_overview', 'list_tasks', 'task_status', 'connectors_list', 'connector_tools', 'connector_call', 'staged_diff'];
const textOf = (r) => (r?.content || []).map((c) => c.text || '').join('\n');

async function github({ repo = '', what = 'latest', path = '', ref = '' }) {
  const r = String(repo).includes('/') ? repo : `callmerickk/${repo}`;
  const tok = ghToken();
  const h = { accept: 'application/vnd.github+json', 'user-agent': 'xcoder-hub', ...(tok ? { authorization: `Bearer ${tok}` } : {}) };
  const get = async (u) => { const x = await fetch(`https://api.github.com/repos/${r}${u}`, { headers: h, signal: AbortSignal.timeout(20_000) }); if (!x.ok) throw new Error(`GitHub ${x.status} for ${r}${u}`); return x.json(); };
  if (what === 'releases' || what === 'latest') {
    const list = await get('/releases?per_page=10');
    return list.map((x) => `${x.tag_name} · ${x.name || ''} · ${x.published_at?.slice(0, 10) || ''}${x.prerelease ? ' · pre' : ''}`).join('\n') || 'no releases';
  }
  if (what === 'commits') return (await get(`/commits?per_page=15${ref ? `&sha=${encodeURIComponent(ref)}` : ''}`)).map((c) => `${c.sha.slice(0, 7)} ${c.commit.author?.date?.slice(0, 10)} ${c.commit.message.split('\n')[0]}`).join('\n');
  if (what === 'tree') return (await get(`/contents/${path}${ref ? `?ref=${encodeURIComponent(ref)}` : ''}`)).map?.((f) => `${f.type === 'dir' ? '📁' : '·'} ${f.path}`).join('\n') || 'not a folder';
  const f = await get(`/contents/${path}${ref ? `?ref=${encodeURIComponent(ref)}` : ''}`);
  return f.content ? Buffer.from(f.content, 'base64').toString('utf8') : 'not a file';
}

export const TOOL_HELP = [
  'logs_read {"digest":3} → problems per app and version for the last N days; {} → list log files; {"file":"<name>"} → read one; {"query":"text"} → search all logs. Apps: Xstream, StreamX, Xstream Music, Xstream Live.',
  'memory_search {"query":"words"} → matching memory lines with part numbers;  memory_read {"name":"033"} → a memory part; {} → the memory index.',
  'bank_read {} → active / decisions / progress of every area.',
  'knowledge {"topic":"text"} → knowledge cards matching the text.',
  'versions {} → the latest release of EVERY app (use first for any version question).\n' + 'github {"repo":"Xstream|StreamNest|Xcoder-AI|owner/repo","what":"latest|releases|commits|tree|file","path":"…","ref":"branch"} → releases (newest first), recent commits, folder listing or a file.',
  'events {"limit":30,"level":"warn"} → recent hub events.  models_list {} · accounts_overview {} · list_tasks {} · task_status {"id":1} · staged_diff {"task_id":1}.',
  'connectors_list {} → the owner\'s MCP connectors; connector_tools {"name":"…"}; connector_call {"name":"…","tool":"…","args":{…}} → use one (through the gatekeeper).',
].join('\n');

export const AGENT_RULES = 'You can use tools on the owner\'s hub. To use one, reply with ONLY one line: TOOL: name {json arguments}. You will get the result, then continue. '
  + 'At most 6 tool calls. Facts such as app versions, release status, what the logs say, what is pending, MUST come from tools (GitHub releases, logs, bank), not from memory notes — notes can be old. '
  + 'When you have what you need, answer normally (no TOOL line). Say which sources you checked. Never reveal keys or passwords.\nTOOLS:\n' + TOOL_HELP;

const label = (name, a) => ({
  logs_read: `Reading ${a.query ? `logs for "${a.query}"` : a.file ? `log ${a.file}` : 'app logs'}…`, memory_search: `Searching memory for "${a.query || ''}"…`, memory_read: 'Reading memory…',
  bank_read: 'Reading the bank…', knowledge: 'Reading knowledge cards…', github: `Checking GitHub ${a.repo || ''} ${a.what || ''}…`, events: 'Reading hub events…',
}[name] || `Using ${name}…`);

/** Run one tool call by name. */
export async function runTool(name, args) {
  if (name === 'github') return args.what === 'versions' || (!args.repo && !args.path) ? liveVersions() : github(args);
  if (name === 'versions') return liveVersions();
  if (name === 'knowledge') return kbContext(String(args.topic || args.query || ''), 9000) || 'no cards yet';
  if (!USE.includes(name) || !OWNER_TOOLS.has(name)) return `unknown tool ${name}`;
  if (name === 'connector_call' && args?.args) args = { ...args, args: JSON.parse(mask(JSON.stringify(args.args))) };   // 0.9.1: through the gatekeeper
  return textOf(await OWNER_TOOLS.get(name).handler(args || {}));
}

/**
 * The loop: ask(messages) → text. Returns the final answer text (or throws when the model fails).
 * onStep({ phase, text, detail }) shows each tool in the app's activity row.
 */
export async function agentAnswer({ ask, messages, onStep, maxTools = 6 }) {
  const msgs = [...messages];
  for (let i = 0; i <= maxTools; i += 1) {
    const out = String(await ask(msgs, i === maxTools) || '');
    const m = out.match(/^\s*TOOL:\s*([a-z_]+)\s*(\{[\s\S]*\})?\s*$/m);
    if (!m || i === maxTools) return out.replace(/<think>[\s\S]*?<\/think>/g, '').replace(/<\/?think>/g, '').replace(/^\s*TOOL:.*$/gm, '').trim();   // 0.9.1: no leaked think tags
    let args = {}; try { args = m[2] ? JSON.parse(m[2]) : {}; } catch { args = {}; }
    onStep?.({ phase: m[1] === 'github' ? 'search' : 'read', text: label(m[1], args), detail: m[1] });
    let result;
    try { result = await runTool(m[1], args); } catch (e) { result = `tool failed: ${e.message}`; }
    msgs.push({ role: 'assistant', content: `TOOL: ${m[1]} ${JSON.stringify(args)}` });
    msgs.push({ role: 'user', content: `RESULT of ${m[1]}:\n${String(result).slice(0, 7000)}\n\n${i + 1 >= maxTools ? 'No more tools: answer now.' : 'Continue: another TOOL line, or the answer.'}` });
  }
  return '';
}

// ---------- 0.9.1: live versions of every app, straight from GitHub ----------
let verCache = { at: 0, text: '' };
/** Latest release per app (tag family) for every repo of the owner, cached 30 min. */
export async function liveVersions(force = false) {
  if (!force && verCache.text && Date.now() - verCache.at < 30 * 60_000) return verCache.text;
  const tok = ghToken();
  const h = { accept: 'application/vnd.github+json', 'user-agent': 'xcoder-hub', ...(tok ? { authorization: `Bearer ${tok}` } : {}) };
  const get = async (u) => { const x = await fetch(`https://api.github.com${u}`, { headers: h, signal: AbortSignal.timeout(20_000) }); if (!x.ok) throw new Error(`GitHub ${x.status} ${u}`); return x.json(); };
  let repos = [];
  try { repos = (await get('/user/repos?per_page=100&affiliation=owner&sort=pushed')).map((r) => r.full_name); } catch { /* no token scope */ }
  if (!repos.length) repos = ['callmerickk/Xstream', 'callmerickk/StreamNest', 'callmerickk/Xcoder-AI'];
  const lines = [];
  for (const repo of repos.slice(0, 25)) {
    let rel = [];
    try { rel = await get(`/repos/${repo}/releases?per_page=60`); } catch { continue; }
    if (!rel.length) continue;
    // one line per app: tags like "live-build-19", "music-12", "xcoder-ai-29" → family = tag without its number
    const fam = new Map();
    for (const r of rel) { const k = String(r.tag_name).replace(/[-_.]?v?\d+(\.\d+)*$/, '') || r.tag_name; if (!fam.has(k)) fam.set(k, r); }
    for (const [k, r] of fam) lines.push(`- ${repo.split('/')[1]} · ${k}: ${r.name || r.tag_name} (tag ${r.tag_name}, ${String(r.published_at || '').slice(0, 10)}${r.prerelease ? ', pre-release' : ''})`);
  }
  verCache = { at: Date.now(), text: `LIVE VERSIONS from GitHub releases (checked ${new Date().toISOString().slice(0, 16).replace('T', ' ')} UTC; newest release per app; this overrides any card or memory note):\n${lines.join('\n') || '- none found'}` };
  return verCache.text;
}
export const isVersionQuestion = (t) => /\b(version|versions|latest|installed|install|pending|build|release|released|update|am i on|which .{0,20}(on|running))\b/i.test(String(t || ''));
