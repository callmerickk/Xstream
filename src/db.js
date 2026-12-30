// SQLite schema + small helpers. Uses the built-in node:sqlite driver.
// On Node 22 builds where node:sqlite is still flagged, start node with
// --experimental-sqlite (setup.sh puts that in the unit when needed).

import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';

let DatabaseSync;
try {
  ({ DatabaseSync } = await import('node:sqlite'));
} catch (err) {
  console.error('[db] node:sqlite is unavailable. Use Node >= 22.5 with --experimental-sqlite, or Node >= 23.4.');
  throw err;
}

export const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
export const DATA_DIR = path.join(ROOT, 'data');
export const HOMES_DIR = path.join(DATA_DIR, 'homes');
export const WORK_DIR = path.join(DATA_DIR, 'work');
export const LOGS_DIR = path.join(DATA_DIR, 'logs');
export const OUT_DIR = path.join(DATA_DIR, 'out');

for (const dir of [DATA_DIR, HOMES_DIR, WORK_DIR, LOGS_DIR, OUT_DIR]) fs.mkdirSync(dir, { recursive: true });

export const db = new DatabaseSync(path.join(DATA_DIR, 'hub.db'));

db.exec(`
PRAGMA journal_mode = WAL;
PRAGMA busy_timeout = 5000;

CREATE TABLE IF NOT EXISTS accounts (
  id INTEGER PRIMARY KEY,
  provider TEXT NOT NULL,
  alias TEXT NOT NULL UNIQUE,
  kind TEXT NOT NULL,
  channel TEXT NOT NULL DEFAULT '',
  secret_enc TEXT,
  home_dir TEXT,
  status TEXT NOT NULL DEFAULT 'ready',
  cooldown_until INTEGER DEFAULT 0,
  check_count INTEGER DEFAULT 0,
  last_error TEXT,
  uses_today INTEGER DEFAULT 0,
  created_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS jobs (
  id INTEGER PRIMARY KEY,
  task_id INTEGER,
  parent_id INTEGER,
  stage TEXT NOT NULL,
  title TEXT NOT NULL,
  prompt TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'queued',
  provider TEXT,
  account_id INTEGER,
  model TEXT,
  sub INTEGER DEFAULT 0,
  ckpt_start INTEGER DEFAULT 0,
  avoid_providers TEXT DEFAULT '[]',
  result TEXT,
  error TEXT,
  attempts INTEGER DEFAULT 0,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS tasks (
  id INTEGER PRIMARY KEY,
  title TEXT NOT NULL,
  instructions TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'working',
  summary TEXT,
  final TEXT,
  plan INTEGER DEFAULT 0,
  subtasks INTEGER DEFAULT 0,
  contributors TEXT,
  files TEXT DEFAULT '[]',
  mode TEXT DEFAULT 'fast',
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS checkpoints (
  id INTEGER PRIMARY KEY,
  job_id INTEGER NOT NULL,
  seq INTEGER NOT NULL,
  provider TEXT,
  alias TEXT,
  text TEXT NOT NULL,
  at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS models (
  id INTEGER PRIMARY KEY,
  provider TEXT NOT NULL,
  model TEXT NOT NULL,
  tier TEXT NOT NULL,
  brain INTEGER NOT NULL,
  ctx INTEGER DEFAULT 16000,
  enabled INTEGER DEFAULT 1,
  healthy INTEGER DEFAULT 0,
  cooldown_until INTEGER DEFAULT 0,
  rate_hits INTEGER DEFAULT 0,
  last_test INTEGER DEFAULT 0,
  last_ms INTEGER,
  last_error TEXT,
  UNIQUE(provider, model)
);

CREATE TABLE IF NOT EXISTS plate (
  id INTEGER PRIMARY KEY,
  task_id INTEGER NOT NULL,
  at INTEGER NOT NULL,
  summary TEXT,
  files_json TEXT DEFAULT '[]',
  open_questions TEXT,
  collected INTEGER DEFAULT 0
);

CREATE TABLE IF NOT EXISTS settings (
  key TEXT PRIMARY KEY,
  value TEXT
);

CREATE TABLE IF NOT EXISTS provider_limits (
  provider TEXT PRIMARY KEY,
  mode TEXT NOT NULL DEFAULT 'auto',
  at TEXT,
  minutes INTEGER,
  tz TEXT DEFAULT 'Asia/Kolkata',
  source TEXT DEFAULT 'auto',
  updated_at INTEGER
);

CREATE TABLE IF NOT EXISTS limit_hits (
  id INTEGER PRIMARY KEY,
  provider TEXT NOT NULL,
  account_id INTEGER,
  hit_at INTEGER NOT NULL,
  recovery_at INTEGER,
  reset_at INTEGER
);

CREATE TABLE IF NOT EXISTS events (
  id INTEGER PRIMARY KEY,
  at INTEGER NOT NULL,
  level TEXT,
  msg TEXT
);

CREATE INDEX IF NOT EXISTS idx_jobs_status ON jobs(status, created_at);
CREATE INDEX IF NOT EXISTS idx_jobs_task ON jobs(task_id);
CREATE INDEX IF NOT EXISTS idx_jobs_account ON jobs(account_id, status);
CREATE INDEX IF NOT EXISTS idx_accounts_provider ON accounts(provider, status);
CREATE INDEX IF NOT EXISTS idx_events_at ON events(at);
CREATE INDEX IF NOT EXISTS idx_checkpoints_job ON checkpoints(job_id, seq);
CREATE INDEX IF NOT EXISTS idx_models_tier ON models(tier, healthy, brain);
CREATE INDEX IF NOT EXISTS idx_plate_open ON plate(collected, id);
CREATE INDEX IF NOT EXISTS idx_limit_hits_provider ON limit_hits(provider, hit_at);
`);

// jobs.task_id links a stage job to its task (the spec schema only links
// stages through parent_id, which points at the write job).
function ensureColumn(table, column, type) {
  const cols = db.prepare(`PRAGMA table_info(${table})`).all().map((c) => c.name);
  if (!cols.includes(column)) db.exec(`ALTER TABLE ${table} ADD COLUMN ${column} ${type}`);
}

// Phase 1B migrations (safe on an existing Phase 1 database).
ensureColumn('accounts', 'channel', "TEXT NOT NULL DEFAULT ''");
ensureColumn('jobs', 'model', 'TEXT');
ensureColumn('jobs', 'sub', 'INTEGER DEFAULT 0');
ensureColumn('jobs', 'ckpt_start', 'INTEGER DEFAULT 0');
ensureColumn('tasks', 'plan', 'INTEGER DEFAULT 0');
ensureColumn('tasks', 'subtasks', 'INTEGER DEFAULT 0');
ensureColumn('tasks', 'contributors', 'TEXT');
ensureColumn('plate', 'collected', 'INTEGER DEFAULT 0');

// Phase 1C migrations.
ensureColumn('tasks', 'files', "TEXT DEFAULT '[]'");
ensureColumn('models', 'cooldown_until', 'INTEGER DEFAULT 0');
ensureColumn('models', 'rate_hits', 'INTEGER DEFAULT 0');

// Phase 1D migrations.
ensureColumn('models', 'ctx', 'INTEGER DEFAULT 16000');
ensureColumn('models', 'enabled', 'INTEGER DEFAULT 1');
ensureColumn('tasks', 'mode', "TEXT DEFAULT 'fast'");

// Phase 1E migrations: hundreds of accounts, assistant stage, swarm batches.
ensureColumn('accounts', 'last_used', 'INTEGER DEFAULT 0');
ensureColumn('accounts', 'reserve', 'INTEGER DEFAULT 0');
ensureColumn('accounts', 'key_hash', 'TEXT');
ensureColumn('accounts', 'limit_hit_at', 'INTEGER DEFAULT 0');
ensureColumn('jobs', 'started_at', 'INTEGER DEFAULT 0');
ensureColumn('tasks', 'assistant', 'INTEGER DEFAULT 0');
ensureColumn('tasks', 'run_tests', 'INTEGER DEFAULT 0');
ensureColumn('tasks', 'batch', 'INTEGER DEFAULT 0');
ensureColumn('tasks', 'verified', 'INTEGER DEFAULT 0');
ensureColumn('tasks', 'eta_min', 'INTEGER');
ensureColumn('plate', 'verified', 'INTEGER DEFAULT 0');
ensureColumn('plate', 'test_tail', 'TEXT');

// The manager's choice per job (src/choice.js): two ordered lists, and the route the job took.
ensureColumn('jobs', 'workers', 'TEXT');
ensureColumn('jobs', 'reviewers', 'TEXT');
ensureColumn('jobs', 'route_log', 'TEXT');

// Look accounts up by key hash, never by the key itself.
db.exec('CREATE INDEX IF NOT EXISTS idx_accounts_key_hash ON accounts(provider, key_hash)');

db.exec("UPDATE accounts SET channel = kind WHERE channel IS NULL OR channel = ''");

// 31 Dec 2026: accounts kept for one use (reserved = 'friend': Aiden / June in Xstream, see src/friend.js).
// Every read of `accounts` through all() / get() below leaves them out, so no worker choice, test run, fallback or
// health check can take them. Code that must see them names `main.accounts` on purpose (the Accounts page, key
// checks, the friend door). Writes through run() are not changed.
ensureColumn('accounts', 'reserved', "TEXT DEFAULT ''");
const ACC_READ = /\b(FROM|JOIN)\s+accounts\b(\s+(?:AS\s+)?([A-Za-z_]\w*))?/gi;
const SQL_WORDS = new Set(['where', 'order', 'group', 'limit', 'left', 'right', 'inner', 'cross', 'full', 'outer', 'natural', 'join', 'on', 'using', 'union', 'except', 'intersect', 'having', 'window', 'as']);
const hidden = new Map();
export function hideKept(sql) {
  const s = String(sql);
  if (!/\baccounts\b/i.test(s)) return s;
  let out = hidden.get(s);
  if (out === undefined) {
    out = s.replace(ACC_READ, (m, kw, tail, alias) => {
      const own = alias && !SQL_WORDS.has(alias.toLowerCase());
      return `${kw} (SELECT * FROM main.accounts WHERE COALESCE(reserved, '') = '') AS ${own ? alias : `accounts${tail || ''}`}`;
    });
    if (hidden.size > 2000) hidden.clear();
    hidden.set(s, out);
  }
  return out;
}

export function all(sql, ...params) {
  return db.prepare(hideKept(sql)).all(...params);
}

export function get(sql, ...params) {
  return db.prepare(hideKept(sql)).get(...params) ?? null;
}

export function run(sql, ...params) {
  return db.prepare(sql).run(...params);
}

export function logEvent(level, msg) {
  try {
    run('INSERT INTO events (at, level, msg) VALUES (?, ?, ?)', Date.now(), String(level || 'info'), String(msg || '').slice(0, 2000));
  } catch (err) {
    console.error('[db] logEvent failed:', err.message);
  }
  console.log(`[${level}] ${msg}`);
}

const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

/** Random alias such as fb-7Q2K. Never a person's name. */
export function randomAlias(short) {
  const prefix = String(short || 'xx').toLowerCase().slice(0, 4);
  for (let attempt = 0; attempt < 50; attempt += 1) {
    let tail = '';
    for (let i = 0; i < 4; i += 1) tail += ALPHABET[crypto.randomInt(ALPHABET.length)];
    const alias = `${prefix}-${tail}`;
    if (!get('SELECT 1 AS x FROM main.accounts WHERE alias = ?', alias)) return alias;
  }
  throw new Error('could not allocate a unique alias');
}

export function listAccounts() {
  return all('SELECT * FROM accounts ORDER BY provider ASC, uses_today ASC, id ASC');
}

export function getAccount(id) {
  return get('SELECT * FROM main.accounts WHERE id = ?', Number(id));
}

export function insertAccount({ provider, alias, kind, channel = '', secretEnc = null, homeDir = null, status = 'ready', keyHash = null }) {
  const now = Date.now();
  const res = run(
    `INSERT INTO accounts
       (provider, alias, kind, channel, secret_enc, key_hash, home_dir, status, cooldown_until, check_count, last_error, uses_today, last_used, reserve, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, 0, NULL, 0, 0, 0, ?)`,
    String(provider), String(alias), String(kind), String(channel || kind), secretEnc, keyHash, homeDir, String(status), now,
  );
  return getAccount(Number(res.lastInsertRowid));
}

export function deleteAccount(id) {
  run('DELETE FROM accounts WHERE id = ?', Number(id));
}

export function resetUsesToday() {
  run('UPDATE accounts SET uses_today = 0');
}

export function deleteOldEvents(days = 7) {
  run('DELETE FROM events WHERE at < ?', Date.now() - days * 24 * 60 * 60 * 1000);
}

/** Checkpoints of finished jobs are only kept for the weekly audit trail. */
export function pruneCheckpoints(days = 7) {
  run(
    `DELETE FROM checkpoints
      WHERE at < ?
        AND job_id IN (SELECT id FROM jobs WHERE status IN ('done', 'failed'))`,
    Date.now() - days * 24 * 60 * 60 * 1000,
  );
}

export function setting(key, fallback = null) {
  const row = get('SELECT value FROM settings WHERE key = ?', String(key));
  return row ? row.value : fallback;
}

export function setSetting(key, value) {
  run(
    'INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value',
    String(key), String(value),
  );
}
