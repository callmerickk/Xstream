#!/bin/bash
# Installs the APK on the emulator, opens Xstream, and reports any crash as a GitHub annotation.
adb install -r app/build/outputs/apk/phone/debug/*.apk
adb logcat -c
adb shell am start -n com.example.xstream/com.example.streamnest.MainActivity
sleep 30
# 0.9.60: "open by package name" (MusicRoute.kt): with no song it must reach the main app; Music itself must open too.
top() { adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity" | tr -d '\r'; }
adb shell input keyevent HOME; sleep 2
adb shell am start -a android.intent.action.MAIN -c android.intent.category.INFO -n com.example.xstream/com.example.streamnest.OpenRouter; sleep 6
ROUTE="$(top)"
adb shell am start -n com.example.xstream/com.example.streamnest.MusicActivity --ez skipIntro true --es profileId p1; sleep 12
MUSIC="$(top)"
# Xpress: opening, Home, search, a video, Auto quality, Shorts (shots/ = screenshots, xpress.txt = its log lines).
mkdir -p shots
shot() { adb exec-out screencap -p > "shots/$1.png" || true; }
adb shell settings put global animator_duration_scale 1; adb shell settings put global transition_animation_scale 1; adb shell settings put global window_animation_scale 1
adb shell am force-stop com.example.xstream; sleep 2
adb shell am start -n com.example.xstream/com.example.streamnest.XpressActivity
for i in 1 2 3 4 5 6 7 8; do sleep 0.3; shot 0-opening-$i; done
sleep 14; shot 2-home
XPRESS="$(top)"
SIZE=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1); W=${SIZE%x*}; H=${SIZE#*x}
adb shell input tap $((W/2)) $((H*35/100)); sleep 25; shot 3-watch
adb shell input tap $((W/2)) $((H*15/100)); sleep 1; shot 4-controls
adb shell input keyevent BACK; sleep 3; shot 5-mini
adb shell input tap $((W*37/100)) $((H*93/100)); sleep 22; shot 6-shorts
adb shell input tap $((W*88/100)) $((H*93/100)); sleep 3; shot 7-you
adb logcat -d -s XPRESS > xpress.txt || true
adb logcat -d -b crash > crash.txt || true
adb logcat -d | grep -E "AndroidRuntime|FATAL|Caused by|Exception|^.*\tat " | head -150 > logcat.txt || true
adb shell pidof com.example.xstream > pid.txt || true
{ echo "running pid: $(cat pid.txt)"; echo "router -> $ROUTE"; echo "music -> $MUSIC"; echo "xpress -> $XPRESS"; echo "== causes:"; grep -E "Caused by|Exception:|Error:" crash.txt | head -12; grep -A3 "Caused by" crash.txt | grep "at com.example" | head -12; echo "== crash:"; cat crash.txt | head -40; echo "----"; grep -A40 "FATAL" logcat.txt | head -60; } > report.txt
cat report.txt
msg=$(head -70 report.txt | sed 's/%/%25/g' | awk 'BEGIN{ORS="%0A"}{print}')
echo "::warning title=Smoke::$msg"

