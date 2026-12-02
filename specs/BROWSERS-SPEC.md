# Hub: Browsers page + Freebuff web provider + worker token
Change only: src/providers/remote.js, src/providers/index.js (if registration is needed), src/server.js, public/index.html. Keep everything else as is. ES modules, node 22, express.

1. Provider: add `freebuffweb` (label 'Freebuff (browser)', short 'fw') as another remote placeholder exactly like arena/duck/v0, and register it wherever those are registered.
2. API (behind the existing dashboard auth, i.e. under /api after requireAuth):
   - GET /api/browsers -> { sites: [{ provider, label, accounts: [{ alias, status, lastSeen (ms or 0), alive (bool, remoteAlive) }] }] } for all channel 'remote' providers.
   - GET /api/worker-token -> { token: process.env.WORKER_TOKEN, hubUrl: the dashboard origin } (dashboard is logged in, so this is fine).
   - POST /api/browsers/test { alias } -> creates a tiny fast task "Say OK" routed to that account if the codebase supports pinning an account; otherwise return { ok:false, note:'not supported' }.
3. Dashboard public/index.html: add a "Browsers" tab/section in the existing style. Grouped by site name (Arena, Freebuff (browser), …). Each account row: alias, status chip (ready = alive & status ok, sleeping = not alive in 2 min, needs check = status needs_check, offline), last seen time, Test button. A "Worker token" box with Show/Copy, and short setup text: "Install the Xcoder Web extension (Chrome on PC, Quetta on Android), open its options, paste hub URL + token, add the account alias." Add-account button uses the existing account-add API for that provider if one exists.
