#!/bin/bash
# 15 Dec: Groq keys whose organization Groq restricted are switched off with a clear reason (they fail every call).
cd "$(dirname "$0")/../.." || exit 1
U=$(stat -c %U data 2>/dev/null || stat -c %U .)
sudo -u "$U" -H node -e "
import('./src/db.js').then(({ run, logEvent }) => {
  const n = run(\"UPDATE accounts SET status = 'disabled', last_error = 'auth: Groq restricted this organization — make a new Groq account/key' WHERE provider = 'groq' AND last_error LIKE '%Organization has been restricted%'\").changes;
  logEvent('info', 'groq: ' + n + ' restricted key(s) switched off');
});"
exit 0
