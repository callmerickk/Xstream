#!/usr/bin/env bash
# xcoder hub one-time setup. Idempotent: safe to re-run.
# Run from ~/xcoder as the ubuntu user:  ./setup.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"

say()  { printf '\n== %s\n' "$*"; }
warn() { printf 'WARN: %s\n' "$*" >&2; }
die()  { printf 'ERROR: %s\n' "$*" >&2; exit 1; }

# --- 0. preflight -----------------------------------------------------------
[ "$(id -u)" -ne 0 ] || die "run this as the ubuntu user, not root"
command -v node >/dev/null 2>&1 || die "node is not installed"
NODE_MAJOR="$(node -p 'Number(process.versions.node.split(".")[0])')"
[ "$NODE_MAJOR" -ge 22 ] || die "node 22+ is required (found $(node -v))"
command -v openssl >/dev/null 2>&1 || die "openssl is required"
command -v git >/dev/null 2>&1 || die "git is required"
command -v curl >/dev/null 2>&1 || die "curl is required"

NODE_FLAGS=""
if ! node -e "require('node:sqlite')" >/dev/null 2>&1; then
  NODE_FLAGS="--experimental-sqlite"
  warn "this node build needs --experimental-sqlite for node:sqlite; adding it to the unit"
fi

chmod +x bin/add-cli-account.sh setup.sh 2>/dev/null || true

# --- 1. npm install ---------------------------------------------------------
say "npm install"
if [ -f package-lock.json ]; then
  npm ci --no-audit --no-fund
else
  npm install --no-audit --no-fund
fi

# --- 2. .env ----------------------------------------------------------------
ask() {
  local __name="$1" __label="$2" __secret="${3:-no}" __value=""
  if [ -n "${!__name:-}" ]; then return 0; fi
  if [ ! -t 0 ]; then
    printf -v "$__name" '%s' ""
    warn "$__label not provided and stdin is not a terminal"
    return 0
  fi
  if [ "$__secret" = yes ]; then
    read -r -s -p "$__label: " __value || true
    printf '\n'
  else
    read -r -p "$__label: " __value || true
  fi
  printf -v "$__name" '%s' "$__value"
}

sq() { printf '%s' "$1" | sed "s/'/'\\\\''/g"; }

ENV_FILE="$ROOT/.env"
if [ ! -f "$ENV_FILE" ]; then
  say "creating .env"
  : "${HUB_HOST:=}"
  : "${DASH_PASSWORD:=}"
  : "${NTFY_TOPIC:=}"

  ask HUB_HOST "Public hostname (e.g. 1-2-3-4.sslip.io)"
  ask DASH_PASSWORD "Dashboard password" yes
  ask NTFY_TOPIC "ntfy topic (private, e.g. xcoder-8f3k2)"

  [ -n "$HUB_HOST" ] || die "HUB_HOST is required"
  [ -n "$DASH_PASSWORD" ] || die "DASH_PASSWORD is required"
  [ -n "$NTFY_TOPIC" ] || warn "NTFY_TOPIC is empty: the phone will not ring"

  : "${HUB_SECRET:=$(openssl rand -hex 32)}"
  : "${MCP_TOKEN:=$(openssl rand -hex 24)}"
  : "${WORKER_TOKEN:=$(openssl rand -hex 24)}"
  : "${FREELLMAPI_BASE:=http://127.0.0.1:3001/v1}"
  : "${FREELLMAPI_KEY:=}"

  umask 077
  cat > "$ENV_FILE" <<EOF
HUB_HOST='$(sq "$HUB_HOST")'
HUB_PORT=8787
HUB_SECRET='$(sq "$HUB_SECRET")'
DASH_PASSWORD='$(sq "$DASH_PASSWORD")'
MCP_TOKEN='$(sq "$MCP_TOKEN")'
WORKER_TOKEN='$(sq "$WORKER_TOKEN")'
NTFY_TOPIC='$(sq "$NTFY_TOPIC")'
NTFY_SERVER='https://ntfy.sh'
FREELLMAPI_BASE='$(sq "$FREELLMAPI_BASE")'
FREELLMAPI_KEY='$(sq "$FREELLMAPI_KEY")'
EOF
  echo "wrote $ENV_FILE"
else
  echo ".env already exists, keeping it"
fi
chmod 600 "$ENV_FILE"

set -a
# shellcheck disable=SC1090
. "$ENV_FILE"
set +a

[ -n "${HUB_HOST:-}" ] || die "HUB_HOST is empty in $ENV_FILE"
[ -n "${HUB_SECRET:-}" ] || die "HUB_SECRET is empty in $ENV_FILE"

# --- 3. data dirs -----------------------------------------------------------
say "data dirs"
mkdir -p data/homes data/work data/logs data/out data/staging data/backups
chmod 700 data data/homes

# --- 4. FreeLLMAPI ----------------------------------------------------------
say "FreeLLMAPI"
FL_DIR="$HOME/freellmapi"
if [ ! -d "$FL_DIR/.git" ]; then
  git clone --depth 1 https://github.com/tashfeenahmed/freellmapi "$FL_DIR" \
    || warn "FreeLLMAPI clone failed; install it manually into $FL_DIR"
fi

# FreeLLMAPI keeps its own settings in .env; create it from the example if missing.
if [ -d "$FL_DIR" ] && [ ! -f "$FL_DIR/.env" ] && [ -f "$FL_DIR/.env.example" ]; then
  cp "$FL_DIR/.env.example" "$FL_DIR/.env"
  echo "FreeLLMAPI: copied .env.example -> .env"
fi

FL_EXEC=""
if [ -f "$FL_DIR/package.json" ]; then
  (
    cd "$FL_DIR"
    if [ -f package-lock.json ]; then
      npm ci --no-audit --no-fund || npm install --no-audit --no-fund
    else
      npm install --no-audit --no-fund
    fi
    if node -e "process.exit(require('./package.json').scripts?.build ? 0 : 1)"; then
      npm run build || warn "FreeLLMAPI build failed"
    fi
  )
  # FreeLLMAPI has no `npm start`: its server entry point is server/dist/index.js.
  if [ -f "$FL_DIR/server/dist/index.js" ]; then
    FL_EXEC="/usr/bin/node $FL_DIR/server/dist/index.js"
    echo "FreeLLMAPI entry: server/dist/index.js"
  elif node -e "process.exit(require('$FL_DIR/package.json').scripts?.start ? 0 : 1)"; then
    FL_EXEC="/usr/bin/npm start"
    warn "FreeLLMAPI has no server/dist/index.js; using its npm start script"
  else
    FL_MAIN="$(node -p "require('$FL_DIR/package.json').main || 'index.js'")"
    FL_EXEC="/usr/bin/node $FL_DIR/$FL_MAIN"
    warn "FreeLLMAPI has neither server/dist/index.js nor a start script; using main"
  fi
else
  warn "FreeLLMAPI is not installed (no package.json); freellmapi.service will fail until it is"
fi

# --- 5. systemd units -------------------------------------------------------
say "systemd units"
sudo install -m 0644 deploy/xcoder-hub.service /etc/systemd/system/xcoder-hub.service
sudo install -m 0644 deploy/freellmapi.service /etc/systemd/system/freellmapi.service

sudo sed -i "s|/home/ubuntu/xcoder|$ROOT|g" /etc/systemd/system/xcoder-hub.service
sudo sed -i "s|/home/ubuntu/freellmapi|$FL_DIR|g" /etc/systemd/system/freellmapi.service
sudo sed -i "s|/home/ubuntu|$HOME|g" /etc/systemd/system/xcoder-hub.service /etc/systemd/system/freellmapi.service

if [ -n "$NODE_FLAGS" ]; then
  sudo sed -i "s|^ExecStart=/usr/bin/node |ExecStart=/usr/bin/node $NODE_FLAGS |" /etc/systemd/system/xcoder-hub.service
fi
if [ -n "$FL_EXEC" ] && [ "$FL_EXEC" != "/usr/bin/npm start" ]; then
  sudo sed -i "s|^ExecStart=.*|ExecStart=$FL_EXEC|" /etc/systemd/system/freellmapi.service
fi

# --- 6. Caddy ---------------------------------------------------------------
say "caddy"
if [ -f /etc/caddy/Caddyfile ]; then
  BACKUP="/etc/caddy/Caddyfile.bak.$(date +%Y%m%d%H%M%S)"
  sudo cp -a /etc/caddy/Caddyfile "$BACKUP"
  echo "previous Caddyfile kept at $BACKUP"
else
  sudo mkdir -p /etc/caddy
fi

TEMPLATE="$(cat deploy/Caddyfile.template)"
RENDERED="${TEMPLATE//__HUB_HOST__/$HUB_HOST}"
printf '%s\n' "$RENDERED" | sudo tee /etc/caddy/Caddyfile >/dev/null
sudo caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
sudo systemctl reload caddy || sudo systemctl restart caddy

# --- 7. services ------------------------------------------------------------
say "services"
sudo systemctl daemon-reload
sudo systemctl enable freellmapi >/dev/null 2>&1 || warn "could not enable freellmapi"
sudo systemctl enable xcoder-hub >/dev/null 2>&1 || warn "could not enable xcoder-hub"
sudo systemctl restart freellmapi || warn "freellmapi did not start (journalctl -u freellmapi -n 50)"
sudo systemctl restart xcoder-hub || warn "xcoder-hub did not start (journalctl -u xcoder-hub -n 50)"
sleep 2
sudo systemctl is-active --quiet xcoder-hub && echo "xcoder-hub: active" || warn "xcoder-hub is NOT active"
sudo systemctl is-active --quiet freellmapi && echo "freellmapi: active" || warn "freellmapi is NOT active"

# --- 8. test ring -----------------------------------------------------------
say "test ring"
if [ -n "${NTFY_TOPIC:-}" ]; then
  if curl -fsS -m 10 \
      -H "Title: xcoder hub" -H "Priority: 3" -H "Tags: robot" \
      --data-binary "Hub is online" \
      "${NTFY_SERVER:-https://ntfy.sh}/${NTFY_TOPIC}" >/dev/null; then
    echo "ring sent to $NTFY_SERVER/$NTFY_TOPIC"
  else
    warn "ring failed; check NTFY_TOPIC and outbound https"
  fi
else
  warn "no NTFY_TOPIC, skipping the ring"
fi

# --- 9. summary -------------------------------------------------------------
say "done"
cat <<EOF
Dashboard : https://${HUB_HOST}
MCP URL   : https://${HUB_HOST}/mcp/${MCP_TOKEN}

FreeLLMAPI UI (never public; tunnel from your laptop):
  ssh -L 3001:127.0.0.1:3001 <user>@<server>
  then open http://127.0.0.1:3001 and create a token
  put that token in ~/xcoder/.env as FREELLMAPI_KEY, or add a per-account key in the dashboard

Log in a CLI account (own HOME per account):
  ~/xcoder/bin/add-cli-account.sh freebuff

Status:
  sudo systemctl status xcoder-hub freellmapi
  journalctl -u xcoder-hub -n 100 --no-pager
EOF
