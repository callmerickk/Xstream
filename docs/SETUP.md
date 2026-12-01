# xcoder hub — setup and operations (Phase 1C)

One Ubuntu box, `ubuntu` user, `~/xcoder`. The hub binds `127.0.0.1:8787`; Caddy is the only public door.
Phase 1B added: multi-channel accounts, 11 providers, checkpoints (continue instead of restart),
brain tiers, model health testing, the manager playbook, an acting manager (`plan`/`assemble`)
and the plate. Phase 1C adds: rate-limit vs quota handling (model cooldowns), router models that can
serve any stage, optional project-file context for workers, and **staged updates** — a finished task's
file blocks wait in `data/staging` until approved over MCP.

## 1. Install

```bash
cd ~/xcoder
./setup.sh
```

Idempotent. It runs `npm install` (only `express`, `@modelcontextprotocol/sdk`, `zod`), creates
`.env` on first run, creates `data/{homes,work,logs,out}`, clones and installs FreeLLMAPI,
installs both systemd units (adding `--experimental-sqlite` to the hub unit when this Node build
needs it), renders the Caddyfile from `deploy/Caddyfile.template` (old one backed up to
`/etc/caddy/Caddyfile.bak.<timestamp>`), reloads Caddy, enables/restarts both services, sends the
ntfy test ring and prints the dashboard + MCP URLs.

## 2. `.env`

```
HUB_HOST=            # public hostname, e.g. 1-2-3-4.sslip.io
HUB_PORT=8787
HUB_SECRET=          # 64 hex chars, AES-256-GCM key for account secrets
DASH_PASSWORD=
MCP_TOKEN=           # MCP URL = https://HUB_HOST/mcp/MCP_TOKEN
WORKER_TOKEN=
NTFY_TOPIC=
NTFY_SERVER=https://ntfy.sh
FREELLMAPI_BASE=http://127.0.0.1:3001/v1
FREELLMAPI_KEY=      # optional fallback; per-account keys win
```

Never commit `.env` or `data/`. Keys are only ever displayed as `••••last4` (for Kaggle, the last
four characters of the key, not of the encrypted JSON blob).

## 3. Providers and channels

| id | kind | short | channels | notes |
|---|---|---|---|---|
| freellmapi | api | fl | api | model `auto` (confirm in the FreeLLMAPI README) |
| freemodel | api | fm | api | model list from `GET /v1/models`, prefers a `haiku` id |
| openrouter | api | or | api | only `:free` ids, prefers qwen/deepseek |
| freebuff | cli | fb | **cli + remote** | CLI on this box, or a PC browser worker for freebuff.com |
| arena | remote | ar | remote | PC browser worker, one profile per account |
| duck | remote | dk | remote | PC browser worker |
| v0 | remote | v0 | remote | **oracle tier only** |
| gemini | cli | gm | cli | not wired yet (Phase 2) |
| chatgpt | cli | cg | cli | Codex CLI, not wired yet |
| mistral | cli | ms | cli | Mistral Vibe CLI, not wired yet |
| claude | cli | cl | cli | Claude Code CLI, not wired yet |
| kaggle | api | kg | api | paste an OpenAI-compatible base URL + key (tunnel to your notebook) |

Unlimited accounts per provider, random alias `<short>-XXXX` (never a person's name).
Accounts added now, before Phase 2 exists: `arena`, `duck`, `v0` and the four CLIs are addable
and the Test button answers `not wired yet`.

### Adding accounts

- **api**: dashboard → Add account → key (Kaggle also asks for the base URL). Both are encrypted
  together; the dashboard only sees a masked tail.
- **cli**: `~/xcoder/bin/add-cli-account.sh <provider>` over SSH. It creates the alias, an isolated
  `HOME=data/homes/<alias>`, inserts the row and runs the login inside that HOME. The row is
  `disabled` until the login succeeds.
- **remote** (arena/duck/v0, or freebuff with channel `remote`): the row is created immediately and
  is used once its PC worker heartbeats.

## 4. Checkpoints: continue, never restart

- Providers stream: OpenAI-compatible providers parse SSE `data:` lines, CLI providers read stdout.
- Streamed text is written to `checkpoints` every 3 s and on every error/abort.
- Remote workers push progress with `POST /api/worker/progress {jobId, text}` (text = everything so
  far, replaces that worker's rows) and may send `partial` with `/api/worker/fail`.
- A retry on another account/provider gets the original prompt plus:

```
--- PARTIAL WORK ALREADY DONE (by another worker, keep it, do not repeat it) ---
<last 12000 chars>
--- END PARTIAL ---
Continue exactly from where the partial work stops. Output only the continuation.
```

- On success the stored result is `prior checkpoints + this continuation`; the attempt's own
  checkpoints are excluded from `prior` (`jobs.ckpt_start` marks the attempt boundary), so a
  streamed attempt followed by its own push cannot duplicate text.
- `tasks.contributors` records every alias that produced text for the task.

## 5. Brain tiers and models

`models` table: `provider, model, tier (worker|reviewer|supervisor|oracle), brain 1..100, healthy,
last_test, last_ms, last_error`, unique on `(provider, model)`.

- `src/models.seed.json` (editable) is inserted at startup for rows that do not exist yet.
- `/models` discovery adds unknown ids as `worker` brain 30 (FreeModel: all ids; OpenRouter: `:free` only).
- Stage routing (this replaces the old fixed `ORDER`):

| stage | tier, then fallback |
|---|---|
| write | worker → reviewer |
| review | reviewer → supervisor |
| supervise | supervisor → reviewer |
| plan / assemble | supervisor → reviewer |

Within a tier: healthy first, brain descending, then the least-used account. `avoid_providers`
still applies (reviewer ≠ writer, supervisor ≠ both). `oracle` is **never** routed automatically —
only `ask_oracle`.
Remote-channel accounts are gated by the 2-minute worker heartbeat instead of `healthy`, because
`test_all` has no local way to exercise a browser worker; every local model must be `healthy = 1`.
If no tier has a route, the job waits and one ring is sent after 10 minutes (at most hourly).

## 6. test_all

One `Reply with the single word OK` request per model, 30 s timeout, at most 3 in parallel.
Updates `healthy`, `last_ms`, `last_test`, `last_error`. Runs at hub start, every 30 min
(unhealthy only), every 6 h (all), and on demand: dashboard **Test all** button or MCP `test_all`.
Models with no ready account are marked unhealthy with `no ready account`; unwired CLIs get
`not wired yet`. Adding an account re-runs the unhealthy check in the background.

## 7. Playbook

`data/playbook.md` (created from a default if missing) is prepended to the system prompt of every
job, capped at 4,000 characters. Edit it in the dashboard or with MCP `get_playbook` /
`set_playbook` (version increments and is stored in `settings`).

## 8. Acting manager: plan → subtasks → assemble

`submit_task`/new task with `plan: true`:

1. a `plan` job (supervisor tier) reads the playbook + instructions and returns a JSON array of at
   most 8 `{title, instructions}` subtasks (code fences tolerated);
2. each subtask runs write → review → supervise with `jobs.sub = 1..n`;
3. when every subtask's supervise is done, one `assemble` job (supervisor tier) merges the finals
   into the final text + `SUMMARY:`.

Unparseable plan output fails the task with a clear reason (no silent fallback).

## 9. The plate

When a task becomes ready, a `plate` row is written: summary (≤800 chars), produced file names and
up to 5 open questions (`OPEN:` lines). Fenced blocks whose info string names a file
(e.g. ```` ```js out/demo.js ````) are written to `data/out/<taskId>/<file>`.
MCP `get_plate` returns only uncollected entries, ≤1,500 chars in total, and marks what it returned
as collected.

## 10. MCP

`https://HUB_HOST/mcp/<MCP_TOKEN>`, Streamable HTTP, stateless, POST only (`GET`/`DELETE` → 405,
wrong token → 404).

Tools: `submit_task {title, instructions, plan?, files?}`, `task_status`, `task_result`,
`list_tasks`, `accounts_overview`, `retry_task`, `get_playbook`, `set_playbook`,
`ask_oracle {question ≤1500}`, `test_all`, `get_plate`, `staged_diff`, `apply_update`, `rollback`.

Every reply is clipped to ~1,400 characters except `task_result` (honours `max_chars`),
`staged_diff` (honours `max_chars`, default 3,000) and `ask_oracle` (≤3,000).
`apply_update` and `rollback` are the only tools that write live files; both restart the hub. `ask_oracle` needs a healthy oracle model that can run locally; the shipped
oracle row is v0 (remote), so in Phase 1B this answers `no oracle available` until v0 has a working
worker path.

## 11. Dashboard

`https://HUB_HOST` — password → httpOnly, Secure, SameSite=Strict cookie, 7-day in-memory session.

Sections: Accounts (alias, provider, **channel**, status, uses today, last error; Test / Solved /
Disable / Delete), Models (tier dropdown, brain, health dot, last test ms, Save), Tasks (stage chips
per subtask, plan badge, detail with contributors and final text), Plate, Playbook editor, Events.
Auto-refresh every 5 s. Panels: **Test all** in the header.

API: `/api/state`, `/api/accounts*`, `/api/models/:id`, `/api/test-all`, `/api/playbook`,
`/api/plate`, `/api/tasks*` (all session-protected); `/api/worker/*` (bearer token only).

## 12. Remote worker API (Phase 2 door)

All four require `Authorization: Bearer $WORKER_TOKEN`. Heartbeat keeps an alias alive for 2 min.

```bash
curl -s -X POST https://HUB_HOST/api/worker/heartbeat -H "Authorization: Bearer $WORKER_TOKEN" \
  -H 'content-type: application/json' -d '{"alias":"ar-4KQ9"}'

# returns {jobId, prompt, system, model} or 204
curl -s -X POST https://HUB_HOST/api/worker/pull -H "Authorization: Bearer $WORKER_TOKEN" \
  -H 'content-type: application/json' -d '{"provider":"arena","alias":"ar-4KQ9"}'

# progress: full text so far (any frequency; the hub stores it as checkpoints)
curl -s -X POST https://HUB_HOST/api/worker/progress -H "Authorization: Bearer $WORKER_TOKEN" \
  -H 'content-type: application/json' -d '{"jobId":12,"text":"partial answer so far"}'

# finish this attempt (text = this attempt only; prior checkpoints are prepended by the hub)
curl -s -X POST https://HUB_HOST/api/worker/push -H "Authorization: Bearer $WORKER_TOKEN" \
  -H 'content-type: application/json' -d '{"jobId":12,"text":"full answer"}'

# fail, optionally keeping the partial text for the next account
curl -s -X POST https://HUB_HOST/api/worker/fail -H "Authorization: Bearer $WORKER_TOKEN" \
  -H 'content-type: application/json' \
  -d '{"jobId":12,"reason":"limit","detail":"session ended","partial":"partial answer so far"}'
```

A dispatched job that is not pushed back within 30 minutes is requeued with its checkpoints (and
fails after 7 attempts). Heartbeats are in memory and reset on hub restart.

## 13. Schema and migrations

`accounts.channel`, `jobs.{task_id, model, sub, ckpt_start}`, `tasks.{plan, subtasks, contributors, files}`,
`plate.collected`, `models.{cooldown_until, rate_hits}` are added with `ALTER TABLE` when missing, so an
existing database keeps working. `jobs.task_id` is the task → stage link the spec schema lacked;
`jobs.sub` numbers subtasks; `plate.collected` is what lets `get_plate` hand an entry over exactly once;
`tasks.files` stores the requested project paths (JSON); `models.cooldown_until` parks one model after a
429 without touching its account, and `rate_hits` doubles that cooldown while it keeps happening.

## 14. Freebuff findings (still unverified)

`freebuff --help` was never run here. The adapter probes it at runtime on the first Freebuff job and
accepts `--print`, `-p`, `--prompt`, `--message`, `--exec`, `--non-interactive`, or a `<prompt>`
positional. If none match, `run()` throws `freebuff has no headless mode` (classified `other`, job
moves on) — there is no fake terminal. Override with `FREEBUFF_HEADLESS_ARGS='--print {prompt}'`.

Fill in on the real box:

```bash
freebuff --help
freebuff help 2>/dev/null
HOME=~/xcoder/data/homes/<alias> freebuff --help
```

```
(paste freebuff --help output here)
```

Login command used by the script: `freebuff` with `HOME` set per account.

## 15. Local tests

```bash
node tests/e2e.mjs
```

Spawns `tests/stub.mjs` (OpenAI-compatible SSE stub on :3001) and the hub on :8799 with a throwaway
`data/` and `PROJECT_ROOT=$(pwd)`, then proves: stream cut → checkpoint → continue on a second account
with no duplication; tier routing per stage and unhealthy-model skipping; `plan:true` → subtasks → one
assembled final; `get_plate` returns once then empty; playbook injection and `ask_oracle`; a 429 puts
the model on a 2-minute cooldown while the account stays ready; FreeLLMAPI `auto` serves a stage with no
tier match; `files:[...]` reaches every stage's prompt while `.env` / `../.env` are refused; a `// file:`
block is staged with a manifest and diff, a syntax error is refused with nothing changed, a valid file is
applied with a backup, and `rollback` restores it. The staged-update scenario really writes `src/x.js`
and `src/bad.js` (both removed afterwards) and restarts the hub twice on purpose.

## 16. Still needs checking on the real box

1. **Freebuff** `--help`, headless flag, login command (§14).
2. **FreeLLMAPI** clone/install/build, port 3001 loopback (`ss -ltnp | grep 3001`), UI via tunnel,
   the `auto` router model name.
3. **freemodel.in / openrouter** model ids, auth, and that `/models` discovery returns usable ids.
4. **CLI providers** gemini / chatgpt (`codex login`) / mistral / claude: binaries and login flows;
   all four still throw `not wired yet` by design until Phase 2.
5. **Kaggle** URL reachability from the hub box and that its notebook endpoint accepts `stream:true`
   (the hub also handles endpoints that ignore streaming and return one JSON body).
6. **Node 22** on the server may need `--experimental-sqlite`; `setup.sh` detects and patches the unit.
7. **Caddy/TLS**: `HUB_HOST` resolves, cert issued, `/` → 200.
8. **ntfy** ring actually arrives.
9. **Remote workers**: endpoints and heartbeat are exercised locally only; no real PC worker exists.
   `v0` oracle therefore answers `no oracle available`.
10. **test_all cost**: 30 min unhealthy / 6 h all is one request per model; confirm that spend is
    acceptable with many discovered OpenRouter models (discovery adds `:free` ids as worker/30).
11. **Section 14 acceptance tests** from the Phase 1 brief (dashboard 200, login, add account with
    masked key, MCP `initialize`/`tools/list`, phone ring, both services active).
12. **Phase 1C on the box**: `PROJECT_ROOT` in `.env` matches the real tree; `submit_task` with
    `files:["src/router.js"]` reaches the prompt; a 429 from a real provider cools only the model;
    `apply_update` really restarts the unit and comes back; `rollback` restores; `node --check` on a
    staged ESM file behaves (the hub checks a copy named `.mjs`, so `import`/`export` parse as ESM).

## 17. Phase 1C: limits, file context, staged updates

### Rate limits vs quota

`classify` returns `rate` for HTTP 429 or `rate limit / too many requests / temporarily rate / upstream`,
and `limit` for HTTP 402 or `quota / credit / insufficient / exceed … daily|monthly`.

- `rate` → the **model** rests: `models.cooldown_until` = now + 2 min, doubling per consecutive hit
  (2 → 4 → 8 → 16 → 30 min cap) and reset on the next success. The account stays `ready`, the job is
  requeued immediately and **no attempt is counted**. The router skips cooling models.
- `limit` → the **account** cools (60 min, freebuff 5 h) as before.
- A worker that reports `reason: "rate"` cools the model it was given; if the model row is missing the
  failure is treated as `limit` so a job cannot spin.

**Router models.** Providers flagged `router: true` (FreeLLMAPI, model `auto`) may serve *every* stage
regardless of tier. They are tried after the real tier matches, and the same avoid/skip/healthy/
cooldown rules apply.

### Project file context

`submit_task {files: [...]}` accepts up to 12 paths relative to `PROJECT_ROOT`
(default `/home/ubuntu/xcoder`, set it in `.env` if the tree lives elsewhere). Refused: absolute paths,
anything resolving outside `PROJECT_ROOT`, `.env*`, `data/`, `node_modules/`, `.git/`, and any path
matching `secret|key|token|\.pem$`. Limits: 60 KB per file, 200 KB total; reads are re-done at every
stage, so a review sees the current file. The prompt gets the block below **after the instructions**:

```
--- PROJECT FILES (current versions) ---
### src/notify.js
```js
<content>
```
--- END FILES ---
Return every file you change IN FULL in its own fenced block whose first line is `// file: <path>` (or `# file: <path>` for shell/yaml/md). Do not return unchanged files.
```

Refused paths are reported in the MCP reply (`· skipped .env`) and in the log.

### Staged updates (never live until approved)

When a task becomes `ready`, every fenced block whose first line is `// file: <path>` (or `# file: …`)
is extracted to `data/staging/<taskId>/<path>` with `MANIFEST.json`:
`[{path, bytes, existed, sha256_old, sha256_new}]`. Same path rules as above; refused paths are counted
in the log and never staged. Live files are untouched.

- `staged_diff {id, path?, max_chars?}` → compact unified diff (LCS, 3 context lines, 400 lines/file cap;
default 3,000 chars, `[more: offset=N]`).
- `apply_update {id}` → for each staged file: copy the live file to `data/backups/<timestamp>/<path>`
(plus `MANIFEST.json`), write the new one, then `node --check` every changed `.js`/`.mjs`/`.cjs`
(`JSON.parse` for `.json`). Any failure restores the backups, deletes the new files and returns the
error; nothing changes. On success: `applied N files, restarting`, then `process.exit(0)` after 500 ms
and systemd (`Restart=always`) brings the hub back.
- `rollback {}` → restore the newest backup set the same way (files that did not exist are deleted),
mark the set `.rolledback` so the next rollback goes one step further back, and restart.
- The dashboard shows staged tasks read-only (list + per-file diff) and has a **Rollback last update**
button; it cannot apply an update.

## 18. Troubleshooting

```bash
sudo systemctl status xcoder-hub freellmapi
journalctl -u xcoder-hub -n 120 --no-pager
ss -ltnp | grep -E '8787|3001'
curl -s -o /dev/null -w '%{http_code}\n' http://127.0.0.1:8787/
```

- `node:sqlite is unavailable` → Node < 22.5 or the flag is missing from the unit.
- Jobs stuck in `queued` → no healthy model for that tier; open Models, press **Test all**, check
  that the provider has a ready account. Remote models need a heartbeat.
- Everything routed to `not wired yet` accounts → those providers are `wired: false`; give the tier a
  working api/cli model.
- `HUB_SECRET must be 64 hex chars` → regenerate (old encrypted keys become unreadable).
