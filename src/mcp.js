// MCP server over Streamable HTTP, stateless, mounted at /mcp/:token.
// Every reply is compact plain text: the MCP client pays per character.

import crypto from 'node:crypto';
import { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js';
import { StreamableHTTPServerTransport } from '@modelcontextprotocol/sdk/server/streamableHttp.js';
import { z } from 'zod';

import { all, get, run, logEvent } from './db.js';
import { createTask, retryTask } from './pipeline.js';
import { listModels, setModelByProvider } from './models.js';
import { listProviders } from './providers/index.js';
import { loadPlaybook, playbookVersion, savePlaybook } from './playbook.js';
import { takePlate } from './plate.js';
import { testAllInBackground } from './testall.js';
import { askOracle } from './router.js';
import { resolveFiles } from './files.js';
import { applyStaged, listStaged, rollbackLast, stagedDiff } from './staging.js';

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
  return `#${task.id} ${task.status}${plan}${parts.length ? ` · ${parts.join(' · ')}` : ''}`;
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
    let coolingTill = '';
    for (const account of rows) {
      const key = buckets[account.status] === undefined ? 'ready' : account.status;
      buckets[key] += 1;
      if (account.status === 'cooling' && account.cooldown_until && !coolingTill) {
        coolingTill = hhmm(account.cooldown_until);
      }
    }
    const bits = [];
    for (const key of ['ready', 'busy', 'needs_check', 'disabled']) {
      if (buckets[key]) bits.push(`${buckets[key]} ${key.replace('_', ' ')}`);
    }
    if (buckets.cooling) bits.push(`${buckets.cooling} cooling${coolingTill ? ` (till ${coolingTill})` : ''}`);
    lines.push(`${provider.id}: ${bits.join(', ')}`);
  }
  return lines.join('\n');
}

function addTool(server, name, config, handler) {
  if (typeof server.registerTool === 'function') {
    return server.registerTool(name, config, handler);
  }
  return server.tool(name, config.description, config.inputSchema, handler);
}

export function registerTools(server) {
  addTool(server, 'submit_task', {
    title: 'Submit task',
    description: 'Queue a task. mode fast (default) = write -> review; full = write -> review -> supervise. plan:true makes the acting manager split it first (subtasks use the same mode). files: up to 12 project-relative paths to send with every stage.',
    inputSchema: {
      title: z.string().min(1).max(200),
      instructions: z.string().min(1).max(20000),
      plan: z.boolean().optional(),
      mode: z.enum(['fast', 'full']).optional(),
      files: z.array(z.string().max(300)).max(12).optional(),
    },
  }, async ({ title, instructions, plan, mode, files }) => {
    const picked = resolveFiles(files);
    const cleanMode = mode === 'full' ? 'full' : 'fast';
    const { taskId } = createTask(title, instructions, plan === true, picked.files.map((file) => file.path), cleanMode);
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
    const tasks = all('SELECT * FROM tasks ORDER BY id DESC LIMIT ?', count);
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

  addTool(server, 'job_peek', {
    title: 'Peek at a task\'s jobs',
    description: 'One line per job of a task: stage, provider/alias, status, attempts, last error (max 1000 chars).',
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
      return `${sub}${job.stage} · ${who} · ${job.status} · a${Number(job.attempts || 0)}${err}`;
    });
    return { content: [{ type: 'text', text: `#${task.id} ${task.status} (${task.mode || 'fast'})\n${clip(lines.join('\n'), 1000)}` }] };
  });
}

function tokenMatches(given) {
  const want = String(process.env.MCP_TOKEN || '');
  const got = String(given || '');
  if (!want || !got) return false;
  const a = Buffer.from(want);
  const b = Buffer.from(got);
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

export function mountMcp(app) {
  app.all('/mcp/:token', async (req, res) => {
    if (!tokenMatches(req.params.token)) {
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

    const server = new McpServer({ name: 'hub', version: '1.1.0' });
    registerTools(server);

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
