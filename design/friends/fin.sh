r(){ v/bin/python c3.py "$@" 2>&1 | grep -iE "error|Trace"; }
for w in a j; do
[ $w = a ] && O="x=640 s=30 q=.9 d=10.6 cy=6.82" && G=0 && GD=-10 || { O="x=640 s=30 q=.9 d=9.4 cy=6.8 yaw=-16"; G=-13; GD=-15; }
r w=$w $O box=.2,.8,.3,.86 gx=$G gy=$GD e=down o=g_${w}_down.png
r w=$w $O pose=phone fr=0 o=g_${w}_phone0.png; r w=$w $O pose=phone fr=1 o=g_${w}_phone1.png
r w=$w $O pose=book o=g_${w}_book.png; r w=$w $O pose=call o=g_${w}_call.png
P="x=400 s=24 q=.9 d=14.2 cy=6.5"; r w=$w $P e=grin o=g_${w}_w.png; r w=$w $P e=blink o=g_${w}_wk.png
for f in 0 1 2 3 4; do r w=$w $P pose=wave fr=$(python3 -c "import math;print(math.asin(-1+$f*.5)/6.28318)") o=g_${w}_w$f.png; done; done; touch fin.done
