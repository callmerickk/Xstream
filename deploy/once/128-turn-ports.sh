#!/bin/bash
# Xconnect calls relay: use UDP 49152-49200, the range Oracle's security list and iptables already allow
# (probed 26 Dec 2026: 49152-49200 reachable, 49201+ filtered). Approved by the owner 26 Dec.
CONF=/etc/turnserver.conf
[ -f "$CONF" ] || { echo "no $CONF"; exit 1; }
cp -p "$CONF" "$CONF.bak-128"
sed -i 's/^min-port=.*/min-port=49152/; s/^max-port=.*/max-port=49200/; s/^total-quota=.*/total-quota=48/' "$CONF"
systemctl restart coturn; sleep 2
if ! systemctl is-active --quiet coturn; then
  cp -p "$CONF.bak-128" "$CONF"; systemctl restart coturn
  echo "coturn did not start with the new range, old settings restored"; exit 1
fi
echo "coturn running, relay 49152-49200"
exit 0
