// Freebuff CLI adapter (channel 'cli'). Each account gets its own HOME
// (data/homes/<alias>) so logins never mix.
//
// Whether freebuff has a headless one-shot mode is discovered at runtime from
// `freebuff --help`; see docs/SETUP.md ("Freebuff findings"). If no headless
// mode is detected, run() throws 'freebuff has no headless mode' and the router
// moves the job on. Set FREEBUFF_HEADLESS_ARGS to override (use {prompt}).
//
// The same provider id also serves channel 'remote' accounts (a PC browser
// worker for freebuff.com); those are dispatched by the router, not run here.

import { spawn } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { WORK_DIR } from '../db.js';

const TIMEOUT_MS = 15 * 60 * 1000;
const ANSI = /\u001b\[[0-9;?]*[ -/]*[@-~]/g;
const PROMO = /^\s*(?:[★✨🚀◇◆⭐•·]*\s*)?(?:follow us|join (?:our|the) discord|discord\.gg|upgrade (?:to|now)|docs? at|github\.com|star us on|share freebuff)\b/i;

function bin() {
  return process.env.FREEBUFF_BIN || 'freebuff';
}

function clean(text) {
  const lines = String(text || '').replace(ANSI, '').replace(/\r/g, '').split('\n');
  const kept = lines.filter((line) => !(line.length < 160 && PROMO.test(line)));
  return kept.join('\n').replace(/\n{3,}/g, '\n\n').trim();
}

function exec(cmd, args, { home, cwd, timeout = TIMEOUT_MS, signal, onChunk } = {}) {
  return new Promise((resolve, reject) => {
    let settled = false;
    const child = spawn(cmd, args, {
      cwd: cwd || process.cwd(),
      env: { ...process.env, HOME: home },
      stdio: ['ignore', 'pipe', 'pipe'],
    });

    let stdout = '';
    let stderr = '';

    const done = (err, value) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      if (signal) signal.removeEventListener?.('abort', onAbort);
      if (err) reject(err);
      else resolve(value);
    };

    const timer = setTimeout(() => {
      try { child.kill('SIGKILL'); } catch { /* ignore */ }
      done(Object.assign(new Error(`timeout after ${Math.round(timeout / 1000)}s`), {
        output: (stdout + stderr).slice(-4000),
        timedOut: true,
      }));
    }, timeout);

    const onAbort = () => {
      try { child.kill('SIGKILL'); } catch { /* ignore */ }
      done(Object.assign(new Error('aborted'), { output: (stdout + stderr).slice(-2000) }));
    };

    if (signal) {
      if (signal.aborted) onAbort();
      else signal.addEventListener('abort', onAbort, { once: true });
    }

    child.stdout.on('data', (chunk) => {
      stdout += chunk;
      onChunk?.(stdout);
    });
    child.stderr.on('data', (chunk) => { stderr += chunk; });
    child.on('error', (err) => done(Object.assign(err, { output: String(err.message) })));
    child.on('close', (code) => {
      const output = stdout + (stderr ? `\n${stderr}` : '');
      if (code === 0) done(null, { code, stdout, stderr, output });
      else done(Object.assign(new Error(`${cmd} exited with code ${code}`), { code, output, stdout, stderr }));
    });
  });
}

const FLAG_CANDIDATES = [
  ['--print', ['--print', '{prompt}']],
  ['-p', ['-p', '{prompt}']],
  ['--prompt', ['--prompt', '{prompt}']],
  ['--message', ['--message', '{prompt}']],
  ['--exec', ['--exec', '{prompt}']],
  ['--non-interactive', ['--non-interactive', '{prompt}']],
];

function parseHelp(help) {
  for (const [needle, args] of FLAG_CANDIDATES) {
    const found = needle.startsWith('--')
      ? new RegExp(`${needle.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}(?![a-z-])`, 'i').test(help)
      : /(?:^|\s)-p(?:\s|,|$)/m.test(help);
    if (found) return args;
  }
  if (/<(?:prompt|task|text)>|\[(?:prompt|task|text)]/i.test(help)) return ['{prompt}'];
  return null;
}

let probePromise = null;

async function detect(account) {
  if (!probePromise) probePromise = detectOnce(account);
  return probePromise;
}

async function detectOnce(account) {
  const override = String(process.env.FREEBUFF_HEADLESS_ARGS || '').trim();
  if (override) {
    return { ok: true, args: override.split(/\s+/), help: '(from FREEBUFF_HEADLESS_ARGS)', overridden: true };
  }

  let help = '';
  try {
    const res = await exec(bin(), ['--help'], { home: account.home_dir, timeout: 20_000 });
    help = res.output;
  } catch (err) {
    help = String(err.output || err.message || '');
  }

  const args = parseHelp(help);
  if (args) return { ok: true, args, help };
  return { ok: false, help };
}

async function run({ prompt, system = '', account, signal, jobId, onProgress }) {
  if (!account?.home_dir) throw new Error('cli account has no home_dir');
  fs.mkdirSync(account.home_dir, { recursive: true });

  const detection = await detect(account);
  if (!detection.ok) {
    const err = new Error('freebuff has no headless mode');
    err.output = detection.help;
    err.noHeadless = true;
    throw err;
  }

  const full = system ? `${system}\n\n${prompt}` : String(prompt || '');
  const args = detection.args.map((arg) => (arg === '{prompt}' ? full : arg));
  if (!args.includes(full)) args.push(full);

  const workdir = path.join(WORK_DIR, `job-${jobId ?? `t${Date.now()}`}`);
  fs.mkdirSync(workdir, { recursive: true });

  let lastEmit = 0;
  const onChunk = (stdoutSoFar) => {
    if (!onProgress) return;
    const now = Date.now();
    if (now - lastEmit < 2000) return;
    lastEmit = now;
    const text = clean(stdoutSoFar);
    if (text) onProgress(text);
  };

  const res = await exec(bin(), args, {
    home: account.home_dir,
    cwd: workdir,
    timeout: TIMEOUT_MS,
    signal,
    onChunk,
  });

  const text = clean(res.stdout) || clean(res.stderr);
  if (!text) throw new Error('freebuff returned no output');
  return { text, model: 'freebuff-cli' };
}

function classify(err) {
  const text = `${err?.output ?? ''} ${err?.message ?? ''}`;
  if (err?.noHeadless || /no headless mode/i.test(text)) return 'other';
  if (/session (?:remaining|expired|ended)|come back|try again later|quota/i.test(text)) return 'limit';
  if (/rate.?limit|too many requests|temporarily|upstream/i.test(text)) return 'rate';
  if (/log ?in|sign ?in|unauthor|not authenticated/i.test(text)) return 'auth';
  return 'other';
}

export default {
  id: 'freebuff',
  kind: 'cli',
  label: 'Freebuff',
  short: 'fb',
  needsSecret: false,
  wired: true,
  channels: ['cli', 'remote'],
  phase: 1,
  run,
  classify,
  _detect: detect,
};
