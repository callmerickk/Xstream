#!/bin/bash
# One-time: virtual screen + browser view (noVNC) + Chromium + webbridge service, behind Caddy basic_auth.
set -e
U=ubuntu; HOME_U=/home/$U; APP=$HOME_U/xcoder/webbridge
HOSTIP=130-210-108-240.sslip.io
echo "== packages"
apt-get update -q
apt-get install -y -q xvfb x11vnc novnc websockify openbox fonts-noto fonts-noto-color-emoji >/dev/null
echo "== chromium (playwright build, shared path)"
mkdir -p /opt/pw-browsers && chown $U:$U /opt/pw-browsers
sudo -u $U -H env PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers npx -y playwright@1.49.1 install chromium
npx -y playwright@1.49.1 install-deps chromium >/dev/null
echo "== services"
cat > /etc/systemd/system/wb-xvfb.service <<UNIT
[Unit]
Description=Virtual screen for webbridge
[Service]
User=$U
ExecStart=/usr/bin/Xvfb :99 -screen 0 1280x800x24 -nolisten tcp
Restart=always
[Install]
WantedBy=multi-user.target
UNIT
cat > /etc/systemd/system/wb-wm.service <<UNIT
[Unit]
Description=Window manager for webbridge screen
After=wb-xvfb.service
Requires=wb-xvfb.service
[Service]
User=$U
Environment=DISPLAY=:99
ExecStart=/usr/bin/openbox
Restart=always
[Install]
WantedBy=multi-user.target
UNIT
cat > /etc/systemd/system/wb-vnc.service <<UNIT
[Unit]
Description=VNC of webbridge screen (localhost only)
After=wb-xvfb.service
Requires=wb-xvfb.service
[Service]
User=$U
ExecStart=/usr/bin/x11vnc -display :99 -localhost -forever -shared -nopw -quiet -rfbport 5999
Restart=always
[Install]
WantedBy=multi-user.target
UNIT
cat > /etc/systemd/system/wb-novnc.service <<UNIT
[Unit]
Description=Browser view (noVNC) for webbridge
After=wb-vnc.service
[Service]
User=$U
ExecStart=/usr/bin/websockify --web=/usr/share/novnc 127.0.0.1:6080 127.0.0.1:5999
Restart=always
[Install]
WantedBy=multi-user.target
UNIT
cat > /etc/systemd/system/webbridge.service <<UNIT
[Unit]
Description=webbridge (chat websites as a local API)
After=wb-xvfb.service wb-wm.service
ConditionPathExists=$APP/server.js
[Service]
User=$U
WorkingDirectory=$APP
Environment=DISPLAY=:99
Environment=PLAYWRIGHT_BROWSERS_PATH=/opt/pw-browsers
Environment=WB_CHANNEL=
ExecStartPre=/usr/bin/npm install --omit=dev --no-audit --no-fund
ExecStart=/usr/bin/node server.js
Restart=always
RestartSec=5
[Install]
WantedBy=multi-user.target
UNIT
systemctl daemon-reload
systemctl enable --now wb-xvfb wb-wm wb-vnc wb-novnc webbridge
echo "== caddy"
python3 - <<'PY'
import re
p='/etc/caddy/Caddyfile'; s=open(p).read()
if 'bridge.130-210-108-240' not in s:
    creds=re.search(r'basic_auth\s*\{\s*([^\n{}]+?)\s*\}', s).group(1).strip()
    for host,port in (('bridge',4545),('view',6080)):
        s+=f'\n{host}.130-210-108-240.sslip.io {{\n\tbasic_auth {{\n\t\t{creds}\n\t}}\n\treverse_proxy 127.0.0.1:{port} {{\n\t\tflush_interval -1\n\t}}\n}}\n'
    open(p,'w').write(s)
PY
caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
systemctl reload caddy
echo "== status"
systemctl is-active wb-xvfb wb-wm wb-vnc wb-novnc webbridge || true
