#!/usr/bin/env bash
# Mirror files that apply_update wrote live back into the hub-release branch,
# so the 2-minute auto-updater never overwrites worker changes with older code.
# Needs the server's deploy key to have write access on GitHub. Args: task id, then file paths.
set -uo pipefail
ID="$1"; shift
log() { node --input-type=module -e "const m = await import('$HOME/xcoder/src/db.js'); m.logEvent(process.argv[1], process.argv[2]);" "$1" "$2" >/dev/null 2>&1 || true; }
sleep 5
main() {
SRC="$HOME/hub-src"; APP="$HOME/xcoder"
export GIT_SSH_COMMAND="ssh -i $HOME/.ssh/hub_deploy -o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new"
cd "$SRC"
git fetch -q --depth 1 origin hub-release && git reset -q --hard origin/hub-release || return 1
for f in "$@"; do mkdir -p "$(dirname "$f")"; cp "$APP/$f" "$f"; done
git add -- "$@"
git diff --cached --quiet && { echo "nothing to sync"; return 0; }
git -c user.name="Xcoder hub" -c user.email="hub@xcoder.local" commit -qm "Applied hub task #$ID

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
Claude-Session: https://claude.ai/code/session_01Qanfw5Tmoj1JjHNjag9ZrD"
git push -q origin HEAD:hub-release 2>&1 && echo "pushed"
}
OUT=$(main "$@" 2>&1); RC=$?
if [ $RC -eq 0 ]; then log info "git sync task #$ID: $(echo "$OUT" | tail -1)"; else log warn "git sync task #$ID failed: $(echo "$OUT" | tail -2 | tr '\n' ' ' | cut -c1-180)"; fi
