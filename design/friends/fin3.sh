r(){ v/bin/python c3.py "$@" 2>&1 | grep -iE "error|Trace"; }
P="x=400 s=22 q=.9 d=14.2 cy=6.3"
for w in a j; do for e in grin blink kiss push wow ouch tired; do r w=$w $P part=head e=$e o=p_${w}_$e.png; done
r w=$w $P part=head e=grin gx=-32 o=p_${w}_lkl.png; r w=$w $P part=head e=grin gx=32 o=p_${w}_lkr.png
r w=$w $P part=body e=grin o=p_${w}_body.png; r w=$w $P pose=sill fr=0 bare=1 o=p_${w}_hands.png; done; touch fin3.done
