#!/bin/bash
# Temporary check for the 1.0.9 icon: old app first, new APK over it, launcher entries, open, screenshots.
P=com.example.xstreamlive
mkdir -p shots
q() { adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $P | grep "$P/" ; }
adb install old/Xstream-Live.apk > shots/install-old.txt 2>&1; cat shots/install-old.txt
adb shell am start -n $P/com.example.streamnest.MainActivity; sleep 20
adb shell input keyevent HOME; sleep 2
echo "old launcher entries:" > shots/report.txt; q >> shots/report.txt
adb install -r app/build/outputs/apk/phone/debug/*.apk > shots/install-new.txt 2>&1; cat shots/install-new.txt
adb shell dumpsys package $P | grep -m2 -E "versionName|versionCode" >> shots/report.txt
echo "new launcher entries (right after update):" >> shots/report.txt; q >> shots/report.txt
adb logcat -c
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1; sleep 2
adb exec-out screencap -p > shots/1-opening.png
sleep 25
adb exec-out screencap -p > shots/2-home.png
echo "running pid: $(adb shell pidof $P)" >> shots/report.txt
echo "new launcher entries (after opening):" >> shots/report.txt; q >> shots/report.txt
adb logcat -d -b crash > shots/crash.txt || true
adb shell input keyevent HOME; sleep 2
adb shell input swipe 540 2000 540 500 300; sleep 3
adb exec-out screencap -p > shots/3-app-list.png
adb shell input keyevent HOME; sleep 1
adb exec-out screencap -p > shots/4-home-screen.png
cat shots/report.txt; echo "== crash:"; head -40 shots/crash.txt
