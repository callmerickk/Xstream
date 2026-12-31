# pushes the current surf-xstream head to surf-test with a compile-only workflow, waits, prints errors
cd /home/claude/xstream; H=$(git rev-parse surf-xstream); W=/home/claude/work/wt; rm -rf $W; git worktree prune; git worktree add -q --detach $W $H; cd $W
rm -f .github/workflows/*; python3 - <<'P'
s=open('/home/claude/work/t/surf-test.yml').read()
i=s.index('      - name: Enable KVM'); s=s[:i]; a=s.index('      - run: cp app'); s=(s[:a]+s[s.index('      - name: Errors'):]).replace('assemblePhoneDebug','compilePhoneDebugKotlin')
s=s.replace('for c in 0 15 30 45','for c in 0 15 30 45 60 75').replace('head -60','head -90')
open('.github/workflows/surf-test.yml','w').write(s)
P
git add -A; git commit -qm "compile check (never released)"; git push -q -f origin HEAD:refs/heads/surf-test; S=$(git rev-parse --short HEAD); echo $S; python3 /home/claude/work/ci.py surf-test 590 $S
