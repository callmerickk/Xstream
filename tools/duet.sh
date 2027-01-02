#!/bin/bash
adb() { timeout 60 $ANDROID_HOME/platform-tools/adb "$@"; }
mkdir -p shots; P=com.example.xstream; N=com.example.streamnest
adb install -r /tmp/new.apk
for p in POST_NOTIFICATIONS RECORD_AUDIO CAMERA; do adb shell pm grant $P android.permission.$p; done
adb shell settings put secure immersive_mode_confirmations confirmed
adb logcat -c; adb shell settings put global hide_error_dialogs 1
K=2.625
tap() { adb shell input tap $(python3 -c "print(int($1*$K), int($2*$K))"); }
sw() { adb shell input swipe $(python3 -c "print(int($1*$K), int($2*$K), int($3*$K), int($4*$K), $5)"); }
shot() { adb exec-out screencap -p > "shots/$1.png"; echo "shot $1" >> shots/steps.txt; }
c() { adb shell am broadcast -a T --es c "$1" > /dev/null; }
last() { adb logcat -d -s SURFT | grep "$1" | tail -1 | sed 's/.*'"$1"' //'; }
source tools/steps.sh
adb logcat -d -s SURFT SURFBTN > shots/t.txt; adb logcat -d -b crash > shots/crash.txt; adb logcat -d | grep -E "FATAL|AndroidRuntime|ANR in|Skipped|KEYBOARD|XCALL|XPRESS" | tail -120 > shots/log.txt
echo "::warning title=Duet crash::$(head -40 shots/crash.txt | sed 's/%/%25/g' | awk 'BEGIN{ORS="%0A"}{print}')"
