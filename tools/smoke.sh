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
adb logcat -d -b crash > crash.txt || true
adb logcat -d | grep -E "AndroidRuntime|FATAL|Caused by|Exception|^.*\tat " | head -150 > logcat.txt || true
adb shell pidof com.example.xstream > pid.txt || true
{ echo "running pid: $(cat pid.txt)"; echo "router -> $ROUTE"; echo "music -> $MUSIC"; echo "== causes:"; grep -E "Caused by|Exception:|Error:" crash.txt | head -12; grep -A3 "Caused by" crash.txt | grep "at com.example" | head -12; echo "== crash:"; cat crash.txt | head -40; echo "----"; grep -A40 "FATAL" logcat.txt | head -60; } > report.txt
cat report.txt
msg=$(head -70 report.txt | sed 's/%/%25/g' | awk 'BEGIN{ORS="%0A"}{print}')
echo "::warning title=Smoke::$msg"

