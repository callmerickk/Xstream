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
adb shell am start -n $P/$N.XconnectActivity --ez demo true; sleep 12; shot 1; sleep 0.6; shot 2; echo "== CHAT"; dump
sleep 12; shot f3; sleep 0.7; shot f4; adb logcat -d -s DEMO
adb shell am start -n $P/$N.XcPrivateActivity -a android.intent.action.VIEW; sleep 4; code 123456; code 123456; echo "== SPACE"; dump; sleep 3
echo "== CRASHES"; adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime: |Process: com.example" | head -60
