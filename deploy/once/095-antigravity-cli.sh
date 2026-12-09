#!/usr/bin/env bash
# One-time: install the Antigravity CLI (agy), which replaced Gemini CLI for personal Google sign-ins (June 2026),
# plus a headless keyring (dbus + gnome-keyring) so its sign-in can be stored per account.
set -u
export DEBIAN_FRONTEND=noninteractive
apt-get install -y -q dbus dbus-user-session gnome-keyring libsecret-1-0 curl >/dev/null 2>&1 || apt-get update -q && apt-get install -y -q dbus dbus-user-session gnome-keyring libsecret-1-0 curl || echo "keyring packages failed"
sudo -u ubuntu -H bash -c 'curl -fsSL https://antigravity.google/cli/install.sh | bash -s -- --skip-aliases --skip-path' || echo "agy install script failed"
if [ -x /home/ubuntu/.local/bin/agy ]; then ln -sf /home/ubuntu/.local/bin/agy /usr/local/bin/agy; fi
chmod +x /home/ubuntu/xcoder/bin/agy-session.sh 2>/dev/null || true
printf 'agy: '; command -v agy || echo missing
agy --version 2>&1 | head -2 || true
exit 0
