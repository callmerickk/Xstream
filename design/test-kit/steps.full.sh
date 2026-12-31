calm() { for i in 1 2 3; do adb shell dumpsys window | grep -q "Application Not Responding" && { tap 80 518; sleep 3; }; done; }
adb shell am start -n $P/$N.MainActivity; sleep 24; calm; c two; sleep 1; c hist; sleep 5; c tab0; sleep 6; shot home
rec splash 8; c splash; end splash
sw 300 400 60 400 260; sleep 2; shot home2; c stack; sleep 3; shot stack; c fan
c who; sleep 4; tap 205 697; sleep 3; shot who; sw 330 330 90 330 250; sleep 1; shot who2; rec who 4; sw 300 730 200 730 200; end who; shot who3; c me1; sleep 5
c got; sleep 9; shot got; sw 205 700 205 300 500; sleep 2; shot got2; sw 205 700 205 200 500; sleep 2; shot got3; c pop; sleep 1
c inter; sleep 8; tap 359 621; sleep 13; shot trail; adb shell "input motionevent DOWN 942 1630; sleep 1; input motionevent UP 942 1630"; sleep 2; shot clips; c pop; sleep 1
c down; sleep 3; shot down; c pop; c cal; sleep 9; shot cal; c pop; c list; sleep 4; shot list; c pop; c wt; sleep 4; shot wt; sw 205 700 205 250 500; sleep 1; shot wt2; c pop
c set-root; sleep 3; shot set; sw 205 700 205 250 400; sleep 1; shot set2; c pop; c set-friend; sleep 3; shot setf; c pop; c set-subs; sleep 2; shot subs; c pop; c set-homeLayout; sleep 2; shot setl; c pop; c set-layout; sleep 3; shot setk; c pop
c tab3; sleep 3; shot me; adb shell "input motionevent DOWN 980 2215; sleep 1; input motionevent MOVE 960 1900; sleep 1"; shot hold; adb shell "input motionevent UP 960 1900"; sleep 3; shot held; c me1; sleep 2
c set-profileEdit; sleep 3; shot edit; tap 162 366; sleep 12; shot gif; tap 110 640; sleep 5; shot gif2; adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 1; c pop
c guide; rec guide 50; end guide; adb shell input keyevent 4; sleep 1; c tab0; sleep 2; rec ai 9; c ai; end ai; shot ai; c june; sleep 3; shot june; c ai; sleep 2
adb shell am start -n $P/$N.MusicActivity; rec mus 8; end mus; sleep 6; shot muswho
adb shell am start -n $P/$N.XpressActivity; rec xp 8; end xp; sleep 6; shot xpwho
adb shell am start -n $P/$N.XconnectActivity; rec xc 9; end xc; sleep 4; shot xcon
adb shell am start -n $P/$N.MainActivity; sleep 2; c themeglass; sleep 3; c tab0; sleep 2; shot glass; c set-root; sleep 2; shot glasset; adb shell dumpsys meminfo $P | grep -E "TOTAL|Graphics|Native Heap" | head -5 > shots/mem.txt
