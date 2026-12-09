#!/usr/bin/env bash
# One-time: report agy's options and what a signed-out headless run says (as hub events, 140 chars each).
set -u
OUT=/tmp/agy-probe.log
sudo -u ubuntu -H bash -c 'agy --help 2>&1 | head -60; echo "--- run:"; mkdir -p /tmp/agyprobe && HOME=/tmp/agyprobe timeout 40 /home/ubuntu/xcoder/bin/agy-session.sh -p "Reply with OK" < /dev/null 2>&1 | tail -15' > "$OUT" 2>&1
cd /home/ubuntu/xcoder && sudo -u ubuntu node --input-type=module -e '
  const fs = await import("node:fs");
  const { logEvent } = await import("/home/ubuntu/xcoder/src/db.js");
  const t = fs.readFileSync("/tmp/agy-probe.log", "utf8").replace(/\x1b\[[0-9;?]*[A-Za-z]/g, "").replace(/\s+/g, " ").slice(0, 2800);
  for (let i = 0; i < t.length; i += 130) logEvent("info", `agy probe ${i / 130 + 1}: ${t.slice(i, i + 130)}`);
' || true
exit 0
