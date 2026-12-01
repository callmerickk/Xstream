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
          } else if (prompt.includes('--- SUBTASK RESULTS ---')) {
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
  check('MCP lists 20 tools', names.length === 20, names.join(','));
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
}

main()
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
