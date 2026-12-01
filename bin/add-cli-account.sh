#!/usr/bin/env bash
# Log a CLI account in with its own HOME folder, then leave the row in the hub DB.
# Usage: ~/xcoder/bin/add-cli-account.sh <freebuff|gemini|chatgpt|mistral>
set -euo pipefail

provider="${1:-}"
case "$provider" in
  freebuff) short="fb" ;;
  gemini)   short="gm" ;;
  chatgpt)  short="cg" ;;
  mistral)  short="ms" ;;
  claude)   short="cl" ;;
  *)
    echo "usage: $0 <freebuff|gemini|chatgpt|mistral|claude>" >&2
    exit 2
    ;;
esac

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

NODE_ARGS=()
if ! node -e "require('node:sqlite')" >/dev/null 2>&1; then
  NODE_ARGS+=(--experimental-sqlite)
fi

export HUB_ROOT="$ROOT"
export HUB_PROVIDER="$provider"
export HUB_SHORT="$short"

alias="$(
  node "${NODE_ARGS[@]}" --input-type=module -e '
    import fs from "node:fs";
    import path from "node:path";
    const { insertAccount, randomAlias, HOMES_DIR } = await import(process.env.HUB_ROOT + "/src/db.js");
    const provider = process.env.HUB_PROVIDER;
    const short = process.env.HUB_SHORT;
    const alias = randomAlias(short);
    const home = path.join(HOMES_DIR, alias);
    fs.mkdirSync(home, { recursive: true });
    insertAccount({ provider, alias, kind: "cli", homeDir: home });
    console.log(alias);
  '
)"

home="$ROOT/data/homes/$alias"

set_status() {
  HUB_ALIAS="$alias" HUB_STATUS="$1" node "${NODE_ARGS[@]}" --input-type=module -e '
    const { run } = await import(process.env.HUB_ROOT + "/src/db.js");
    run("UPDATE accounts SET status = ? WHERE alias = ?", process.env.HUB_STATUS, process.env.HUB_ALIAS);
  '
}

echo
echo "Created $provider account: $alias"
echo "Isolated HOME: $home"
echo "Finish the login below (Ctrl-C is fine, the account row stays)."
echo

case "$provider" in
  freebuff) cmd="freebuff" ;;
  gemini)   cmd="gemini" ;;
  chatgpt)  cmd="codex login" ;;
  mistral)  cmd="mistral" ;;
  claude)   cmd="claude" ;;
esac

binary="${cmd%% *}"
if ! command -v "$binary" >/dev/null 2>&1; then
  echo "ERROR: '$binary' is not on PATH. Install it, then run: HOME=\"$home\" $cmd" >&2
  set_status disabled
  echo "Account $alias was created and is disabled until the login succeeds." >&2
  exit 1
fi

set +e
HOME="$home" $cmd
status=$?
set -e

echo
if [ "$status" -eq 0 ]; then
  set_status ready
  echo "Login finished. Account alias: $alias (ready)"
else
  set_status disabled
  echo "Login exited with code $status. Re-run: HOME=\"$home\" $cmd"
  echo "Account $alias is disabled until the login succeeds."
fi
