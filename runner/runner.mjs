import { createServer } from 'node:http';
import { timingSafeEqual } from 'node:crypto';
import { readFile, writeFile, mkdir, rm, readdir, stat } from 'node:fs/promises';
import { mkdtempSync } from 'node:fs';
import { spawn } from 'node:child_process';
import { join, extname, basename } from 'node:path';

const PORT = Number(process.env.XRUN_PORT) || 8790;
const TOKEN_RAW = process.env.XRUN_TOKEN || '';
const TOKEN_BUF = Buffer.from(TOKEN_RAW, 'utf8');
const MAX_CONCURRENT = 2;
const MAX_CODE = 100000;
const MAX_STDIN = 100000;
const MAX_BODY = 300 * 1024;
const MAX_STDIO = 200 * 1024;
const MAX_FILES = 10;
const MAX_TOTAL_FILES = 8 * 1024 * 1024;
const TIMEOUT_DEFAULT = 60;

let active = 0;

function json(res, status, obj) {
  res.writeHead(status, { 'Content-Type': 'application/json' });
  res.end(JSON.stringify(obj));
}

function auth(req) {
  if (TOKEN_BUF.length === 0) return false;
  const h = req.headers.authorization;
  if (!h?.startsWith('Bearer ')) return false;
  const provided = Buffer.from(h.slice(7), 'utf8');
  if (provided.length !== TOKEN_BUF.length) return false;
  return timingSafeEqual(provided, TOKEN_BUF);
}

function cap(buf, max) {
  return buf.length > max ? buf.subarray(0, max) : buf;
}

async function collectFiles(dir) {
  const outDir = join(dir, 'out');
  const files = [];
  const skipped = [];
  let total = 0;
  try {
    const entries = await readdir(outDir, { withFileTypes: true });
    for (const e of entries) {
      if (!e.isFile()) { skipped.push(e.name); continue; }
      if (files.length >= MAX_FILES) { skipped.push(e.name); continue; }
      const fp = join(outDir, e.name);
      const st = await stat(fp);
      if (total + st.size > MAX_TOTAL_FILES) {      skipped.push(e.name); continue; }
      const buf = await readFile(fp);
      files.push({ name: e.name, b64: buf.toString('base64') });
      total += st.size;
    }
  } catch {}
  return { files, skipped };
}

function runPython(code, timeout_s, stdin, dir, opts = {}) {
  return new Promise((resolve) => {
    const start = Date.now();
    const args = [
      '-k', '5',
      String(timeout_s),
      '/usr/bin/prlimit',
      ...(opts.noMemLimit ? [] : ['--as=1073741824']),
      opts.noMemLimit ? '--nproc=1024' : '--nproc=64',
      opts.noMemLimit ? '--fsize=2147483648' : '--fsize=52428800',
      '--',
      '/usr/bin/python3',
      '-I',
      'main.py'
    ];
    const child = spawn('/usr/bin/timeout', args, {
      cwd: dir,
      env: {
        PATH: '/usr/local/bin:/usr/bin:/bin',
        HOME: opts.home || dir,
        MPLBACKEND: 'Agg',
        PYTHONDONTWRITEBYTECODE: '1'
      }
    });
    let stdout = Buffer.alloc(0);
    let stderr = Buffer.alloc(0);
    if (stdin) child.stdin.write(stdin);
    child.stdin.end();
    child.stdout.on('data', (d) => { stdout = Buffer.concat([stdout, d]); if (stdout.length > MAX_STDIO) stdout = cap(stdout, MAX_STDIO); });
    child.stderr.on('data', (d) => { stderr = Buffer.concat([stderr, d]); if (stderr.length > MAX_STDIO) stderr = cap(stderr, MAX_STDIO); });
    child.on('close', async (exit) => {
      const ms = Date.now() - start;
      const timed_out = exit === 124 || exit === 137;
      const { files, skipped } = await collectFiles(dir);
      resolve({ exit: exit ?? -1, timed_out, ms, stdout: stdout.toString('utf8'), stderr: stderr.toString('utf8'), files, skipped });
    });
    child.on('error', async (err) => {
      const ms = Date.now() - start;
      resolve({ exit: -1, timed_out: false, ms, stdout: '', stderr: err.message, files: [], skipped: [] });
    });
  });
}

const server = createServer(async (req, res) => {
  if (req.method === 'GET' && req.url === '/health') return json(res, 200, { ok: true });
  if (!auth(req)) return json(res, 401, { error: 'unauthorized' });
  if (req.method === 'POST' && req.url === '/run') {
    if (active >= MAX_CONCURRENT) return json(res, 429, { error: 'busy' });
    let body = Buffer.alloc(0);
    req.on('data', (c) => { body = Buffer.concat([body, c]); if (body.length > MAX_BODY) { req.destroy(); json(res, 413, { error: 'body too large' }); } });
    req.on('end', async () => {
      active++;
      const dir = mkdtempSync('/var/lib/xrun/run-');
      try {
        const parsed = JSON.parse(body.toString('utf8'));
        const code = String(parsed.code || '').slice(0, MAX_CODE);
        const alias = String(parsed.home || '');
        const home = /^[a-z0-9-]{2,30}$/.test(alias) ? join('/var/lib/xrun/homes', alias) : '';
        if (home) await mkdir(home, { recursive: true, mode: 0o700 });
        const timeout_s = Math.min(Math.max(Number(parsed.timeout_s) || TIMEOUT_DEFAULT, 1), home ? 900 : 120);
        const stdin = String(parsed.stdin || '').slice(0, MAX_STDIN);
        await mkdir(join(dir, 'out'), { recursive: true });
        await writeFile(join(dir, 'main.py'), code, 'utf8');
        const result = await runPython(code, timeout_s, stdin, dir, { home, noMemLimit: parsed.no_mem_limit === true });
        json(res, 200, result);
      } catch (e) {
        json(res, 400, { error: 'invalid request' });
      } finally {
        try { await rm(dir, { recursive: true, force: true }); } catch {}
        active--;
      }
    });
    return;
  }
  json(res, 404, { error: 'not found' });
});

server.listen(PORT, '127.0.0.1', () => {
  console.error(`xrun listening on 127.0.0.1:${PORT}`);
});
