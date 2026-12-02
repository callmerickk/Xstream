# Next plan — features to build (after Xcoder is finished)

Source of ideas: ARVIO (github.com/ProdigyV21/ARVIO, Apache-2.0) — studied for reference only.
Rule: we do NOT copy code. We read how it works and write our own implementation (no licence obligations).
Keep: our UI and instant-play logic as they are. Only add what is missing. Build only what the owner approves.

## 0. Licence fix first (owner's "no GPL" rule)
- Phone build uses NextLib (`io.github.anilbeesetti:nextlib-media3ext`) — licence **GPL-3.0** (checked in its repo).
- Fix: build our own LGPL FFmpeg for phone (audio + video decoders, no `--enable-gpl`), like the TV build (TV is already LGPL-2.1, audio-only, see FFMPEG.md), then drop NextLib.
- Also verify which libVLC (`libvlc-all`) parts we ship: libVLC is LGPL but some plugins are GPL.

## Missing features (candidates — owner approves which)
Suggested order: Live TV UI → Sports hub → AI subtitles → rest.

### Live TV UI (sources stay CloudStream / CNCVerse add-ons)
1. TV guide (EPG) grid that scrolls smoothly through thousands of channels, now/next.
2. Catch-up (watch programmes that already aired).
3. New live player: mini-player, favourites, recently watched channels.

### Sports hub ("game mode")
4. Live scores and today's fixtures.
5. My teams (follow teams, their matches first).
6. Where to watch: each match linked to the channels showing it.

### AI subtitles
7. Translate subtitles on the fly into any language (video player; today we only translate in Music/voice assistant).
8. Sync by hearing: auto-fix subtitle timing by listening to the audio (ARVIO: offline speech recognition + voice detection).
9. Works on live TV too.

### Others
10. Music on TV: charts, synced lyrics, queue, library on the TV app (exists on phone — check TV).
11. Sleep timer (music/video).
13. Home servers: Plex, Jellyfin, Emby, Navidrome/Subsonic, server setup typed on the phone.
14. One account every screen: profiles, watchlists, progress synced across TV/phone/tablet/web (partly via Firebase/Trakt).
15. Dolby Vision / HDR10+ fix: strip DV/HDR10+ so files play on TVs without support (Xstream only detects DV in ranking).
16. Chromecast + DLNA casting.

## Already in Xstream/StreamX (skip)
QR/TV login & phone input, keyframe fast seek, auto frame rate, trailers, Trakt/SIMKL, release calendar, collections,
Watch together, next-episode autoplay, external player, News tab, live TV sources (M3U/Xtream), music sources + synced
lyrics (phone), updater, Cloudflare workers.

## How we'll build
Index ARVIO in Graphify (free plan: 3 repos) to look up how a feature works cheaply → split into small jobs → Xcoder
workers write our own version → review → Xstream beta behind a Feature switch → StreamX after approval.
