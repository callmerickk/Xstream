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
W=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1); X=${W%x*}; Y=${W#*x}
F=$(adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml | tr ">" "\n" | grep EditText | head -1 | grep -oE "\[[0-9]+,[0-9]+\]" | tr -d "[]" | tr "\n" " "); set -- $F; echo "FIELD $F"; adb shell input tap $(((${1%,*}+${2%,*})/2)) $(((${1#*,}+${2#*,})/2)); sleep 2; adb shell input text "I%swould%slvoe%sthat"; sleep 1; shot 3; for k in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18; do adb shell input keyevent DEL; done; adb shell input keyevent BACK; sleep 1; shot 4
S=$(xy "Looks great .*"); echo "MSG $S"; set -- $S; adb shell input swipe $1 $2 $1 $2 700; sleep 1; shot 5; echo "== HELD"; dump
tap "Edit"; sleep 2; shot 6; tap "Cancel reply"; sleep 1; adb shell input keyevent BACK; sleep 1
tap "Emoji, GIFs and stickers"; sleep 2; S=$(xy "&#128518;"); set -- $S; adb shell input swipe $1 $2 $1 $2 800; sleep 1; shot 7; tap "Keyboard"; sleep 1; adb shell input keyevent BACK; sleep 1
S=$(xy "Looks great .*"); set -- $S; adb shell input swipe $1 $2 $1 $2 700; sleep 1; shot 8; tap "Delete"; sleep 1; shot 9; tap "Delete for both"; sleep 1; shot 10; echo "== UNDO"; dump; sleep 5; adb logcat -d -s DEMO
adb shell am start -n $P/$N.XcPrivateActivity -a android.intent.action.VIEW; sleep 4; code 123456; code 123456; echo "== SPACE"; dump; sleep 3
echo "== CRASHES"; adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime: |Process: com.example" | head -60
