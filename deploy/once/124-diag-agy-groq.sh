#!/bin/bash
# 15 Dec: run the Antigravity/Groq diagnosis as the hub's own user (so no root-owned DB files).
cd "$(dirname "$0")/../.." || exit 1
U=$(stat -c %U data 2>/dev/null || stat -c %U .)
sudo -u "$U" -H node scripts/diag-agy-groq.mjs
exit 0
