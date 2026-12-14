// One-time server setup steps delivered through the auto-update branch.
// Every deploy/once/<name>.sh runs exactly once (as root via sudo), in order of name.
// Done/failed state lives in data/once.json; output goes to data/logs/once-<name>.log.
import fs from 'node:fs';
import path from 'node:path';
import { spawn } from 'node:child_process';
import { ROOT, DATA_DIR, LOGS_DIR, logEvent } from './db.js';
import { ring } from './notify.js';

const ONCE_DIR = path.join(ROOT, 'deploy', 'once');
const STATE = path.join(DATA_DIR, 'once.json');

function loadState() {
  try { return JSON.parse(fs.readFileSync(STATE, 'utf8')); } catch { return {}; }
}
function saveState(state) {
  fs.writeFileSync(STATE, JSON.stringify(state, null, 2));
}

function runScript(file, logFile) {
  return new Promise((resolve) => {
    const out = fs.openSync(logFile, 'a');
    const child = spawn('sudo', ['-n', 'bash', file], {
      cwd: ROOT,
      stdio: ['ignore', out, out],
      env: { ...process.env, HUB_ROOT: ROOT, DEBIAN_FRONTEND: 'noninteractive' },
    });
    child.on('close', (code) => { fs.closeSync(out); resolve(code); });
    child.on('error', () => { fs.closeSync(out); resolve(-1); });
  });
}

export async function runOnceSteps() {
  if (!fs.existsSync(ONCE_DIR)) return;
  fs.mkdirSync(LOGS_DIR, { recursive: true });
  const state = loadState();
  const names = fs.readdirSync(ONCE_DIR).filter((n) => n.endsWith('.sh')).sort();
  for (const name of names) {
    if (state[name]?.status === 'done') continue;
    if ((state[name]?.tries || 0) >= 3) continue;
    const logFile = path.join(LOGS_DIR, `once-${name.replace(/\.sh$/, '')}.log`);
    logEvent('info', `once: running ${name}`);
    const started = Date.now();
    const code = await runScript(path.join(ONCE_DIR, name), logFile);
    const tries = (state[name]?.tries || 0) + 1;
    state[name] = { status: code === 0 ? 'done' : 'failed', code, tries, at: Date.now(), secs: Math.round((Date.now() - started) / 1000) };
    saveState(state);
    if (code === 0) {
      logEvent('info', `once: ${name} done in ${state[name].secs}s`);
      ring('Server setup done', `${name} finished.`);
    } else {
      logEvent('error', `once: ${name} failed (exit ${code}), see data/logs/once-*.log`);
      try {
        const tail = fs.readFileSync(logFile, 'utf8').trim().split('\n').slice(-12);
        for (const line of tail) logEvent('error', `once log: ${line.slice(0, 220)}`);
      } catch {}
      ring('Server setup failed', `${name} exit ${code}`, true);
      break; // later steps may depend on this one
    }
  }
}

// 0.9.2: copy new lines of the local-model test results into the events
{
  const benchFile = path.join(LOGS_DIR, 'llm-bench.txt'); let seen = 0;
  setInterval(() => {
    try {
      const lines = fs.readFileSync(benchFile, 'utf8').split('\n').filter(Boolean);
      for (const l of lines.slice(seen)) logEvent('info', `llm-bench: ${l.slice(0, 400)}`);
      seen = lines.length;
    } catch { /* not started */ }
  }, 60_000).unref();
}
