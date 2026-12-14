#!/bin/bash
# Installs Xstream on the emulator, records the screen (chained 170-second clips) while drive.py walks the app.
set -x
which ffmpeg || (sudo apt-get update -qq && sudo apt-get install -y -qq ffmpeg > /dev/null)
OUT=$PWD/screens-out; mkdir -p $OUT
adb shell settings put global window_animation_scale 1
adb shell settings put global transition_animation_scale 1
adb shell settings put global animator_duration_scale 1
adb install -r -g xstream.apk || adb install -r xstream.apk
adb shell pm grant com.example.xstream android.permission.POST_NOTIFICATIONS || true
adb shell wm size; adb shell wm density
adb wait-for-device; until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 2; done
sleep 25
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS
adb shell input keyevent 3
sleep 5
# recorder: one clip after another until stop file exists
( i=0; while [ ! -f $OUT/.stop ]; do i=$((i+1)); adb shell screenrecord --bit-rate 6000000 --time-limit 170 /sdcard/rec_$(printf %02d $i).mp4; done ) &
REC=$!
sleep 2
adb logcat -c
adb shell monkey -p com.example.xstream -c android.intent.category.LAUNCHER 1
python3 tools/screens/drive.py tools/screens/plan.json $OUT
touch $OUT/.stop
adb shell pkill -2 screenrecord; sleep 6; kill $REC 2>/dev/null
mkdir -p $OUT/video
for f in $(adb shell ls /sdcard/ | tr -d '\r' | grep '^rec_.*mp4$'); do adb pull /sdcard/$f $OUT/video/$f; done
ls -la $OUT/video
cd $OUT/video && find . -name "rec_*.mp4" -size -10k -delete; ls rec_*.mp4 | sed "s/.*/file '&'/" > list.txt && ffmpeg -y -loglevel error -f concat -safe 0 -i list.txt -c copy ../Xstream-walkthrough.mp4 && rm list.txt
cd $OUT && adb logcat -d -b crash > crash.txt; ls -la $OUT $OUT/screenshots
