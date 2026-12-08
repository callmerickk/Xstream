#!/usr/bin/env bash
# Xcoder AI step 3 groundwork: Docker + an Android system (redroid, Apache-2.0) on this ARM server, ON DEMAND only.
# Safe by design: runs in the background, never touches the hub, every failure is only written to the status file.
# Nothing is published to the internet: Android's debug port is bound to 127.0.0.1.
set +e
LOG=/var/log/cloud-android.log; ST=/home/ubuntu/cloud-android.status
nohup bash -c '
  exec >>'"$LOG"' 2>&1; echo "== $(date) start"
  st(){ echo "$(date "+%F %T") $*" > '"$ST"'; chown ubuntu:ubuntu '"$ST"'; echo "$*"; }
  st "installing docker and adb"
  command -v docker >/dev/null || { apt-get update -y && DEBIAN_FRONTEND=noninteractive apt-get install -y docker.io; }
  command -v adb >/dev/null || DEBIAN_FRONTEND=noninteractive apt-get install -y adb
  systemctl enable --now docker; usermod -aG docker ubuntu
  st "loading the binder module"
  if ! modprobe binder_linux devices="binder,hwbinder,vndbinder" 2>/dev/null; then
    DEBIAN_FRONTEND=noninteractive apt-get install -y "linux-modules-extra-$(uname -r)" && modprobe binder_linux devices="binder,hwbinder,vndbinder"
  fi
  if ! lsmod | grep -q binder_linux; then st "FAILED: binder module not available on kernel $(uname -r) (hub untouched)"; exit 0; fi
  echo binder_linux > /etc/modules-load.d/redroid.conf
  echo "options binder_linux devices=binder,hwbinder,vndbinder" > /etc/modprobe.d/redroid.conf
  st "downloading Android 13 (arm64)"
  docker pull redroid/redroid:13.0.0_64only-latest || { st "FAILED: image download"; exit 0; }
  mkdir -p /home/ubuntu/android-data
  cat > /opt/cloud-android.sh <<"SH"
#!/usr/bin/env bash
# start | stop | status — Android on the server, capped at 4 GB, only reachable from this machine.
case "$1" in
  start) docker start android 2>/dev/null || docker run -d --privileged --name android --memory=4g --cpus=2 \
           -v /home/ubuntu/android-data:/data -p 127.0.0.1:5555:5555 redroid/redroid:13.0.0_64only-latest \
           androidboot.redroid_width=1080 androidboot.redroid_height=2340 androidboot.redroid_dpi=420
         sleep 2; adb connect 127.0.0.1:5555 >/dev/null; echo started ;;
  stop) docker stop android >/dev/null 2>&1; echo stopped ;;
  *) docker ps --filter name=android --format "{{.Status}}" | grep -q Up && echo running || echo stopped ;;
esac
SH
  chmod +x /opt/cloud-android.sh
  st "READY: Android installed (stopped until opened); /opt/cloud-android.sh start|stop|status"
' >/dev/null 2>&1 &
echo "cloud-android setup started in the background (see $ST)"
