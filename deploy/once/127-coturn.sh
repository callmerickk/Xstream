#!/bin/bash
# Xconnect calls relay: coturn with TURN REST credentials (shared secret, the hub hands out 12 h passwords).
# Ports: 3478 udp+tcp (STUN/TURN), relay range 49160-49260 udp. Media stays end-to-end encrypted (DTLS-SRTP).
set -e
export DEBIAN_FRONTEND=noninteractive
HUB_DIR="$(cd "$(dirname "$0")/../.." && pwd)"
ENV="$HUB_DIR/.env"
command -v turnserver >/dev/null || { apt-get update -qq; apt-get install -y -qq coturn; }
SECRET=$(grep -E '^XCONNECT_TURN_SECRET=' "$ENV" 2>/dev/null | cut -d= -f2-)
if [ -z "$SECRET" ]; then SECRET=$(openssl rand -hex 32); echo "XCONNECT_TURN_SECRET=$SECRET" >> "$ENV"; fi
PRIV=$(hostname -I | awk '{print $1}')
PUB=$(curl -s --max-time 8 https://api.ipify.org || echo 130.210.108.240)
grep -q '^XCONNECT_TURN_HOST=' "$ENV" || echo "XCONNECT_TURN_HOST=$PUB" >> "$ENV"
cat > /etc/turnserver.conf <<CONF
listening-port=3478
listening-ip=$PRIV
relay-ip=$PRIV
external-ip=$PUB/$PRIV
min-port=49160
max-port=49260
fingerprint
use-auth-secret
static-auth-secret=$SECRET
realm=xconnect
total-quota=60
user-quota=6
stale-nonce=600
no-multicast-peers
no-cli
no-tlsv1
no-tlsv1_1
denied-peer-ip=10.0.0.0-10.255.255.255
denied-peer-ip=172.16.0.0-172.31.255.255
denied-peer-ip=192.168.0.0-192.168.255.255
denied-peer-ip=127.0.0.0-127.255.255.255
denied-peer-ip=169.254.0.0-169.254.255.255
log-file=/var/log/turnserver.log
simple-log
CONF
sed -i 's/^#\?TURNSERVER_ENABLED=.*/TURNSERVER_ENABLED=1/' /etc/default/coturn 2>/dev/null || true
# Oracle's Ubuntu image rejects everything but ssh/http(s) in iptables: open the TURN ports (before the REJECT rule).
for rule in "-p udp --dport 3478" "-p tcp --dport 3478" "-p udp --dport 49160:49260"; do
  iptables -C INPUT $rule -j ACCEPT 2>/dev/null || iptables -I INPUT 5 $rule -j ACCEPT
done
command -v netfilter-persistent >/dev/null && netfilter-persistent save >/dev/null 2>&1 || true
systemctl enable coturn >/dev/null 2>&1 || true
systemctl restart coturn
sleep 1
systemctl is-active coturn && echo "coturn running on $PUB:3478 (relay 49160-49260)"
exit 0
