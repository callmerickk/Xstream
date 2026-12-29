#!/bin/bash
P=com.example.xstream; N=com.example.streamnest; mkdir -p shots; : > report.txt
adb install -r app/build/outputs/apk/phone/debug/*.apk
shot() { adb exec-out screencap -p > "shots/$1.png" || true; }
say() { echo "== $1" >> report.txt; }
ent() { say "$1 launcher entries"; adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $P | grep "$P/" | sed 's/.*streamnest\.//' | tr -d '\r' | tr '\n' ' ' >> report.txt; echo >> report.txt; echo "shortcuts: $(adb shell dumpsys shortcut -p $P 2>/dev/null | grep -oE 'ShortcutInfo \{id=[^,]*, flags=[^]]*\]|activity=[^,]*,' | sed 's/ComponentInfo//' | tr -d '\r' | tr '\n' ' ' | cut -c1-900)" >> report.txt; }
tap() { for k in 1 2 3; do adb shell uiautomator dump /sdcard/u.xml > /dev/null 2>&1; adb pull -q /sdcard/u.xml u.xml > /dev/null 2>&1
  xy=$(python3 - "$1" "${2:-0}" <<'PY'
import re,sys
t=open('u.xml',encoding='utf8').read()
m=[x for x in re.findall(r'text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',t) if x[0]==sys.argv[1]]
if m:
    a=m[int(sys.argv[2])] if int(sys.argv[2])<len(m) else m[-1];print((int(a[1])+int(a[3]))//2,(int(a[2])+int(a[4]))//2)
PY
)
  [ -n "$xy" ] && { adb shell input tap $xy; echo "tapped $1 $xy" >> report.txt; return; }; adb shell input swipe 300 900 300 500 300; sleep 1; done; echo "NOT FOUND $1" >> report.txt; }
page() { adb shell am start -n $P/$N.XpressActivity --ez icons true > /dev/null; sleep ${1:-6}; }
adb logcat -c; adb shell am start -n $P/$N.MainActivity > /dev/null; sleep 20; ent "fresh"
adb shell am force-stop $P; page 9; shot 1-xstream
tap Xpress; sleep 3; shot 2-xpress; tap Rocket; sleep 5; shot 3-rocket; ent "Xpress = rocket"
tap Xconnect; sleep 2; tap "Dark Chat"; sleep 5; shot 4-chat; ent "Xconnect = dark chat"
tap Music; sleep 2; tap "Gold Vinyl"; sleep 4; shot 5-music
adb shell am force-stop $P; adb shell am start -n $P/$N.MainActivity > /dev/null; sleep 15; ent "after a restart (must stay)"
adb shell am force-stop $P; page 9; tap Popcorn; sleep 2; shot 6-ask; tap "Restart now"; sleep 14; shot 7-restarted; ent "Xstream = popcorn"
echo "top: $(adb shell dumpsys activity activities | grep -m1 topResumedActivity | tr -d '\r')" >> report.txt
adb shell input keyevent HOME; sleep 2; adb shell input swipe 160 560 160 100 200; sleep 3; shot 8-drawer; adb shell input keyevent HOME
adb shell am force-stop $P; page 9; shot 9-again; adb shell input swipe 160 560 160 60 200; sleep 2; shot 10-bottom; tap "Reset all logos"; sleep 2; shot 11-reset; tap Reset; sleep 14; ent "after reset"
adb shell am force-stop $P; page 9; shot 12-after
adb logcat -d -b crash | head -40 > crash.txt; say crash; cat crash.txt >> report.txt; adb logcat -d | grep -iE "ShortcutService|disabling shortcut" | tail -12 | cut -c1-200 >> report.txt
cat report.txt; echo "::warning title=Icons::$(head -90 report.txt | sed 's/%/%25/g' | awk 'BEGIN{ORS="%0A"}{print}')"
