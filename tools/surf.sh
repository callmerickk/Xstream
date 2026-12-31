#!/bin/bash
adb() { timeout 60 $ANDROID_HOME/platform-tools/adb "$@"; }
mkdir -p shots; P=com.example.xstream; N=com.example.streamnest
source tools/surf-icons.sh
adb install -r /tmp/new.apk
for p in POST_NOTIFICATIONS RECORD_AUDIO CAMERA; do adb shell pm grant $P android.permission.$p; done
adb shell settings put secure immersive_mode_confirmations confirmed
adb logcat -c; adb shell settings put global hide_error_dialogs 1
K=2.625
tap() { adb shell input tap $(python3 -c "print(int($1*$K), int($2*$K))"); }
sw() { adb shell input swipe $(python3 -c "print(int($1*$K), int($2*$K), int($3*$K), int($4*$K), $5)"); }
shot() { adb exec-out screencap -p > "shots/$1.png"; }
c() { adb shell am broadcast -a T --es c "$1" > /dev/null; }
rec() { adb shell screenrecord --size 540x1200 --bit-rate 8000000 --time-limit $2 /sdcard/$1.mp4 & RP=$!; sleep 1.2; }
end() { wait $RP; adb pull -q /sdcard/$1.mp4 shots/$1.mp4; }
mv() { :; }
drag() { adb shell "$(python3 -c "
x0,y0,x1,y1=$1,$2,$3,$4;K=2.625;n=7
p=lambda k:(int((x0+(x1-x0)*k/n)*K),int((y0+(y1-y0)*k/n)*K))
print(';'.join(['input motionevent DOWN %d %d'%p(0)]+['input motionevent MOVE %d %d'%p(k) for k in range(1,n+1)]+['input motionevent UP %d %d'%p(n)]))")"; }
source tools/steps.sh
adb logcat -d -s SURFT SURFBTN > shots/t.txt; adb logcat -d -b crash > shots/crash.txt; adb logcat -d | grep -E "FATAL|AndroidRuntime|ANR in|Skipped" | tail -60 > shots/log.txt
echo "::warning title=Surf crash::$(head -40 shots/crash.txt | sed 's/%/%25/g' | awk 'BEGIN{ORS="%0A"}{print}')"
