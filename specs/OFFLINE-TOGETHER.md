# Xstream: Offline Watch Together (no internet, same Wi-Fi or hotspot)
Write ONE new Kotlin file: `app/src/main/java/com/example/streamnest/OfflineTogether.kt`, package `com.example.streamnest`.
Android, Kotlin, Jetpack Compose (material3), coroutines, kotlinx.serialization is available, NO new libraries.
Must compile: use only android.*, java.*, kotlinx.coroutines.*, androidx.compose.*, and `com.journeyapps.barcodescanner.*` + `com.google.zxing.*` (zxing-android-embedded 4.3.0 is in the app).

## object OfflineTogether
- `sealed` state: `val role: StateFlow<String>` = "off" | "host" | "guest"; `val peers: StateFlow<Int>` (guests connected); `val status: StateFlow<String>` (one short line for the UI).
- `fun host(ctx: Context, file: java.io.File, title: String): String?` — starts:
  1. an HTTP file server on port 8765 (plain `java.net.ServerSocket`, a thread per connection, supports `Range: bytes=` with 206 Partial Content, `Content-Type: video/*` guessed from the extension, `Accept-Ranges: bytes`), serving ONLY that file at path `/v/<token>`; any other path or token → 404.
  2. a sync server on port 8766 (ServerSocket, newline-delimited JSON, one line per message).
  3. NSD registration (android.net.nsd.NsdManager) of service type `_xstreamtg._tcp`, name `Xstream · <title>` (max 40 chars), port 8766, attribute `t` = token.
  Returns the join text `xstg://<ip>:8765/<token>?n=<urlencoded title>` (or null if no Wi-Fi/hotspot address). `token` = 12 random url-safe chars.
- Local IP: iterate `java.net.NetworkInterface`; prefer interfaces named `wlan*`, `ap*`, `swlan*`, `softap*`; IPv4, not loopback. Hotspot hosts must work.
- `suspend fun join(text: String): Pair<String, String>?` — parses `xstg://ip:port/token?n=title`, connects the sync socket (ip:8766, send `{"hello":"<token>"}`), returns (streamUrl = `http://ip:8765/v/<token>`, title) or null.
- `fun discover(ctx: Context): Flow<List<Pair<String, String>>>` — NSD discovery of `_xstreamtg._tcp`, resolves each to a join text (uses the `t` attribute) and emits (name, joinText) list; stops when the flow is cancelled.
- Sync protocol (both directions, newline JSON): `{"op":"state","playing":true,"pos":123456,"at":<host System.currentTimeMillis()>}`; the host sends state every 2 s and immediately after any play/pause/seek; guests send `{"op":"ask","playing":..,"pos":..}` when THEY play/pause/seek, and the host applies + rebroadcasts (host is the authority).
- `val remote: SharedFlow<SyncCmd>` with `data class SyncCmd(val playing: Boolean, val posMs: Long)` — what the local player must do (for guests: from host state; correct position as pos + (now - at) when playing; emit only if drift > 1500 ms or play state differs. For the host: from guests' "ask").
- `fun local(playing: Boolean, posMs: Long, user: Boolean)` — the player reports its state; `user=true` when the person tapped play/pause/seek. Host: broadcast; guest: send "ask" only when user=true.
- `fun stop()` — closes everything, unregisters NSD, role = "off". Safe to call twice.
- All networking on Dispatchers.IO; never crash the app (catch and put the message in `status`).

## Composables (same file)
- `@Composable fun OfflineHostSheet(file: java.io.File, title: String, onClose: () -> Unit, onStart: () -> Unit)` — a full-screen Dialog, dark (#0F1014 background, white text, accent #E50914). Starts `host()` once; shows: a QR code of the join text (zxing `com.journeyapps.barcodescanner.BarcodeEncoder().encodeBitmap(text, com.google.zxing.BarcodeFormat.QR_CODE, 640, 640)` as an Image), the text "Same Wi-Fi or your hotspot · no internet needed", the number of people joined, a big "Start movie" button (onStart) and "Stop" (stop() + onClose). If no address: "Turn on Wi-Fi or your hotspot first".
- `@Composable fun OfflineJoinSheet(onClose: () -> Unit, onJoined: (url: String, title: String) -> Unit)` — Dialog with: a list of nearby hosts from `discover()` (tap = join), and "Scan QR code" using `rememberLauncherForActivityResult(com.journeyapps.barcodescanner.ScanContract())` with `ScanOptions().setPrompt("Scan the code on the other phone").setBeepEnabled(false).setOrientationLocked(true).setCaptureActivity(PortraitScanActivity::class.java)`. On success call join() then onJoined.

Output only the file as one `// file: xstream/OfflineTogether.kt` block, complete, no placeholders, no markdown fences.
