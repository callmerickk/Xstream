#!/bin/bash
# 0.9.2: the server has 2 cores and ~11 GB RAM (about 6 GB free), so the 14B and 30B-A3B cannot run beside the hub.
# Delete them, measure the 8B with a small context (memory-mapped, 1 GB headroom) and the 4B, keep the best (service OFF).
cat > /usr/local/sbin/xcoder-llm-small.sh <<'BENCH'
#!/bin/bash
set -u
OUT=/opt/llm/results2.txt; DIR=/opt/llm; BIN=$DIR/llama.cpp/build/bin; : > $OUT
say() { echo "$(date -u +%H:%M) $*" >> $OUT; chmod 644 $OUT; }
rm -f $DIR/models/14B.gguf $DIR/models/30B-A3B.gguf
say "deleted 14B and 30B-A3B (they need 9 and 18 GB; about $(awk '/MemAvailable/{print int($2/1048576)}' /proc/meminfo) GB RAM is free)"
[ -s $DIR/models/4B.gguf ] || nice -n 19 curl -sL --retry 3 -o $DIR/models/4B.gguf https://huggingface.co/Qwen/Qwen3-4B-GGUF/resolve/main/Qwen3-4B-Q4_K_M.gguf
ROUTE='/no_think Workers: (A) fast free 8B chat model, 2s replies; (B) strong code model on a CLI, slow, 1 job at a time; (C) image generator; (D) web search tool. Task: "Fix the crash in the Kotlin login screen and add a unit test." Reply with ONLY the letter of the best worker and one short reason.'
declare -A TG
for M in 4B 8B; do
  F=$DIR/models/$M.gguf; [ -s "$F" ] || { say "$M: download failed"; continue; }
  AV=$(awk '/MemAvailable/{print int($2/1048576)}' /proc/meminfo); FS=$(( $(stat -c %s "$F") / 1073741824 + 1 ))
  if [ $((AV - FS)) -lt 1 ]; then say "$M: skipped (file ${FS} GB, ${AV} GB RAM free)"; continue; fi
  B=$(nice -n 19 $BIN/llama-bench -m "$F" -p 300 -n 200 -t 2 -r 1 -o json 2>/dev/null)
  PP=$(echo "$B" | jq -r '[.[]|select(.n_prompt>0)][0].avg_ts|floor' 2>/dev/null); G=$(echo "$B" | jq -r '[.[]|select(.n_gen>0)][0].avg_ts*10|floor/10' 2>/dev/null)
  T0=$(date +%s.%N)
  nice -n 19 $BIN/llama-server -m "$F" -t 2 -c 2048 --host 127.0.0.1 --port 18090 >/dev/null 2>&1 & P=$!
  for i in $(seq 1 600); do curl -sf http://127.0.0.1:18090/health >/dev/null 2>&1 && break; sleep 0.5; done
  LOAD=$(python3 -c "import time;print(round(time.time()-$T0,1))")
  A0=$(date +%s.%N)
  ANS=$(curl -s http://127.0.0.1:18090/v1/chat/completions -H 'content-type: application/json' \
    -d "$(jq -n --arg q "$ROUTE" '{messages:[{role:"user",content:$q}],max_tokens:120,temperature:0.2}')" | jq -r '.choices[0].message.content' | tr '\n' ' ' | sed 's/<think>.*<\/think>//' | cut -c1-140)
  AT=$(python3 -c "import time;print(round(time.time()-$A0,1))")
  RSS=$(ps -o rss= -p $P | awk '{print int($1/1048576*10)/10}')
  kill $P; wait $P 2>/dev/null
  TG[$M]=${G:-0}
  say "$M | load ${LOAD}s | RAM ${RSS} GB (file ${FS} GB) | prompt ${PP:-?} tok/s | gen ${G:-?} tok/s | routing answer in ${AT}s: ${ANS}"
done
best=4B; awk "BEGIN{exit !(${TG[8B]:-0} >= 3)}" && best=8B
awk "BEGIN{exit !(${TG[$best]:-0} > 0)}" || { say "no model ran; nothing kept"; rm -f $DIR/models/*.gguf; exit 0; }
for M in 4B 8B; do [ "$M" != "$best" ] && rm -f $DIR/models/$M.gguf; done
cat > /etc/systemd/system/xcoder-llm.service <<UNIT
[Unit]
Description=Xcoder local model (llama.cpp, Qwen3 $best) - 127.0.0.1 only, off by default
[Service]
ExecStart=$BIN/llama-server -m $DIR/models/$best.gguf -t 2 -c 2048 --host 127.0.0.1 --port 8090
Nice=19
IOSchedulingClass=idle
CPUQuota=150%
MemoryMax=7G
[Install]
WantedBy=multi-user.target
UNIT
systemctl daemon-reload; systemctl disable xcoder-llm.service >/dev/null 2>&1 || true
say "kept: Qwen3 $best ($(du -h $DIR/models/$best.gguf | cut -f1)); service xcoder-llm on 127.0.0.1:8090 installed, OFF; $(df -BG --output=avail / | tail -1 | tr -dc 0-9) GB disk free"
BENCH
chmod +x /usr/local/sbin/xcoder-llm-small.sh
systemctl reset-failed xcoder-llm-small 2>/dev/null
systemd-run --unit=xcoder-llm-small --nice=19 -p IOSchedulingClass=idle -p CPUQuota=150% /usr/local/sbin/xcoder-llm-small.sh
echo started
