#!/usr/bin/env bash
# User decision 2026-12-05: a Freebuff account was banned after CLI automation.
# Stop all automated use of Freebuff (CLI + browser) and Arena. Reversible: re-enable accounts in the dashboard.
set -e
sudo -u ubuntu node --input-type=module <<'NODE'
import { run, logEvent } from "/home/ubuntu/xcoder/src/db.js";
const r = run("UPDATE accounts SET status = 'disabled' WHERE provider IN ('freebuff', 'freebuffweb', 'arena')");
logEvent('warn', `paused Freebuff/Arena automation: ${r.changes} accounts disabled (user decision after a ban)`);
NODE
# Remove the saved Freebuff CLI login homes so nothing can start them again by accident.
rm -rf /var/lib/xrun/homes/fb-* 2>/dev/null || true
echo "freebuff and arena automation paused"
