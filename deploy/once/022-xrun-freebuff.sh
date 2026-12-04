#!/usr/bin/env bash
# One-time root step: Freebuff CLI + terminal reader for the xrun runner, and refresh the runner copy.
set -euo pipefail

# Ensure xrun user/group exists
if ! id -u xrun >/dev/null 2>&1; then
  echo "ERROR: user 'xrun' does not exist" >&2
  exit 1
fi
if ! getent group xrun >/dev/null 2>&1; then
  echo "ERROR: group 'xrun' does not exist" >&2
  exit 1
fi

mkdir -p /var/lib/xrun/homes
chown xrun:xrun /var/lib/xrun/homes
chmod 700 /var/lib/xrun/homes

# Update package list and install python3-pyte (for terminal reading)
apt-get update -qq
apt-get install -y -q python3-pyte

# Install freebuff CLI globally (requires Node/npm)
if command -v npm >/dev/null 2>&1; then
  npm install -g freebuff@latest
else
  echo "ERROR: npm not found; cannot install freebuff" >&2
  exit 1
fi

# Copy runner.mjs to production location
SRC="/home/ubuntu/xcoder/runner/runner.mjs"
DST="/opt/xrun/runner.mjs"
if [[ ! -f "$SRC" ]]; then
  echo "ERROR: source runner not found at $SRC" >&2
  exit 1
fi
install -D -o root -g root -m 644 "$SRC" "$DST"

# Restart and verify service
systemctl restart xrun

# Wait for service to become active (max 10s)
for _ in {1..10}; do
  if systemctl is-active --quiet xrun; then
    break
  fi
  sleep 1
done

systemctl is-active xrun

# Verify freebuff is on PATH
command -v freebuff
