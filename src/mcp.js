// MCP server over Streamable HTTP, stateless, mounted at /mcp/:token.
// Every reply is compact plain text: the MCP client pays per character.

import crypto from 'node:crypto';
import path from 'node:path';
import fs from 'node:fs';
import { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js';
import { StreamableHTTPServerTransport } from '@modelcontextprotocol/sdk/server/streamableHttp.js';
import { z } from 'zod';

import { all, get, run, logEvent, ROOT, db, setting, setSetting, insertAccount, randomAlias } from './db.js';
import { createTask, createBatch, retryTask, batchStatus, batchWaitHint } from './pipeline.js';
import { listModels, setModelByProvider } from './models.js';
import {
  bulkAddAccounts, limitLabel, setProviderLimit, etaRemaining,
} from './scale.js';
import { listProviders } from './providers/index.js';
import { loadPlaybook, playbookVersion, savePlaybook } from './playbook.js';
import { takePlate } from './plate.js';
import { testAllInBackground } from './testall.js';
import { askOracle, pairCoolingSnapshot } from './router.js';
import { refuseChoices, workersList, routeText, isDefaultModel } from './choice.js';
import { resolveFiles } from './files.js';
import { applyStaged, listStaged, rollbackLast, stagedDiff } from './staging.js';
import {
  assignTask, takeTask, submitResult, collectResults, inboxResult, inboxStatus, cancelTask,
} from './inbox.js';
import { searchSummary, pageSummary } from './tools/web.js';
import { publishPage, makeImage, listPages, deletePage } from './tools/pages.js';
import { runPython } from './tools/python.js';
import {
  addConnector, removeConnector, setConnector, listConnectors, connectorTools, callConnector,
} from './tools/connectors.js';

db.exec('CREATE TABLE IF NOT EXISTS guest_tasks (task_id INTEGER PRIMARY KEY, day TEXT NOT NULL, at INTEGER NOT NULL)');

// --- roles: owner key = everything; guest key = workers + gateway tools, daily quota,
// memory only after a passcode unlock. Instructions reach every client on connect.
const OWNER_INSTRUCTIONS = `Xcoder hub (owner key). Rules for any chat using this connector:
1. Heavy work goes to Xcoder, not to you: code, long writing, research, summaries, big reading. Use submit_task (mode ask = one answer, fast = code that gets staged) or submit_batch. Set one timer, then read task_result. Do not poll.
2. Gateway tools: web_search, fetch_page, make_image, publish_page (hosted link), run_python, and other connectors via connectors_list / connector_tools / connector_call.
3. Task inbox: assign_task gives work to free chat accounts; collect_results gathers their answers.
4. Keep your own replies tiny: what was done and what the user must do. No recaps.
5. Never ask the user about past work, names or decisions before calling memory_search with key words, then memory_read on the matching part. At the start of a chat call memory_read name "handbook", then bank_read.
6. Review staged_diff before apply_update. Never send keys, emails, passwords or real names to workers; use code words.
7. When you finish something, call bank_update (progress/decisions, tagged with your area).`;
const GUEST_INSTRUCTIONS = `Xcoder hub (guest key). Rules for any chat using this connector:
1. Heavy work goes to Xcoder, not to you: code, long writing, research, summaries, big reading. Use submit_task (mode ask = one answer, fast = code). Wait or set one timer, then read task_result. Do not poll.
2. Gateway tools: web_search, fetch_page, make_image, publish_page (hosted link), and connectors_list / connector_tools / connector_call.
3. Task inbox: when the user says "take a task", call take_task with your agent name and kind, do the task yourself, then submit_result.
4. Keep your own replies tiny: what was done and what the user must do.
5. The guest key has a daily limit; guest_status shows what is left.
6. Memory is locked. If the user gives you the passcode, call unlock_memory; then call memory_search with key words before asking the user about past work.
7. Never send keys, emails, passwords or real names to workers; use code words.`;
const GUEST_TOOLS = new Set([
  'submit_task', 'task_status', 'task_result', 'list_tasks', 'guest_status', 'unlock_memory',
  'memory_read', 'memory_search', 'bank_read', 'take_task', 'submit_result',
  'web_search', 'fetch_page', 'make_image', 'publish_page', 'run_python',
  'connectors_list', 'connector_tools', 'connector_call',
]);
const GUEST_MEMORY_TOOLS = new Set(['memory_read', 'memory_search', 'bank_read']);
const UNLOCK_MS = 12 * 60 * 60 * 1000;

function istDay() {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Kolkata' }).format(new Date());
}
function guestLimit() {
  const n = Number(process.env.GUEST_DAILY_LIMIT);
  return Number.isFinite(n) && n > 0 ? n : 30;
}
// Tasks and gateway calls share one daily counter.
function guestUsedToday() {
  return Number(setting(`guest_use:${istDay()}`, 0)) || 0;
}
function guestSpend() {
  const used = guestUsedToday();
  if (used >= guestLimit()) return false;
  setSetting(`guest_use:${istDay()}`, String(used + 1));
  return true;
}
function isGuestTask(id) {
  return Boolean(get('SELECT task_id FROM guest_tasks WHERE task_id = ?', Number(id)));
}
function memoryUnlocked() {
  return Number(setting('guest_unlock_until', 0)) > Date.now();
}
function safeEq(a, b) {
  const A = Buffer.from(String(a || ''));
  const B = Buffer.from(String(b || ''));
  if (!A.length || !B.length || A.length !== B.length) return false;
  return crypto.timingSafeEqual(A, B);
}
const LIMIT_TEXT = () => `guest daily limit reached (${guestLimit()}/${guestLimit()}); resets 00:00 IST`;

const TEXT_BUDGET = 1_400;

function clip(text, max = TEXT_BUDGET) {
  const value = String(text ?? '');
  if (value.length <= max) return value;
  return `${value.slice(0, Math.max(0, max - 12))}\n[clipped]`;
}

function reply(text) {
  return { content: [{ type: 'text', text: clip(text) }] };
}

function hhmm(unixMs) {
  return new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Asia/Kolkata', hour: '2-digit', minute: '2-digit', hour12: false,
  }).format(new Date(unixMs));
}

function aliasOf(accountId) {
  if (!accountId) return null;
  return get('SELECT alias FROM accounts WHERE id = ?', accountId)?.alias || null;
}

function statusLine(taskId) {
  const task = get('SELECT * FROM tasks WHERE id = ?', Number(taskId));
  if (!task) return null;
  const jobs = all('SELECT * FROM jobs WHERE task_id = ? ORDER BY id ASC', task.id);
  const parts = jobs.map((job) => {
    const alias = aliasOf(job.account_id);
    const sub = Number(job.sub || 0) > 0 ? `#${job.sub} ` : '';
    return `${sub}${job.stage} ${job.status}${alias ? ` (${alias})` : ''}`;
  });
  const plan = Number(task.plan || 0) ? ' planned' : '';
  const left = task.status === 'working' ? etaRemaining(task) : null;
  const eta = left ? ` · eta ~${left}m` : '';
  return `#${task.id} ${task.status}${plan}${eta}${parts.length ? ` · ${parts.join(' · ')}` : ''}`;
}

function accountsOverview() {
  const lines = [];
  for (const provider of listProviders()) {
    const rows = all('SELECT * FROM accounts WHERE provider = ?', provider.id);
    if (!rows.length) {
      lines.push(`${provider.id}: none`);
      continue;
    }
    const buckets = { ready: 0, busy: 0, cooling: 0, needs_check: 0, disabled: 0 };
    let active = 0;
    let reserve = 0;
    let coolingTill = '';
    for (const account of rows) {
      const key = buckets[account.status] === undefined ? 'ready' : account.status;
      buckets[key] += 1;
      if (Number(account.reserve)) reserve += 1;
      else active += 1;
      if (account.status === 'cooling' && account.cooldown_until && !coolingTill) {
        coolingTill = hhmm(account.cooldown_until);
      }
    }
    const bits = [`${limitLabel(provider.id)} · ${active} active`];
    if (reserve) bits.push(`${reserve} reserve`);
    if (buckets.cooling) bits.push(`${buckets.cooling} cooling${coolingTill ? ` (till ${coolingTill})` : ''}`);
    for (const key of ['busy', 'needs_check', 'disabled']) {
      if (buckets[key]) bits.push(`${buckets[key]} ${key.replace('_', ' ')}`);
    }
    lines.push(`${provider.id}: ${bits.join(', ')}`);
  }
  return lines.join('\n');
}

function addToolRaw(server, name, config, handler) {
  if (typeof server.registerTool === 'function') {
    return server.registerTool(name, config, handler);
  }
  return server.tool(name, config.description, config.inputSchema, handler);
}

/** 0.9.0: the owner tools' handlers, so Work-mode models can use them on the hub. */
export const OWNER_TOOLS = new Map();

export function registerTools(server, role = 'owner') {
  // Every tool below goes through this gate: guests only get GUEST_TOOLS,
  // and guest memory tools stay locked until unlock_memory.
  const addTool = (s, name, config, handler) => {
    if (role === 'guest' && !GUEST_TOOLS.has(name)) return undefined;
    if (role === 'guest' && name === 'run_python' && process.env.GUEST_PYTHON !== '1') return undefined;
    let h = handler;
    if (role === 'guest' && GUEST_MEMORY_TOOLS.has(name)) {
      h = async (args) => (memoryUnlocked() ? handler(args) : reply('memory is locked: ask the user for the passcode, then call unlock_memory'));
    }
    const safe = async (args) => {
      try {
        return await h(args);
      } catch (err) {
        logEvent('warn', `mcp ${name}: ${String(err?.message || err).slice(0, 160)}`);
        return reply(`${name} failed: ${String(err?.message || err).slice(0, 200)}`);
      }
    };
    if (role === 'owner') OWNER_TOOLS.set(name, { description: config.description || '', handler: safe });   // 0.9.0: for the hub's own agent loop
    return addToolRaw(s, name, config, safe);
  };

  // The manager's lists (owner key only): first = chosen, rest = backups. Leave them out = the hub's normal order.
  const who = z.array(z.object({ provider: z.string().min(1).max(60), model: z.string().min(1).max(200), account: z.string().min(1).max(40).optional() }));
  const choiceFields = role === 'owner' ? { workers: who.optional(), reviewers: who.optional() } : {};
  const choiceNote = role === 'owner' ? ' workers / reviewers: who does it, first = chosen, rest = backups (see workers_list); workers need reviewers unless mode is ask.' : '';

  addTool(server, 'workers_list', {
    title: 'Workers ready now',
    description: 'Who can work right now: one line per provider/model with ready, reserve, busy and limited accounts, context size and score. Call once before each job. provider = only that one; offset = next page.',
    inputSchema: { provider: z.string().max(60).optional(), offset: z.coerce.number().int().min(0).optional() },
  }, async ({ provider, offset }) => reply(workersList({ provider, offset, pairs: pairCoolingSnapshot() })));

  addTool(server, 'submit_task', {
    title: 'Submit task',
    description: 'Queue a task. mode fast (default) = write -> review; full = write -> review -> supervise; ask = one answer, no review, nothing staged. plan:true makes the acting manager split it first (subtasks use the same mode). files: up to 12 project-relative paths to send with every stage.' + choiceNote,
    inputSchema: {
      title: z.string().min(1).max(200),
      instructions: z.string().min(1).max(20000),
      plan: z.boolean().optional(),
      mode: z.enum(['fast', 'full', 'ask']).optional(),
      assistant: z.boolean().optional(),
      run_tests: z.boolean().optional(),
      files: z.array(z.string().max(300)).max(12).optional(),
      ...choiceFields,
    },
  }, async ({ title, instructions, plan, mode, files, assistant, run_tests: runTests, workers, reviewers }) => {
    const picked = resolveFiles(files);
    let cleanMode = ['full', 'ask'].includes(mode) ? mode : 'fast';
    // A planned task reviews its parts even in ask mode, so there the reviewers are needed too.
    const refused = refuseChoices({ workers, reviewers, mode: plan === true && cleanMode === 'ask' ? 'fast' : cleanMode, pairs: pairCoolingSnapshot() });
    if (refused) return reply(refused);
    const guest = role === 'guest';
    if (guest) {
      if (!guestSpend()) return reply(LIMIT_TEXT());
      if (cleanMode === 'full') cleanMode = 'fast';
    }
    const { taskId } = createTask(title, instructions, !guest && plan === true, picked.files.map((file) => file.path), cleanMode, {
      assistant,
      run_tests: runTests === true,
      workers,
      reviewers,
    });
    if (guest) run('INSERT INTO guest_tasks (task_id, day, at) VALUES (?, ?, ?)', taskId, istDay(), Date.now());
    const skipped = picked.refused.length
      ? ` · skipped ${picked.refused.slice(0, 4).map((entry) => entry.path).join(', ')}`
      : '';
    const kept = picked.files.length ? ` · ${picked.files.length} files` : '';
    return reply(`task #${taskId} queued (${cleanMode}${plan === true ? ', plan' : ''})${kept}${skipped}`);
  });

  addTool(server, 'task_status', {
    title: 'Task status',
    description: 'One line of stage progress for a task.',
    inputSchema: { id: z.coerce.number().int().positive() },
  }, async ({ id }) => {
    if (role === 'guest' && !isGuestTask(id)) return reply(`task #${id} not found`);
    const line = statusLine(id);
    return reply(line || `task #${id} not found`);
  });

  addTool(server, 'task_result', {
    title: 'Task result',
    description: 'Summary, then a slice of the final text. max_chars 200..12000 (default 3000).',
    inputSchema: {
      id: z.coerce.number().int().positive(),
      max_chars: z.coerce.number().int().positive().optional(),
      offset: z.coerce.number().int().min(0).optional(),
    },
  }, async ({ id, max_chars: maxChars, offset }) => {
    if (role === 'guest' && !isGuestTask(id)) return reply(`task #${id} not found`);
    const task = get('SELECT * FROM tasks WHERE id = ?', id);
    if (!task) return { content: [{ type: 'text', text: `task #${id} not found` }] };
    const limit = Math.min(Math.max(Number(maxChars) || 3000, 200), 12000);
    const start = Math.max(Number(offset) || 0, 0);
    const final = String(task.final || '');
    const slice = final.slice(start, start + limit);
    let out = `#${task.id} ${task.status}\n${task.summary || '(no summary yet)'}\n---\n${slice || '(no final text yet)'}`;
    if (start + limit < final.length) out += `\n[more: offset=${start + limit}]`;
    return { content: [{ type: 'text', text: out }] };
  });

  addTool(server, 'list_tasks', {
    title: 'List tasks',
    description: 'Recent tasks, newest first.',
    inputSchema: { limit: z.coerce.number().int().positive().optional() },
  }, async ({ limit }) => {
    const count = Math.min(Math.max(Number(limit) || 8, 1), 20);
    const tasks = role === 'guest'
      ? all('SELECT * FROM tasks WHERE id IN (SELECT task_id FROM guest_tasks) ORDER BY id DESC LIMIT ?', count)
      : all('SELECT * FROM tasks ORDER BY id DESC LIMIT ?', count);
    if (!tasks.length) return reply('no tasks yet');
    const lines = tasks.map((task) => {
      const jobs = all('SELECT stage, status FROM jobs WHERE task_id = ? ORDER BY id ASC', task.id);
      const done = jobs.filter((job) => job.status === 'done').length;
      const planned = Number(task.plan || 0) ? ' plan' : '';
      return `#${task.id} ${task.status}${planned} ${done}/${jobs.length || 1} · ${String(task.title).slice(0, 70)}`;
    });
    return reply(lines.join('\n'));
  });

  addTool(server, 'accounts_overview', {
    title: 'Accounts overview',
    description: 'Per-provider account counts and cooldowns.',
    inputSchema: {},
  }, async () => reply(accountsOverview()));

  addTool(server, 'retry_task', {
    title: 'Retry task',
    description: 'Re-run a task from its first stage, with an optional note.',
    inputSchema: {
      id: z.coerce.number().int().positive(),
      note: z.string().max(2000).optional(),
    },
  }, async ({ id, note }) => {
    const jobId = retryTask(id, note || '');
    return reply(jobId ? `task #${id} re-queued (job #${jobId})` : `task #${id} not found or has no first stage`);
  });

  addTool(server, 'get_playbook', {
    title: 'Get playbook',
    description: 'The manager playbook prepended to every job. Clipped in MCP replies.',
    inputSchema: {},
  }, async () => {
    const version = playbookVersion();
    return reply(`playbook v${version} (${loadPlaybook().length} chars)\n${clip(loadPlaybook(), 1300)}`);
  });

  addTool(server, 'set_playbook', {
    title: 'Set playbook',
    description: 'Replace the manager playbook text (data/playbook.md).',
    inputSchema: { text: z.string().max(20000) },
  }, async ({ text }) => {
    const version = savePlaybook(text);
    return reply(`playbook saved v${version} (${String(text).length} chars)`);
  });

  addTool(server, 'ask_oracle', {
    title: 'Ask the oracle',
    description: 'One-shot answer from the oracle tier (question <=1500 chars, answer <=3000).',
    inputSchema: { question: z.string().min(1).max(1500) },
  }, async ({ question }) => {
    const answer = await askOracle(question);
    if (!answer) {
      return reply('no oracle available (needs a healthy oracle model with a signed-in local account)');
    }
    return { content: [{ type: 'text', text: String(answer).slice(0, 3000) }] };
  });

  addTool(server, 'test_all', {
    title: 'Test all models',
    description: 'Start a health check of every model in the background.',
    inputSchema: {},
  }, async () => {
    const started = testAllInBackground({ onlyUnhealthy: false });
    return reply(started ? 'test_all started' : 'test_all already running');
  });

  addTool(server, 'staged_diff', {
    title: 'Staged diff',
    description: 'Diff of the files a finished task staged for update (default 3000 chars).',
    inputSchema: {
      id: z.coerce.number().int().positive(),
      path: z.string().max(300).optional(),
      max_chars: z.coerce.number().int().positive().optional(),
      offset: z.coerce.number().int().min(0).optional(),
    },
  }, async ({ id, path: rel, max_chars: maxChars, offset }) => {
    // Like task_result, this tool owns its budget instead of the 1400-char clip.
    const out = stagedDiff(id, rel || null, maxChars, offset);
    return { content: [{ type: 'text', text: out.text }] };
  });

  addTool(server, 'apply_update', {
    title: 'Apply staged update',
    description: 'Write a finished task\'s staged files live: backup, write, node --check, then restart. Refuses (and restores) on a syntax error.',
    inputSchema: { id: z.coerce.number().int().positive() },
  }, async ({ id }) => {
    const out = applyStaged(id);
    return reply(out.text);
  });

  addTool(server, 'rollback', {
    title: 'Rollback last update',
    description: 'Restore the files from the latest backup set and restart the hub.',
    inputSchema: {},
  }, async () => {
    const out = rollbackLast();
    return reply(out.text);
  });

  addTool(server, 'get_plate', {
    title: 'Get the plate',
    description: 'Uncollected finished-task summaries (<=1500 chars). Reading marks them collected.',
    inputSchema: {},
  }, async () => {
    const plate = takePlate(1500);
    return reply(plate.text || 'nothing new on the plate');
  });

  // --- Phase 1D: manager visibility and control -----------------------------
  // --- Memory bank (idea from RooFlow): small always-current files ---------
  const BANK = path.join(ROOT, 'mem', 'bank');
  const BANK_FILES = ['active', 'decisions', 'progress'];
  const bankFile = (n) => path.join(BANK, `${n}.md`);
  const bankRead = (n) => { try { return fs.readFileSync(bankFile(n), 'utf8'); } catch { return ''; } };
  addTool(server, 'bank_read', {
    title: 'Read memory bank',
    description: 'Always-current notes: active (what we work on now), decisions (rules, choices), progress (done/pending). No file = all three. Read this first in a new chat.',
    inputSchema: { file: z.enum(['active', 'decisions', 'progress']).optional() },
  }, async ({ file }) => {
    const names = file ? [file] : BANK_FILES;
    return { content: [{ type: 'text', text: names.map((n) => { const t = bankRead(n).trim(); const body = n === 'active' ? t.slice(0, 5000) : (t.length > 3000 ? `…(older lines cut, newest below)\n${t.slice(-3000)}` : t); return `## ${n}\n${body || '(empty)'}`; }).join('\n\n').slice(0, 12000) }] };
  });
  addTool(server, 'bank_update', {
    title: 'Update memory bank',
    description: 'append (adds a dated block) or replace a bank file. Max 20000 chars; decisions/progress drop their oldest lines when over. "save today"/"UMB" = update all three.',
    inputSchema: { file: z.enum(['active', 'decisions', 'progress']), text: z.string().min(1).max(20000), mode: z.enum(['append', 'replace']) },
  }, async ({ file, text, mode }) => {
    fs.mkdirSync(BANK, { recursive: true });
    let body = mode === 'append' ? `${bankRead(file).trim()}\n\n[${new Date().toISOString().slice(0, 16).replace('T', ' ')}]\n${text.trim()}\n` : `${text.trim()}\n`;
    if (body.length > 20000 && file !== 'active') { const lines = body.split('\n'); while (lines.join('\n').length > 20000) lines.shift(); body = lines.join('\n'); }
    fs.writeFileSync(bankFile(file), body.trimStart());
    return reply(`${file}.md ${mode === 'append' ? 'appended' : 'replaced'} (${body.length} chars)`);
  });
  addTool(server, 'playbook_from_file', {
    title: 'Playbook from file',
    description: 'Set the playbook from a file inside mem/ (e.g. mem/playbook-compact.md).',
    inputSchema: { path: z.string().max(300) },
  }, async ({ path: rel }) => {
    const memDir = path.join(ROOT, 'mem');
    const abs = path.resolve(ROOT, String(rel));
    if (!abs.startsWith(memDir + path.sep) || !fs.existsSync(abs)) return reply('file must exist inside mem/');
    const text = fs.readFileSync(abs, 'utf8');
    const version = savePlaybook(text);
    return reply(`playbook saved v${version} from ${rel} (${text.length} chars)`);
  });

  // --- Xstream/StreamX app logs: private repo callmerickk/streamx-logs (hourly from Firebase, emails scrubbed) ---
  addTool(server, 'logs_read', {
    title: 'Read app logs',
    description: 'Use this whenever the user asks about Xstream/StreamX app logs, crashes or errors on any account. Start with digest=3 (problems per app and version for the last N days, tiny). No args = list files. file = read one (tail). query = search all logs.',
    inputSchema: { file: z.string().max(200).optional(), query: z.string().max(100).optional(), digest: z.coerce.number().int().min(1).max(15).optional(), max_chars: z.coerce.number().int().min(200).max(12000).optional() },
  }, async ({ file, query, digest, max_chars: maxChars }) => {
    const { execFileSync } = await import('node:child_process');
    const os = await import('node:os');
    const dir = path.join(ROOT, 'data', 'logs-repo');
    const env = { ...process.env, GIT_SSH_COMMAND: `ssh -i ${os.homedir()}/.ssh/logs_deploy -o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new` };
    try {
      const stamp = path.join(ROOT, 'data', 'logs-repo.pulled');
      const fresh = fs.existsSync(stamp) && Date.now() - fs.statSync(stamp).mtimeMs < 5 * 60 * 1000;
      if (!fs.existsSync(path.join(dir, '.git'))) execFileSync('git', ['clone', '-q', '--depth', '1', 'git@github.com:callmerickk/streamx-logs.git', dir], { env, timeout: 90000 });
      else if (!fresh) execFileSync('git', ['-C', dir, 'pull', '-q', '--ff-only'], { env, timeout: 60000 });
      fs.writeFileSync(stamp, String(Date.now()));
    } catch (e) {
      return reply(`logs repo not reachable yet (the server key must be added as a deploy key on streamx-logs): ${String(e.message).slice(0, 160)}`);
    }
    const files = [];
    const walk = (d) => { for (const e of fs.readdirSync(d, { withFileTypes: true })) { if (e.name === '.git') continue; const p = path.join(d, e.name); if (e.isDirectory()) walk(p); else files.push(p); } };
    walk(dir);
    const rel = (p) => path.relative(dir, p);
    const size = Number(maxChars) || 4000;
    if (digest) { // compact per-app summary, computed on the server (no AI, tiny output)
      const days = Math.min(Number(digest) || 3, 15);
      const cut = new Date(Date.now() - days * 86400000).toISOString().slice(0, 10);
      const groups = new Map();
      for (const f of files) {
        const m = rel(f).match(/^logs\/(\d{4}-\d{2}-\d{2})\/(\w+)\/(acct-\w+)\/(.+)\.txt$/);
        if (!m || m[1] < cut) continue;
        const [, day, app, acct, dev] = m;
        const ver = (dev.match(/(\d+\.\d+\.\d+)$/) || [])[1] || '?';
        const key = `${app} ${ver}`;
        const g = groups.get(key) || { accts: new Set(), lines: 0, kinds: new Map(), last: '' };
        g.accts.add(acct); if (day > g.last) g.last = day;
        for (const line of fs.readFileSync(f, 'utf8').split('\n')) {
          g.lines += 1;
          let k = null;
          const e = line.match(/ERROR\s+(.{0,60})/); if (e) k = 'ERROR ' + e[1].replace(/·.*$/, '').replace(/\d+/g, '#').trim();
          else if (/sign.?in|signed|cookie is not logged|google/i.test(line) && /fail|not|error|isn.?t|denied|cancel/i.test(line)) k = 'SIGN-IN ' + line.replace(/^\S+\s+\S+\s+/, '').replace(/\d+/g, '#').slice(0, 70);
          else if (/link error/i.test(line)) k = 'SYNC link error';
          else if (/exception|crash|failed|timeout/i.test(line)) k = line.replace(/^\S+\s+/, '').replace(/\d+/g, '#').slice(0, 70);
          if (k) g.kinds.set(k, (g.kinds.get(k) || 0) + 1);
        }
        groups.set(key, g);
      }
      const out = [...groups.entries()].sort((a, b) => b[1].last.localeCompare(a[1].last)).map(([key, g]) => {
        const top = [...g.kinds.entries()].sort((a, b) => b[1] - a[1]).slice(0, 6).map(([k, n]) => `  ${n}× ${k}`).join('\n');
        return `${key} · ${g.accts.size} accounts · last ${g.last}\n${top || '  no problems logged'}`;
      });
      return { content: [{ type: 'text', text: (`Logs digest, last ${days} days:\n` + out.join('\n')).slice(0, size) }] };
    }
    if (query) {
      const q = String(query).toLowerCase(); const hits = [];
      for (const f of files) for (const line of fs.readFileSync(f, 'utf8').split('\n')) if (line.toLowerCase().includes(q)) { hits.push(`${rel(f)}: ${line.slice(0, 220)}`); if (hits.length >= 60) break; }
      return { content: [{ type: 'text', text: (hits.join('\n') || 'no matches').slice(0, size) }] };
    }
    if (file) {
      const f = files.find((p) => rel(p) === file) || files.find((p) => rel(p).includes(file));
      if (!f) return reply('no such log file');
      const text = fs.readFileSync(f, 'utf8');
      return { content: [{ type: 'text', text: `${rel(f)} (${text.length} chars, last part):\n${text.slice(-size)}` }] };
    }
    const list = files.map((p) => ({ p, t: fs.statSync(p).mtimeMs })).sort((a, b) => b.t - a.t).slice(0, 60).map((x) => rel(x.p));
    return { content: [{ type: 'text', text: list.join('\n') || 'no log files' }] };
  });

  // --- Commit a file to the hub-release branch from the server (write deploy key). Owner key only. ---
  addTool(server, 'repo_commit', {
    title: 'Commit to hub-release',
    description: 'Use this to push a fix to the Xcoder hub code (branch hub-release of callmerickk/Xstream) when you cannot push yourself, e.g. to restore a file when the hub is broken. path = repo-relative file, content = full new file text. Never for Xstream app code or releases.',
    inputSchema: { path: z.string().min(1).max(200), content: z.string().max(400000), message: z.string().min(3).max(200) },
  }, async ({ path: rel, content, message }) => {
    const clean = String(rel).replace(/^\/+/, '');
    if (clean.includes('..') || /(^|\/)(\.env|data\/|mem\/)|\.(keystore|jks|pem|p12)$/i.test(clean)) return reply('refused: that path is not allowed');
    const { execFileSync } = await import('node:child_process');
    const os = await import('node:os');
    const dir = path.join(ROOT, 'data', 'commit-repo');
    const env = { ...process.env, GIT_SSH_COMMAND: `ssh -i ${os.homedir()}/.ssh/hub_deploy -o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new` };
    const git = (...a) => execFileSync('git', ['-C', dir, ...a], { env, timeout: 90000, encoding: 'utf8' });
    try {
      if (!fs.existsSync(path.join(dir, '.git'))) execFileSync('git', ['clone', '-q', '--depth', '1', '-b', 'hub-release', 'git@github.com:callmerickk/Xstream.git', dir], { env, timeout: 120000 });
      git('fetch', '-q', '--depth', '1', 'origin', 'hub-release'); git('reset', '-q', '--hard', 'origin/hub-release');
      const abs = path.join(dir, clean); fs.mkdirSync(path.dirname(abs), { recursive: true }); fs.writeFileSync(abs, content);
      if (/\.(m?js)$/.test(clean)) execFileSync(process.execPath, ['--check', abs], { timeout: 20000 });
      git('add', '--', clean);
      try { git('diff', '--cached', '--quiet'); return reply('no change'); } catch { /* has changes */ }
      git('-c', 'user.name=Xcoder hub', '-c', 'user.email=hub@xcoder.local', 'commit', '-q', '-m', `${message}\n\nCo-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`);
      git('push', '-q', 'origin', 'HEAD:hub-release');
      const sha = git('rev-parse', '--short', 'HEAD').trim();
      logEvent('info', `repo_commit ${sha}: ${clean} (${message.slice(0, 80)})`);
      return reply(`pushed ${sha}: ${clean}. The server deploys it within ~2 minutes.`);
    } catch (e) {
      return reply(`commit failed: ${String(e.stderr || e.message).slice(0, 200)}`);
    }
  });

  // --- Push a task's staged files to any branch of callmerickk/Xstream (e.g. app code made by workers). ---
  addTool(server, 'staged_to_branch', {
    title: 'Staged files to a branch',
    description: 'Push the files a finished task staged to a branch of callmerickk/Xstream, so app code written by workers lands without copying it through the chat. from = path prefix in the task (e.g. "xstream/"), to = prefix in the repo (e.g. "app/src/main/java/com/example/streamnest/"). Never main.',
    inputSchema: { task_id: z.coerce.number().int().positive(), branch: z.string().min(1).max(60), from: z.string().max(200).optional(), to: z.string().max(200).optional() },
  }, async ({ task_id: taskId, branch, from = '', to = '' }) => {
    if (/^(main|master|hub-release)$/.test(branch) || !/^[\w.\/-]+$/.test(branch)) return reply('refused: pick a work branch, not main/hub-release');
    const { execFileSync } = await import('node:child_process');
    const os = await import('node:os');
    const { STAGING_DIR, readManifest } = await import('./staging.js');
    const items = readManifest(taskId);
    if (!items.length) return reply(`task #${taskId} has no staged files`);
    const dir = path.join(ROOT, 'data', 'branch-repo');
    const env = { ...process.env, GIT_SSH_COMMAND: `ssh -i ${os.homedir()}/.ssh/hub_deploy -o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new` };
    const git = (...a) => execFileSync('git', ['-C', dir, ...a], { env, timeout: 180000, encoding: 'utf8' });
    try {
      fs.rmSync(dir, { recursive: true, force: true });
      execFileSync('git', ['clone', '-q', '--depth', '1', '-b', branch, 'git@github.com:callmerickk/Xstream.git', dir], { env, timeout: 240000 });
      const done = [];
      for (const it of items) {
        const rel = String(it.path || '');
        if (!rel.startsWith(from)) continue;
        const target = to + rel.slice(from.length);
        if (target.includes('..') || /\.(keystore|jks)$|(^|\/)\.env$/.test(target)) continue;
        const abs = path.join(dir, target); fs.mkdirSync(path.dirname(abs), { recursive: true });
        fs.copyFileSync(path.join(STAGING_DIR, String(taskId), rel), abs); done.push(target);
      }
      if (!done.length) return reply('no staged file matched "from"');
      git('add', '--', ...done);
      git('-c', 'user.name=Xcoder hub', '-c', 'user.email=hub@xcoder.local', 'commit', '-q', '-m', `Worker task #${taskId}: ${done.map((d) => d.split('/').pop()).join(', ')}\n\nCo-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`);
      git('push', '-q', 'origin', `HEAD:${branch}`);
      logEvent('info', `staged_to_branch #${taskId} -> ${branch}: ${done.join(', ')}`);
      return reply(`pushed to ${branch}: ${done.join(', ')}`);
    } catch (e) { return reply(`failed: ${String(e.stderr || e.message).slice(0, 220)}`); }
  });

  addTool(server, 'memory_read', {
    title: 'Read chat memory',
    description: 'Private chat memory map (name "debug-<alias>" = last page outline from the browser extension). No name = INDEX.md (one line per topic with part numbers). name = a part like "033" for that part\'s full topic notes. offset/max_chars page through long text.',
    inputSchema: { name: z.string().max(80).optional(), offset: z.coerce.number().int().min(0).optional(), max_chars: z.coerce.number().int().min(200).max(12000).optional() },
  }, async ({ name, offset, max_chars: maxChars }) => {
    const memDir = path.join(ROOT, 'mem');
    let file = path.join(memDir, 'INDEX.md');
    if (name === 'handbook') { // the manager handbook, so new chats need no repo access
      file = path.join(ROOT, 'MANAGER-HANDBOOK.md');
    } else if (name && /^debug-/.test(name)) { // page outline sent by the browser extension
      const f = path.join(memDir, 'debug', `${String(name).slice(6).replace(/[^\w-]/g, '')}.txt`);
      if (!fs.existsSync(f)) return reply('no debug outline for that alias yet');
      file = f;
    } else if (name) {
      const want = String(name).replace(/[^\w.-]/g, '');
      const hit = fs.existsSync(path.join(memDir, 'out')) && fs.readdirSync(path.join(memDir, 'out')).find((f) => f.startsWith(want));
      if (!hit) return reply(`no memory part "${want}"`);
      file = path.join(memDir, 'out', hit);
    }
    if (!fs.existsSync(file)) return reply('memory index not built yet');
    const text = fs.readFileSync(file, 'utf8');
    const start = Number(offset) || 0; const size = Number(maxChars) || 6000;
    const part = text.slice(start, start + size);
    return reply(part + (start + size < text.length ? `\n[more: offset=${start + size} of ${text.length}]` : ''));
  });

  addTool(server, 'memory_search', {
    title: 'Search chat memory',
    description: 'Case-insensitive search across all memory parts. Returns matching lines with their part, max 40.',
    inputSchema: { query: z.string().min(2).max(100) },
  }, async ({ query }) => {
    const dir = path.join(ROOT, 'mem', 'out');
    if (!fs.existsSync(dir)) return reply('memory not built yet');
    const q = String(query).toLowerCase(); const hits = [];
    for (const f of fs.readdirSync(dir).sort()) {
      for (const line of fs.readFileSync(path.join(dir, f), 'utf8').split('\n')) {
        if (line.toLowerCase().includes(q)) { hits.push(`${f.slice(0, 3)}: ${line.trim().slice(0, 200)}`); if (hits.length >= 40) break; }
      }
      if (hits.length >= 40) break;
    }
    return reply(hits.length ? hits.join('\n') : 'no matches');
  });

  addTool(server, 'events', {
    title: 'Events',
    description: 'Recent hub events, one line each (newest last), max 1500 chars.',
    inputSchema: {
      limit: z.coerce.number().int().positive().optional(),
      level: z.enum(['info', 'warn', 'error']).optional(),
    },
  }, async ({ limit, level }) => {
    const count = Math.min(Math.max(Number(limit) || 30, 1), 100);
    const rows = level
      ? all('SELECT * FROM events WHERE level = ? ORDER BY id DESC LIMIT ?', level, count)
      : all('SELECT * FROM events ORDER BY id DESC LIMIT ?', count);
    if (!rows.length) return reply('no events');
    const lines = rows.reverse().map((row) => `${hhmm(row.at)} ${row.level} ${String(row.msg).slice(0, 150)}`);
    return reply(lines.join('\n'));
  });

  addTool(server, 'models_list', {
    title: 'List models',
    description: 'Models as `provider/model · tier · brain · ctx · health · cooldown` lines (max 1500 chars, offset paging).',
    inputSchema: {
      tier: z.string().max(20).optional(),
      healthy: z.union([z.boolean(), z.coerce.number(), z.string()]).optional(),
      offset: z.coerce.number().int().min(0).optional(),
    },
  }, async ({ tier, healthy, offset }) => {
    let rows = listModels();
    if (tier) rows = rows.filter((row) => row.tier === tier);
    if (healthy !== undefined) {
      const want = healthy === true || healthy === '1' || healthy === 1;
      rows = rows.filter((row) => (Number(row.healthy) === 1) === want);
    }
    if (!rows.length) return reply('no models match');

    const start = Math.max(Number(offset) || 0, 0);
    const lines = [];
    let total = 0;
    let index = start;
    for (; index < rows.length; index += 1) {
      const row = rows[index];
      const left = Number(row.cooldown_until || 0) - Date.now();
      const state = Number(row.enabled) === 0
        ? 'off'
        : left > 0 ? `cool ${Math.round(left / 60000)}m` : 'ready';
      const line = `${row.provider}/${row.model} · ${row.tier} · b${row.brain} · ctx ${Number(row.ctx || 0) || 16000} · ${row.healthy ? 'ok' : (Number(row.last_test) ? 'bad' : 'untested')} · ${state}`;
      if (total + line.length + 1 > 1400) break;
      lines.push(line);
      total += line.length + 1;
    }
    if (index < rows.length) lines.push(`[more: offset=${index}]`);
    return reply(lines.join('\n'));
  });

  addTool(server, 'set_model', {
    title: 'Set model',
    description: 'Update one model row: tier, brain (1..100), ctx (tokens) and/or enabled. Router skips disabled models.',
    inputSchema: {
      provider: z.string().min(1).max(60),
      model: z.string().min(1).max(200),
      tier: z.string().max(20).optional(),
      brain: z.coerce.number().int().optional(),
      ctx: z.coerce.number().int().optional(),
      enabled: z.union([z.boolean(), z.coerce.number()]).optional(),
    },
  }, async ({ provider, model, tier, brain, ctx, enabled }) => {
    const updated = setModelByProvider(provider, model, { tier, brain, ctx, enabled });
    if (!updated) return reply(`model not found: ${provider}/${model}`);
    return reply(
      `${updated.provider}/${updated.model} · ${updated.tier} · b${updated.brain} · ctx ${updated.ctx} · ${Number(updated.enabled) === 0 ? 'off' : 'on'}`,
    );
  });

  addTool(server, 'account_toggle', {
    title: 'Enable/disable account',
    description: 'Enable or disable an account by alias. Disabled accounts are never routed to.',
    inputSchema: {
      alias: z.string().min(1).max(40),
      enabled: z.union([z.boolean(), z.coerce.number()]),
    },
  }, async ({ alias, enabled }) => {
    const account = get('SELECT * FROM accounts WHERE alias = ?', String(alias));
    if (!account) return reply(`account not found: ${alias}`);
    const on = enabled === true || Number(enabled) !== 0;
    run('UPDATE accounts SET status = ? WHERE id = ?', on ? 'ready' : 'disabled', account.id);
    logEvent('info', `account ${account.alias} -> ${on ? 'ready' : 'disabled'} (manager)`);
    return reply(`${account.alias} -> ${on ? 'ready' : 'disabled'}`);
  });

  addTool(server, 'account_reset', {
    title: 'Reset account',
    description: 'Put an account back to ready: clears its cooldown and last error.',
    inputSchema: { alias: z.string().min(1).max(40) },
  }, async ({ alias }) => {
    const account = get('SELECT * FROM accounts WHERE alias = ?', String(alias));
    if (!account) return reply(`account not found: ${alias}`);
    run(
      "UPDATE accounts SET status = 'ready', cooldown_until = 0, last_error = NULL, check_count = 0 WHERE id = ?",
      account.id,
    );
    logEvent('info', `account ${account.alias} reset (manager)`);
    return reply(`${account.alias} -> ready (cooldown and last error cleared)`);
  });

  // --- Phase 1E: scale, limits, swarm batches --------------------------------
  addTool(server, 'accounts_bulk_add', {
    title: 'Bulk add accounts',
    description: 'One account per API key (array), random aliases. Duplicate keys (sha256) are skipped. Returns "added N, skipped M".',
    inputSchema: {
      provider: z.string().min(1).max(60),
      keys: z.array(z.string().min(1).max(2000)).min(1).max(500),
      base: z.string().max(500).optional(),
    },
  }, async ({ provider, keys, base }) => {
    const out = bulkAddAccounts({ providerId: provider, keys, base });
    if (out.error) return reply(out.error);
    return reply(`${out.provider}: added ${out.added}, skipped ${out.skipped}`);
  });

  addTool(server, 'set_provider_limit', {
    title: 'Set provider limit pattern',
    description: 'Override how a provider resets: mode daily (at HH:MM), rolling (minutes) or auto (learned). Manual always wins.',
    inputSchema: {
      provider: z.string().min(1).max(60),
      mode: z.enum(['daily', 'rolling', 'auto']),
      at: z.string().max(10).optional(),
      minutes: z.coerce.number().int().positive().optional(),
      tz: z.string().max(60).optional(),
    },
  }, async ({ provider, mode, at, minutes, tz }) => {
    if (mode === 'daily' && !at) return reply('daily needs at: HH:MM');
    if (mode === 'rolling' && !minutes) return reply('rolling needs minutes');
    setProviderLimit({ provider, mode, at, minutes, tz });
    if (mode === 'auto') {
      run("DELETE FROM provider_limits WHERE provider = ? AND source = 'manual'", provider);
    }
    return reply(`${provider}: ${limitLabel(provider)}${mode === 'auto' ? ' (override cleared)' : ''}`);
  });

  addTool(server, 'submit_batch', {
    title: 'Submit a batch',
    description: 'One parent task, items as parallel subtasks (no AI planning), then assemble + verify. Returns batch #N, item count and eta.' + choiceNote,
    inputSchema: {
      title: z.string().min(1).max(200),
      items: z.array(z.object({
        title: z.string().max(120).optional(),
        instructions: z.string().min(1).max(6000),
        files: z.array(z.string().max(300)).max(12).optional(),
        ...choiceFields,
      })).min(1).max(40),
      run_tests: z.boolean().optional(),
    },
  }, async ({ title, items, run_tests: runTests }) => {
    for (const [i, item] of items.entries()) {
      const refused = refuseChoices({ workers: item.workers, reviewers: item.reviewers, label: `item ${i + 1}: `, pairs: pairCoolingSnapshot() });
      if (refused) return reply(refused);
    }
    const created = createBatch(title, items, { run_tests: runTests === true });
    if (!created) return reply('batch needs at least one item with instructions');
    const task = get('SELECT * FROM tasks WHERE id = ?', created.taskId);
    return reply(`batch #${created.taskId} queued · ${items.length} items · eta ~${Number(task?.eta_min || 1)} min`);
  });

  addTool(server, 'batch_status', {
    title: 'Batch status',
    description: 'One line: subtasks done/total, failures, eta remaining.',
    inputSchema: { id: z.coerce.number().int().positive() },
  }, async ({ id }) => {
    const line = batchStatus(id);
    return reply(line || `batch #${id} not found`);
  });

  addTool(server, 'batch_wait_hint', {
    title: 'Batch wait hint',
    description: 'Minutes until the expected finish, so the manager sets exactly one timer.',
    inputSchema: { id: z.coerce.number().int().positive() },
  }, async ({ id }) => {
    const hint = batchWaitHint(id);
    return reply(hint ? hint.text : `batch #${id} not found`);
  });

  // --- Roles: quota + memory passcode --------------------------------------
  addTool(server, 'guest_status', {
    title: 'Key status',
    description: 'Which key this is, guest uses left today and whether memory is unlocked.',
    inputSchema: {},
  }, async () => {
    if (role !== 'guest') return reply('owner key: no limit');
    const until = Number(setting('guest_unlock_until', 0));
    return reply(`guest: ${guestUsedToday()}/${guestLimit()} uses today · memory ${until > Date.now() ? `unlocked till ${hhmm(until)}` : 'locked'}`);
  });

  addTool(server, 'unlock_memory', {
    title: 'Unlock memory',
    description: 'Guest key only: unlock memory_read/memory_search/bank_read for 12 h with the passcode the user gives you.',
    inputSchema: { passcode: z.string().min(1).max(200) },
  }, async ({ passcode }) => {
    if (role !== 'guest') return reply('owner key: memory is always open');
    const want = String(process.env.MEMORY_PASSCODE || '');
    if (!want) return reply('no passcode set on the server');
    let fails = [];
    try { fails = JSON.parse(setting('guest_unlock_fails', '[]')); } catch { fails = []; }
    fails = (Array.isArray(fails) ? fails : []).filter((at) => Number(at) > Date.now() - 3_600_000);
    if (fails.length >= 5) {
      logEvent('warn', 'mcp: guest unlock blocked (5 wrong passcodes)');
      return reply('too many wrong passcodes; try again in an hour');
    }
    if (!safeEq(passcode, want)) {
      fails.push(Date.now());
      setSetting('guest_unlock_fails', JSON.stringify(fails));
      logEvent('warn', 'mcp: wrong guest passcode');
      return reply('wrong passcode');
    }
    const until = Date.now() + UNLOCK_MS;
    setSetting('guest_unlock_until', String(until));
    setSetting('guest_unlock_fails', '[]');
    logEvent('info', 'mcp: guest memory unlocked (12h)');
    return reply(`memory unlocked till ${hhmm(until)} IST`);
  });

  addTool(server, 'lock_memory', {
    title: 'Lock guest memory',
    description: 'Lock memory for guest keys again now.',
    inputSchema: {},
  }, async () => {
    setSetting('guest_unlock_until', '0');
    return reply('guest memory locked');
  });

  // --- Task inbox: owner assigns, free chat accounts take + submit -----------
  const AGENT_KIND = z.enum(['any', 'claude', 'chatgpt', 'lechat', 'gemini']);
  addTool(server, 'assign_task', {
    title: 'Assign inbox task',
    description: 'Put a task in the inbox for a free chat account to do itself. for_agent: any|claude|chatgpt|lechat|gemini.',
    inputSchema: { title: z.string().min(1).max(200), body: z.string().min(1).max(15000), for_agent: AGENT_KIND.optional() },
  }, async ({ title, body, for_agent: forAgent }) => reply(assignTask({ title, body, forAgent })));

  addTool(server, 'take_task', {
    title: 'Take inbox task',
    description: 'Claim the next inbox task. agent = your own name (e.g. claude-free-1); kind = claude|chatgpt|lechat|gemini. Do it yourself, then call submit_result.',
    inputSchema: { agent: z.string().min(1).max(60), kind: AGENT_KIND.optional() },
  }, async ({ agent, kind }) => ({ content: [{ type: 'text', text: takeTask({ agent, kind }) }] }));

  addTool(server, 'submit_result', {
    title: 'Submit inbox result',
    description: 'Hand in the full result of an inbox task you took.',
    inputSchema: {
      id: z.coerce.number().int().positive(),
      agent: z.string().min(1).max(60),
      result: z.string().min(1).max(60000),
      notes: z.string().max(2000).optional(),
    },
  }, async ({ id, agent, result, notes }) => reply(submitResult({ id, agent, result, notes })));

  addTool(server, 'collect_results', {
    title: 'Collect inbox results',
    description: 'Finished inbox results not collected yet (oldest first, up to max_chars); marks them collected.',
    inputSchema: { max_chars: z.coerce.number().int().min(500).max(12000).optional() },
  }, async ({ max_chars: maxChars }) => ({ content: [{ type: 'text', text: collectResults({ maxChars: maxChars || 12000 }) }] }));

  addTool(server, 'inbox_status', {
    title: 'Inbox status',
    description: 'Counts plus the last 15 inbox items.',
    inputSchema: {},
  }, async () => reply(inboxStatus()));

  addTool(server, 'inbox_result', {
    title: 'Inbox result',
    description: 'Read one inbox result in slices.',
    inputSchema: {
      id: z.coerce.number().int().positive(),
      offset: z.coerce.number().int().min(0).optional(),
      max_chars: z.coerce.number().int().min(200).max(12000).optional(),
    },
  }, async ({ id, offset, max_chars: maxChars }) => ({ content: [{ type: 'text', text: inboxResult({ id, offset: offset || 0, maxChars: maxChars || 12000 }) }] }));

  addTool(server, 'cancel_inbox', {
    title: 'Cancel inbox task',
    description: 'Cancel an open or taken inbox task.',
    inputSchema: { id: z.coerce.number().int().positive() },
  }, async ({ id }) => reply(cancelTask({ id })));

  // --- Gateway tools (guest calls count toward the daily limit) -------------
  const spend = () => role !== 'guest' || guestSpend();

  addTool(server, 'web_search', {
    title: 'Web search',
    description: 'Search the web; returns a short summary with numbered sources.',
    inputSchema: { query: z.string().min(2).max(400) },
  }, async ({ query }) => (spend() ? reply(await searchSummary(query)) : reply(LIMIT_TEXT())));

  addTool(server, 'fetch_page', {
    title: 'Fetch page',
    description: 'Fetch a public web page and summarise it (optionally answer a question from it).',
    inputSchema: { url: z.string().url().max(2000), question: z.string().max(500).optional() },
  }, async ({ url, question }) => (spend() ? reply(await pageSummary(url, question || '')) : reply(LIMIT_TEXT())));

  addTool(server, 'make_image', {
    title: 'Make image',
    description: 'Generate an image from a prompt; returns a link hosted on the hub.',
    inputSchema: {
      prompt: z.string().min(3).max(1000),
      width: z.coerce.number().int().min(256).max(1536).optional(),
      height: z.coerce.number().int().min(256).max(1536).optional(),
    },
  }, async ({ prompt, width, height }) => (spend() ? reply(await makeImage({ prompt, width, height })) : reply(LIMIT_TEXT())));

  addTool(server, 'publish_page', {
    title: 'Publish HTML page',
    description: 'Host an HTML page on the hub and return its link (sandboxed, unguessable URL).',
    inputSchema: { title: z.string().min(1).max(200), html: z.string().min(1).max(2_000_000) },
  }, async ({ title, html }) => (spend() ? reply(publishPage({ title, html })) : reply(LIMIT_TEXT())));

  addTool(server, 'list_pages', {
    title: 'List hosted pages',
    description: 'Newest hosted pages and images.',
    inputSchema: {},
  }, async () => reply(listPages(15) || 'no pages yet'));

  addTool(server, 'delete_page', {
    title: 'Delete hosted page',
    description: 'Delete a hosted page or image by its 24-hex id.',
    inputSchema: { id: z.string().min(24).max(24) },
  }, async ({ id }) => reply(deletePage(id)));

  addTool(server, 'run_python', {
    title: 'Run Python',
    description: 'Run Python 3 on the server in a locked-down runner (numpy, pandas, matplotlib, requests). Files written to out/ come back as links.',
    inputSchema: {
      code: z.string().min(1).max(100000),
      timeout_s: z.coerce.number().int().min(1).max(120).optional(),
      stdin: z.string().max(100000).optional(),
      home: z.string().regex(/^[a-z0-9-]{2,30}$/).optional(),
      no_mem_limit: z.preprocess((v) => v === true || v === 'true', z.boolean()).optional(),
    },
  }, async ({ code, timeout_s: timeoutS, stdin, home, no_mem_limit: noMemLimit }) => (spend()
    ? { content: [{ type: 'text', text: await runPython({ code, timeout_s: timeoutS || 60, stdin: stdin || '', home: role === 'owner' ? (home || '') : '', no_mem_limit: role === 'owner' && noMemLimit === true }) }] }
    : reply(LIMIT_TEXT())));

  // --- Other MCP connectors behind Xcoder -----------------------------------
  addTool(server, 'connectors_list', {
    title: 'List connectors',
    description: 'Other MCP connectors reachable through Xcoder.',
    inputSchema: {},
  }, async () => reply(listConnectors(role)));

  addTool(server, 'connector_tools', {
    title: 'Connector tools',
    description: 'Tools of one connector: name, description, args (* = required).',
    inputSchema: { name: z.string().min(2).max(30), refresh: z.boolean().optional() },
  }, async ({ name, refresh }) => ({ content: [{ type: 'text', text: await connectorTools(name, role, { refresh: refresh === true }) }] }));

  addTool(server, 'connector_call', {
    title: 'Call connector tool',
    description: 'Call a tool of another connector: name, tool, args object.',
    inputSchema: { name: z.string().min(2).max(30), tool: z.string().min(1).max(100), args: z.record(z.any()).optional() },
  }, async ({ name, tool, args }) => (spend()
    ? { content: [{ type: 'text', text: await callConnector(name, tool, args || {}, role) }] }
    : reply(LIMIT_TEXT())));

  addTool(server, 'connector_add', {
    title: 'Add connector',
    description: 'Add or update a connector. kind http|sse (target = https URL, secrets = headers) or stdio (target npx|node|uvx|python3, args, secrets = env). guest:true lets guest keys use it.',
    inputSchema: {
      name: z.string().min(2).max(30),
      kind: z.enum(['http', 'sse', 'stdio']),
      target: z.string().min(1).max(500),
      args: z.array(z.string().max(300)).max(20).optional(),
      secrets: z.record(z.string().max(4000)).optional(),
      guest: z.boolean().optional(),
    },
  }, async ({ name, kind, target, args, secrets, guest }) => reply(await addConnector({ name, kind, target, args: args || [], secrets: secrets || {}, guest: guest === true })));

  addTool(server, 'connector_set', {
    title: 'Set connector',
    description: 'Turn a connector on/off or allow/deny guest keys.',
    inputSchema: { name: z.string().min(2).max(30), enabled: z.boolean().optional(), guest: z.boolean().optional() },
  }, async ({ name, enabled, guest }) => reply(await setConnector(name, { enabled, guest })));

  addTool(server, 'connector_remove', {
    title: 'Remove connector',
    description: 'Delete a connector and its stored secrets.',
    inputSchema: { name: z.string().min(2).max(30) },
  }, async ({ name }) => reply(await removeConnector(name)));

  addTool(server, 'add_cli_account', {
    title: 'Add CLI account',
    description: 'Owner: register a command-line worker account (e.g. provider freebuff) whose login lives in the runner. Returns the alias.',
    inputSchema: z.object({ provider: z.enum(['freebuff', 'gemini', 'chatgpt', 'mistral', 'claude']) }),
  }, async ({ provider }) => {
    const alias = randomAlias(provider.slice(0, 2));
    insertAccount({ provider, alias, kind: 'cli', homeDir: '' });
    logEvent('info', `cli account ${alias} added (${provider})`);
    return reply(`added ${alias} (${provider}, cli) · runner home: ${alias.toLowerCase()}`);
  });

  addTool(server, 'job_peek', {
    title: 'Peek at a task\'s jobs',
    description: 'One line per job of a task: stage, provider/alias, model, chosen or backup and why it jumped, status, attempts, last error (max 1300 chars).',
    inputSchema: { task_id: z.coerce.number().int().positive() },
  }, async ({ task_id: taskId }) => {
    const task = get('SELECT * FROM tasks WHERE id = ?', Number(taskId));
    if (!task) return reply(`task #${taskId} not found`);
    const jobs = all('SELECT * FROM jobs WHERE task_id = ? ORDER BY id ASC', task.id);
    if (!jobs.length) return reply(`task #${task.id} has no jobs`);
    const lines = jobs.map((job) => {
      const alias = aliasOf(job.account_id);
      const sub = Number(job.sub || 0) ? `#${job.sub} ` : '';
      const who = `${job.provider || '-'}${alias ? `/${alias}` : ''}`;
      const err = job.error ? ` · ${String(job.error).replace(/\s+/g, ' ').slice(0, 90)}` : '';
      const model = job.model ? ` · ${isDefaultModel(job.provider, job.model) ? 'default model' : String(job.model).split('|').pop()}` : '';
      return `${sub}${job.stage} · ${who}${model}${routeText(job)} · ${job.status} · a${Number(job.attempts || 0)}${err}`;
    });
    return { content: [{ type: 'text', text: `#${task.id} ${task.status} (${task.mode || 'fast'})\n${clip(lines.join('\n'), 1300)}` }] };
  });
}

function roleFor(given) {
  if (safeEq(given, process.env.MCP_TOKEN)) return 'owner';
  if (process.env.MCP_GUEST_TOKEN && safeEq(given, process.env.MCP_GUEST_TOKEN)) return 'guest';
  return null;
}

export function mountMcp(app) {
  app.all('/mcp/:token', async (req, res) => {
    const role = roleFor(req.params.token);
    if (!role) {
      res.status(404).end();
      return;
    }
    if (req.method !== 'POST') {
      res.status(405).json({
        jsonrpc: '2.0',
        error: { code: -32000, message: 'Method not allowed (stateless MCP: POST only)' },
        id: null,
      });
      return;
    }

    const server = new McpServer(
      { name: 'hub', version: '1.2.0' },
      { instructions: role === 'owner' ? OWNER_INSTRUCTIONS : GUEST_INSTRUCTIONS },
    );
    registerTools(server, role);

    const transport = new StreamableHTTPServerTransport({
      sessionIdGenerator: undefined,
      enableJsonResponse: true,
    });

    res.on('close', () => {
      void transport.close().catch(() => {});
      void server.close().catch(() => {});
    });

    try {
      await server.connect(transport);
      await transport.handleRequest(req, res, req.body);
    } catch (err) {
      logEvent('error', `mcp: ${err.message}`);
      if (!res.headersSent) {
        res.status(500).json({ jsonrpc: '2.0', error: { code: -32603, message: 'internal error' }, id: null });
      }
    }
  });
}
