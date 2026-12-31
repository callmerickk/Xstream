calm() { for i in 1 2 3 4; do adb shell dumpsys window | grep -q "Application Not Responding" && { tap 80 448; sleep 3; }; done; }
adb shell am start -n $P/$N.MainActivity; sleep 24; calm; c two; sleep 6; c tab0; sleep 8; calm; shot h1
c guide; sleep 2; for i in 1 2 3 4 5 6 7 8 9 10 11 12; do shot g$i; sleep 1; done; adb shell input keyevent 4; sleep 3; shot h2
c song; sleep 12; calm; shot m1; adb shell input keyevent 4; sleep 4; shot m2; sw 540 1700 540 700 300; sleep 3; shot m3
adb logcat -d | grep -E "FATAL|AndroidRuntime" | tail -30 > shots/fatal.txt
