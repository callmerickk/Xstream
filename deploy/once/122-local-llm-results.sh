#!/bin/bash
# 0.9.2: when the local-model test finishes, copy its results where the hub's python runner can read them.
ROOT="${HUB_ROOT:-/home/ubuntu/xcoder}"
for i in $(seq 1 240); do systemctl is-active --quiet xcoder-llm-bench || break; sleep 30; done
mkdir -p /opt/llm
{ cat "$ROOT/data/logs/llm-bench.txt" 2>/dev/null; echo "--- unit state: $(systemctl is-active xcoder-llm-bench 2>&1)"; journalctl -u xcoder-llm-bench --no-pager -n 30 2>/dev/null; } > /opt/llm/results.txt
chmod 644 /opt/llm/results.txt
echo copied
