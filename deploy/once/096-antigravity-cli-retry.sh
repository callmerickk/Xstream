#!/usr/bin/env bash
# One-time: finish the Antigravity CLI install (095 left no agy on PATH) and report what happened as a hub event.
set -u
LOG=/tmp/agy-install.log
: > "$LOG"
found="$(find /home/ubuntu /root /opt /usr/local -maxdepth 5 -type f -name agy 2>/dev/null | head -1)"
if [ -z "$found" ]; then
  sudo -u ubuntu -H bash -c 'curl -fsSL https://antigravity.google/cli/install.sh -o /tmp/agy-install.sh && bash /tmp/agy-install.sh --skip-aliases --skip-path' >> "$LOG" 2>&1 || echo "install exit $?" >> "$LOG"
  found="$(find /home/ubuntu /root /opt /usr/local -maxdepth 5 -type f -name agy 2>/dev/null | head -1)"
fi
if [ -n "$found" ]; then
  chmod a+rx "$found" 2>/dev/null || true
  ln -sf "$found" /usr/local/bin/agy
  echo "agy at $found; version: $("$found" --version 2>&1 | head -1)" >> "$LOG"
else
  echo "agy not found after install" >> "$LOG"
fi
MSG="$(tail -c 700 "$LOG" | tr '\n' ' ' | sed 's/[^[:print:]]//g')"
cd /home/ubuntu/xcoder && sudo -u ubuntu env AGY_MSG="$MSG" node --input-type=module -e '
  const { logEvent } = await import("/home/ubuntu/xcoder/src/db.js");
  logEvent("info", "agy install: " + process.env.AGY_MSG);
' || true
exit 0
