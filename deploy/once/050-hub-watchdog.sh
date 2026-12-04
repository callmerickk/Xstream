#!/usr/bin/env bash
# Watchdog: if the hub stops answering for 2 checks in a row (e.g. a bad live apply_update),
# restore the last good code from the hub-release clone (~/hub-src) and restart it.
set -euo pipefail
U=ubuntu
cat > /opt/hub-watchdog.sh <<'SH'
#!/usr/bin/env bash
STATE=/run/hub-watchdog.fails
APP=/home/ubuntu/xcoder; SRC=/home/ubuntu/hub-src
if curl -s -o /dev/null -m 8 http://127.0.0.1:8787/; then rm -f "$STATE"; exit 0; fi
n=$(( $(cat "$STATE" 2>/dev/null || echo 0) + 1 )); echo $n > "$STATE"
[ "$n" -lt 2 ] && exit 0
logger -t hub-watchdog "hub down $n checks: restoring last good code from hub-release"
rsync -a --exclude .git --exclude .env --exclude data --exclude node_modules --exclude mem "$SRC/" "$APP/"
chown -R ubuntu:ubuntu "$APP/src" "$APP/public" 2>/dev/null || true
systemctl restart xcoder-hub
rm -f "$STATE"
T=$(grep -E '^NTFY_TOPIC=' $APP/.env | cut -d= -f2-)
[ -n "$T" ] && curl -s -m 10 -H "Title: Xcoder hub restored" -d "The hub was down; the watchdog restored the last good code." "https://ntfy.sh/$T" >/dev/null || true
SH
chmod +x /opt/hub-watchdog.sh
cat > /etc/systemd/system/hub-watchdog.service <<'U1'
[Unit]
Description=Xcoder hub watchdog
[Service]
Type=oneshot
ExecStart=/opt/hub-watchdog.sh
U1
cat > /etc/systemd/system/hub-watchdog.timer <<'U2'
[Unit]
Description=Check the Xcoder hub every minute
[Timer]
OnBootSec=2min
OnUnitActiveSec=1min
[Install]
WantedBy=timers.target
U2
systemctl daemon-reload
systemctl enable --now hub-watchdog.timer
echo "watchdog installed"
