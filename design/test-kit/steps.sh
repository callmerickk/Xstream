echo ok > /tmp/mode; : > /tmp/mock.log; (cd tools; python3 mock.py > /tmp/mock.out 2>&1 & echo $! > /tmp/mock.pid); sleep 1
awake() { echo "$1 $(adb shell dumpsys window windows | grep -c KEEP_SCREEN_ON)" >> shots/awake.txt; }
calm() { for i in 1 2 3; do adb shell dumpsys window | grep -q "Application Not Responding" && { tap 80 518; sleep 3; }; done; }
adb shell am start -n $P/$N.MainActivity; sleep 24; calm; c two; sleep 1; c hist; sleep 6; c tab0; sleep 3; shot home; awake home
c gkey; sleep 1; c got; sleep 9; c ask; sleep 1.5; shot ask0; sleep 5; shot ask; sleep 12; shot askend; adb shell input keyevent 4; sleep 2; shot back; c pop; sleep 1
c june; echo limit > /tmp/mode; c ask2; sleep 6; shot june; sleep 5; adb shell input keyevent 4; sleep 2
echo all > /tmp/mode; adb shell am force-stop $P; adb shell am start -n $P/$N.MainActivity; sleep 18; calm; c gkey; sleep 1; c ask3; sleep 6; shot limit; sleep 3; adb shell input keyevent 4; sleep 2
echo ok > /tmp/mode; adb shell am force-stop $P; adb shell am start -n $P/$N.MainActivity; sleep 18; c gkey; c vin; sleep 1; c ai; sleep 3; shot hello; sleep 8; shot heard; sleep 5; shot heard2; c ai; sleep 2
for q in 11 12 13 14; do c ask$q; sleep 11; shot q$q; adb shell input keyevent 4; sleep 2; done; c vin; c ai; sleep 9; shot silent; sleep 8; shot silent2; c ai; sleep 2
c inter; sleep 8; tap 359 621; sleep 10; shot trail; awake trail; c pop; sleep 3; awake after
c video; c play; sleep 12; shot music; awake music
kill $(cat /tmp/mock.pid); sleep 1; adb shell am start -n $P/$N.MainActivity; sleep 3; c ask5; sleep 8; shot down; adb shell input keyevent 4; sleep 2
c guide; rec guide 14; end guide; adb shell input keyevent 4; sleep 1
c set-root; sleep 3; shot set; c pop; am=1; adb shell am force-stop $P; adb shell am start -n $P/$N.MainActivity --es theme glass; sleep 20; c tab0; sleep 2; shot glass; c ai; sleep 4; shot glassai; c ai
cp /tmp/mock.log shots/mock.txt; adb shell dumpsys package com.google.android.tts | grep -m1 versionName > shots/tts.txt
