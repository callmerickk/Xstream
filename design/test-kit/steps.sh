echo ok > /tmp/mode; (cd tools; python3 -c "
import wave,math,struct
for k,f in enumerate((220,277,330,392,440),1):
    w=wave.open(f't{k}.wav','wb'); w.setnchannels(1); w.setsampwidth(2); w.setframerate(16000); w.writeframes(b''.join(struct.pack('<h',int(9000*math.sin(6.283*f*i/16000))) for i in range(16000*90))); w.close()
"; python3 mock.py > /tmp/mock.out 2>&1 &) ; sleep 25
calm() { for i in 1 2 3 4; do adb shell dumpsys window | grep -q "Application Not Responding" && { tap 80 448; sleep 3; }; done; }
adb shell am start -n $P/$N.MainActivity; sleep 24; calm; c two; sleep 5; c tab2; sleep 12; c down; sleep 3; c song; sleep 14; calm; adb logcat -c; c nx; sleep 13; c nx; sleep 13; c nx; sleep 1; c nx; sleep 9; shot mus
adb shell dumpsys media.audio_flinger | grep -iE "underrun|frame count" | head -20 > shots/au.txt; adb shell input keyevent 26; sleep 8; adb shell input keyevent 224; adb shell wm dismiss-keyguard; sleep 8; adb shell dumpsys media.audio_flinger > shots/au2.txt; cat /tmp/mock.out | tail -20 > shots/mk.txt
