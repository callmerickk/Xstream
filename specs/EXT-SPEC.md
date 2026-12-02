# Xcoder Web extension (build in folder `xcoder-web-ext/`)
Chrome Manifest V3 extension. Must work in desktop Chrome AND in Quetta browser on Android (Chromium, loads unpacked/zip extensions). No external libraries, plain JS. Files: manifest.json, background.js, content.js, options.html, options.js, icon.png is NOT needed (omit icons).

Purpose: the user's own logged-in browser tab of a chat website acts as a hub worker. The user logs in and solves any security check themselves. NEVER solve, bypass or hide captchas/checks, never fake fingerprints.

## Options page
Fields saved in chrome.storage.local: hubUrl (default https://130-210-108-240.sslip.io), token (worker token), and a list of accounts: {site: 'arena'|'freebuff', alias: 'ar-XXXX'}. Usually one account per site per browser profile. "Test connection" button calls heartbeat for each alias and shows OK/error.

## Sites (in background.js, easy to extend)
- arena: provider 'arena', url 'https://lmarena.ai/?mode=direct' (also matches arena.ai, lmarena.ai)
- freebuff: provider 'freebuffweb', url 'https://freebuff.com/'
Each: input selector 'textarea, div[contenteditable="true"]', send selector 'button[type=submit], button[aria-label*="Send" i]', busy selector 'button[aria-label*="Stop" i]'.

## Hub worker API (Authorization: Bearer <token>, JSON)
- POST {hubUrl}/api/worker/heartbeat {alias}
- POST /api/worker/pull {provider, alias} -> 204 (no job) or {jobId, prompt, system, model}
- POST /api/worker/progress {jobId, text}
- POST /api/worker/push {jobId, text}
- POST /api/worker/fail {jobId, reason: 'check'|'rate'|'limit'|'other', detail, partial}

## background.js
- chrome.alarms every 0.5 min (Quetta may allow less; also run a loop with setTimeout every 15 s while a tab is busy). For each account: heartbeat + pull.
- On a job: find an open tab for that site, else chrome.tabs.create (active:false on desktop). Start a NEW chat (navigate to site url). Send message {type:'run', prompt: system ? system+'\n\n'+prompt : prompt, jobId} to the content script; wait for result.
- Content script replies with progress (forward to /progress at most every 3 s), done (push), check (fail reason 'check' with detail 'security check - solve it in your browser', leave tab open and focus it), error (fail 'other').
- Close tabs the extension opened after 5 minutes idle; reopen when a job comes.
- One job at a time per account.

## content.js (runs on arena/lmarena/freebuff pages)
- Detect security check: iframes with src containing 'challenges.cloudflare.com', 'hcaptcha', 'recaptcha', or text 'Verify you are human' / 'security check'. If seen at start or during the wait -> reply {type:'check'}.
- Type the prompt: for textarea use the native value setter + input event; for contenteditable use document.execCommand('insertText'). Then click send (or Enter key event).
- Read answer: text of the page main area after the last occurrence of the prompt's last non-empty line; convert <pre> blocks to ``` fences with the language from a language-xxx class. Poll every 700 ms; done when text stable for 4 s and no busy element; timeout 6 minutes -> error with partial.
- Send progress every 3 s.
