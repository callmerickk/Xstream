# Chat UI spec — copy exactly into Xcoder AI

This is the reference UI for Xcoder AI. Every item below was asked for, tested and fixed in webbridge.
When Xcoder AI gets its own chat screen, copy `webbridge/public/index.html` behaviour item by item. **Do not change it.**
Add new items here whenever the UI changes.

## Look
- Claude-style dark theme. Background `#171717`, sidebar `#0e0e0e`, panel `#232322`, lines `#2e2e2c`, text `#f4f3ee`, muted `#9a978f`, accent orange `#d97757`, user bubble `#2a2a28`.
- Answers use a serif font (Georgia). The UI uses the system sans font.
- Installable as a phone app (PWA): `manifest.json` is standalone with theme `#171717`; the icon is an orange asterisk (192/512 px); `sw.js` is the service worker.

## Sidebar
- Header: the app name (serif) and a search icon. Search filters chats by title and message text.
- Nav rows with line icons: **Projects** and **Artifacts**. Planned for later: Code and Scheduled.
- Two sections, **Pinned** and **Recents**. Each chat row has a speech-bubble icon.
- A white **＋ New chat** pill floats at the bottom right.
- **Long-press (500 ms) or right-click a chat** opens a menu:
  - 📌 Pin / Unpin
  - ✎ Rename
  - ▢ Add to project / Move or remove from project
  - 🗑 Delete (asks first)
- Long-press must not select text. The sidebar uses `user-select:none` and `-webkit-touch-callout:none`.
- The menu opens below the item when the item is in the top half of the screen, otherwise above it.
- On a phone, the sidebar is a drawer (☰). Tapping a chat or the main area closes it.

## Chats
- **Auto title:** the chat is named after the topic of the first message. Filler such as "can you", "please", "create a", "what is" or "how do I" is removed, the name is cut at a linking word ("in", "for", "with", …) and kept to 6 words or fewer. Examples: "Create a simple to-do list website in one HTML file" → "To-do list website"; "hi" → "Greeting".
- If the first answer contains an artifact with a `<title>`, that title becomes the chat name.
- A manual rename switches auto-naming off.
- **The app always reopens the last open chat**, both when it is launched and after a refresh (`wb.cur` in localStorage).
- Up to 100 chats are kept in localStorage (`wb.chats`), with attachment data stripped.

## Projects
- The Projects page lists all projects and has a "New project" button.
- A project page has:
  - rename and delete (deleting a project moves its chats back to Recents);
  - **project instructions**, which are added to the first message of every new chat in that project;
  - a "New chat in this project" button;
  - the list of the project's chats.

## Artifacts
- Any HTML or SVG answer (or code containing `<html>`, `<!doctype html>` or `<body>`) becomes an **artifact card**: 🌐 title, "Artifact · lang · N lines", **▶ Preview** and **⤓ Download** (saved as `<title>.html`).
- The **Artifacts page** lists every artifact from every chat, each with Preview and Download. Tapping a card opens its chat.
- **Live preview** is a full-screen sandboxed iframe (`srcdoc`) with "Open in new tab" and "✕ Close".

## Messages
- Code always sits in a **rounded window**. Its header shows the language, a **⧉ copy icon that copies only the code**, and ▶ live preview for web code.
- Markdown support: headings, `-`, `*` and `•` lists, numbered lists, `---` rules, `inline code` and **bold**.
- While waiting, a spinning orange ✳ with a shimmering "Thinking…" label is shown. The answer then types out smoothly (requestAnimationFrame).
- After an answer: ⧉ Copy, ⇪ Share, ▷ Read aloud (■ stops it), ↻ Retry.
- Errors are shown as an orange note with a Retry button.
- Images the site generates are shown and can be downloaded.
- The model name appears as a small line above each answer.

## Composer
- A ＋ button attaches images, video and text or code files. They show as 96 px preview chips with ✕ to remove.
- Pasting files attaches them. Pasting more than 1500 characters becomes a **"Pasted content.txt"** chip instead of filling the box.
- Two separate pills:
  - **site / account pill:** sites → accounts → "+ Add account" / "Import login";
  - **model pill:** "Default model" plus that site's model list.
- Switching the site, account or model in the middle of a chat starts a new chat on that site, carries the conversation over and shows only the new answer.
- Enter sends on desktop; on a phone, the ↑ button sends. While an answer is streaming, the send button becomes ■ to stop.

## Reader rules (how answers are read from the sites)
- The reader takes only the text after the last line of our prompt, so the history we send is never echoed back.
- These lines are dropped: "Generating response", "Jump to latest response", "Stop generating", "Thinking", and model-label lines.
- `<pre>` blocks are turned back into ``` fences with their language, so code stays code.
- When a site shows a security check, the user is told to solve it on the Browser page. Checks are never solved or bypassed automatically.

## Planned for Xcoder AI (build these)
- **Connectors:** with every message, the bridge tells the site which tools exist (GitHub, web search, Xcoder hub, server files, MCP servers). The AI replies with a small fenced `tool` JSON request; the bridge runs it and sends the result back automatically, looping until a final answer. Each tool call costs one extra site message.
- **Plugins:** a saved bundle of instructions plus a set of enabled tools, switched on per chat or project with a toggle (like a Project with tools).
- **Site message limits:** each site has `maxChars` (duck.ai 15,500). When a chat moves to another site and the history doesn't fit, the **complete conversation (all messages and code) is attached as `conversation.txt`**. If the site refuses text files (its file box doesn't accept them, or no file name appears), the newest messages that fit are typed instead and a note says so. A single message longer than the limit is sent the same way.
