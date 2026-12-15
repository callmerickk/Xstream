#!/bin/bash
# 0.9.2: one-time local-model test (owner approved). Runs DETACHED at the lowest priority (nice 19, idle I/O, 3 threads)
# so the hub is never starved. llama.cpp (llama-server / llama-bench) on ARM CPU; Qwen3 8B / 14B / 30B-A3B Q4_K_M.
# Keeps >= 20 GB disk free, measures load time, RAM, prompt + generation speed and one routing answer each, keeps the
# best model with a 127.0.0.1-only systemd service that is OFF by default, deletes the others.
# Results: $HUB_ROOT/data/logs/llm-bench.txt (the hub copies new lines into its events).
set -u
ROOT="${HUB_ROOT:-/home/ubuntu/xcoder}"
OUT="$ROOT/data/logs/llm-bench.txt"; mkdir -p "$(dirname "$OUT")"
cat > /usr/local/sbin/xcoder-llm-bench.sh <<'BENCH'
#!/bin/bash
set -u
OUT="$1"; DIR=/opt/llm; mkdir -p $DIR/models
say() { echo "$(date -u +%H:%M) $*" >> "$OUT"; }
NICE="nice -n 19 ionice -c3"
say "start: $(nproc) cores, $(free -g | awk '/Mem:/{print $2}') GB RAM, $(df -BG --output=avail / | tail -1 | tr -dc 0-9) GB disk free, arch $(uname -m)"
say "magnitude: a browser-automation agent framework (needs an outside model), not a model runtime -> using llama.cpp"
apt-get update -qq >/dev/null 2>&1; apt-get install -y -qq build-essential cmake git curl jq >/dev/null 2>&1
if [ ! -x $DIR/llama.cpp/build/bin/llama-server ]; then
  rm -rf $DIR/llama.cpp; git clone -q --depth 1 https://github.com/ggml-org/llama.cpp $DIR/llama.cpp || { say "FAIL: clone llama.cpp"; exit 1; }
  cd $DIR/llama.cpp && $NICE cmake -B build -DGGML_NATIVE=ON -DLLAMA_CURL=OFF -DCMAKE_BUILD_TYPE=Release >/dev/null 2>&1 \
    && $NICE cmake --build build -j3 --target llama-server llama-bench >/dev/null 2>&1 || { say "FAIL: llama.cpp build"; exit 1; }
fi
say "llama.cpp built ($(cd $DIR/llama.cpp && git rev-parse --short HEAD))"
BIN=$DIR/llama.cpp/build/bin
declare -A URL=(
  [8B]="https://huggingface.co/Qwen/Qwen3-8B-GGUF/resolve/main/Qwen3-8B-Q4_K_M.gguf"
  [14B]="https://huggingface.co/Qwen/Qwen3-14B-GGUF/resolve/main/Qwen3-14B-Q4_K_M.gguf"
  [30B-A3B]="https://huggingface.co/Qwen/Qwen3-30B-A3B-GGUF/resolve/main/Qwen3-30B-A3B-Q4_K_M.gguf"
)
PROMPT_WORDS=$(python3 -c "print(' '.join(['The hub has many workers and tasks to plan carefully.']*28))")
ROUTE='/no_think Workers: (A) fast free 8B chat model, 2s replies; (B) strong code model on a CLI, slow, 1 job at a time; (C) image generator; (D) web search tool. Task: "Fix the crash in the Kotlin login screen and add a unit test." Reply with ONLY the letter of the best worker and one short reason.'
declare -A TG
for M in 8B 14B 30B-A3B; do
  F=$DIR/models/$M.gguf
  if [ ! -s "$F" ]; then
    SZ=$(curl -sIL "${URL[$M]}" | awk 'tolower($1)=="content-length:"{v=$2} END{print int(v/1073741824)+1}')
    FREE=$(df -BG --output=avail / | tail -1 | tr -dc 0-9)
    if [ $((FREE - SZ)) -lt 20 ]; then say "$M: skipped (needs ${SZ} GB, ${FREE} GB free, keeping 20 GB)"; continue; fi
    $NICE curl -sL --retry 3 -o "$F" "${URL[$M]}" || { say "$M: download failed"; rm -f "$F"; continue; }
  fi
  AV=$(awk '/MemAvailable/{print int($2/1048576)}' /proc/meminfo); FS=$(( $(stat -c %s "$F") / 1073741824 + 1 ))
  if [ $((AV - FS)) -lt 4 ]; then say "$M: skipped run (file ${FS} GB, only ${AV} GB RAM available)"; continue; fi
  B=$($NICE $BIN/llama-bench -m "$F" -p 300 -n 200 -t 3 -r 1 -o json 2>/dev/null)
  PP=$(echo "$B" | jq -r '[.[]|select(.n_prompt>0)][0].avg_ts|floor' 2>/dev/null); G=$(echo "$B" | jq -r '[.[]|select(.n_gen>0)][0].avg_ts*10|floor/10' 2>/dev/null)
  T0=$(date +%s.%N)
  $NICE $BIN/llama-server -m "$F" -t 3 -c 4096 --host 127.0.0.1 --port 18090 >/dev/null 2>&1 &
  P=$!
  for i in $(seq 1 600); do curl -sf http://127.0.0.1:18090/health >/dev/null 2>&1 && break; sleep 0.5; done
  LOAD=$(python3 -c "import time;print(round(time.time()-$T0,1))")
  ANS=$(curl -s http://127.0.0.1:18090/v1/chat/completions -H 'content-type: application/json' \
    -d "$(jq -n --arg q "$ROUTE" '{messages:[{role:"user",content:$q}],max_tokens:120,temperature:0.2}')" | jq -r '.choices[0].message.content' | tr '\n' ' ' | sed 's/<think>.*<\/think>//' | cut -c1-160)
  RSS=$(ps -o rss= -p $P | awk '{print int($1/1048576*10)/10}')
  kill $P; wait $P 2>/dev/null
  TG[$M]=${G:-0}
  say "$M | load ${LOAD}s | RAM ${RSS} GB (file ${FS} GB) | prompt ${PP:-?} tok/s | gen ${G:-?} tok/s | route: ${ANS}"
done
# best: the 30B-A3B MoE if it generates at >= 70% of the 8B's speed, else the 8B (dense 14B only if nothing else ran)
best=""
g8=${TG[8B]:-0}; g30=${TG[30B-A3B]:-0}; g14=${TG[14B]:-0}
if awk "BEGIN{exit !($g30 > 0 && $g30 >= 0.7*$g8)}"; then best=30B-A3B; elif awk "BEGIN{exit !($g8 > 0)}"; then best=8B; elif awk "BEGIN{exit !($g14 > 0)}"; then best=14B; fi
[ -z "$best" ] && { say "no model ran; nothing kept"; exit 0; }
for M in 8B 14B 30B-A3B; do [ "$M" != "$best" ] && rm -f $DIR/models/$M.gguf; done
cat > /etc/systemd/system/xcoder-llm.service <<UNIT
[Unit]
Description=Xcoder local model (llama.cpp, Qwen3 $best) - 127.0.0.1 only, off by default
After=network.target
[Service]
ExecStart=$BIN/llama-server -m $DIR/models/$best.gguf -t 3 -c 4096 --host 127.0.0.1 --port 8090
Nice=19
IOSchedulingClass=idle
CPUQuota=300%
Restart=on-failure
[Install]
WantedBy=multi-user.target
UNIT
systemctl daemon-reload; systemctl disable xcoder-llm.service >/dev/null 2>&1 || true
say "kept: Qwen3 $best ($(du -h $DIR/models/$best.gguf | cut -f1)); service xcoder-llm (127.0.0.1:8090) installed, OFF; others deleted; $(df -BG --output=avail / | tail -1 | tr -dc 0-9) GB disk free"
say "done"
BENCH
chmod +x /usr/local/sbin/xcoder-llm-bench.sh
# detached: the once step returns at once; the test runs on its own at idle priority
# 0.9.2b: its own transient systemd unit, so hub restarts (deploys) do not kill it (the first run died that way)
systemctl stop xcoder-llm-bench 2>/dev/null; systemctl reset-failed xcoder-llm-bench 2>/dev/null
systemd-run --unit=xcoder-llm-bench --nice=19 -p IOSchedulingClass=idle -p CPUQuota=300% /usr/local/sbin/xcoder-llm-bench.sh "$OUT"
chown -R "$(stat -c %U "$ROOT")" "$(dirname "$OUT")" 2>/dev/null || true
echo "local-model test started in the background; results in $OUT"
