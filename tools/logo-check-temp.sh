#!/bin/bash
# Temporary check for the 1.0.10 logo: 1.0.9 first, new APK over it, launcher entries, record the opening, screenshots.
P=com.example.xstreamlive
mkdir -p shots
q() { adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $P | grep "$P/" ; }
adb shell wm size > shots/size.txt
adb install old/Xstream-Live.apk > shots/install-old.txt 2>&1; cat shots/install-old.txt
adb shell am start -n $P/com.example.streamnest.MainActivity; sleep 20
adb shell input keyevent HOME; sleep 2
echo "old launcher entries:" > shots/report.txt; q >> shots/report.txt
adb install -r app/build/outputs/apk/phone/debug/*.apk > shots/install-new.txt 2>&1; cat shots/install-new.txt
for perm in android.permission.POST_NOTIFICATIONS android.permission.RECORD_AUDIO android.permission.CAMERA; do adb shell pm grant $P $perm; done
adb shell dumpsys package $P | grep -m2 -E "versionName|versionCode" >> shots/report.txt
echo "new launcher entries (right after update):" >> shots/report.txt; q >> shots/report.txt
adb shell wm size >> shots/size.txt
for run in 1 2; do
  adb shell am force-stop $P; sleep 2
  adb logcat -c
  adb shell rm -f /sdcard/open.mp4
  adb shell screenrecord --time-limit 12 --bit-rate 8000000 /sdcard/open.mp4 &
  REC=$!
  sleep 1
  adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null
  wait $REC
  sleep 2
  adb pull /sdcard/open.mp4 shots/open-$run.mp4
  adb exec-out screencap -p > shots/after-$run.png
done
sleep 15
adb exec-out screencap -p > shots/home.png
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb pull /sdcard/ui.xml shots/ui.xml > /dev/null 2>&1; grep -o 'text="[^"]*"' shots/ui.xml | head -40
tap() { b=$(grep -o "text=\"$1[^\"]*\"[^>]*bounds=\"[^\"]*\"" shots/ui.xml | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+'); set -- $b; [ -n "$4" ] && adb shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 )) && echo tapped; }
tap "Skip for now"; sleep 4
adb exec-out screencap -p > shots/after-skip.png
sleep 12
adb exec-out screencap -p > shots/after-skip-2.png
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb pull /sdcard/ui.xml shots/ui2.xml > /dev/null 2>&1; grep -o 'text="[^"]*"' shots/ui2.xml | head -30
cp shots/ui2.xml shots/ui.xml; tap "Continue with"; sleep 8
adb exec-out screencap -p > shots/after-pick.png
sleep 10
adb exec-out screencap -p > shots/after-pick-2.png
echo "running pid: $(adb shell pidof $P)" >> shots/report.txt
echo "new launcher entries (after opening):" >> shots/report.txt; q >> shots/report.txt
adb logcat -d -b crash > shots/crash.txt || true
adb shell input keyevent HOME; sleep 2
cat shots/report.txt; echo "== crash:"; head -40 shots/crash.txt
