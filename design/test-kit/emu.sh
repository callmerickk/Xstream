# pushes surf-xstream head + test patches to surf-test, runs the emulator, fetches the shots
cd /home/claude/xstream; H=$(git rev-parse surf-xstream); W=/home/claude/work/wt; rm -rf $W; git worktree prune; git worktree add -q --detach $W $H; cd $W
rm -f .github/workflows/*; cp /home/claude/work/t/surf-test.yml .github/workflows/; sed -i 's/timeout-minutes: 14/timeout-minutes: 30/' .github/workflows/surf-test.yml; cp /home/claude/work/t/surf.sh /home/claude/work/t/steps.sh /home/claude/work/t/surf-icons.sh tools/
[ -n "$SX" ] && python3 tools/streamx-rehearsal.py
python3 /home/claude/work/t/patch.py; git add -A; git commit -qm "Emulator check (never released)"; git push -q -f origin HEAD:refs/heads/surf-test 2>/dev/null; git rev-parse --short HEAD > /home/claude/work/t/sha; cat /home/claude/work/t/sha
