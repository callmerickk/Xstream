#!/usr/bin/env bash
# One-time root step: xrun runs runner.mjs straight from the repo (read-only bind),
# and restarts by itself whenever that file changes. No more copies to /opt/xrun.
set -euo pipefail

# --- Configurable paths ---
REPO_ROOT="${REPO_ROOT:-/home/ubuntu/xcoder}"
RUNNER_DIR="${REPO_ROOT}/runner"
RUNNER_FILE="${RUNNER_DIR}/runner.mjs"
SERVICE_NAME="xrun"

# --- Pre-flight checks ---
if [[ $EUID -ne 0 ]]; then
  echo "This script must run as root (sudo)." >&2
  exit 1
fi

if [[ ! -f "${RUNNER_FILE}" ]]; then
  echo "Runner file not found: ${RUNNER_FILE}" >&2
  exit 1
fi

if ! systemctl list-unit-files "${SERVICE_NAME}.service" | grep -q "${SERVICE_NAME}.service"; then
  echo "Base service ${SERVICE_NAME}.service does not exist. Create it first." >&2
  exit 1
fi

# --- Drop-in: run directly from repo, read-only ---
mkdir -p "/etc/systemd/system/${SERVICE_NAME}.service.d"
cat > "/etc/systemd/system/${SERVICE_NAME}.service.d/live.conf" <<'UNIT'
[Service]
# Make /home inaccessible except for our explicit bind mount
ProtectHome=tmpfs
# Bind the runner directory read-only
BindReadOnlyPaths=/home/ubuntu/xcoder/runner
# Override ExecStart to run from the repo
ExecStart=
ExecStart=/usr/bin/node /home/ubuntu/xcoder/runner/runner.mjs
UNIT

# --- Path unit: watch runner.mjs for changes ---
cat > /etc/systemd/system/xrun-reload.path <<'UNIT'
[Unit]
Description=Restart xrun when runner.mjs changes
[Path]
PathChanged=/home/ubuntu/xcoder/runner/runner.mjs
[Install]
WantedBy=multi-user.target
UNIT

# --- Service unit: triggered by path unit ---
cat > /etc/systemd/system/xrun-reload.service <<'UNIT'
[Unit]
Description=Restart xrun
[Service]
Type=oneshot
ExecStart=/usr/bin/systemctl restart xrun
UNIT

# --- Activate ---
systemctl daemon-reload
systemctl enable --now xrun-reload.path
systemctl restart xrun

# Wait for xrun to become active (max 10s)
for _ in {1..20}; do
  if systemctl is-active --quiet xrun; then
    echo "xrun is active"
    exit 0
  fi
  sleep 0.5
done

echo "xrun failed to become active" >&2
systemctl status xrun --no-pager >&2
exit 1
