#!/usr/bin/env bash
# One-time root step: register one Freebuff CLI account in the hub and give it the
# login already made in the runner home fb-main.
set -e
cd /home/ubuntu/xcoder

# Run Node to get or create the account alias. Use a heredoc to avoid quoting hell.
ALIAS="$(sudo -u ubuntu node --input-type=module <<'NODE'
import { get, insertAccount, randomAlias } from "/home/ubuntu/xcoder/src/db.js";
const old = get("SELECT alias FROM accounts WHERE provider = ? AND kind = ?", "freebuff", "cli");
if (old) { console.log(old.alias); process.exit(0); }
const alias = randomAlias("fb");
insertAccount({ provider: "freebuff", alias, kind: "cli", homeDir: "" });
console.log(alias);
NODE
)"

# Ensure we got a non-empty alias
if [ -z "$ALIAS" ]; then
  echo "ERROR: failed to obtain Freebuff CLI account alias" >&2
  exit 1
fi

HOME_NAME="$(echo "$ALIAS" | tr '[:upper:]' '[:lower:]')"
echo "freebuff cli account: $ALIAS (runner home $HOME_NAME)"

SRC_HOME="/var/lib/xrun/homes/fb-main"
DST_HOME="/var/lib/xrun/homes/$HOME_NAME"

if [ -d "$SRC_HOME" ] && [ ! -e "$DST_HOME" ]; then
  cp -a "$SRC_HOME" "$DST_HOME"
  rm -f "$DST_HOME/driver.pid"
  chown -R xrun:xrun "$DST_HOME"
fi
