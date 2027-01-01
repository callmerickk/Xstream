#!/bin/bash
adb install -r app/build/outputs/apk/phone/debug/*.apk
adb logcat -G 16M; adb logcat -c
adb shell svc power stayon true
adb shell am start -n com.example.xstream/com.example.streamnest.MainActivity
for i in $(seq 1 30); do sleep 15; adb logcat -d -s CSRUN:I | grep -q "RUN FINISHED" && break; done
adb logcat -d -s CSRUN:I -v raw > report.txt
adb logcat -d -b crash | tail -40 > crash.txt
echo "=====REPORT"; cat report.txt; echo "=====CRASH"; cat crash.txt
