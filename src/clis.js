// Command-line AI accounts (Claude Code, Gemini CLI, Codex, Mistral Vibe): each account has its own HOME folder
// under data/homes/<alias>, so many logins of the same CLI live side by side. This file runs a prompt through a
// CLI (provider.run) and drives the login from the app: the hub starts the login in a pseudo terminal, the app
// shows the link and code, the owner approves in a browser and, when the CLI asks for it, pastes the code back.

import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import crypto from 'node:crypto';
import { spawn } from 'node:child_process';

import { all, get, run, logEvent, insertAccount, randomAlias, HOMES_DIR } from './db.js';
import { encrypt, decrypt } from './secrets.js';

export const CLI_KINDS = {
  claude: { label: 'Claude Code CLI', short: 'cl', bin: 'claude', name: 'Claude',
    note: 'Needs a Claude Pro or Max plan (or an API key). The free plan is not supported.',
    models: [['claude-opus', 'supervisor', 99], ['claude-sonnet', 'supervisor', 96]] },
  geminicli: { label: 'Gemini CLI', short: 'gc', bin: 'gemini', name: 'Gemini',
    note: 'Sign in with a Google account (free tier works).',
    models: [['gemini-2.5-pro', 'supervisor', 95], ['gemini-2.5-flash', 'reviewer', 82]] },
  chatgpt: { label: 'Codex CLI', short: 'cg', bin: 'codex', name: 'ChatGPT',
    note: 'Sign in with a ChatGPT account (Plus or higher for steady use).',
    models: [['gpt-5-codex', 'supervisor', 97]] },
  mistral: { label: 'Mistral Vibe CLI', short: 'ms', bin: 'vibe', name: 'Mistral',
    note: 'Uses a Mistral API key (free key from console.mistral.ai works).',
    models: [['devstral', 'reviewer', 80]] },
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

/** Run one prompt through a CLI account. Resolves { text }. */
function runCli(kind, { prompt, system, messages, account, secret, model, signal, onProgress }) {
  const bin = binPath(kind);
  if (!bin) return Promise.reject(new Error(`${CLI_KINDS[kind].label} is not installed on the server yet`));
  const home = homeFor(account);
  const work = fs.mkdtempSync(path.join(home, 'run-'));
  const env = baseEnv(home);
  const full = promptOf({ prompt, system, messages });
  let args = []; let stdin = full; let outFile = null;
  if (kind === 'claude') {
    args = ['-p', '--output-format', 'text'];
    if (/opus/.test(model || '')) args.push('--model', 'opus'); else if (/sonnet/.test(model || '')) args.push('--model', 'sonnet');
    if (secret) env.CLAUDE_CODE_OAUTH_TOKEN = secret;
  } else if (kind === 'geminicli') {
    args = ['--skip-trust', '-p', 'Answer the request given above. Reply with the answer only.'];
    if (model && /^gemini-/.test(model)) args.push('-m', model);
  } else if (kind === 'chatgpt') {
    outFile = path.join(work, 'last.txt');
    args = ['exec', '--skip-git-repo-check', '--sandbox', 'read-only', '--output-last-message', outFile, '-'];
  } else if (kind === 'mistral') {
    args = ['--prompt', full.slice(0, 120_000)]; stdin = '';
    if (secret) env.MISTRAL_API_KEY = secret;
  }
  return new Promise((resolve, reject) => {
    env.COLORTERM = 'truecolor';   // stops Gemini CLI's "true color not detected" warning hiding the real message
    const child = spawn(bin, args, { cwd: work, env, stdio: ['pipe', 'pipe', 'pipe'] });
    let out = ''; let errText = '';
    const kill = () => { try { child.kill('SIGTERM'); setTimeout(() => { try { child.kill('SIGKILL'); } catch { /* gone */ } }, 3000); } catch { /* gone */ } };
    const timer = setTimeout(kill, 15 * 60_000);
    signal?.addEventListener?.('abort', kill, { once: true });
    child.stdout.on('data', (d) => { out += d.toString('utf8'); if (out.length > 4_000_000) out = out.slice(-4_000_000); if (kind !== 'chatgpt') onProgress?.(stripAnsi(out)); });
    child.stderr.on('data', (d) => { errText = (errText + d.toString('utf8')).slice(-20_000); });
    child.on('error', (e) => { clearTimeout(timer); reject(e); });
    child.on('close', (code) => {
      clearTimeout(timer);
      let text = stripAnsi(out).trim();
      if (outFile) { try { text = fs.readFileSync(outFile, 'utf8').trim() || text; } catch { /* stdout it is */ } }
      try { fs.rmSync(work, { recursive: true, force: true }); } catch { /* fine */ }
      if (signal?.aborted) { reject(new Error('cancelled')); return; }
      if (code === 0 && text) { resolve({ text, model }); return; }
      const e = new Error(`${CLI_KINDS[kind].bin} exited ${code}`);
      const quiet = (t) => stripAnsi(t).split('\n').filter((l) => l.trim() && !/^\s*(Warning:|Loaded cached credentials|Data collection|Ripgrep is not available|.*Falling back to GrepTool)/i.test(l)).join('\n');
      e.output = scrub(`${quiet(errText)}\n${code === 0 ? '' : quiet(text)}`).slice(-1500) || `exited ${code} with no message`;
      reject(e);
    });
    if (stdin) child.stdin.write(stdin);
    child.stdin.end();
  });
}

export function makeCliProvider(kind) {
  const k = CLI_KINDS[kind];
  return {
    id: kind, kind: 'cli', label: k.label, short: k.short, needsSecret: false, channels: ['cli'], phase: 2,
    get wired() { return Boolean(binPath(kind)); },
    run: (opts) => runCli(kind, opts),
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

export function cliStatus() {
  return Object.entries(CLI_KINDS).map(([kind, k]) => {
    const rows = all("SELECT * FROM accounts WHERE provider = ? ORDER BY id ASC", kind);
    return {
      kind, label: k.label, name: k.name, note: k.note, installed: Boolean(binPath(kind)),
      accounts: rows.map((a, i) => {
        const c = get('SELECT * FROM app_cli WHERE account_id = ?', a.id) || {};
        const cooling = a.status === 'cooling' && Number(a.cooldown_until) > Date.now();
        return { id: a.id, alias: a.alias, label: `${k.name} ${i + 1}`, status: a.status, loggedIn: a.status !== 'disabled',
          cooling, lastCheck: Number(c.last_check) || 0, checkOk: c.ok == null ? null : Boolean(c.ok), detail: scrub(c.detail || a.last_error || '').slice(0, 200) };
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
    detail = `${kind}: ${scrub(err.output || err.message).trim().slice(-260)}`;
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

function finishLogin(s, ok, why) {
  if (s.state !== 'waiting') return;
  s.state = ok ? 'done' : 'failed';
  s.message = why;
  try { s.child?.kill('SIGTERM'); } catch { /* gone */ }
  if (ok) {
    run("UPDATE accounts SET status = 'ready', last_error = NULL WHERE id = ?", s.accountId);
    ensureCliModels(s.kind);
    logEvent('info', `cli: ${s.alias} (${s.kind}) signed in from the app`);
    void checkCliAccount(s.accountId).catch(() => {});
  } else {
    run('UPDATE accounts SET last_error = ? WHERE id = ?', `login: ${why}`.slice(0, 300), s.accountId);
    logEvent('warn', `cli: ${s.alias} (${s.kind}) login ${why}`);
  }
}

function loggedInOnDisk(kind, home) {
  if (kind === 'geminicli') return fs.existsSync(path.join(home, '.gemini', 'oauth_creds.json'));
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
    // Pick "Login with Google" up front so the CLI goes straight to the link.
    fs.mkdirSync(path.join(home, '.gemini'), { recursive: true });
    const f = path.join(home, '.gemini', 'settings.json');
    let cur = {}; try { cur = JSON.parse(fs.readFileSync(f, 'utf8')); } catch { cur = {}; }
    cur.selectedAuthType = 'oauth-personal';
    cur.security = { ...(cur.security || {}), auth: { ...((cur.security || {}).auth || {}), selectedType: 'oauth-personal' } };
    fs.writeFileSync(f, JSON.stringify(cur, null, 2));
  }
  const cmd = { claude: `${bin} setup-token`, geminicli: `${bin}`, chatgpt: `${bin} login --device-auth` }[kind];
  const env = { ...baseEnv(home), NO_BROWSER: 'true', BROWSER: '/bin/true', COLUMNS: '1000', NO_COLOR: '' };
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
    s.needsInput = /paste|enter the (authorization )?code|authorization code/i.test(text.slice(-600));
    s.tail = scrub(text).split('\n').map((l) => l.trim()).filter(Boolean).slice(-8).join('\n').slice(-900);
    if (loggedInOnDisk(kind, home)) finishLogin(s, true, 'signed in');
  };
  child.stdout.on('data', onData);
  child.stderr.on('data', onData);
  child.on('error', (e) => finishLogin(s, false, `could not start: ${e.message}`));
  child.on('close', (code) => {
    if (s.state !== 'waiting') return;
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
