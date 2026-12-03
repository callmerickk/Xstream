#!/usr/bin/env bash
set -e

id xrun || useradd --system --home /var/lib/xrun --shell /usr/sbin/nologin xrun

mkdir -p /var/lib/xrun
chown xrun:xrun /var/lib/xrun
chmod 700 /var/lib/xrun

apt-get install -y -q python3 python3-numpy python3-pandas python3-matplotlib python3-requests >/dev/null || true

if [ ! -f /etc/xrun.env ]; then
  T=$(openssl rand -hex 32)
  printf 'XRUN_TOKEN=%s\n' "$T" > /etc/xrun.env
  chmod 600 /etc/xrun.env
  if [ -f /home/ubuntu/xcoder/.env ] && ! grep -q '^XRUN_TOKEN=' /home/ubuntu/xcoder/.env; then
    printf 'XRUN_TOKEN=%s\n' "$T" >> /home/ubuntu/xcoder/.env
  fi
fi

install -D -o root -g root -m 644 /home/ubuntu/xcoder/runner/runner.mjs /opt/xrun/runner.mjs

cat > /etc/systemd/system/xrun.service <<'UNIT'
[Unit]
Description=Xcoder Python runner
After=network-online.target

[Service]
User=xrun
Group=xrun
EnvironmentFile=/etc/xrun.env
ExecStart=/usr/bin/node /opt/xrun/runner.mjs
Restart=always
RestartSec=3
NoNewPrivileges=true
ProtectSystem=strict
ProtectHome=true
PrivateTmp=true
PrivateDevices=true
ReadWritePaths=/var/lib/xrun
ProtectKernelTunables=true
ProtectKernelModules=true
ProtectControlGroups=true
RestrictSUIDSGID=true
LockPersonality=true
MemoryMax=1500M
CPUQuota=150%
TasksMax=128
IPAddressDeny=169.254.0.0/16

[Install]
WantedBy=multi-user.target
UNIT

systemctl daemon-reload
systemctl enable --now xrun
sleep 2
systemctl is-active xrun
