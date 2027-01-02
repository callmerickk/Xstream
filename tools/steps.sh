echo ok > /tmp/mode; (cd tools; python3 mock.py > /tmp/mock.out 2>&1 &); sleep 2
calm() { for i in 1 2 3; do adb shell dumpsys window | grep -q "Application Not Responding" && { adb shell input keyevent 4; sleep 3; }; done; }
rec() { (adb shell screenrecord --time-limit $2 /sdcard/$1.mp4 >/dev/null 2>&1; adb pull /sdcard/$1.mp4 shots/$1.mp4 >/dev/null 2>&1) & }
rot() { adb shell settings put system user_rotation $1; sleep 5; }
back() { adb shell input keyevent 4; sleep 3; }
# every page: one picture lying, then turned upright (the same page must stay), then lying again
both() { shot $1-a-lying; rot 1; shot $1-b-upright; rot 0; }
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 0
adb shell am start -n $P/$N.MainActivity; sleep 24; calm; c two; sleep 1; c hist; sleep 5; c updoff; sleep 2; c filmsoff; sleep 1; c tab0; sleep 20
adb shell wm size >> shots/steps.txt; adb shell wm density >> shots/steps.txt
both p01-home
# the fan on the stage and the rows (recording)
rec r1-home-fan-rows 16; sleep 1; adb shell input swipe 2150 760 1500 760 300; sleep 2.5; adb shell input swipe 2150 760 1500 760 300; sleep 2.5; adb shell input swipe 1500 760 2150 760 300; sleep 2.5
adb shell input swipe 1400 1400 1400 500 700; sleep 2; adb shell input swipe 1400 1400 1400 500 700; sleep 2; shot p02-home-rows; adb shell input swipe 1400 400 1400 1500 300; sleep 1; adb shell input swipe 1400 400 1400 1500 300; sleep 3
# the side bar (recording): Search, Music, Home, then scroll: it glides out and back
rec r2-side-bar 12; sleep 1; adb shell input tap 104 598; sleep 2; adb shell input tap 104 726; sleep 2; adb shell input tap 104 470; sleep 2; adb shell input swipe 1400 1300 1400 500 500; sleep 2; adb shell input swipe 1400 500 1400 1300 500; sleep 3
c tab1; sleep 4; both p03-search
c tab0; sleep 3; adb shell input tap 104 726; sleep 6; both p04-music
c song; sleep 2; c play; sleep 8; shot p05-music-mini-player
c now; sleep 8; both p06-music-player; back
c tab0; sleep 3
# film page: open and close (recording), then both ways
rec r3-film-open-close 12; sleep 1; c detail; sleep 5; back; sleep 2
c detail; sleep 7; both p07-film; adb shell input swipe 1900 1300 1900 500 600; sleep 2; shot p08-film-scrolled; back
c list; sleep 4; both p09-my-list; back
c cal; sleep 4; both p10-calendar; back
c down; sleep 4; both p11-downloads; back
c wt; sleep 5; both p12-watch-together; back
c sett; sleep 4; both p13-settings; adb shell input tap 400 700; sleep 3; both p14-settings-group; back; back
# Xconnect: list and chat side by side
c tab4; sleep 10; calm; both p18-xconnect; adb shell input tap 480 760; sleep 5; both p19-xconnect-chat
adb shell am start -n $P/$N.MainActivity; sleep 4
c tab0; sleep 3
c who; sleep 5; both p15-whos-watching; c me1; sleep 8; shot p15c-guide-film-lying; c filmsoff; back; sleep 2; c tab0; sleep 4
# the video player, turned while it plays (recording)
c film; sleep 10; shot p16-player-lying; rec r4-turn-while-playing 16; sleep 1; rot 1; sleep 4; shot p17-player-upright; rot 0; sleep 4; back; back; sleep 2
# Xpress: grid, then a video
c tab0; sleep 3; adb shell input tap 104 854; sleep 14; calm; both p20-xpress; adb shell input swipe 1400 1400 1400 600 600; sleep 3; shot p21-xpress-grid
adb shell input tap 900 700; sleep 8; both p21b-xpress-video
adb shell am start -n $P/$N.MainActivity; sleep 4; c tab0; sleep 3
# Settings › Display › Tablet look: the TV look and back to Surf UI
c guide; sleep 3; rec r5-tablet-guide-film 28; sleep 6; shot p24-guide-film-lying; rot 1; shot p25-guide-film-upright; rot 0; back; sleep 2
c tabtv; sleep 6; shot p22-tablet-look-tv; c tabsurf; sleep 6; shot p23-tablet-look-surf
# other windows: half the screen (640 dp, as in split screen), 8 inch (600 x 960 dp), unfolded phone, a normal phone
adb shell wm size 1280x1600; sleep 6; shot w1-half-screen-home; adb shell input tap 104 726; sleep 1
adb shell wm size 1200x1920; sleep 6; shot w2-8inch-home; c detail; sleep 6; shot w3-8inch-film; back
adb shell wm size 1840x2208; adb shell wm density 440; sleep 6; shot w4-unfolded-phone
adb shell wm size 1080x2400; adb shell wm density 420; sleep 6; shot w5-phone-home; c detail; sleep 6; shot w6-phone-film; back; c sett; sleep 4; shot w7-phone-settings; back
c guide; sleep 6; shot w9-phone-guide-film; sleep 3; shot w9b-phone-guide-film; back; sleep 2
adb shell wm size reset; adb shell wm density reset; sleep 5; shot w8-back-to-tablet
