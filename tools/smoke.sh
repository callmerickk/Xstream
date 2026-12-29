set -x
adb install -r app/build/outputs/apk/phone/debug/*x86_64*.apk || adb install -r $(ls app/build/outputs/apk/phone/debug/*.apk | head -1)
adb install -r control/build/outputs/apk/release/*.apk
P=com.example.xstream; N=com.example.streamnest; mkdir -p shots
adb root; sleep 3; adb logcat -c
shot() { adb exec-out screencap -p > shots/$1.png; }
dump() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml | grep -oE 'text="[^"]+"|content-desc="[^"]+"' | tr '\n' ' ' | cut -c1-1200; echo; }
xy() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; B=$(adb shell cat /sdcard/u.xml | tr '>' '\n' | grep -E "(text|content-desc)=\"$1\"" | tail -1 | grep -oE '\[[0-9]+,[0-9]+\]' | tr -d '[]' | tr '\n' ' '); set -- $B; echo $(((${1%,*}+${2%,*})/2)) $(((${1#*,}+${2#*,})/2)); }
tap() { adb shell input tap $(xy "$1"); }
code() { for d in $(echo $1 | grep -o .); do tap $d; done; sleep 2; }
adb shell settings put global window_animation_scale 1
adb shell cmd overlay enable com.android.internal.systemui.navbar.gestural; sleep 3; S=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1); W=${S%x*}; H=${S#*x}; echo "SIZE $W $H"
# a slow finger: from x y to x y; a picture halfway; the finger lets go at the end ("back" = goes back first, so nothing should close)
drag() { local n=$1 x=$2 y=$3 X=$4 Y=$5; adb shell "input motionevent DOWN $x $y; for i in 1 2 3 4 5 6 7 8; do input motionevent MOVE \$(($x+($X-$x)*i/8)) \$(($y+($Y-$y)*i/8)); done"; shot $n; if [ "$6" = back ]; then adb shell "for i in 7 5 3 1; do input motionevent MOVE \$(($x+($X-$x)*i/8)) \$(($y+($Y-$y)*i/8)); done; sleep 0.2; input motionevent UP $x $y"; else adb shell "sleep 0.2; input motionevent UP $X $Y"; fi; sleep 1.6; }
go() { adb shell am force-stop $P; sleep 1; adb shell am start -n $P/$N.XconnectActivity --es ctl $1; sleep ${2:-6}; }
waitshot() { for i in $(seq 1 90); do adb logcat -d -s DEMO | grep -q "SHOT $1" && break; sleep 0.5; done; shot $1; }
start() { adb shell am force-stop $P; sleep 2; adb logcat -d -s DEMO; adb logcat -c; adb shell am start -n $P/$N.XconnectActivity --es ctl $1; }
start ask; sleep 6; shot q1
start in; waitshot i1; waitshot i2; waitshot iout; adb shell am start -n $P/$N.XconnectActivity --activity-reorder-to-front; waitshot i3; sleep 8; adb logcat -d -s DEMO; adb logcat -d | grep -E "XCALL|FATAL" | tail -20
start cloud; for i in $(seq 1 100); do adb logcat -d -s DEMO | grep -q "CLOUD\|broke" && break; sleep 1; done; adb logcat -d -s DEMO; adb logcat -d | grep -E "XCALL|TOGETHER|  XC" | tail -30
start snd; sleep 22; adb logcat -d -s DEMO
start call; sleep 5; goo() { adb shell "run-as $P touch files/go_$1 || touch /data/data/$P/files/go_$1; chmod 666 /data/data/$P/files/go_$1"; }
goo v1; waitshot v1; sleep 6; goo v2; waitshot v2
adb shell input swipe $((W-60)) 200 $((W-2)) 210 500; sleep 1; goo v3; waitshot v3
adb shell input tap $((W-14)) $((H/2-90)); sleep 1; goo v4; waitshot v4
goo v5; waitshot v5; adb shell input swipe $((W-37)) $((H/2)) 60 $((H/2+120)) 900; goo v6; waitshot v6
goo v7; waitshot v7
adb logcat -d -s DEMO
echo "== CRASHES"; adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime: |Process: com.example" | head -60
