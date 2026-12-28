set -x
adb install -r app/build/outputs/apk/phone/debug/*x86_64*.apk || adb install -r $(ls app/build/outputs/apk/phone/debug/*.apk | head -1)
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
adb shell am start -n $P/$N.XconnectActivity --ez demo true; sleep 10; shot m0; echo "== LIST"; dump
adb shell input tap $((W/2)) $((H*38/100)); sleep 3; shot m1; echo "== CHAT"; dump
drag m2 2 $((H/2)) $((W*60/100)) $((H/2)) back; echo "== STILL CHAT"; dump
drag m3 2 $((H/2)) $((W*70/100)) $((H/2)); shot m4; echo "== LIST AGAIN"; dump
adb shell input tap $((W/2)) $((H*38/100)); sleep 2; drag m5 $((W/9)) $((H/2)) $((W*70/100)) $((H/2)); shot m6; echo "== LIST BY PAGE DRAG"; dump
adb shell input tap $((W/2)) $((H*38/100)); sleep 2; tap "Attach"; sleep 2; shot m7; echo "== SHEET"; dump; Y=$(xy "Share"); drag m8 $((W/2)) ${Y#* } $((W/2)) $((${Y#* }+H/14)) back; echo "== SHEET STAYS"; dump
Y=$(xy "Share"); drag m9 $((W/2)) ${Y#* } $((W/2)) $((H*97/100)); echo "== SHEET GONE"; dump
adb shell input tap $((W*35/100)) $((H*8/100)); sleep 2; shot n1; echo "== INFO"; dump; drag n2 $((W/3)) $((H*70/100)) $((W*95/100)) $((H*70/100)); echo "== CHAT AFTER INFO"; dump
adb shell input keyevent 4; sleep 0.12; shot n3; sleep 1; echo "== BACK KEY"; dump; adb logcat -d -s DEMO
echo "== CRASHES"; adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime: |Process: com.example" | head -60
