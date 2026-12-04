#!/usr/bin/env bash
# One-time: push worker task #64 (OfflineTogether.kt) to Xstream branch xs-0.9.11.
set -e
sudo -u ubuntu bash <<'SH'
set -e
export GIT_SSH_COMMAND="ssh -i $HOME/.ssh/hub_deploy -o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new"
D=/tmp/task64-push; rm -rf $D
git clone -q --depth 1 -b xs-0.9.11 git@github.com:callmerickk/Xstream.git $D
F=app/src/main/java/com/example/streamnest/OfflineTogether.kt
cp /home/ubuntu/xcoder/data/staging/64/$F $D/$F
cd $D && git add $F && git -c user.name="Xcoder hub" -c user.email=hub@xcoder.local commit -qm "Worker task #64: OfflineTogether.kt

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>" && git push -q origin HEAD:xs-0.9.11
rm -rf $D
SH
echo pushed
