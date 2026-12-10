// Command-line AI accounts (Claude Code, Gemini CLI, Codex, Mistral Vibe): each account has its own HOME folder
// under data/homes/<alias>, so many logins of the same CLI live side by side. This file runs a prompt through a
// CLI (provider.run) and drives the login from the app: the hub starts the login in a pseudo terminal, the app
// shows the link and code, the owner approves in a browser and, when the CLI asks for it, pastes the code back.

import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import crypto from 'node:crypto';
import { spawn } from 'node:child_process';

import { withSlot } from './slots.js';
import { all, get, run, logEvent, insertAccount, randomAlias, HOMES_DIR } from './db.js';
import { encrypt, decrypt } from './secrets.js';

const AGY_WRAPPER = path.join(path.dirname(HOMES_DIR), '..', 'bin', 'agy-session.sh');
const agyEnvFile = (home) => path.join(home, '.gemini', 'antigravity-cli', 'settings.json');
function agySettings(home, patch) {
  const f = agyEnvFile(home);
  fs.mkdirSync(path.dirname(f), { recursive: true });
  let cur = {}; try { cur = JSON.parse(fs.readFileSync(f, 'utf8')); } catch { cur = {}; }
  const next = { ...cur, ...patch };
  for (const k of Object.keys(next)) if (next[k] === undefined) delete next[k];
  fs.writeFileSync(f, JSON.stringify(next, null, 2));
}

export const CLI_KINDS = {
  claude: { label: 'Claude Code CLI', short: 'cl', bin: 'claude', name: 'Claude',
    note: 'Needs a Claude Pro or Max plan (or an API key). The free plan is not supported.',
    // 0.5: Claude Pro works only as the Manager, and only with Opus.
    models: [['claude-opus', 'supervisor', 99]] },
  // 0.5: Antigravity CLI (agy) replaced Gemini CLI for personal Google sign-ins (June 2026). Same provider id, so
  // existing gc-* accounts stay; they sign in again. A saved Gemini key also works (modelProvider "gemini").
  geminicli: { label: 'Antigravity CLI', short: 'gc', bin: 'agy', name: 'Antigravity',
    note: 'Sign in with a personal Google account, or use your saved Gemini key.',
    models: [['gemini-3-pro', 'supervisor', 95]] },
  chatgpt: { label: 'Codex CLI', short: 'cg', bin: 'codex', name: 'ChatGPT',
    note: 'Sign in with a ChatGPT account (Plus or higher for steady use).',
    models: [['gpt-5-codex', 'supervisor', 97]] },
  mistral: { label: 'Mistral Vibe CLI', short: 'ms', bin: 'vibe', name: 'Mistral',
    note: 'Uses a Vibe CLI key from console.mistral.ai › Code › Vibe CLI (works on the free plan; a normal Studio API key does not).',
    models: [['flash', 'reviewer', 82]] },
};

const EXTRA_BIN = ['/usr/local/bin', '/usr/bin', '/bin', path.join(os.homedir(), '.local/bin'), path.join(os.homedir(), '.npm-global/bin'),
  '/home/ubuntu/.local/bin', '/home/ubuntu/.npm-global/bin', '/opt/uv-tools/bin'];
const PATHS = [...new Set([...(process.env.PATH || '').split(':').filter(Boolean), ...EXTRA_BIN])];
const PATH_ENV = PATHS.join(':');

export function binPath(kind) {
  const name = CLI_KINDS[kind]?.bin;
  if (!name) return null;
  for (const dir of PATHS) {
    const f = path.join(dir, name);
    try { fs.accessSync(f, fs.constants.X_OK); return f; } catch { /* next */ }
  }
  return null;
}

const stripAnsi = (s) => String(s || '').replace(/\x1b\[\d*[CG]/g, ' ').replace(/\x1b\[[0-9;?]*[ -/]*[@-~]/g, '').replace(/\x1b\][^\x07]*(\x07|\x1b\\)/g, '').replace(/\x1b[()][0-9A-Za-z]/g, '').replace(/\r/g, '\n');
/** Never let a token or key reach a log, an event or the app. */
export const scrub = (s) => String(s || '').replace(/sk-ant-[A-Za-z0-9_-]{10,}/g, 'sk-ant-••••').replace(/\b(sk|ya29|AIza)[A-Za-z0-9._-]{16,}/g, '$1••••').replace(/\bAQ\.[A-Za-z0-9._-]{16,}/g, 'AQ.••••')
  .replace(/"(access_token|refresh_token|id_token)"\s*:\s*"[^"]+"/g, '"$1":"••••"');

function homeFor(account) {
  const h = account?.home_dir || path.join(HOMES_DIR, String(account?.alias || 'cli'));
  fs.mkdirSync(h, { recursive: true, mode: 0o700 });
  return h;
}

function writeVibeConfig(home) {
  // Vibe's own catalog/provider is what the free Vibe allowance covers; custom [[models]] blocks went through the
  // plain API (refused on free). Remove the file the hub wrote earlier and let Vibe choose.
  try {
    const f = path.join(home, '.vibe', 'config.toml');
    if (fs.existsSync(f) && fs.readFileSync(f, 'utf8').startsWith('# written by the hub')) fs.rmSync(f);
  } catch { /* fine */ }
}

function baseEnv(home) {
  return { PATH: PATH_ENV, HOME: home, LANG: 'C.UTF-8', TERM: 'xterm-256color', NO_COLOR: '1', CI: '1',
    XDG_CONFIG_HOME: path.join(home, '.config'), XDG_DATA_HOME: path.join(home, '.local/share') };
}

function classify(err) {
  const t = `${err?.output || ''} ${err?.message || ''}`;
  if (/usage limit|limit reached|quota|exhausted|out of credits|credit balance|5-hour|weekly limit|resets? at|try again (at|in)/i.test(t)) return 'limit';
  if (/rate.?limit|429|too many requests|overloaded|529/i.test(t)) return 'rate';
  if (/log ?in|sign ?in|unauthori[sz]ed|not authenticated|invalid api key|oauth|expired token|401|setup-token|api key/i.test(t)) return 'auth';
  return 'other';
}

function promptOf({ prompt, system, messages }) {
  if (Array.isArray(messages) && messages.length) {
    const sys = messages.filter((m) => m.role === 'system').map((m) => m.content).join('\n\n');
    const convo = messages.filter((m) => m.role !== 'system')
      .map((m) => `${m.role === 'assistant' ? 'ASSISTANT' : 'USER'}:\n${m.content}`).join('\n\n');
    return `${sys ? `${sys}\n\n` : ''}Conversation so far (answer the last USER message; reply with the answer only):\n\n${convo}`;
  }
  return system ? `${system}\n\n${prompt}` : String(prompt || '');
}

// ---------- 0.6: faster CLIs: streaming output, a warm Claude process, quiet start-up, time-to-first-token ----------
run(`CREATE TABLE IF NOT EXISTS app_cli_ttft (id INTEGER PRIMARY KEY, at INTEGER NOT NULL, provider TEXT, alias TEXT, ttft_ms INTEGER, total_ms INTEGER, ok INTEGER, warm INTEGER, fast INTEGER)`);
export function cliSpeed() {
  const since = Date.now() - 7 * 24 * 3600_000;
  return Object.keys(CLI_KINDS).map((kind) => {
    const rows = all('SELECT ttft_ms, total_ms, warm FROM app_cli_ttft WHERE provider = ? AND at >= ? AND ok = 1 ORDER BY id DESC LIMIT 50', kind, since);
    const med = (a) => { const v = a.filter((x) => x != null).sort((x, y) => x - y); return v.length ? v[Math.floor(v.length / 2)] : null; };
    return { kind, label: CLI_KINDS[kind].label, runs: rows.length, ttftMs: med(rows.map((r) => r.ttft_ms)), totalMs: med(rows.map((r) => r.total_ms)),
      warmRuns: rows.filter((r) => r.warm).length };
  });
}

const QUIET_ENV = { DISABLE_AUTOUPDATER: '1', DISABLE_TELEMETRY: '1', DISABLE_ERROR_REPORTING: '1', CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC: '1',
  NO_UPDATE_NOTIFIER: '1', CODEX_DISABLE_UPDATE_CHECK: '1', GEMINI_CLI_NO_RELAUNCH: '1', DO_NOT_TRACK: '1', COLORTERM: 'truecolor' };
const CLAUDE_ARGS = ['-p', '--input-format', 'stream-json', '--output-format', 'stream-json', '--verbose', '--include-partial-messages',
  '--tools', '', '--strict-mcp-config', '--no-session-persistence', '--disable-slash-commands', '--model', 'opus'];

function workDir(home) { const w = path.join(home, 'work'); fs.mkdirSync(w, { recursive: true }); return w; }

// One ready Claude process per account: it waits on stdin (stream-json input), so a request skips the start-up.
const warm = new Map();   // accountId -> { child, at }
function spawnClaude(account, secret) {
  const home = homeFor(account);
  const env = { ...baseEnv(home), ...QUIET_ENV };
  if (secret) env.CLAUDE_CODE_OAUTH_TOKEN = secret;
  return spawn(binPath('claude'), CLAUDE_ARGS, { cwd: workDir(home), env, stdio: ['pipe', 'pipe', 'pipe'] });
}
function takeWarm(account, secret) {
  const w = warm.get(account.id);
  warm.delete(account.id);
  const fresh = w && w.child.exitCode === null && !w.child.killed && Date.now() - w.at < 9 * 60_000;
  if (w && !fresh) { try { w.child.kill(); } catch { /* gone */ } }
  // Refill for the next request (kept 10 minutes).
  setTimeout(() => {
    if (warm.has(account.id)) return;
    try {
      const child = spawnClaude(account, secret);
      child.on('error', () => warm.delete(account.id));
      child.on('exit', () => { if (warm.get(account.id)?.child === child) warm.delete(account.id); });
      warm.set(account.id, { child, at: Date.now() });
      setTimeout(() => { const x = warm.get(account.id); if (x?.child === child) { warm.delete(account.id); try { child.kill(); } catch { /* gone */ } } }, 10 * 60_000).unref();
    } catch { /* not installed */ }
  }, 1500).unref();
  return fresh ? w.child : null;
}

/** Text out of one streamed JSON line, for every CLI's stream format. */
// 0.6.6: agy's final event is {"event":"result","result":{conversation_id, ...}} with the answer inside the object
// (not a plain string), so the answer was missed and the run counted as "no answer". Take the longest text found
// under answer-like keys.
function deepAnswer(x, depth = 0) {
  if (!x || typeof x !== 'object' || depth > 4) return null;
  let best = null;
  for (const [k, v] of Object.entries(x)) {
    let cand = null;
    if (typeof v === 'string' && /response|text|output|answer|content|message|final|reply/i.test(k) && !/id$|_id|type|role|status/i.test(k)) cand = v;
    else if (Array.isArray(v)) cand = v.map((p) => (typeof p === 'string' ? p : p?.text || deepAnswer(p, depth + 1) || '')).join('') || null;
    else if (v && typeof v === 'object') cand = deepAnswer(v, depth + 1);
    if (cand && cand.trim() && (!best || cand.length > best.length)) best = cand;
  }
  return best;
}

function fromEvent(kind, o) {
  if (!o || typeof o !== 'object') return {};
  if (kind === 'claude') {
    if (o.type === 'stream_event' && o.event?.delta?.type === 'text_delta') return { delta: o.event.delta.text };
    if (o.type === 'result') return o.is_error ? { error: String(o.result || o.error || 'error') } : { final: String(o.result || '') };
    return {};
  }
  if (kind === 'chatgpt') {   // codex exec --json
    const it = o.item || o.msg || {};
    if (/agent_message/.test(it.type || o.type || '') && typeof (it.text ?? it.message) === 'string') return { message: it.text ?? it.message };
    if (/delta/.test(o.type || '') && typeof (o.delta ?? it.delta) === 'string') return { delta: o.delta ?? it.delta };
    if (/error/.test(o.type || '')) return { error: String(o.message || o.error?.message || it.message || 'error') };
    return {};
  }
  if (kind === 'mistral') {   // vibe --output streaming: one message per line (content may be a string or parts)
    const m = o.message && typeof o.message === 'object' ? o.message : o;
    const role = m.role || o.role || '';
    const parts = (c) => (typeof c === 'string' ? c : Array.isArray(c) ? c.map((p) => (typeof p === 'string' ? p : p?.text || '')).join('') : typeof c?.text === 'string' ? c.text : '');
    if (/delta|chunk/i.test(o.type || '')) { const d = parts(o.delta ?? o.content ?? o.text); if (d) return { delta: d }; }
    if (role === 'assistant') { const c = parts(m.content ?? m.text); if (c.trim()) return { message: c }; }
    if (/error/i.test(o.type || '')) return { error: String(o.message || o.error?.message || o.error || 'error') };
    return {};
  }
  // Antigravity (stream-json): take text deltas / chunks, and the final result.
  const t = o.type || o.event || '';
  const txt = (x) => (typeof x === 'string' ? x : typeof x?.text === 'string' ? x.text : Array.isArray(x) ? x.map((p) => p?.text || '').join('') : null);
  if (/delta|chunk/i.test(t)) { const d = txt(o.delta) ?? txt(o.text) ?? txt(o.content) ?? txt(o.chunk); if (d) return { delta: d }; }
  if (/^result$|final|done|complete/i.test(t)) { const f = txt(o.result) ?? txt(o.text) ?? txt(o.response) ?? deepAnswer(o.result); if (f) return { final: f }; }
  if ((o.role === 'assistant' || /assistant|message/i.test(t)) && !/user/i.test(o.role || '')) { const m = txt(o.content) ?? txt(o.message?.content) ?? txt(o.text); if (m) return { message: m }; }
  if (/error/i.test(t)) return { error: String(o.message || o.error?.message || o.error || 'error') };
  return {};
}

/** Run one prompt through a CLI account, streaming its text. Resolves { text }. */
// ---------- 0.6.1: live activity from the CLIs' own tool events ----------
const short = (v) => String(v ?? '').replace(/\s+/g, ' ').trim().slice(0, 120);
const firstStr = (o) => { if (!o || typeof o !== 'object') return typeof o === 'string' ? o : ''; for (const k of ['file_path', 'path', 'command', 'cmd', 'query', 'pattern', 'url', 'filePath', 'file']) if (typeof o[k] === 'string') return o[k]; const v = Object.values(o).find((x) => typeof x === 'string'); return v || ''; };
/** A tool name (any CLI) → what the owner sees. */
export function toolActivity(name, input) {
  const n = String(name || '').toLowerCase(); const d = short(firstStr(input));
  if (/websearch|web_search|google|search_web/.test(n)) return { phase: 'search', text: 'Searching the web…', detail: d };
  if (/webfetch|fetch|browse|url|read_url/.test(n)) return { phase: 'read', text: 'Reading a page…', detail: d };
  if (/bash|shell|command|exec|run|terminal/.test(n)) return { phase: 'run', text: 'Running a command…', detail: d };
  if (/grep|glob|search|find|ls|list/.test(n)) return { phase: 'search', text: 'Sleuthing…', detail: d };
  if (/read|view|open|cat/.test(n)) return { phase: 'read', text: 'Reading files…', detail: d };
  if (/edit|write|replace|patch|create|apply|file_change/.test(n)) return { phase: 'write', text: 'Writing code…', detail: d };
  if (/todo|plan/.test(n)) return { phase: 'plan', text: 'Planning…', detail: d };
  if (/task|agent|delegate/.test(n)) return { phase: 'hand', text: 'Handing to a helper…', detail: d };
  return { phase: 'tool', text: 'Using a tool…', detail: short(name) + (d ? ` · ${d}` : '') };
}
function activityOf(kind, o) {
  if (!o || typeof o !== 'object') return null;
  if (kind === 'claude') {
    const cb = o.type === 'stream_event' && o.event?.type === 'content_block_start' ? o.event.content_block : null;
    if (cb?.type === 'thinking') return { phase: 'think', text: 'Thinking…' };
    if (o.type === 'assistant') { const u = (o.message?.content || []).find((c) => c.type === 'tool_use'); if (u) return toolActivity(u.name, u.input); }
    return null;
  }
  if (kind === 'chatgpt') {
    const it = o.item || {};
    if (!/started|completed/.test(o.type || '')) return null;
    if (it.type === 'command_execution') return { phase: 'run', text: 'Running a command…', detail: short(it.command) };
    if (it.type === 'file_change') return { phase: 'write', text: 'Writing code…', detail: short((it.changes || []).map((c) => c.path).join(', ')) };
    if (it.type === 'reasoning') return { phase: 'think', text: 'Thinking…', detail: short(String(it.text || '').split('\n')[0]) };
    if (it.type === 'web_search') return { phase: 'search', text: 'Searching the web…', detail: short(it.query) };
    if (it.type === 'mcp_tool_call') return toolActivity(it.tool || it.name, it.arguments);
    return null;
  }
  const calls = o.tool_calls || o.message?.tool_calls;
  if (Array.isArray(calls) && calls.length) { const c = calls[0]; let a = c.function?.arguments; try { a = JSON.parse(a); } catch { /* text */ } return toolActivity(c.function?.name || c.name, a); }
  const t = String(o.type || o.event || '');
  if (/tool/i.test(t) && !/result|output|response/i.test(t)) return toolActivity(o.name || o.tool || o.toolName || o.tool_name || o.function?.name, o.args || o.input || o.parameters || o.arguments);
  if (o.role === 'tool' && o.name) return toolActivity(o.name, o.content);
  if (/thought|thinking|reasoning/i.test(t)) return { phase: 'think', text: 'Thinking…' };
  return null;
}

function runCli(kind, { prompt, system, messages, account, secret, model, signal, onProgress, onActivity, fast = false }) {
  const bin = binPath(kind);
  if (!bin) return Promise.reject(new Error(`${CLI_KINDS[kind].label} is not installed on the server yet`));
  const home = homeFor(account);
  const work = workDir(home);
  const env = { ...baseEnv(home), ...QUIET_ENV };
  const full = promptOf({ prompt, system, messages });
  let args = []; let stdin = full; let child = null; let warmUsed = false;
  if (kind === 'claude') {
    if (secret) env.CLAUDE_CODE_OAUTH_TOKEN = secret;
    stdin = `${JSON.stringify({ type: 'user', message: { role: 'user', content: full } })}\n`;
    child = takeWarm(account, secret);
    warmUsed = Boolean(child);
    args = CLAUDE_ARGS;
  } else if (kind === 'geminicli') {
    // Antigravity CLI: prompt as an argument, streamed JSON out, low effort for quick chat. A key account uses GEMINI_API_KEY.
    // 0.6.6: headless agy soft-denies any tool that needs permission (shell "command", file writes) and then ends
    // with no answer ("no output produced"), which showed up as "exited 1". The hub wants text, so it says so.
    const agyPrompt = `${AGY_TEXT_ONLY}\n\n${full}`;
    args = ['-p', agyPrompt.slice(0, 120_000), '--output-format', 'stream-json', '--print-timeout', '300s', ...(fast ? ['--effort', 'low'] : [])]; stdin = '';
    // 0.6.2: a model picked in the account's model list (the default entry keeps agy's own choice).
    if (model && !CLI_KINDS.geminicli.models.some(([m]) => m === model)) args.push('--model', String(model));
    if (secret) env.GEMINI_API_KEY = secret;
  } else if (kind === 'chatgpt') {
    // 0.6.9: never wait for an approval (exec has no one to ask; the saved auto-reviewer refused and codex exited 1).
    args = ['exec', '--json', '--skip-git-repo-check', '--sandbox', 'read-only', '-c', 'approval_policy="never"', '-c', 'approvals_reviewer="user"', ...(fast ? ['-c', 'model_reasoning_effort="low"'] : []),
      ...(model && !CLI_KINDS.chatgpt.models.some(([m]) => m === model) ? ['-m', String(model)] : []), '-'];
  } else if (kind === 'mistral') {
    args = ['--prompt', full.slice(0, 120_000), '--output', 'streaming']; stdin = '';
    if (secret) env.MISTRAL_API_KEY = secret;
    // Vibe's catalog picks GLM 5.3 Flash, which free plans can't use ("requires a plan upgrade"). Define the models
    // ourselves and pin GLM 5.3 (works on free Vibe); VIBE_MODEL in .env can override (e.g. 'medium').
    writeVibeConfig(home);
    if (process.env.VIBE_MODEL) env.VIBE_ACTIVE_MODEL = process.env.VIBE_MODEL;
    if (model && !CLI_KINDS.mistral.models.some(([m]) => m === model)) env.VIBE_ACTIVE_MODEL = String(model);
  }
  const t0 = Date.now(); let ttft = null;
  return new Promise((resolve, reject) => {
    const exe = kind === 'geminicli' ? AGY_WRAPPER : bin;
    if (!child) child = spawn(exe, args, { cwd: work, env, stdio: ['pipe', 'pipe', 'pipe'] });
    let raw = ''; let errText = ''; let buf = ''; let streamed = ''; let final = null; let lastMessage = ''; let errorMsg = ''; let jsonLines = 0; let lastJson = '';
    const kill = () => { try { child.kill('SIGTERM'); setTimeout(() => { try { child.kill('SIGKILL'); } catch { /* gone */ } }, 3000); } catch { /* gone */ } };
    const timer = setTimeout(kill, (kind === 'geminicli' ? 6 : 15) * 60_000);
    signal?.addEventListener?.('abort', kill, { once: true });
    const show = () => { const t = streamed || lastMessage; if (t) { if (ttft == null) ttft = Date.now() - t0; onProgress?.(t); } };
    child.stdout.on('data', (d) => {
      const s = d.toString('utf8');
      raw = (raw + s).slice(-4_000_000);
      buf += s;
      let nl;
      while ((nl = buf.indexOf('\n')) >= 0) {
        const line = buf.slice(0, nl).trim(); buf = buf.slice(nl + 1);
        if (!line.startsWith('{')) continue;
        let o; try { o = JSON.parse(line); } catch { continue; }
        jsonLines += 1; lastJson = line;
        const e = fromEvent(kind, o);
        if (onActivity) { const a = activityOf(kind, o); if (a) { try { onActivity(a); } catch { /* listener */ } } }
        if (e.delta) { streamed += e.delta; show(); }
        if (e.message) { lastMessage = lastMessage && kind === 'chatgpt' ? `${lastMessage}\n\n${e.message}` : e.message; show(); }
        if (e.final != null) final = e.final;
        if (e.error) errorMsg = e.error;
      }
      if (!jsonLines && kind !== 'chatgpt') { const t = stripAnsi(raw); if (t.trim()) { if (ttft == null) ttft = Date.now() - t0; onProgress?.(t); } }
    });
    child.stderr.on('data', (d) => { errText = (errText + d.toString('utf8')).slice(-20_000); });
    child.on('error', (e) => { clearTimeout(timer); reject(e); });
    child.on('close', (code) => {
      clearTimeout(timer);
      const text = String(final || streamed || lastMessage || (jsonLines ? '' : stripAnsi(raw))).trim();
      const ok = code === 0 && Boolean(text) && !errorMsg;
      try { run('INSERT INTO app_cli_ttft (at, provider, alias, ttft_ms, total_ms, ok, warm, fast) VALUES (?, ?, ?, ?, ?, ?, ?, ?)', Date.now(), kind, account?.alias || '', ttft, Date.now() - t0, ok ? 1 : 0, warmUsed ? 1 : 0, fast ? 1 : 0); } catch { /* stats only */ }
      if (signal?.aborted) { reject(new Error('cancelled')); return; }
      if (ok || (code === 0 && text)) { resolve({ text, model }); return; }
      const e = new Error(`${CLI_KINDS[kind].bin} exited ${code}`);
      const quiet = (t) => stripAnsi(t).split('\n').filter((l) => l.trim() && !l.trim().startsWith('{') && !/^\s*(Warning:|Loaded cached credentials|Data collection|Ripgrep is not available|.*Falling back to GrepTool)/i.test(l)).join('\n');
      e.output = scrub(`${errorMsg}\n${quiet(errText)}\n${code === 0 ? '' : quiet(raw)}`).trim().slice(-1500)
        || (lastJson ? `no answer found in the output; last line: ${scrub(lastJson).slice(0, 700)}` : `exited ${code} with no message`);
      // 0.6.6: keep the real reason (scrubbed last lines) in the events, not just "exited 1".
      try { logEvent('warn', `${kind} ${account?.alias || ''} exited ${code}: ${e.output.replace(/\s+/g, ' ').slice(-300)}`); } catch { /* log only */ }
      reject(e);
    });
    if (stdin) child.stdin.write(stdin);
    child.stdin.end();
  });
}

const AGY_TEXT_ONLY = 'Answer directly in this reply as text (code in fenced blocks with the file path as a comment on the first line). '
  + 'Do not run shell commands, do not create, edit or read files, and do not use any tools: everything you produce must be in the reply itself.';

export function makeCliProvider(kind) {
  const k = CLI_KINDS[kind];
  return {
    id: kind, kind: 'cli', label: k.label, short: k.short, needsSecret: false, channels: ['cli'], phase: 2,
    get wired() { return Boolean(binPath(kind)); },
    // 0.6.6: one run at a time per CLI account. Two agy/claude/codex processes on the same HOME share one
    // keyring, session and lock files, and the second one exits 1; now it waits its turn instead.
    run: (opts) => withSlot(opts.account, 1, () => runCli(kind, opts)),
    classify,
  };
}

// ---------- accounts, models, status ----------
export function ensureCliModels(kind) {
  for (const [model, tier, brain] of CLI_KINDS[kind].models) {
    run(`INSERT INTO models (provider, model, tier, brain, ctx, enabled, healthy, last_test) VALUES (?, ?, ?, ?, 200000, 1, 1, ?)
      ON CONFLICT(provider, model) DO UPDATE SET enabled = 1, healthy = 1`, kind, model, tier, brain, Date.now());
  }
}

run(`CREATE TABLE IF NOT EXISTS app_cli (account_id INTEGER PRIMARY KEY, last_check INTEGER, ok INTEGER, detail TEXT)`);

// 0.5 one-time: Gemini CLI accounts → Antigravity CLI (sign in again); Claude keeps Opus only.
if (!get("SELECT value FROM settings WHERE key = 'cli_migration_v5'")) {
  for (const a of all("SELECT id FROM accounts WHERE provider = 'geminicli'")) {
    run("UPDATE accounts SET status = 'disabled', secret_enc = NULL, last_error = 'Sign in again: Antigravity CLI replaced Gemini CLI' WHERE id = ?", a.id);
    run('DELETE FROM app_cli WHERE account_id = ?', a.id);
  }
  run("UPDATE models SET enabled = 0 WHERE provider = 'geminicli' AND model <> 'gemini-3-pro'");
  run("UPDATE models SET enabled = 0 WHERE provider = 'claude' AND model <> 'claude-opus'");
  run("INSERT INTO settings (key, value) VALUES ('cli_migration_v5', ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value", String(Date.now()));
}

export function cliStatus() {
  return Object.entries(CLI_KINDS).map(([kind, k]) => {
    const rows = all("SELECT * FROM accounts WHERE provider = ? ORDER BY id ASC", kind);
    return {
      kind, label: k.label, name: k.name, note: k.note, installed: Boolean(binPath(kind)),
      accounts: rows.map((a, i) => {
        const c = get('SELECT * FROM app_cli WHERE account_id = ?', a.id) || {};
        const cooling = a.status === 'cooling' && Number(a.cooldown_until) > Date.now();
        const loggedIn = a.status !== 'disabled';
        const checkOk = c.ok == null ? null : Boolean(c.ok);
        // 0.5: colour from the real check: green only when the last check passed.
        const health = !loggedIn ? 'bad' : checkOk === false ? (/^auth/.test(String(c.detail || '')) ? 'bad' : 'warn') : cooling ? 'warn' : checkOk ? 'ok' : 'warn';
        return { id: a.id, alias: a.alias, label: `${k.name} ${i + 1}`, status: a.status, loggedIn,
          cooling, lastCheck: Number(c.last_check) || 0, checkOk, health, mode: kind === 'geminicli' && a.secret_enc ? 'key' : 'account',
          detail: scrub(c.detail || a.last_error || '').slice(0, 200) };
      }),
    };
  });
}

export async function checkCliAccount(accountId) {
  const a = get('SELECT * FROM accounts WHERE id = ?', Number(accountId));
  if (!a || !CLI_KINDS[a.provider]) throw new Error('not a CLI account');
  let secret = null; try { secret = a.secret_enc ? decrypt(a.secret_enc) : null; } catch { secret = null; }
  const model = CLI_KINDS[a.provider].models.at(-1)[0];
  let ok = false; let detail = '';
  try {
    const out = await runCli(a.provider, { prompt: 'Reply with OK', system: '', account: a, secret, model, signal: AbortSignal.timeout(180_000) });
    ok = true; detail = String(out.text).slice(0, 80);
    run("UPDATE accounts SET status = CASE WHEN status IN ('disabled','needs_check') THEN 'ready' ELSE status END, last_error = NULL WHERE id = ?", a.id);
    ensureCliModels(a.provider);
  } catch (err) {
    const kind = classify(err);
    // The real reason is at the end of the output (start-up notes come first).
    const outText = String(err.output || err.message || '');
    // The CLI printed a Google sign-in link instead of answering: the sign-in never finished.
    detail = /accounts\.google\.com|continue=https|oauth2|sign in at|login required|not authenticated/i.test(outText)
      ? 'needs sign-in: tap Sign in and finish it (the earlier sign-in did not complete or expired)'
      : `${kind}: ${scrub(outText).trim().slice(-260)}`;
    ok = kind === 'limit' || kind === 'rate';   // logged in, just resting
    run('UPDATE accounts SET last_error = ? WHERE id = ?', detail, a.id);
  }
  run('INSERT INTO app_cli (account_id, last_check, ok, detail) VALUES (?, ?, ?, ?) ON CONFLICT(account_id) DO UPDATE SET last_check = excluded.last_check, ok = excluded.ok, detail = excluded.detail',
    a.id, Date.now(), ok ? 1 : 0, detail);
  return { ok, detail };
}

// ---------- login from the app ----------
const sessions = new Map();   // id -> session
const URL_RE = /https:\/\/[^\s"'<>\]\)]+/g;
const CODE_RE = /\b([A-Z0-9]{4,5}-[A-Z0-9]{4,5})\b/;

/** agy is signed in and at its prompt: quit it cleanly (so the keyring is saved), then confirm with a real prompt. */
async function agyVerify(s) {
  if (s.verifying || s.state !== 'waiting') return;
  s.verifying = true;
  await new Promise((r) => setTimeout(r, 3000));
  try { s.child?.stdin.write('/quit\r'); } catch { /* ended */ }
  const exited = await new Promise((r) => { const t = setTimeout(() => r(false), 10_000); s.child?.once('close', () => { clearTimeout(t); r(true); }); });
  if (!exited) { try { s.child?.stdin.write('\x04'); } catch { /* ended */ } await new Promise((r) => setTimeout(r, 4000)); try { s.child?.kill('SIGTERM'); } catch { /* ended */ } }
  await new Promise((r) => setTimeout(r, 2000));
  run("UPDATE accounts SET status = 'ready' WHERE id = ?", s.accountId);
  const r = await checkCliAccount(s.accountId).catch((e) => ({ ok: false, detail: e.message }));
  if (!r.ok) run("UPDATE accounts SET status = 'disabled' WHERE id = ?", s.accountId);
  s.verifying = false;
  finishLogin(s, r.ok, r.ok ? 'signed in' : `the check after sign-in failed: ${r.detail}`);
}

function finishLogin(s, ok, why) {
  if (s.state !== 'waiting') return;
  s.state = ok ? 'done' : 'failed';
  s.message = why;
  try { s.child?.kill('SIGTERM'); } catch { /* gone */ }
  if (ok) {
    run("UPDATE accounts SET status = 'ready', last_error = NULL WHERE id = ?", s.accountId);
    ensureCliModels(s.kind);
    logEvent('info', `cli: ${s.alias} (${s.kind}) signed in from the app`);
    if (s.kind !== 'geminicli') void checkCliAccount(s.accountId).catch(() => {});
  } else {
    run('UPDATE accounts SET last_error = ? WHERE id = ?', `login: ${why}`.slice(0, 300), s.accountId);
    logEvent('warn', `cli: ${s.alias} (${s.kind}) login ${why}`);
  }
}

function loggedInOnDisk(kind, home) {
  if (kind === 'geminicli') return false;   // agy keeps its sign-in in the keyring: confirmed by a real check instead
  if (kind === 'chatgpt') return fs.existsSync(path.join(home, '.codex', 'auth.json'));
  return false;
}

/** Start a login. Mistral takes a key instead of a browser sign-in. Returns the session (no secrets). */
export function startCliLogin(kind, { key = '', accountId = 0 } = {}) {
  const k = CLI_KINDS[kind];
  if (!k) throw new Error('Unknown CLI.');
  const bin = binPath(kind);
  if (!bin) throw new Error(`${k.label} is still being installed on the server. Try again in a few minutes.`);
  let account = accountId ? get('SELECT * FROM accounts WHERE id = ? AND provider = ?', Number(accountId), kind) : null;
  if (!account) {
    const alias = randomAlias(k.short);
    account = insertAccount({ provider: kind, alias, kind: 'cli', channel: 'cli', homeDir: path.join(HOMES_DIR, alias), status: 'disabled' });
  }
  const home = homeFor(account);
  const s = { id: crypto.randomBytes(8).toString('hex'), kind, accountId: account.id, alias: account.alias, state: 'waiting', url: '', code: '',
    tail: '', message: '', needsInput: false, started: Date.now(), child: null };
  sessions.set(s.id, s);

  if (kind === 'mistral') {
    const clean = String(key || '').trim();
    if (clean.length < 10) { s.needsInput = true; s.message = 'Paste your Mistral API key.'; return publicSession(s); }
    saveMistralKey(s, clean);
    return publicSession(s);
  }
  if (kind === 'geminicli') {
    // Google sign-in (not the key mode): drop a saved modelProvider so agy asks for the account.
    agySettings(home, { modelProvider: undefined });
    run('UPDATE accounts SET secret_enc = NULL WHERE id = ?', account.id);
  }
  const cmd = { claude: `${bin} setup-token`, geminicli: `${AGY_WRAPPER}`, chatgpt: `${bin} login --device-auth` }[kind];
  const env = { ...baseEnv(home), NO_BROWSER: 'true', BROWSER: '/bin/true', COLUMNS: '1000', NO_COLOR: '' };
  // agy prints a sign-in link (instead of opening a browser) when it sees a remote session.
  if (kind === 'geminicli') Object.assign(env, { SSH_CONNECTION: '10.0.0.2 50000 10.0.0.1 22', SSH_CLIENT: '10.0.0.2 50000 22', SSH_TTY: '/dev/pts/0' });
  delete env.CI;
  // `script` gives the CLI a terminal; a very wide one keeps long links on one line.
  const child = spawn('script', ['-qfec', `stty cols 1000 rows 60 2>/dev/null; exec ${cmd}`, '/dev/null'], { cwd: home, env, stdio: ['pipe', 'pipe', 'pipe'] });
  s.child = child;
  let raw = '';
  const onData = (d) => {
    raw = (raw + d.toString('utf8')).slice(-60_000);
    const text = stripAnsi(raw);
    const token = text.match(/sk-ant-oat[0-9]*-[A-Za-z0-9_-]{20,}/);
    if (kind === 'claude' && token) {
      run('UPDATE accounts SET secret_enc = ? WHERE id = ?', encrypt(token[0]), s.accountId);
      finishLogin(s, true, 'signed in');
    }
    const urls = [...text.matchAll(URL_RE)].map((m) => m[0]).filter((u) => !/localhost|127\.0\.0\.1/.test(u));
    if (urls.length) s.url = urls.find((u) => /oauth|auth|device|login|accounts\.google/i.test(u)) || urls[0];
    const code = text.match(CODE_RE); if (code && kind === 'chatgpt') s.code = code[1];
    s.needsInput = /paste|enter the (authorization )?code|authorization code|enter code/i.test(text.slice(-600));
    // Signed in and at agy's ready prompt: save and confirm.
    if (kind === 'geminicli' && /for shortcuts/i.test(text.slice(-600)) && !s.verifying && s.codeSent) void agyVerify(s);
    // Then it asks whether to trust the work folder ("> Yes, I trust this folder" is already selected): press Enter.
    if (kind === 'geminicli' && /Do you trust the contents|I trust this folder/i.test(text.slice(-800)) && !s.trusted) {
      s.trusted = true;
      setTimeout(() => { try { child.stdin.write('\r'); } catch { /* ended */ } }, 400);
    }
    // Antigravity shows a terms / data-collection screen after the code ([Previous] [Done]): move to Done and press
    // Enter for the owner, otherwise the sign-in sits there until it's killed.
    if (kind === 'geminicli' && !s.trusted && !/trust/i.test(text.slice(-600)) && /\[Done\]/.test(text.slice(-400)) && (s.doneTries || 0) < 4 && Date.now() - (s.doneAt || 0) > 2500) {
      s.doneTries = (s.doneTries || 0) + 1; s.doneAt = Date.now();
      try { child.stdin.write('\x1b[B'.repeat(12)); setTimeout(() => { try { child.stdin.write('\x1b[C'); setTimeout(() => { try { child.stdin.write('\r'); } catch { /* ended */ } }, 300); } catch { /* ended */ } }, 300); } catch { /* ended */ }
    }
    // agy may first ask how to sign in: take the Google option (the first) once.
    if (kind === 'geminicli' && !s.url && !s.pressed && /google/i.test(text) && /(sign|log) ?in|auth/i.test(text)) {
      s.pressed = true; setTimeout(() => { try { child.stdin.write('\r'); } catch { /* ended */ } }, 900);
    }
    s.tail = scrub(text).split('\n').map((l) => l.trim()).filter(Boolean).slice(-8).join('\n').slice(-900);
    if (loggedInOnDisk(kind, home)) finishLogin(s, true, 'signed in');
  };
  child.stdout.on('data', onData);
  child.stderr.on('data', onData);
  child.on('error', (e) => finishLogin(s, false, `could not start: ${e.message}`));
  child.on('close', (code) => {
    if (s.state !== 'waiting' || s.verifying) return;
    if (code === 0 || loggedInOnDisk(kind, home)) finishLogin(s, true, 'signed in');
    else finishLogin(s, false, `the sign-in ended (exit ${code})`);
  });
  const poll = setInterval(() => {
    if (s.state !== 'waiting') { clearInterval(poll); return; }
    if (loggedInOnDisk(kind, home)) finishLogin(s, true, 'signed in');
    if (Date.now() - s.started > 15 * 60_000) finishLogin(s, false, 'timed out after 15 minutes');
  }, 2000);
  logEvent('info', `cli: login started for ${s.alias} (${kind})`);
  return publicSession(s);
}

function saveMistralKey(s, key) {
  const home = homeFor({ alias: s.alias, home_dir: get('SELECT home_dir FROM accounts WHERE id = ?', s.accountId)?.home_dir });
  fs.mkdirSync(path.join(home, '.vibe'), { recursive: true, mode: 0o700 });
  fs.writeFileSync(path.join(home, '.vibe', '.env'), `MISTRAL_API_KEY=${key}\n`, { mode: 0o600 });
  run('UPDATE accounts SET secret_enc = ? WHERE id = ?', encrypt(key), s.accountId);
  s.needsInput = false;
  finishLogin(s, true, 'key saved');
}

/** Antigravity with the saved Gemini key (no Google sign-in): modelProvider "gemini" + GEMINI_API_KEY. */
export async function agyUseGeminiKey(accountId = 0) {
  const g = get("SELECT * FROM accounts WHERE provider = 'gemini' AND status <> 'disabled' AND secret_enc IS NOT NULL ORDER BY id ASC LIMIT 1");
  if (!g) throw new Error('Save a Gemini key in Settings first.');
  if (!binPath('geminicli')) throw new Error('Antigravity CLI is still being installed on the server.');
  let a = accountId ? get("SELECT * FROM accounts WHERE id = ? AND provider = 'geminicli'", Number(accountId)) : null;
  if (!a) { const alias = randomAlias('gc'); a = insertAccount({ provider: 'geminicli', alias, kind: 'cli', channel: 'cli', homeDir: path.join(HOMES_DIR, alias), status: 'disabled' }); }
  agySettings(homeFor(a), { modelProvider: 'gemini' });
  run("UPDATE accounts SET secret_enc = ?, status = 'ready', last_error = NULL WHERE id = ?", g.secret_enc, a.id);
  const r = await checkCliAccount(a.id);
  if (!r.ok) run("UPDATE accounts SET status = 'disabled' WHERE id = ?", a.id);
  logEvent('info', `cli: ${a.alias} (Antigravity) uses the saved Gemini key ${g.alias}: ${r.ok ? 'ok' : 'check failed'}`);
  return { ok: r.ok, alias: a.alias, detail: r.detail };
}

/** Text the owner pastes back (the code from the browser page, or the Mistral key). */
export function cliLoginInput(id, text) {
  const s = sessions.get(String(id));
  if (!s) throw new Error('This sign-in has expired. Start again.');
  const t = String(text || '').trim();
  if (!t) throw new Error('Nothing to send.');
  if (s.kind === 'mistral') { saveMistralKey(s, t); return publicSession(s); }
  if (!s.child || s.state !== 'waiting') throw new Error('This sign-in is not waiting for a code.');
  // Type the code, then press Enter separately: the CLI treats one big chunk as a paste and can miss the Enter.
  s.child.stdin.write(t);
  setTimeout(() => { try { s.child?.stdin.write('\r'); } catch { /* ended */ } }, 500);
  setTimeout(() => { if (s.state === 'waiting') try { s.child?.stdin.write('\r'); } catch { /* ended */ } }, 8000);
  s.needsInput = false;
  s.codeSent = true;
  if (s.kind === 'geminicli') {
    // Fallback only: normally the verify starts when agy reaches its ready prompt (see agyVerify in the login).
    setTimeout(() => { if (s.state === 'waiting' && !s.verifying) agyVerify(s); }, 120_000);
  }
  return publicSession(s);
}

export function cliLoginSession(id) {
  const s = sessions.get(String(id));
  return s ? publicSession(s) : null;
}

export function cancelCliLogin(id) {
  const s = sessions.get(String(id));
  if (s) finishLogin(s, false, 'cancelled');
}

function publicSession(s) {
  return { id: s.id, kind: s.kind, accountId: s.accountId, alias: s.alias, state: s.state, url: s.url, code: s.code, needsInput: s.needsInput,
    tail: s.tail, message: s.message };
}

// Forget old sessions.
setInterval(() => { for (const [id, s] of sessions) if (Date.now() - s.started > 60 * 60_000) sessions.delete(id); }, 10 * 60_000).unref();
