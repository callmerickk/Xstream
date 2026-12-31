r(){ v/bin/python c3.py "$@" 2>&1 | grep -iE "error|Trace"; }
P="x=400 s=22 q=.9 d=14.2 cy=6.3"
for w in a j; do for e in grin blink kiss push wow; do r w=$w $P e=$e o=h_${w}_$e.png; done
i=0; for f in .25 .10 0 .97; do r w=$w $P pose=hi fr=$f o=h_${w}_h$i.png; i=$((i+1)); done
r w=$w $P pose=kiss0 o=h_${w}_k0.png; r w=$w $P pose=kiss1 o=h_${w}_k1.png
i=0; for f in 0 .27 .53 .80; do r w=$w $P pose=sill fr=$f o=h_${w}_s$i.png; i=$((i+1)); done; done; touch fin2.done
