# Xcoder Web (rename of webbridge UI): Chat / Code modes
Change only webbridge/public/index.html and webbridge/server.js (and webbridge/sites.json if needed). Keep every existing feature and the look (see webbridge/UI-SPEC.md). Plain JS, no libraries.

1. Rename visible name "webbridge" to "Xcoder Web" (title, sidebar header, top bar, manifest name in webbridge/public/manifest.json if present).
2. Two modes, a segmented switch at the top of the sidebar: **Chat** and **Code**. Each chat stores `mode`. Sidebar lists only chats of the current mode.
   - Chat mode: only duck.ai accounts. On a new chat the user picks a duck account + model; after the first message they are LOCKED for that chat (pills disabled, small lock icon). Follow-ups always go to the same duck.ai chat (chatUrl) and only the new message is sent (never history).
   - Code mode: all other sites (everything except duck), with switching as today.
3. Long messages (any site, any mode) longer than the site's maxChars: server sends them in parts inside the SAME site chat: "Part 1/N of my message. Reply only: OK" ... last part: "Part N/N. Now answer my whole message." Wait for each reply before the next part; stream only the final answer to the UI. Do the same for carried history in Code mode when switching sites (send history in parts, then the question). Remove the conversation.txt file attempt (duck.ai accepts only images). Keep a note in the UI: "Sent in N parts (site limit)".
4. Chat mode: when a duck chat passes 60 messages, show a banner "This chat is long — start a fresh one" with a button that starts a new duck chat whose first message is a short summary request flow is NOT needed now; just the banner + new-chat button carrying the title.
