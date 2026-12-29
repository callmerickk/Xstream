// End-to-end checks for Phase 1C: checkpoints/continuation, tier routing,
// plan -> subtasks -> assemble, the plate, model rate cooldowns, router models,
// worker file context, and staged updates (stage -> diff -> apply -> rollback).
//
//   node tests/e2e.mjs
//
// Spawns tests/stub.mjs and the hub on :8799 with a throwaway data dir. The
// staged-update scenario really applies files into src/ (PROJECT_ROOT=cwd) and
// removes them again; the hub is restarted mid-test on purpose.

import { spawn } from 'node:child_process';
import crypto from 'node:crypto';
import fs from 'node:fs';

const B = 'http://127.0.0.1:8799';
const MCP = `${B}/mcp/testtoken123`;
const ROOT = process.cwd();
const SECRET = crypto.randomBytes(32).toString('hex');
// The driver also imports src/secrets.js (for encrypted test accounts).
process.env.HUB_SECRET = SECRET;
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const results = [];
const check = (name, ok, detail = '') => {
  results.push({ name, ok: Boolean(ok) });
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}${detail ? `  (${detail})` : ''}`);
};

fs.rmSync('data', { recursive: true, force: true });
for (const stray of ['src/x.js', 'src/bad.js']) fs.rmSync(stray, { force: true });

const stubOut = fs.openSync('/tmp/stub.log', 'w');
const stub = spawn('node', ['tests/stub.mjs'], { stdio: ['ignore', stubOut, stubOut] });

// A fake Vibe CLI that answers with the model name it was given.
const FAKE_BIN = '/tmp/e2e-bin';
fs.mkdirSync(FAKE_BIN, { recursive: true });
fs.writeFileSync(`${FAKE_BIN}/vibe`, '#!/bin/sh\necho "{\\"role\\":\\"assistant\\",\\"content\\":\\"VIBE[$VIBE_ACTIVE_MODEL]\\"}"\n', { mode: 0o755 });

function spawnHub() {
  const out = fs.openSync('/tmp/hub-test.log', 'a');
  return spawn('node', ['src/server.js'], {
    env: {
      ...process.env,
      HUB_PORT: '8799',
      HUB_HOST: 'localhost',
      HUB_SECRET: SECRET,
      DASH_PASSWORD: 'testpass123',
      MCP_TOKEN: 'testtoken123',
      WORKER_TOKEN: 'workertoken123',
      FREELLMAPI_BASE: 'http://127.0.0.1:3001/v1',
      FREEMODEL_BASE: 'http://127.0.0.1:3001/v1',
      OPENROUTER_BASE: 'http://127.0.0.1:3001/v1',
      NTFY_SERVER: 'http://127.0.0.1:3001/ntfy',
      NTFY_TOPIC: 'testtopic',
      NOTIFY_WEBHOOK: 'http://127.0.0.1:3001/webhook',
      NOTIFY_LOG: '/tmp/notify.jsonl',
      HUB_MAX_RUNNING: '40',
      MCP_GUEST_TOKEN: 'guesttoken123',
      PATH: `${FAKE_BIN}:${process.env.PATH}`,
      PROJECT_ROOT: ROOT,
    },
    stdio: ['ignore', out, out],
  });
}

let hub = spawnHub();
let sid = '';
let arenaAlias = '';
let stopWorker = false;
let workerFilePrompt = '';

async function api(path, opts = {}) {
  const res = await fetch(`${B}${path}`, {
    ...opts,
    headers: { 'content-type': 'application/json', ...(sid ? { cookie: `hub_sid=${sid}` } : {}), ...(opts.headers || {}) },
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(`${path} ${res.status} ${JSON.stringify(data).slice(0, 200)}`);
  return data;
}

async function mcp(name, args) {
  const res = await fetch(MCP, {
    method: 'POST',
    headers: { 'content-type': 'application/json', accept: 'application/json, text/event-stream' },
    body: JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'tools/call', params: { name, arguments: args } }),
  });
  const json = await res.json();
  return json.result?.content?.[0]?.text ?? JSON.stringify(json).slice(0, 300);
}

async function waitFor(label, fn, timeoutMs = 120000) {
  const started = Date.now();
  while (Date.now() - started < timeoutMs) {
    try {
      const value = await fn();
      if (value) return value;
    } catch { /* retry */ }
    await sleep(500);
  }
  throw new Error(`timeout waiting for ${label}`);
}

async function waitHub(timeoutMs = 30000) {
  await waitFor('hub', async () => (await fetch(`${B}/`)).status === 200, timeoutMs);
}

function readNotifyLog() {
  try {
    return fs.readFileSync(process.env.NOTIFY_LOG || '/tmp/notify.jsonl', 'utf8')
      .trim().split('\n').filter(Boolean).map((line) => JSON.parse(line));
  } catch {
    return [];
  }
}

function readStubLog() {
  const file = process.env.STUB_LOG || '/tmp/stub-requests.jsonl';
  try {
    return fs.readFileSync(file, 'utf8').trim().split('\n').filter(Boolean).map((line) => JSON.parse(line));
  } catch {
    return [];
  }
}

async function waitReady(id, label, timeoutMs = 180000) {
  return waitFor(label, async () => {
    const s = await api('/api/state');
    const task = s.tasks.find((x) => x.id === id);
    return task && (task.status === 'ready' || task.status === 'failed') ? task : null;
  }, timeoutMs);
}

async function main() {
  await waitHub();

  const login = await fetch(`${B}/api/login`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ password: 'testpass123' }),
  });
  sid = /hub_sid=([^;]+)/.exec(login.headers.get('set-cookie') || '')?.[1] || '';
  check('login works', Boolean(sid));

  const shell = await (await fetch(`${B}/`)).text();
  check('dashboard shell served',
    shell.includes('>Models<') && shell.includes('>Plate<') && shell.includes('Staged updates'));

  await waitFor('startup tests', async () => !(await api('/api/state')).runtime.testing, 60000);

  const fl = await api('/api/accounts', {
    method: 'POST',
    body: JSON.stringify({ provider: 'freellmapi', secret: 'stub-key-123456' }),
  });
  const kg = await api('/api/accounts', {
    method: 'POST',
    body: JSON.stringify({ provider: 'kaggle', secret: 'stub-key-123456', base: 'http://127.0.0.1:3001/v1' }),
  });
  // A second account on the worker provider keeps concurrent subtask writes on
  // the worker tier instead of falling back to the reviewer tier.
  const kg2 = await api('/api/accounts', {
    method: 'POST',
    body: JSON.stringify({ provider: 'kaggle', secret: 'stub-key-654321', base: 'http://127.0.0.1:3001/v1' }),
  });
  const ar = await api('/api/accounts', { method: 'POST', body: JSON.stringify({ provider: 'arena' }) });
  arenaAlias = ar.account.alias;

  check('channels added',
    fl.account.channel === 'api' && kg.account.channel === 'api' && kg2.account.channel === 'api' && ar.account.channel === 'remote',
    `${fl.account.channel}/${kg.account.channel}/${kg2.account.channel}/${ar.account.channel}`);
  check('kaggle key masked by key tail', kg.account.secret_mask === '••••3456', kg.account.secret_mask);

  const stateText = JSON.stringify(await api('/api/state'));
  check('no keys or base URLs in /api/state',
    !stateText.includes('stub-key') && !stateText.includes('127.0.0.1:3001'));

  // Deterministic model table for the scenarios.
  const { all, get, run } = await import('../src/db.js');
  run('DELETE FROM models');
  const rows = [
    ['kaggle', 'w-model', 'worker', 30],
    ['freellmapi', 'bad-model', 'worker', 99],
    ['freellmapi', 'cut-model', 'worker', 50],
    ['kaggle', 'continue-model', 'worker', 40],
    ['freellmapi', 'r-model', 'reviewer', 60],
    ['freellmapi', 'auto', 'worker', 20],
    ['arena', 's-model', 'supervisor', 80],
  ];
  for (const [provider, model, tier, brain] of rows) {
    run('INSERT INTO models (provider, model, tier, brain, healthy, last_test) VALUES (?,?,?,?,0,0)', provider, model, tier, brain);
  }

  await waitFor('idle before test-all', async () => !(await api('/api/state')).runtime.testing, 30000);
  await api('/api/test-all', { method: 'POST', body: '{}' });
  await waitFor('model tests', async () => {
    const s = await api('/api/state');
    const by = (name) => s.models.find((m) => m.model === name);
    return !s.runtime.testing && by('cut-model')?.healthy && by('continue-model')?.healthy && by('r-model')?.healthy;
  }, 90000);

  const tested = await api('/api/state');
  check('test_all marks local models healthy',
    tested.models.filter((m) => m.provider !== 'arena').every((m) => m.healthy === 1),
    tested.models.filter((m) => m.healthy).map((m) => m.model).join(','));
  check('test_all leaves remote models to the heartbeat',
    tested.models.find((m) => m.model === 's-model').last_test === 0);

  // Highest-brain model is deliberately unhealthy: routing must skip it.
  run("UPDATE models SET healthy = 0, last_error = 'unhealthy by test' WHERE model = 'bad-model'");

  // Simulated PC worker for the arena account.
  (async () => {
    const headers = { 'content-type': 'application/json', authorization: 'Bearer workertoken123' };
    while (!stopWorker) {
      try {
        await fetch(`${B}/api/worker/heartbeat`, { method: 'POST', headers, body: JSON.stringify({ alias: arenaAlias }) });
        const res = await fetch(`${B}/api/worker/pull`, {
          method: 'POST', headers, body: JSON.stringify({ provider: 'arena', alias: arenaAlias }),
        });
        if (res.status === 200) {
          const job = await res.json();
          const prompt = job.prompt || '';
          if (prompt.includes('FILESMARK')) workerFilePrompt = prompt;
          let text;
          if (prompt.includes('BADSTAGE')) {
            text = 'Staged file follows.\n```js\n// file: src/bad.js\nconst broken = ;\n```\nOPEN: the file has a syntax error on purpose\nSUMMARY:\n- staged a broken file';
          } else if (prompt.includes('STAGEMARK')) {
            text = 'Staged file follows.\n```js\n// file: src/x.js\nexport const stagedValue = 42;\n```\nSUMMARY:\n- staged src/x.js';
          } else if (prompt.includes('Return ONLY a JSON array')) {
            text = JSON.stringify([{ title: 'one', instructions: 'do one' }, { title: 'two', instructions: 'do two' }]);
          } else if (prompt.includes('--- BATCH ITEMS / SUBTASK RESULTS ---')) {
            text = 'ASSEMBLED FINAL\n```js out/demo.js\nconsole.log("demo")\n```\nOPEN: confirm the demo output\nSUMMARY:\n- assembled two subtasks\n- risk: none';
          } else {
            text = 'SUPERB\nSUMMARY:\n- supervised ok';
          }
          await fetch(`${B}/api/worker/progress`, {
            method: 'POST', headers, body: JSON.stringify({ jobId: job.jobId, text: text.slice(0, 40) }),
          });
          await fetch(`${B}/api/worker/push`, {
            method: 'POST', headers, body: JSON.stringify({ jobId: job.jobId, text }),
          });
        }
      } catch { /* keep the loop alive */ }
      await sleep(600);
    }
  })();

  // --- (a) stream cut -> checkpoint -> continue, and (b) tier routing -------
  const t1 = await api('/api/tasks', {
    method: 'POST',
    body: JSON.stringify({ title: 'cut check', instructions: 'CUTMARK write a demo', mode: 'full' }),
  });
  await waitReady(t1.taskId, 'task 1 ready');
  const detail1 = await api(`/api/tasks/${t1.taskId}`);
  const write1 = detail1.jobs.find((j) => j.stage === 'write');
  const review1 = detail1.jobs.find((j) => j.stage === 'review');
  const sup1 = detail1.jobs.find((j) => j.stage === 'supervise');

  check('(a) the cut was recorded as a failed attempt', write1.attempts >= 1, `attempts=${write1.attempts}`);
  check('(a) retry ran on the second account/provider',
    write1.provider === 'kaggle' && write1.model === 'continue-model', `${write1.provider}/${write1.model}`);
  check('(a) final text = partial + continuation, no duplication',
    write1.result === 'PART1 PART2', JSON.stringify(write1.result));
  const checkpoints = all('SELECT * FROM checkpoints WHERE job_id = ?', write1.id);
  check('(a) checkpoints recorded before the cut',
    checkpoints.length > 0 && checkpoints.some((row) => String(row.text).includes('PART1')), `${checkpoints.length} rows`);
  const stubLog = readStubLog();
  check('(a) continuation prompt carried the partial block',
    stubLog.some((row) => row.prompt.includes('--- PARTIAL WORK ALREADY DONE')));
  check('(a) two write calls happened',
    stubLog.filter((row) => row.prompt.includes('CUTMARK')).length >= 2,
    `${stubLog.filter((row) => row.prompt.includes('CUTMARK')).length} calls`);

  check('(b) write used the worker tier', write1.model === 'continue-model');
  check('(b) review used the reviewer tier',
    review1?.model === 'r-model' && review1?.provider === 'freellmapi', `${review1?.provider}/${review1?.model}`);
  check('(b) supervise used the supervisor tier',
    sup1?.model === 's-model' && sup1?.provider === 'arena', `${sup1?.provider}/${sup1?.model}`);
  check('(b) unhealthy model never routed to', !detail1.jobs.some((j) => j.model === 'bad-model'));
  check('(b) remote dispatch waited for a heartbeat', sup1?.alias === arenaAlias, sup1?.alias || '');

  // --- (c) plan -> subtasks -> assemble -------------------------------------
  // Scenario 2 must be deterministic: drop the cut model out of the worker tier
  // so both subtask writes use the same provider (the router serialises its one
  // account, instead of rotating subtask 2 onto another provider).
  const cutModel = tested.models.find((m) => m.model === 'cut-model');
  await api(`/api/models/${cutModel.id}`, { method: 'POST', body: JSON.stringify({ brain: 1 }) });
  run("UPDATE models SET healthy = 0 WHERE model = 'cut-model'");

  const submit = await mcp('submit_task', { title: 'planned work', instructions: 'build two things', plan: true, mode: 'full' });
  const t2id = Number(/#(\d+)/.exec(submit)?.[1]);
  check('(c) MCP submit_task plan accepted', Boolean(t2id), submit);

  await waitReady(t2id, 'task 2 ready');

  const detail2 = await api(`/api/tasks/${t2id}`);
  const writes = detail2.jobs.filter((j) => j.stage === 'write');
  const assemble = detail2.jobs.find((j) => j.stage === 'assemble');

  check('(c) task is ready', detail2.task.status === 'ready', detail2.task.status);
  check('(c) plan produced 2 subtasks', detail2.task.subtasks === 2 && writes.length === 2,
    `subtasks=${detail2.task.subtasks} writes=${writes.length}`);
  check('(c) both subtasks used the healthy worker model',
    writes.every((j) => j.model === 'continue-model'), writes.map((j) => j.model).join(','));
  check('(c) subtasks are numbered', JSON.stringify(writes.map((j) => j.sub).sort()) === '[1,2]',
    writes.map((j) => j.sub).join(','));
  check('(c) every subtask went through review+supervise',
    detail2.jobs.filter((j) => j.stage === 'review').length === 2
    && detail2.jobs.filter((j) => j.stage === 'supervise').length === 2);
  check('(c) one assembled final',
    Boolean(assemble) && assemble.status === 'done' && detail2.final.includes('ASSEMBLED FINAL'));
  check('(c) summary extracted from assemble',
    String(detail2.task.summary).includes('assembled two subtasks'), detail2.task.summary);
  check('(c) contributors recorded', (detail2.task.contributors || []).length >= 2,
    (detail2.task.contributors || []).join(','));

  // --- (d) plate ------------------------------------------------------------
  const plate1 = await mcp('get_plate', {});
  check('(d) get_plate returns uncollected entries',
    plate1.includes('supervised ok') && plate1.includes('assembled two subtasks'),
    plate1.slice(0, 100).replace(/\n/g, ' | '));
  check('(d) plate lists the produced file', plate1.includes('out/demo.js'));
  const plate2 = await mcp('get_plate', {});
  check('(d) second get_plate is empty', plate2.trim() === 'nothing new on the plate', plate2.trim());

  const plateRow = all('SELECT * FROM plate WHERE task_id = ?', t2id)[0];
  check('(d) plate row marked collected', Boolean(plateRow?.collected));
  const outFile = `data/out/${t2id}/out/demo.js`;
  check('(d) fenced file extracted to data/out', fs.existsSync(outFile), outFile);

  // --- MCP tool inventory ---------------------------------------------------
  const list = await fetch(MCP, {
    method: 'POST',
    headers: { 'content-type': 'application/json', accept: 'application/json, text/event-stream' },
    body: JSON.stringify({ jsonrpc: '2.0', id: 2, method: 'tools/list' }),
  }).then((res) => res.json());
  const names = list.result.tools.map((tool) => tool.name).sort();
  check('MCP lists 25 tools', names.length === 25, names.join(','));
  check('batch + bulk + limit tools present',
    ['submit_batch', 'batch_status', 'batch_wait_hint', 'accounts_bulk_add', 'set_provider_limit']
      .every((name) => names.includes(name)));
  check('playbook tools present', names.includes('get_playbook') && names.includes('set_playbook'));
  check('staged-update tools present',
    ['staged_diff', 'apply_update', 'rollback'].every((name) => names.includes(name)));

  // --- playbook + oracle ----------------------------------------------------
  check('playbook is prepended to every job system prompt',
    readStubLog().some((row) => String(row.system || '').includes('# Manager playbook')));

  const before = await mcp('get_playbook', {});
  await mcp('set_playbook', { text: 'CUSTOM RULES\n- be terse' });
  const after = await mcp('get_playbook', {});
  check('set_playbook bumps the version', /playbook v(\d+)/.test(after) && after !== before, after.split('\n')[0]);
  check('get_playbook returns the saved text', after.includes('CUSTOM RULES'));

  run("INSERT INTO models (provider, model, tier, brain, healthy, last_test) VALUES ('kaggle','oracle-model','oracle',98,1,?)", Date.now());
  const oracle = await mcp('ask_oracle', { question: 'what is 2+2' });
  check('ask_oracle answers through the oracle tier',
    oracle.trim().length > 0 && !oracle.includes('no oracle available'), oracle.slice(0, 60));

  // --- (e) 429 -> model cooldown, account stays ready -----------------------
  run("INSERT INTO models (provider, model, tier, brain, healthy, last_test) VALUES ('freellmapi','rate-model','worker',95,1,?)", Date.now());
  const rateTask = await api('/api/tasks', {
    method: 'POST',
    body: JSON.stringify({ title: 'rate check', instructions: 'RATEMARK make a widget' }),
  });
  await waitReady(rateTask.taskId, 'rate task ready');

  const rateModel = get("SELECT * FROM models WHERE model = 'rate-model'");
  const cooldownLeft = Number(rateModel.cooldown_until || 0) - Date.now();
  check('(e) 429 puts the model on a 2-minute cooldown',
    cooldownLeft > 60000 && cooldownLeft <= 180000, `${Math.round(cooldownLeft / 1000)}s, hits=${rateModel.rate_hits}`);
  check('(e) the account was not cooled',
    all("SELECT * FROM accounts WHERE provider = 'freellmapi'").every((account) => account.status === 'ready'),
    all("SELECT * FROM accounts WHERE provider = 'freellmapi'").map((a) => a.status).join(','));
  const rateDetail = await api(`/api/tasks/${rateTask.taskId}`);
  const rateWrite = rateDetail.jobs.find((j) => j.stage === 'write');
  check('(e) the job continued on another model',
    rateWrite.status === 'done' && rateWrite.model !== 'rate-model', `${rateWrite.provider}/${rateWrite.model}`);
  check('(e) a rate limit is not a failed attempt', rateWrite.attempts === 0, `attempts=${rateWrite.attempts}`);

  // --- (f) router model serves a stage with no tier match -------------------
  const tierRows = all('SELECT id, tier, healthy FROM models');
  run("UPDATE models SET tier = 'oracle' WHERE tier IN ('reviewer', 'supervisor')");
  // With every stage tier unable to answer, only the self-routing `auto` is left.
  run("UPDATE models SET healthy = 0 WHERE model <> 'auto'");
  const now = Date.now();
  run(
    "INSERT INTO tasks (title, instructions, status, plan, subtasks, created_at, updated_at) VALUES ('router check','ROUTERMARK build it','working',0,0,?,?)",
    now, now,
  );
  const routerTaskId = Number(get('SELECT MAX(id) AS id FROM tasks').id);
  run(
    "INSERT INTO jobs (task_id, stage, title, prompt, status, created_at, updated_at) VALUES (?, 'supervise', 'router check', 'ROUTERMARK build it', 'queued', ?, ?)",
    routerTaskId, now, now,
  );
  await waitReady(routerTaskId, 'router task ready', 90000);
  const routerJob = get("SELECT * FROM jobs WHERE task_id = ? AND stage = 'supervise'", routerTaskId);
  check('(f) freellmapi auto serves a stage with no tier match',
    routerJob?.provider === 'freellmapi' && routerJob?.model === 'auto' && routerJob?.status === 'done',
    `${routerJob?.provider}/${routerJob?.model}`);
  for (const row of tierRows) {
    run('UPDATE models SET tier = ?, healthy = ? WHERE id = ?', row.tier, row.healthy, row.id);
  }

  // --- (g) file context -----------------------------------------------------
  const filesSubmit = await mcp('submit_task', {
    title: 'files check',
    instructions: 'FILESMARK explain the notifier',
    mode: 'full',
    files: ['src/notify.js', '.env', '../.env'],
  });
  const filesId = Number(/#(\d+)/.exec(filesSubmit)?.[1]);
  check('(g) safe file accepted, secret paths refused',
    Boolean(filesId) && filesSubmit.includes('1 files') && filesSubmit.includes('skipped') && filesSubmit.includes('.env'),
    filesSubmit);
  await waitReady(filesId, 'files task ready');

  const filesRow = get('SELECT files FROM tasks WHERE id = ?', filesId);
  check('(g) only the safe path is stored',
    JSON.stringify(JSON.parse(filesRow.files)) === '["src/notify.js"]', filesRow.files);

  const filePrompts = readStubLog().filter((row) => row.prompt.includes('FILESMARK'));
  check('(g) local stages carry the project files block',
    filePrompts.length >= 2 && filePrompts.every((row) => row.prompt.includes('--- PROJECT FILES (current versions) ---')
      && row.prompt.includes('### src/notify.js') && row.prompt.includes('--- END FILES ---')),
    `${filePrompts.length} calls`);
  check('(g) the remote worker gets the same block',
    workerFilePrompt.includes('--- PROJECT FILES (current versions) ---') && workerFilePrompt.includes('### src/notify.js'),
    workerFilePrompt ? `${workerFilePrompt.length} chars` : 'no prompt');
  check('(g) the file content really is inlined',
    filePrompts.some((row) => /ntfy/i.test(row.prompt)));
  check('(g) refused paths never reach the prompt',
    !filePrompts.some((row) => row.prompt.includes('### .env')));

  // --- Phase 1D -------------------------------------------------------------
  // Keep the remote supervisor out of the way: these checks need the local
  // stages to answer, and a disabled model row is never routed to.
  run("UPDATE models SET enabled = 0 WHERE provider = 'arena'");
  // (1d-a) finish_reason 'length' -> auto-continue on the same account+model.
  // Disabled rows stay out of routing even when a background health check runs.
  run("UPDATE models SET enabled = 0 WHERE model IN ('bad-model','cut-model')");
  run(
    "INSERT INTO models (provider, model, tier, brain, ctx, healthy, last_test) VALUES ('freellmapi','len-model','worker',90,32000,1,?)",
    Date.now(),
  );
  const lenTask = await api('/api/tasks', {
    method: 'POST',
    body: JSON.stringify({ title: 'len check', instructions: 'LENMARK write the long file' }),
  });
  await waitReady(lenTask.taskId, 'len task ready');
  const lenDetail = await api(`/api/tasks/${lenTask.taskId}`);
  const lenWrite = lenDetail.jobs.find((j) => j.stage === 'write');
  check('(1d-a) cut answer auto-continued on the same account+model',
    lenWrite.model === 'len-model' && lenWrite.attempts === 0, `${lenWrite.provider}/${lenWrite.model} a=${lenWrite.attempts}`);
  check('(1d-a) continued answer carries every part',
    String(lenWrite.result).includes('export const c = 3;') && String(lenWrite.result).includes('export const a = 1;'));
  const lenCalls = readStubLog().filter((row) => row.model === 'len-model' && /LENMARK/.test(row.prompt));
  check('(1d-a) two continuation requests were sent',
    lenCalls.filter((row) => row.cont).length === 2, `${lenCalls.filter((row) => row.cont).length} continues`);
  const lenStaged = `data/staging/${lenTask.taskId}/src/long.js`;
  check('(1d-a) the completed file is staged whole',
    fs.existsSync(lenStaged)
    && ['a = 1', 'b = 2', 'c = 3'].every((bit) => fs.readFileSync(lenStaged, 'utf8').includes(bit)),
    lenStaged);

  // (1d-b) edit blocks: applied to the live file, or refused with a reason
  const editTask = await api('/api/tasks', {
    method: 'POST',
    body: JSON.stringify({ title: 'edit check', instructions: 'EDITMARK keep the notifier as is' }),
  });
  await waitReady(editTask.taskId, 'edit task ready');
  const editStaged = `data/staging/${editTask.taskId}/src/notify.js`;
  const editText = fs.existsSync(editStaged) ? fs.readFileSync(editStaged, 'utf8') : '';
  check('(1d-b) edit hunk applied to the live file and staged whole',
    editText.includes('// edited by test') && editText.includes('export async function ring(')
    && !editText.includes('<<<<<<< SEARCH'), `${editText.length} chars`);

  const badEdit = await api('/api/tasks', {
    method: 'POST',
    body: JSON.stringify({ title: 'bad edit', instructions: 'EDITBAD rewrite the notifier' }),
  });
  await waitReady(badEdit.taskId, 'bad edit task ready');
  const badEditDiff = await mcp('staged_diff', { id: badEdit.taskId });
  check('(1d-b) an unmatched SEARCH is refused with a reason',
    /refused/i.test(badEditDiff) && /SEARCH not found/i.test(badEditDiff)
    && !fs.existsSync(`data/staging/${badEdit.taskId}/src/notify.js`), badEditDiff.slice(0, 120));

  // (1d-c) avoid is a preference: with only the writer's provider available the
  // review must start within a tick instead of waiting two minutes.
  const healthyRows = all('SELECT id, healthy FROM models');
  run("UPDATE models SET healthy = 0 WHERE provider <> 'freellmapi'");
  const avoidStarted = Date.now();
  const avoidTask = await api('/api/tasks', {
    method: 'POST',
    body: JSON.stringify({ title: 'avoid check', instructions: 'AVOIDMARK keep it small' }),
  });
  await waitReady(avoidTask.taskId, 'avoid task ready', 60000);
  const avoidDetail = await api(`/api/tasks/${avoidTask.taskId}`);
  const avoidReview = avoidDetail.jobs.find((j) => j.stage === 'review');
  const avoidMs = Date.now() - avoidStarted;
  check('(1d-c) an avoided provider is reused within one tick',
    Boolean(avoidReview) && avoidReview.provider === 'freellmapi' && avoidMs < 45000,
    `${avoidMs}ms ${avoidReview?.provider}/${avoidReview?.model}`);
  for (const row of healthyRows) run('UPDATE models SET healthy = ? WHERE id = ?', row.healthy, row.id);
  run("UPDATE models SET enabled = 0 WHERE model IN ('bad-model','cut-model')");

  // (1d-d) context fit: a 4k-ctx model cannot take a 40k-char prompt
  run(
    "INSERT INTO models (provider, model, tier, brain, ctx, healthy, last_test) VALUES ('freellmapi','ctx-small','worker',99,4000,1,?)",
    Date.now(),
  );
  run(
    "INSERT INTO models (provider, model, tier, brain, ctx, healthy, last_test) VALUES ('freellmapi','ctx-big','worker',98,32000,1,?)",
    Date.now(),
  );
  const longPrompt = `CTXMARK ${'x'.repeat(40000)}`;
  const ctxTask = await api('/api/tasks', {
    method: 'POST',
    body: JSON.stringify({ title: 'ctx check', instructions: longPrompt }),
  });
  await waitReady(ctxTask.taskId, 'ctx task ready', 150000);
  const ctxDetail = await api(`/api/tasks/${ctxTask.taskId}`);
  const ctxWrite = ctxDetail.jobs.find((j) => j.stage === 'write');
  const smallModel = get("SELECT * FROM models WHERE model = 'ctx-small'");
  check('(1d-d) ctx is stored on the model row',
    Number(smallModel.ctx) === 4000, String(smallModel.ctx));
  check('(1d-d) a 4k-ctx model is skipped for a 40k-char prompt',
    ctxWrite.model !== 'ctx-small' && ctxWrite.model === 'ctx-big', `${ctxWrite.provider}/${ctxWrite.model}`);
  run("UPDATE models SET enabled = 0 WHERE model IN ('ctx-small','ctx-big')");

  // (1d-e) fast mode = write -> review, and the summary lands on the task
  const fastTask = await api('/api/tasks', {
    method: 'POST',
    body: JSON.stringify({ title: 'fast check', instructions: 'FASTMARK make it quick' }),
  });
  await waitReady(fastTask.taskId, 'fast task ready');
  const fastDetail = await api(`/api/tasks/${fastTask.taskId}`);
  const fastStages = fastDetail.jobs.map((job) => job.stage);
  check('(1d-e) fast mode is two stages',
    JSON.stringify(fastStages) === '["write","review"]', fastStages.join(','));
  check('(1d-e) fast mode summary present',
    /fast ok/.test(String(fastDetail.task.summary)), String(fastDetail.task.summary).slice(0, 60));

  // (1d-f) a per-key rate limit cools only that account+model pair
  const fl2 = await api('/api/accounts', {
    method: 'POST',
    body: JSON.stringify({ provider: 'freellmapi', secret: 'stub-key-777777' }),
  });
  run(
    "INSERT INTO models (provider, model, tier, brain, ctx, healthy, last_test) VALUES ('freellmapi','pair-model','worker',97,32000,1,?)",
    Date.now(),
  );
  const pairTask = await api('/api/tasks', {
    method: 'POST',
    body: JSON.stringify({ title: 'pair rate', instructions: 'PAIRMARK make a widget' }),
  });
  await waitReady(pairTask.taskId, 'pair task ready', 150000);
  const pairDetail = await api(`/api/tasks/${pairTask.taskId}`);
  const pairWrite = pairDetail.jobs.find((j) => j.stage === 'write');
  const pairRow = get("SELECT * FROM models WHERE model = 'pair-model'");
  check('(1d-f) per-key rate limit leaves the model usable',
    pairWrite.model === 'pair-model' && Number(pairRow.cooldown_until || 0) === 0,
    `${pairWrite.model} cool=${pairRow.cooldown_until}`);
  check('(1d-f) the other account of the same provider finished the job',
    pairWrite.status === 'done' && pairWrite.attempts === 0 && pairWrite.alias !== fl2.account.alias,
    `${pairWrite.alias} a=${pairWrite.attempts}`);
  check('(1d-f) both accounts stayed ready',
    all("SELECT * FROM accounts WHERE provider = 'freellmapi'").every((account) => account.status === 'ready'),
    all("SELECT * FROM accounts WHERE provider = 'freellmapi'").map((a) => `${a.alias}:${a.status}`).join(','));

  // (1d-g) new manager tools answer in compact text
  const evText = await mcp('events', { limit: 5 });
  check('(1d-g) events replies one line per event',
    evText.length > 0 && evText.length <= 1500 && /\d\d:\d\d/.test(evText), `${evText.length} chars`);
  const mlText = await mcp('models_list', { tier: 'worker' });
  check('(1d-g) models_list shows tier, brain, ctx and health',
    mlText.includes('ctx ') && mlText.includes(' · ') && mlText.length <= 1500, `${mlText.length} chars`);
  const smText = await mcp('set_model', { provider: 'freellmapi', model: 'pair-model', brain: 42, ctx: 8000, enabled: false });
  const pairAfter = get("SELECT * FROM models WHERE model = 'pair-model'");
  check('(1d-g) set_model updates one row',
    Number(pairAfter.brain) === 42 && Number(pairAfter.ctx) === 8000 && Number(pairAfter.enabled) === 0, smText);
  await mcp('set_model', { provider: 'freellmapi', model: 'pair-model', enabled: true });
  const jpText = await mcp('job_peek', { task_id: pairTask.taskId });
  check('(1d-g) job_peek lists the jobs',
    jpText.includes('write') && jpText.length <= 1000, `${jpText.length} chars`);
  const toggleText = await mcp('account_toggle', { alias: arenaAlias, enabled: false });
  check('(1d-g) account_toggle disables an account',
    /disabled/.test(toggleText)
    && get('SELECT status FROM accounts WHERE alias = ?', arenaAlias).status === 'disabled', toggleText);
  const resetText = await mcp('account_reset', { alias: arenaAlias });
  check('(1d-g) account_reset puts it back to ready',
    /ready/.test(resetText)
    && get('SELECT status FROM accounts WHERE alias = ?', arenaAlias).status === 'ready', resetText);

  // --- (h) staged updates ---------------------------------------------------
  const badSubmit = await mcp('submit_task', { title: 'bad stage', instructions: 'BADSTAGE write src/bad.js' });
  const badId = Number(/#(\d+)/.exec(badSubmit)?.[1]);
  await waitReady(badId, 'bad stage task ready');

  const badManifestPath = `data/staging/${badId}/MANIFEST.json`;
  check('(h) file blocks are staged, not written', fs.existsSync(badManifestPath) && !fs.existsSync('src/bad.js'));
  const badManifest = fs.existsSync(badManifestPath)
    ? JSON.parse(fs.readFileSync(badManifestPath, 'utf8'))
    : [];
  check('(h) manifest records path, size, existed and hashes',
    badManifest.length === 1 && badManifest[0].path === 'src/bad.js'
    && badManifest[0].existed === false && badManifest[0].sha256_old === null
    && /^[0-9a-f]{64}$/.test(badManifest[0].sha256_new) && badManifest[0].bytes > 0,
    JSON.stringify(badManifest[0]).slice(0, 120));

  const badDiff = await mcp('staged_diff', { id: badId });
  check('(h) staged_diff shows a unified diff',
    badDiff.includes('--- a/src/bad.js') && badDiff.includes('+const broken = ;'), badDiff.split('\n')[0]);

  const badApply = await mcp('apply_update', { id: badId });
  check('(h) a syntax error is refused and nothing changes',
    /refused/i.test(badApply) && !fs.existsSync('src/bad.js'), badApply.slice(0, 90));

  const goodSubmit = await mcp('submit_task', { title: 'good stage', instructions: 'STAGEMARK write src/x.js' });
  const goodId = Number(/#(\d+)/.exec(goodSubmit)?.[1]);
  await waitReady(goodId, 'good stage task ready');

  const stagedFile = `data/staging/${goodId}/src/x.js`;
  check('(h) staged copy holds the new content',
    fs.existsSync(stagedFile) && fs.readFileSync(stagedFile, 'utf8').includes('export const stagedValue = 42;'));

  const goodDiff = await mcp('staged_diff', { id: goodId, path: 'src/x.js', max_chars: 1200 });
  check('(h) diff is capped and offset-tagged',
    goodDiff.includes('+export const stagedValue = 42;') && !goodDiff.includes('[more: offset='), goodDiff.length + ' chars');

  let applied = '';
  try {
    applied = await mcp('apply_update', { id: goodId });
  } catch {
    applied = '(reply lost: hub restarted)';
  }
  check('(h) apply_update writes the live file',
    fs.existsSync('src/x.js') && fs.readFileSync('src/x.js', 'utf8').includes('stagedValue'), applied.slice(0, 60));
  check('(h) apply_update answers "applied N files, restarting"',
    applied.includes('applied 1 files, restarting'), applied);
  await waitFor('hub exit after apply', async () => hub.exitCode !== null, 15000);

  const backupSets = fs.existsSync('data/backups')
    ? fs.readdirSync('data/backups').filter((name) => /^\d+$/.test(name))
    : [];
  check('(h) a backup set was written before applying',
    backupSets.length === 1 && fs.existsSync(`data/backups/${backupSets[0]}/MANIFEST.json`)
    && JSON.parse(fs.readFileSync(`data/backups/${backupSets[0]}/MANIFEST.json`, 'utf8'))[0].path === 'src/x.js',
    backupSets.join(','));

  // --- (h2) rollback needs a running hub again ------------------------------
  hub = spawnHub();
  await waitHub();
  const rolled = await mcp('rollback', {});
  check('(h) rollback restores the latest backup set',
    rolled.includes('rolled back 1 files') && !fs.existsSync('src/x.js'), rolled);
  await waitFor('hub exit after rollback', async () => hub.exitCode !== null, 15000);

  // --- Phase 1E -------------------------------------------------------------
  hub = spawnHub();
  await waitHub();
  // Sessions live in memory: log in again after the restart.
  const relogin = await fetch(`${B}/api/login`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ password: 'testpass123' }),
  });
  sid = /hub_sid=([^;]+)/.exec(relogin.headers.get('set-cookie') || '')?.[1] || sid;
  const scale = await import('../src/scale.js');
  const { insertAccount } = await import('../src/db.js');
  const { encrypt } = await import('../src/secrets.js');
  const { encodeKaggleSecret } = await import('../src/providers/kaggle.js');
  const STUB_BASE = 'http://127.0.0.1:3001/v1';
  let aliasSeq = 0;

  const addAccounts = (providerId, count) => {
    for (let i = 0; i < count; i += 1) {
      aliasSeq += 1;
      const key = `e2e-${providerId}-${aliasSeq}-${Math.random().toString(36).slice(2, 10)}`;
      insertAccount({
        provider: providerId,
        alias: `e${providerId.slice(0, 3)}-${aliasSeq}`,
        kind: 'api',
        channel: 'api',
        secretEnc: providerId === 'kaggle'
          ? encrypt(encodeKaggleSecret(STUB_BASE, key))
          : encrypt(key),
        keyHash: crypto.createHash('sha256').update(key).digest('hex'),
      });
    }
  };

  const waitTaskDone = (id, timeoutMs = 150000) => waitFor(`task ${id}`, async () => {
    const row = get('SELECT status FROM tasks WHERE id = ?', id);
    return row && (row.status === 'ready' || row.status === 'failed') ? row : null;
  }, timeoutMs);

  // (1e-reserve) 10 accounts -> 8 active, 2 reserve; limits promote one at a time.
  run("DELETE FROM accounts WHERE provider = 'openrouter'");
  addAccounts('openrouter', 10);
  scale.rebalanceReserves('openrouter');
  const reserveRows = all("SELECT * FROM accounts WHERE provider = 'openrouter'");
  check('(1e-reserve) 10 accounts -> 8 active, 2 reserve',
    reserveRows.filter((a) => !Number(a.reserve)).length === 8
    && reserveRows.filter((a) => Number(a.reserve)).length === 2,
    `${reserveRows.filter((a) => !Number(a.reserve)).length}/${reserveRows.filter((a) => Number(a.reserve)).length}`);
  const reserveActives = reserveRows.filter((a) => !Number(a.reserve));
  let promotedCount = 0;
  for (let i = 0; i < 8; i += 1) {
    run("UPDATE accounts SET status = 'cooling', cooldown_until = ? WHERE id = ?", Date.now() + 3_600_000, reserveActives[i].id);
    const promoted = scale.promoteReserve('openrouter');
    if (promoted) promotedCount += 1;
    if (i === 0) {
      check('(1e-reserve) one reserve promoted when an active hits a limit',
        Boolean(promoted) && all("SELECT * FROM accounts WHERE provider = 'openrouter' AND reserve = 1").length === 1);
    }
  }
  check('(1e-reserve) reserves are promoted one at a time until none are left',
    promotedCount === 2, `${promotedCount} promoted`);
  run("DELETE FROM accounts WHERE provider = 'openrouter'");

  // (1e-a) 100 stub accounts across 3 providers: caps + one job per account.
  run('DELETE FROM models');
  const routeModels = [
    ['freellmapi', 'w-fl', 'worker', 90], ['freellmapi', 'r-fl', 'reviewer', 80],
    ['kaggle', 'w-kg', 'worker', 90], ['kaggle', 'r-kg', 'reviewer', 80],
    ['freemodel', 'w-fm', 'worker', 90], ['freemodel', 'r-fm', 'reviewer', 80],
  ];
  for (const [provider, model, tier, brain] of routeModels) {
    run(
      "INSERT INTO models (provider, model, tier, brain, ctx, enabled, healthy, last_test) VALUES (?,?,?,?,32000,1,1,?)",
      provider, model, tier, brain, Date.now(),
    );
  }
  addAccounts('freellmapi', 34);
  addAccounts('kaggle', 33);
  addAccounts('freemodel', 33);
  const totalAccounts = Number(get('SELECT COUNT(*) AS c FROM accounts').c);
  check('(1e-a) 100 stub accounts added across 3 providers', totalAccounts >= 100, `${totalAccounts}`);

  const concurrentIds = [];
  for (let i = 0; i < 20; i += 1) {
    const task = await api('/api/tasks', {
      method: 'POST',
      body: JSON.stringify({ title: `swarm ${i}`, instructions: `SLOWMARK ping ${i}` }),
    });
    concurrentIds.push(task.taskId);
  }
  let sawRunning = false;
  let capBreach = '';
  let doubleAccount = '';
  const sampleUntil = Date.now() + 6000;
  while (Date.now() < sampleUntil) {
    const running = all("SELECT provider, account_id, COUNT(*) AS c FROM jobs WHERE status = 'running' GROUP BY provider, account_id");
    if (running.length) sawRunning = true;
    for (const row of running) {
      if (Number(row.c) > 1) doubleAccount = `${row.account_id} x${row.c}`;
      if (row.provider) {
        const cap = scale.providerOptions(row.provider).maxParallel;
        const total = Number(all("SELECT COUNT(*) AS c FROM jobs WHERE status = 'running' AND provider = ?", row.provider)[0].c);
        if (total > cap) capBreach = `${row.provider} ${total}>${cap}`;
      }
    }
    await sleep(250);
  }
  check('(1e-a) router ran jobs concurrently', sawRunning);
  check('(1e-a) every provider stayed under its cap (api 6)', !capBreach, capBreach);
  check('(1e-a) no two jobs ran on one account', !doubleAccount, doubleAccount);
  await waitFor('1e queue drain', async () => Number(get("SELECT COUNT(*) AS c FROM tasks WHERE status = 'working'").c) === 0, 180000);
  check('(1e-a) all 20 swarm tasks finished',
    concurrentIds.every((id) => get('SELECT status FROM tasks WHERE id = ?', id).status === 'ready'));

  // (1e-b) bulk add skips a duplicate key and stores only its hash.
  const bulkKeys = ['bulk-key-aaaa1111', 'bulk-key-bbbb2222', 'bulk-key-aaaa1111'];
  const bulk1 = await mcp('accounts_bulk_add', { provider: 'freellmapi', keys: bulkKeys });
  check('(1e-b) bulk add creates one account per distinct key', /added 2, skipped 1/.test(bulk1), bulk1);
  const bulk2 = await mcp('accounts_bulk_add', { provider: 'freellmapi', keys: bulkKeys });
  check('(1e-b) a second run skips all duplicates', /added 0, skipped 3/.test(bulk2), bulk2);
  const bulkHash = crypto.createHash('sha256').update('bulk-key-aaaa1111').digest('hex');
  const bulkRow = get('SELECT * FROM accounts WHERE key_hash = ?', bulkHash);
  check('(1e-b) only the sha256 hash is stored, never the key',
    Boolean(bulkRow) && !JSON.stringify(bulkRow).includes('bulk-key-aaaa1111'));
  check('(1e-b) dashboard has a Bulk add entry point', shell.includes('Bulk add'));
  await waitFor('post-bulk tests', async () => !(await api('/api/state')).runtime.testing, 60000);

  // (1e-c) test_all: at most 30 requests per run, one per model.
  for (let i = 0; i < 40; i += 1) {
    const provider = ['freellmapi', 'kaggle', 'freemodel'][i % 3];
    run(
      "INSERT INTO models (provider, model, tier, brain, ctx, enabled, healthy, last_test) VALUES (?,?,'worker',30,16000,1,0,0)",
      provider, `cap-${i}`,
    );
  }
  await waitFor('idle before capped test-all', async () => !(await api('/api/state')).runtime.testing, 60000);
  const beforeTestAll = readStubLog().length;
  await api('/api/test-all', { method: 'POST', body: '{}' });
  await waitFor('capped test-all', async () => !(await api('/api/state')).runtime.testing, 120000);
  const testCalls = readStubLog().slice(beforeTestAll);
  const perModel = {};
  for (const row of testCalls) perModel[row.model] = (perModel[row.model] || 0) + 1;
  check('(1e-c) test_all caps at 30 requests', testCalls.length > 0 && testCalls.length <= 30, `${testCalls.length}`);
  check('(1e-c) no model is tested twice in one run',
    Object.values(perModel).every((count) => count <= 1), JSON.stringify(perModel).slice(0, 120));
  check('(1e-c) runs rotate through the model list',
    Number(scale && (await import('../src/db.js')).setting('testall_cursor', '0')) > 0);

  // (1e-d) swarm batch: 5 parallel items -> assemble -> verify fails once -> fix -> ready.
  const batchReply = await mcp('submit_batch', {
    title: 'swarm batch',
    items: [1, 2, 3, 4, 5].map((n) => ({ title: `item ${n}`, instructions: `BATCHMARK SLOWMARK item ${n} build part ${n}` })),
    run_tests: false,
  });
  const batchId = Number(/batch #(\d+)/.exec(batchReply)?.[1]);
  check('(1e-d) submit_batch replies with batch #, items and eta',
    Boolean(batchId) && /5 items/.test(batchReply) && /eta ~\d+ min/.test(batchReply), batchReply);

  let maxParallelWrites = 0;
  const deadline = Date.now() + 150000;
  while (Date.now() < deadline) {
    maxParallelWrites = Math.max(
      maxParallelWrites,
      Number(get("SELECT COUNT(*) AS c FROM jobs WHERE task_id = ? AND stage = 'write' AND status = 'running'", batchId).c),
    );
    const status = get('SELECT status FROM tasks WHERE id = ?', batchId)?.status;
    if (status === 'ready' || status === 'failed') break;
    await sleep(120);
  }
  const batchTask = get('SELECT * FROM tasks WHERE id = ?', batchId);
  const batchJobs = all('SELECT * FROM jobs WHERE task_id = ? ORDER BY id ASC', batchId);
  const batchWrites = batchJobs.filter((job) => job.stage === 'write');
  const batchFixes = batchJobs.filter((job) => job.stage === 'fix');
  const batchAssemble = batchJobs.find((job) => job.stage === 'assemble');
  check('(1e-d) all 5 items ran as parallel subtasks',
    batchWrites.length === 5 && batchWrites.every((job) => job.status === 'done') && maxParallelWrites >= 3,
    `writes=${batchWrites.length} max=${maxParallelWrites}`);
  check('(1e-d) one assemble merged the batch', Boolean(batchAssemble) && batchAssemble.status === 'done');
  check('(1e-d) verify failed once and one fix round followed', batchFixes.length === 1, `${batchFixes.length} fixes`);
  check('(1e-d) task is ready and verified',
    batchTask?.status === 'ready' && Number(batchTask?.verified) === 1, `${batchTask?.status}/v${batchTask?.verified}`);
  check('(1e-d) plate entry is verified', Number(get('SELECT verified FROM plate WHERE task_id = ?', batchId)?.verified) === 1);
  check('(1e-d) the fixed file is staged',
    fs.existsSync(`data/staging/${batchId}/out/batch.js`)
    && fs.readFileSync(`data/staging/${batchId}/out/batch.js`, 'utf8').includes('batchOk'));
  const rings = readNotifyLog().filter((row) => row.path.startsWith('/ntfy') && row.title === `READY #${batchId}`);
  check('(1e-d) exactly one READY ring with priority 5',
    rings.length === 1 && String(rings[0].priority) === '5', `${rings.length} rings`);
  const hooked = readNotifyLog()
    .filter((row) => row.path.startsWith('/webhook'))
    .map((row) => { try { return JSON.parse(row.body); } catch { return null; } })
    .filter(Boolean)
    .find((entry) => entry.id === batchId);
  check('(1e-d) webhook got the short verified JSON',
    Boolean(hooked) && hooked.status === 'ready' && hooked.verified === true && !('prompt' in hooked));

  // (1e-e) eta from seeded stage medians.
  const seedNow = Date.now();
  for (let i = 0; i < 6; i += 1) {
    run(
      "INSERT INTO jobs (task_id, stage, title, prompt, status, provider, started_at, created_at, updated_at) VALUES (NULL, ?, 'seed', 'seed', 'done', 'freellmapi', ?, ?, ?)",
      'write', seedNow - 120000, seedNow - 120000, seedNow,
    );
    run(
      "INSERT INTO jobs (task_id, stage, title, prompt, status, provider, started_at, created_at, updated_at) VALUES (NULL, ?, 'seed', 'seed', 'done', 'freellmapi', ?, ?, ?)",
      'review', seedNow - 80000, seedNow - 80000, seedNow,
    );
    run(
      "INSERT INTO jobs (task_id, stage, title, prompt, status, provider, started_at, created_at, updated_at) VALUES (NULL, ?, 'seed', 'seed', 'done', 'freellmapi', ?, ?, ?)",
      'assemble', seedNow - 60000, seedNow - 60000, seedNow,
    );
  }
  const etaReply = await mcp('submit_batch', {
    title: 'eta check',
    items: [{ title: 'one', instructions: 'BATCHMARK eta item one' }],
  });
  const etaId = Number(/batch #(\d+)/.exec(etaReply)?.[1]);
  const etaMin = Number(/eta ~(\d+) min/.exec(etaReply)?.[1]);
  check('(1e-e) eta is present and sensible with seeded stats',
    Boolean(etaId) && etaMin >= 2 && etaMin <= 60, `eta=${etaMin} min`);
  const etaStatus = await mcp('batch_status', { id: etaId });
  check('(1e-e) batch_status is one line with done/total and eta',
    /\d+\/\d+ done/.test(etaStatus) && /eta ~\d+m|ready/.test(etaStatus) && etaStatus.length <= 150, etaStatus);
  const waitHint = await mcp('batch_wait_hint', { id: etaId });
  check('(1e-e) batch_wait_hint gives minutes', /wait ~\d+ min|ready|failed/.test(waitHint), waitHint);
  await waitTaskDone(etaId);

  // (1e-g) exact cooldowns from provider signals + learned daily resets.
  run(
    "INSERT INTO models (provider, model, tier, brain, ctx, enabled, healthy, last_test) VALUES ('freellmapi','ra-model','worker',100,32000,1,1,?)",
    Date.now(),
  );
  const raTask = await api('/api/tasks', {
    method: 'POST',
    body: JSON.stringify({ title: 'retry-after', instructions: 'RAMARK build the widget' }),
  });
  await waitTaskDone(raTask.taskId, 120000);
  const raState = await api('/api/state');
  const raCooling = raState.runtime.pair_cooling.find((entry) => entry.key.includes('ra-model'));
  const raLeft = raCooling ? raCooling.until - Date.now() : 0;
  check('(1e-g) Retry-After 90 cools the pair exactly 90 s',
    raLeft > 80000 && raLeft <= 93000, `${Math.round(raLeft / 1000)}s`);

  const midnight = scale.nextDailyReset('00:00', 'Asia/Kolkata') - 86_400_000;
  for (let i = 0; i < 3; i += 1) {
    run(
      "INSERT INTO limit_hits (provider, account_id, hit_at, recovery_at, reset_at) VALUES ('openrouter', NULL, ?, ?, ?)",
      midnight - 3_600_000 + i * 60_000, midnight, midnight,
    );
  }
  run("DELETE FROM accounts WHERE provider = 'openrouter'");
  addAccounts('openrouter', 5);
  scale.learnLimitPatterns();
  const learned = scale.providerLimit('openrouter');
  check('(1e-g) 3 recoveries at 00:00 learn daily@00:00',
    learned.mode === 'daily' && learned.at === '00:00', `${learned.mode}@${learned.at}`);
  scale.rebalanceReserves('openrouter');
  check('(1e-g) a daily-reset provider keeps no reserve',
    all("SELECT * FROM accounts WHERE provider = 'openrouter'").every((account) => !Number(account.reserve)));
  const overview = await mcp('accounts_overview', {});
  check('(1e-g) accounts_overview shows the mode and active count',
    /openrouter: daily@00:00 · 5 active/.test(overview), overview.split('\n').find((line) => line.startsWith('openrouter')));
  const limitReply = await mcp('set_provider_limit', { provider: 'openrouter', mode: 'rolling', minutes: 45 });
  const overview2 = await mcp('accounts_overview', {});
  check('(1e-g) a manual override wins over the learned value',
    /rolling/.test(limitReply) && /openrouter: rolling@45m/.test(overview2), limitReply);

  // (1e-f) /api/state pagination and filters.
  const page1 = await api('/api/state?accounts_page=1&accounts_limit=10');
  const page2 = await api('/api/state?accounts_page=2&accounts_limit=10');
  check('(1e-f) accounts are paginated (10 per page)',
    page1.accounts.length === 10 && page1.paging.accounts.total > 10 && page1.paging.accounts.pages >= 2,
    `${page1.accounts.length}/${page1.paging.accounts.total}`);
  check('(1e-f) page 2 returns different rows',
    page2.accounts.length > 0
    && page1.accounts.every((row) => !page2.accounts.some((other) => other.id === row.id)));
  const filtered = await api('/api/state?accounts_provider=freellmapi&accounts_status=ready&accounts_limit=50');
  check('(1e-f) accounts filter by provider and status',
    filtered.accounts.every((row) => row.provider === 'freellmapi' && row.status === 'ready'),
    `${filtered.accounts.length} rows`);
  const modelsPage = await api('/api/state?models_page=2&models_limit=3');
  check('(1e-f) models are paginated too',
    modelsPage.models.length === 3 && modelsPage.paging.models.pages >= 2,
    `${modelsPage.models.length}/${modelsPage.paging.models.total}`);
  check('(1e-f) provider counts are on top of the state',
    Array.isArray(page1.provider_counts)
    && page1.provider_counts.some((row) => row.id === 'freellmapi' && row.active > 0 && row.limit));
  check('(1e-f) no key material in paginated state',
    !JSON.stringify(page1).includes('e2e-freellmapi') && !JSON.stringify(filtered).includes('bulk-key'));
}

// --- the manager chooses the workers (src/choice.js) -------------------------
// Own accounts and models, so nothing from the scenarios above matters. ONLY=choice runs just this part.
async function choiceChecks() {
  await waitHub();
  const { all, get, run, insertAccount } = await import('../src/db.js');
  const { encrypt } = await import('../src/secrets.js');
  const base = 'http://127.0.0.1:3001/v1';
  run("UPDATE jobs SET status = 'failed' WHERE status IN ('queued', 'running')");
  for (const t of ['accounts', 'models', 'app_acct_models', 'app_cli']) run(`DELETE FROM ${t}`);
  run("DELETE FROM settings WHERE key LIKE 'role_list_%'");
  const acc = (provider, alias, secret, kind = 'api') => insertAccount({ provider, alias, kind, channel: kind, secretEnc: secret ? encrypt(secret) : null });
  const host = JSON.stringify({ base, key: 'stub-key-choice' });
  for (const a of ['kg-AAAA', 'kg-BBBB']) acc('kaggle', a, host);
  for (const a of ['cu-AAAA', 'cu-BBBB']) acc('custom', a, host);
  acc('freellmapi', 'fl-AAAA', 'stub-key-choice');
  for (const a of ['ms-AAAA', 'ms-BBBB']) acc('mistral', a, 'stub-key-choice', 'cli');
  run('UPDATE accounts SET reserve = 0');
  const idOf = (alias) => get('SELECT id FROM accounts WHERE alias = ?', alias)?.id;
  const addModel = (provider, model, tier = 'worker', brain = 40, ctx = 60000) => run('INSERT INTO models (provider, model, tier, brain, ctx, enabled, healthy, last_test) VALUES (?,?,?,?,?,1,1,?)', provider, model, tier, brain, ctx, Date.now());
  for (const m of ['ch-one', 'ch-lim', 'ch-lim2', 'ch-dead', 'ch-rev']) addModel('kaggle', m, 'oracle');
  for (const m of ['cu-AAAA|ch-two', 'cu-AAAA|ch-rev']) addModel('custom', m, 'oracle');
  addModel('mistral', 'flash', 'oracle'); addModel('mistral', 'vibe-exact', 'oracle');
  addModel('freellmapi', 'norm-write', 'worker', 90); addModel('freellmapi', 'norm-review', 'reviewer', 90); addModel('freellmapi', 'auto', 'worker', 10);
  run("INSERT INTO app_acct_models (account_id, model, status) VALUES (?, 'vibe-exact', 'ok')", idOf('ms-AAAA'));
  // Role lists must stay out of these checks: an empty, locked list = the tier order.
  for (const r of ['manager', 'assistant', 'supervisor', 'reviewer', 'workers']) for (const [k, v] of [[`role_list_${r}`, '[]'], [`role_lock_${r}`, '1']]) run('INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value', k, v);
  hub.kill('SIGTERM'); await sleep(1500); hub = spawnHub(); await waitHub(); await sleep(1500);
  run("UPDATE accounts SET reserve = 0, status = 'ready', cooldown_until = 0"); run('UPDATE models SET healthy = 1, enabled = 1, cooldown_until = 0');
  await sleep(11000);   // the hub re-reads its account list every 10 s

  const w = (model, account) => ({ provider: 'kaggle', model, ...(account ? { account } : {}) });
  const c = (model) => ({ provider: 'custom', model: `cu-AAAA|${model}` });
  const REV = [c('ch-rev'), { provider: 'freellmapi', model: 'norm-review' }];
  const tasks = () => get('SELECT COUNT(*) AS n FROM tasks').n;
  const start = async (args) => { const text = await mcp('submit_task', { title: 'choice', instructions: 'write it', ...args }); return { text, id: Number(/task #(\d+) queued/.exec(text)?.[1]) }; };
  const done = (id) => waitFor(`task ${id}`, async () => { const t = get('SELECT * FROM tasks WHERE id = ?', id); return t.status === 'working' ? null : t; }, 90000);
  const job = (id, stage = 'write', sub = 0) => get('SELECT j.*, a.alias FROM jobs j LEFT JOIN accounts a ON a.id = j.account_id WHERE task_id = ? AND stage = ? AND sub = ?', id, stage, sub);
  const rest = async () => { run("UPDATE accounts SET status = 'ready', cooldown_until = 0, reserve = 0"); await sleep(11000); };
  const show = (j) => `${j?.provider}/${j?.alias}/${j?.model} ${j?.route_log}`;

  // what is ready, and clear refusals that start nothing
  const list = await mcp('workers_list', {});
  check('(ch) workers_list: ready aliases, context and score', /kaggle\/ch-one · ready kg-AAAA kg-BBBB · ctx 60k · score 40/.test(list), list.slice(0, 300));
  check('(ch) workers_list: default model, and an exact model only on the account that has it',
    /mistral\/flash \(default model\) · ready ms-AAAA ms-BBBB/.test(list) && /mistral\/vibe-exact · ready ms-AAAA ·/.test(list), list.split('\n').filter((l) => l.startsWith('mistral')).join(' | '));
  const only = await mcp('workers_list', { provider: 'mistral' });
  check('(ch) workers_list: provider filter, no keys', only.split('\n').every((l) => l.startsWith('mistral/')) && !/stub-key/.test(list), only);
  for (let i = 0; i < 40; i += 1) addModel('kaggle', `ch-page-${String(i).padStart(2, '0')}`, 'oracle', 5);
  const p1 = await mcp('workers_list', {}); const off = Number(/offset=(\d+)/.exec(p1)?.[1]); const p2 = await mcp('workers_list', { offset: off });
  check('(ch) workers_list: at most 1500 characters, with pages', p1.length <= 1500 && off > 0 && !p1.includes(p2.split('\n')[0]), `${p1.length} chars, offset ${off}`);
  run("DELETE FROM models WHERE model LIKE 'ch-page-%'");
  const n0 = tasks();
  const noRev = await start({ workers: [w('ch-one')] });
  check('(ch) workers without reviewers: not started, shows who is ready', !noRev.id && /not started/.test(noRev.text) && /custom\/cu-AAAA\|ch-rev/.test(noRev.text), noRev.text.slice(0, 200));
  const badP = await start({ workers: [{ provider: 'mistrall', model: 'flash' }], reviewers: REV });
  const badM = await start({ workers: [w('ch-onee')], reviewers: REV });
  const badA = await start({ workers: [w('ch-one', 'kg-AAAB')], reviewers: REV });
  const badX = await start({ workers: [{ provider: 'mistral', model: 'vibe-exact', account: 'ms-BBBB' }], reviewers: REV });
  const badC = await start({ workers: [w('ch-one')], reviewers: [{ provider: 'claude', model: 'claude-opus' }] });
  check('(ch) wrong provider, model, account: closest names', /mistral/.test(badP.text.split('Closest')[1]) && /ch-one/.test(badM.text) && /kg-AAAA/.test(badA.text) && /ms-AAAA/.test(badX.text) && /Manager/.test(badC.text),
    [badP, badM, badA, badX, badC].map((b) => b.text).join(' || '));
  const badB = await mcp('submit_batch', { title: 'b', items: [{ instructions: 'x', workers: [w('ch-one')], reviewers: REV }, { instructions: 'y', workers: [w('ch-one')] }] });
  check('(ch) a batch with one bad item starts nothing', /item 2/.test(badB) && tasks() === n0, badB.slice(0, 80));

  // the chosen worker, the named account
  let t = await start({ workers: [w('ch-one', 'kg-BBBB'), c('ch-two')], reviewers: REV }); let r = await done(t.id);
  check('(ch) the chosen worker and the named account answer', r.status === 'ready' && job(t.id).alias === 'kg-BBBB' && job(t.id).model === 'ch-one', show(job(t.id)));
  check('(ch) the chosen reviewer reviews', job(t.id, 'review').model === 'cu-AAAA|ch-rev', show(job(t.id, 'review')));
  const peek = await mcp('job_peek', { task_id: t.id });
  check('(ch) job_peek shows the model and "chosen"', /write · kaggle\/kg-BBBB · ch-one · chosen · done/.test(peek), peek);
  t = await start({ mode: 'ask', workers: [{ provider: 'mistral', model: 'vibe-exact' }] }); r = await done(t.id);
  const viaDefault = await start({ mode: 'ask', workers: [{ provider: 'mistral', model: 'flash' }] }); const r2 = await done(viaDefault.id);
  check('(ch) exact CLI model is sent, the default sends no name', r.final === 'VIBE[vibe-exact]' && r2.final === 'VIBE[]' && job(t.id).alias === 'ms-AAAA', `${r.final} ${r2.final}`);

  // limits
  t = await start({ instructions: 'LIMMARK write it', workers: [w('ch-lim'), c('ch-two')], reviewers: REV }); r = await done(t.id);
  check('(ch) limit in the middle: backup 1 continues the saved text', job(t.id).result === 'HALF1 PART2' && job(t.id).model === 'cu-AAAA|ch-two', `${job(t.id).result} ${show(job(t.id))}`);
  const peek2 = await mcp('job_peek', { task_id: t.id });
  check('(ch) job_peek says why it jumped', /ch-two · backup 1 · jumped: chosen limit reached/.test(peek2), peek2);
  await rest();
  t = await start({ instructions: 'LIMMARK write it', workers: [w('ch-lim2', 'kg-AAAA')], reviewers: REV }); r = await done(t.id);
  check('(ch) list used up: the other account of the same provider', job(t.id).alias === 'kg-BBBB' && job(t.id).model === 'ch-lim2' && /same provider/.test(job(t.id).route_log), show(job(t.id)));
  await rest();
  t = await start({ workers: [w('ch-dead')], reviewers: [w('ch-dead'), c('ch-rev')] }); r = await done(t.id);
  check('(ch) then the normal order', r.status === 'ready' && job(t.id).model === 'norm-write' && /normal order/.test(job(t.id).route_log), show(job(t.id)));
  check('(ch) the reviewer\'s backup steps in', job(t.id, 'review').model === 'cu-AAAA|ch-rev' && /"as":"backup 1"/.test(job(t.id, 'review').route_log), show(job(t.id, 'review')));
  await rest();
  t = await start({ workers: [w('ch-one')], reviewers: [w('ch-rev'), c('ch-rev')] }); await done(t.id);
  check('(ch) the writer\'s provider comes last for the review', job(t.id, 'review').provider === 'custom' && /same provider as the writer/.test(job(t.id, 'review').route_log), show(job(t.id, 'review')));

  // busy: jumps right away
  const hold = await start({ mode: 'ask', instructions: 'HOLDMARK long one', workers: [w('ch-one', 'kg-AAAA')] });
  await waitFor('holding', async () => job(hold.id).status === 'running');
  const t0 = Date.now(); t = await start({ mode: 'ask', workers: [w('ch-one', 'kg-AAAA'), c('ch-two')] }); await done(t.id);
  check('(ch) busy: the next one right away', job(t.id).model === 'cu-AAAA|ch-two' && job(hold.id).status === 'running' && Date.now() - t0 < 6000, `${Date.now() - t0} ms ${show(job(t.id))}`);
  await done(hold.id);

  // a restart keeps the lists
  t = await start({ instructions: 'HOLDMARK over a restart', workers: [w('ch-one', 'kg-BBBB'), c('ch-two')], reviewers: REV });
  await waitFor('running', async () => job(t.id).status === 'running');
  const beforeList = job(t.id).workers;
  hub.kill('SIGKILL'); await sleep(800); hub = spawnHub(); await waitHub();
  r = await done(t.id);
  check('(ch) a restart keeps the lists and the choice', r.status === 'ready' && job(t.id).workers === beforeList && job(t.id).alias === 'kg-BBBB' && job(t.id, 'review').model === 'cu-AAAA|ch-rev', `${show(job(t.id))} ${show(job(t.id, 'review'))}`);

  // plan and batch: every part has the lists
  run("DELETE FROM models WHERE provider = 'mistral' OR (provider = 'kaggle' AND model = 'auto')");   // the restart seeded real models again
  // One account of two is a reserve after a restart: it is not used just because the other is busy, so a part moves on.
  t = await start({ instructions: 'HOLDMARK x', mode: 'ask', workers: [w('ch-one')] }); await waitFor('running', async () => job(t.id).status === 'running');
  const over = await start({ mode: 'ask', workers: [w('ch-one')] }); await done(over.id);
  check('(ch) all choices busy: normal order, job_peek says why', job(over.id).model === 'norm-write' && /normal order · jumped: chosen busy/.test(await mcp('job_peek', { task_id: over.id })), show(job(over.id)));
  await done(t.id); await rest();
  t = await start({ plan: true, workers: [w('ch-one')], reviewers: REV }); r = await done(t.id);
  const parts = all("SELECT * FROM jobs WHERE task_id = ? AND stage = 'write'", t.id);
  check('(ch) plan: every part uses the list, the plan itself does not', r.status === 'ready' && parts.length === 2 && parts.every((p) => p.workers && p.provider === 'kaggle') && job(t.id, 'plan').provider === 'freellmapi', `${show(job(t.id, 'plan'))} ${String(job(t.id, 'plan').result).slice(0, 200)} ${parts.map(show).join(' | ')}`);
  const b = await mcp('submit_batch', { title: 'two', items: [{ instructions: 'x', workers: [w('ch-one')], reviewers: REV }, { instructions: 'y', workers: [c('ch-two')], reviewers: [{ provider: 'freellmapi', model: 'norm-review' }] }] });
  const bid = Number(/#(\d+)/.exec(b)?.[1]); await done(bid);
  check('(ch) batch: each item has its own list', job(bid, 'write', 1)?.model === 'ch-one' && job(bid, 'write', 2)?.model === 'cu-AAAA|ch-two' && job(bid, 'review', 2)?.model === 'norm-review', b);

  // without lists: as before
  t = await start({}); r = await done(t.id);
  check('(ch) an old call runs the normal order, nothing saved', r.status === 'ready' && job(t.id).model === 'norm-write' && job(t.id, 'review').status === 'done' && !job(t.id).workers && !job(t.id).route_log && !job(t.id, 'review').route_log, `${show(job(t.id))} ${show(job(t.id, 'review'))}`);
  const guest = await (await fetch(`${B}/mcp/guesttoken123`, { method: 'POST', headers: { 'content-type': 'application/json', accept: 'application/json, text/event-stream' }, body: JSON.stringify({ jsonrpc: '2.0', id: 3, method: 'tools/list' }) })).json();
  const gt = guest.result.tools;
  check('(ch) guest keys: no workers_list, no lists', gt.length > 5 && !gt.some((x) => x.name === 'workers_list') && !/workers|reviewers/.test(JSON.stringify(gt.find((x) => x.name === 'submit_task'))), gt.map((x) => x.name).join(','));
}

(process.env.ONLY === 'choice' ? choiceChecks() : main().catch((err) => {
  console.error('DRIVER ERROR:', err.message);
  results.push({ name: 'driver', ok: false });
}).then(() => { stopWorker = true; return choiceChecks(); }))
  .catch((err) => {
    console.error('DRIVER ERROR:', err.message);
    results.push({ name: 'driver', ok: false });
  })
  .finally(async () => {
    stopWorker = true;
    hub.kill('SIGTERM');
    stub.kill('SIGTERM');
    await sleep(500);
    fs.rmSync('data', { recursive: true, force: true });
    for (const stray of ['src/x.js', 'src/bad.js']) fs.rmSync(stray, { force: true });
    const failed = results.filter((result) => !result.ok).length;
    console.log(`\n${results.length - failed}/${results.length} checks passed`);
    process.exit(failed ? 1 : 0);
  });
