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
P=com.example.xstream
stat() { echo "$1: frames in 4 s: $(adb shell dumpsys gfxinfo $P | grep -m1 'Total frames' | grep -oE '[0-9]+') · memory: $(adb shell dumpsys meminfo $P | grep -E 'TOTAL PSS|Graphics:' | tr -s ' ' | tr '\n' ' ')" | tr -d '\r' >> stats.txt; }
adb shell dumpsys gfxinfo $P reset > /dev/null; sleep 4; stat "Home at rest"; cat stats.txt; echo "::notice title=Rest::$(cat stats.txt)"
XPRESS="$(top)"
SIZE=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1); W=${SIZE%x*}; H=${SIZE#*x}
D=$(adb shell wm density | grep -oE '[0-9]+' | tail -1); dp() { echo $(($1*D*83/16000)); }   # the app draws a little smaller on this narrow screen
adb shell input swipe $((W*70/100)) $((H*30/100)) $((W*20/100)) $((H*30/100)) 160 & sleep 0.1; shot 2-swiping; wait; sleep 2; shot 2-swiped
sleep 3.4; for i in 1 2 3 4; do shot 2-auto$i; done
adb shell input swipe $((W/2)) $((H*28/100)) $((W/2)) $((H*28/100)) 900 & sleep 0.75; for i in 1 2 3; do shot 2-hold$i; done; wait; sleep 1; shot 2-hold
adb shell input keyevent BACK; sleep 0.1; shot 2-holdback; sleep 1; adb shell am start -n com.example.xstream/com.example.streamnest.XpressActivity > /dev/null; sleep 6; sleep 9
adb shell input swipe $((W/2)) $((H*30/100)) $((W/2)) $((H*70/100)) 900 & sleep 0.8; shot 2-pull; wait; sleep 0.4; shot 2-refresh; sleep 8; shot 2-refreshed
adb shell input swipe $((W/2)) $((H*75/100)) $((W/2)) $((H*35/100)) 300; sleep 2; shot 2-lower
adb shell input swipe $((W/2)) $((H*50/100)) $((W/2)) $((H*56/100)) 300; sleep 2; shot 2-row
adb shell input swipe $((W/2)) $((H*30/100)) $((W/2)) $((H*85/100)) 200; sleep 2; adb shell input tap $((W-$(dp 36))) $((H*606/1000)); sleep 2; shot 2-bin; adb shell input swipe $((W/4)) $((H*18/100)) $((W/4)) $((H*18/100)) 900; sleep 1; adb shell input tap $((W*3/4)) $((H*18/100)); sleep 1; shot 2-binpick; adb shell input tap $((W-$(dp 38))) $(dp 60); sleep 1; shot 2-binask; adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 1; adb shell am start -n com.example.xstream/com.example.streamnest.XpressActivity > /dev/null; sleep 2
adb shell input swipe $((W/2)) $((H*35/100)) $((W/2)) $((H*85/100)) 200; sleep 2
adb shell input tap $((W*40/100)) $((H*30/100)); sleep 14; shot 3-watch; sleep 12; shot 3-web
VY=$(($(dp 150))); adb shell input tap $((W/3)) $VY; sleep 1; shot 4-controls
adb shell input tap $((W-$(dp 40))) $(dp 60); sleep 1; shot 4-more
adb shell input swipe $((W/2)) $(dp 150) $((W/2)) $(dp 90) 1200 & sleep 0.9; shot 4-pull; wait; sleep 1; adb shell input keyevent BACK; sleep 1
adb shell input swipe $((W/2)) $VY $((W/2)) $((VY+$(dp 420))) 900 & sleep 0.6; shot 5-drag; wait; sleep 2; shot 5-mini
adb shell input tap $((W*62/100)) $((H-$(dp 140))); sleep 3; shot 5-back
adb shell input swipe $((W/2)) $VY $((W/2)) $(dp 40) 220; sleep 4; shot 8-full
adb shell input tap $((H/3)) $((W/2)); sleep 1; shot 8-controls
shot 8-controls2; adb shell input tap $(dp 170) $((W-$(dp 45))); sleep 1; shot 8-audio
adb shell input keyevent BACK; sleep 5
adb shell input swipe $((H/2)) $((W*70/100)) $((H/2)) $((W*20/100)) 250; sleep 2; shot 8-upnext
adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 3; shot 8-out; adb shell input keyevent BACK; sleep 2; shot 8-small
adb shell am force-stop com.example.xstream; sleep 1; adb shell am start -n com.example.xstream/com.example.streamnest.XpressActivity > /dev/null; sleep 6; sleep 9
adb shell input swipe $((W/4)) $((H*72/100)) $((W/4)) $((H*72/100)) 900; sleep 1.2; shot 6-holdrow; adb shell input keyevent BACK; sleep 0.12; shot 6-holdrow2; sleep 1; adb shell am start -n com.example.xstream/com.example.streamnest.XpressActivity > /dev/null; sleep 6
adb shell input tap $((W-$(dp 180))) $((H-$(dp 44))); sleep 12; shot 6-shorts; adb shell input swipe $((W/2)) $((H*70/100)) $((W/2)) $((H*25/100)) 200; sleep 6; shot 6-shorts2; adb shell input swipe $((W/3)) $((H*45/100)) $((W/3)) $((H*45/100)) 900; sleep 1; shot 6-hold; adb shell input keyevent BACK; sleep 1; adb shell am start -n com.example.xstream/com.example.streamnest.XpressActivity > /dev/null; sleep 2
adb shell input tap $((W-$(dp 52))) $((H-$(dp 44))); sleep 3; shot 7-you
adb shell input tap $((W/2)) $(dp 226); sleep 2; shot 7-quality; adb shell input keyevent BACK; sleep 1
adb shell input tap $((W/2)) $(dp 296); sleep 2; shot 7-skips; adb shell input keyevent BACK; sleep 1
adb shell input tap $(dp 120) $((H-$(dp 44))); sleep 3
adb shell input tap $((W*40/100)) $((H*30/100)); sleep 8
adb shell input tap $((W*40/100)) $(dp 380); sleep 6; shot 9-channel
adb shell input swipe $((W/2)) $((H*75/100)) $((W/2)) $((H*30/100)) 250; sleep 2; shot 9-channel2
adb shell input swipe $((W*70/100)) $((H-$(dp 150))) $((W*70/100)) $((H-$(dp 10))) 200; sleep 2; shot 9-closed
adb shell input keyevent BACK; sleep 2; adb shell input tap $((W-$(dp 38))) $(dp 60); sleep 2; adb shell input text cricket; sleep 2; adb shell input keyevent ENTER; sleep 5; shot 9-search
adb shell input keyevent BACK; sleep 1; adb shell input tap $((W-$(dp 38))) $(dp 60); sleep 3; shot 9-asked
adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 1; adb shell input tap $(dp 44) $((H-$(dp 44))); sleep 0.15; shot 9-barmid; sleep 1; shot 9-bar
# Background play and what comes next: a 40 s test film, minimised after 15 s.
adb shell am force-stop com.example.xstream; sleep 1; adb shell am start -n com.example.xstream/com.example.streamnest.XpressActivity > /dev/null; sleep 15
adb shell input tap $((W*40/100)) $((H*30/100)); sleep 13; shot 9a-bars
# The floating box: made small, moved to the top left, pulled bigger, then Home = the phone's small window; screen off = sound only.
adb shell input swipe $((W/2)) $VY $((W/2)) $((VY+$(dp 420))) 300; sleep 2; shot 9a-box
adb shell input swipe $((W*62/100)) $((H*19/100)) $((W*22/100)) $((H*66/100)) 500 & sleep 0.4; shot 9a-drag; wait; sleep 1.5; shot 9a-left
adb shell input keyevent HOME; sleep 3; shot 9a-window; adb shell input keyevent SLEEP; sleep 4
card() { echo "$1: $(adb shell dumpsys activity services com.example.xstream/com.example.streamnest.XpressService | grep -oE 'isForeground=[a-z]+' | head -1) · $(adb shell dumpsys media_session | grep -A14 'xpress' | grep -oE 'state=PlaybackState \{state=[A-Z_0-9()]+|description=[^,]{0,40}' | head -2 | tr '\n' ' ')" | tee -a back.txt; }
card "screen off"; adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard; sleep 2; shot 9a-window2; adb shell cmd statusbar expand-notifications; sleep 2; shot 9b-card; adb shell cmd statusbar collapse; sleep 30; card "40 s after Home"; sleep 10
adb shell am start -n com.example.xstream/com.example.streamnest.XpressActivity > /dev/null; sleep 4; shot 9c-return; sleep 14; for i in 1 2 3 4 5 6; do sleep 2; shot 9d-next$i; done
echo "::warning title=Back::$(tr '\n' '|' < back.txt)"
adb shell am force-stop com.example.xstream; sleep 1; adb shell am start -n com.example.xstream/com.example.streamnest.XpressActivity --ez pick true; sleep 9; shot 9-profiles
adb shell input tap $((W*68/100)) $((H*81/100)); sleep 2; adb shell input tap $((W*68/100)) $((H*81/100)); sleep 6; shot 9-remembered1
adb shell am force-stop com.example.xstream; sleep 1; adb shell am start -n com.example.xstream/com.example.streamnest.XpressActivity --ez pick true; sleep 9; shot 9-remembered2
# The X: over to Xstream with the same profile (no picker), then its Xpress tab.
adb shell input tap $(dp 44) $((H-$(dp 44))); sleep 1.5; shot 9e-x; adb shell input tap $(dp 44) $((H-$(dp 44))); sleep 1; shot 9e-go; sleep 4; adb shell input tap $((W/2)) $((H*873/1000)); sleep 3; adb shell input tap $((W*865/1000)) $((H*96/1000)); sleep 6; shot 9e-xstream; echo "after the X: $(top)" >> back.txt
adb shell input tap $((W*48/100)) $((H-$(dp 44))); sleep 6; shot 9e-tab; adb logcat -d | grep -E "came over|profile" | tail -4 | cut -c1-160 >> back.txt; adb shell am start -n com.example.xstream/com.example.streamnest.MusicActivity > /dev/null; sleep 24; shot 9f-music; adb shell input tap $(dp 44) $((H-$(dp 44))); sleep 1.5; shot 9f-x; adb shell input tap $(dp 95) $((H-$(dp 44))); sleep 5; shot 9f-search; adb shell dumpsys activity activities | grep -oE 'com.example.streamnest.[A-Z][A-Za-z]+Activity' | sort | uniq -c | tr '\n' ' ' >> back.txt
adb devices | grep -q emulator || { echo "::warning title=Smoke::the emulator died"; exit 0; }
adb logcat -d -s XPRESS > xpress.txt || true
adb logcat -d -b crash > crash.txt || true
adb logcat -d | grep -E "AndroidRuntime|FATAL|Caused by|Exception|^.*\tat " | head -150 > logcat.txt || true
adb shell pidof com.example.xstream > pid.txt || true
{ echo "running pid: $(cat pid.txt)"; echo "router -> $ROUTE"; echo "music -> $MUSIC"; echo "xpress -> $XPRESS"; echo "== causes:"; grep -E "Caused by|Exception:|Error:" crash.txt | head -12; grep -A3 "Caused by" crash.txt | grep "at com.example" | head -12; echo "== crash:"; cat crash.txt | head -40; echo "----"; grep -A40 "FATAL" logcat.txt | head -60; } > report.txt
cat back.txt >> report.txt 2>/dev/null || true
cat report.txt
msg=$(head -70 report.txt | sed 's/%/%25/g' | awk 'BEGIN{ORS="%0A"}{print}')
echo "::warning title=Smoke::$msg"

