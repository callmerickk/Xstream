package com.example.streamnest

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import java.io.*
import java.net.*
import java.security.SecureRandom

/**
 * Offline Watch Together: one phone serves its downloaded file over Wi-Fi or its own hotspot (no internet),
 * others play it from there and stay in sync. Port 8765 = the file (with Range), 8766 = sync (one JSON per line).
 * The host is the authority: guests send "ask" when they play/pause/seek, the host applies and rebroadcasts.
 */
object OfflineTogether {
    data class SyncCmd(val playing: Boolean, val posMs: Long)

    private val _role = MutableStateFlow("off"); val role: StateFlow<String> = _role
    private val _peers = MutableStateFlow(0); val peers: StateFlow<Int> = _peers
    private val _status = MutableStateFlow(""); val status: StateFlow<String> = _status
    private val _remote = MutableSharedFlow<SyncCmd>(extraBufferCapacity = 8); val remote: SharedFlow<SyncCmd> = _remote

    private const val FILE_PORT = 8765
    private const val SYNC_PORT = 8766
    private const val TYPE = "_xstreamtg._tcp."
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var token = ""
    private var file: File? = null
    private var fileServer: ServerSocket? = null
    private var syncServer: ServerSocket? = null
    private val guests = java.util.concurrent.CopyOnWriteArrayList<BufferedWriter>()
    private var hostOut: BufferedWriter? = null
    private var hostSocket: Socket? = null
    private var nsd: NsdManager? = null
    private var reg: NsdManager.RegistrationListener? = null
    private var last: SyncCmd? = null
    /** Online mode: the movie's real address; null = a downloaded file is shared. */
    private var upstream: String? = null
    private var cacheDir: File? = null
    private val http by lazy {
        okhttp3.OkHttpClient.Builder().followRedirects(true).connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS).build()
    }
    private const val BLOCK = 1L shl 20 // 1 MB pieces, each fetched from the internet once for everyone

    private fun newToken(): String {
        val abc = "abcdefghijkmnpqrstuvwxyz23456789"; val r = SecureRandom()
        return (1..12).map { abc[r.nextInt(abc.length)] }.joinToString("")
    }

    /** Wi-Fi or hotspot IPv4 address of this phone. */
    private fun localIp(): String? = runCatching {
        val all = NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
        val pref = all.sortedBy { n -> if (Regex("^(wlan|ap|swlan|softap)").containsMatchIn(n.name)) 0 else 1 }
        pref.flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
    }.getOrNull()

    fun host(ctx: Context, f: File, title: String): String? {
        stop()
        val ip = localIp() ?: run { _status.value = "Turn on Wi-Fi or your hotspot first"; return null }
        token = newToken(); file = f; upstream = null; scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        _role.value = "host"; _peers.value = 0; _status.value = "Waiting for people to join"
        try {
            val fs = ServerSocket(FILE_PORT); fileServer = fs
            val ss = ServerSocket(SYNC_PORT); syncServer = ss
            scope.launch { while (isActive) { val c = runCatching { fs.accept() }.getOrNull() ?: break; launch { serveFile(c) } } }
            scope.launch { while (isActive) { val c = runCatching { ss.accept() }.getOrNull() ?: break; launch { syncGuest(c) } } }
        } catch (e: Exception) { stop(); _status.value = "Could not start: ${e.message}"; return null }
        runCatching {
            val m = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager; nsd = m
            val info = NsdServiceInfo().apply { serviceName = "${Brand.NAME} · ${title.take(30)}"; serviceType = TYPE; port = SYNC_PORT; setAttribute("t", token); setAttribute("n", title.take(40)) }
            val l = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(i: NsdServiceInfo) {}
                override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) {}
                override fun onServiceUnregistered(i: NsdServiceInfo) {}
                override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
            }
            reg = l
            m.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
        }
        return "xstg://$ip:$FILE_PORT/$token?n=" + URLEncoder.encode(title.take(60), "UTF-8")
    }

    /**
     * Shares what is playing ONLINE with phones on this phone's hotspot / Wi-Fi: they get it from here, so only this
     * phone uses mobile data, and each 1 MB piece is downloaded once for everybody (kept in a small cache).
     */
    fun hostStream(ctx: Context, url: String, title: String): String? {
        val code = host(ctx, File(ctx.cacheDir, "tg-none"), title) ?: return null
        upstream = url; file = null
        cacheDir = File(ctx.cacheDir, "tg-cache").apply { deleteRecursively(); mkdirs() }
        return code
    }

    private fun fetchBlock(url: String, index: Long, total: Long?): ByteArray? {
        val dir = cacheDir ?: return null
        val f = File(dir, "${url.hashCode().toUInt()}-$index")
        if (f.exists()) return f.readBytes()
        val start = index * BLOCK
        val end = (start + BLOCK - 1).let { e -> total?.let { minOf(e, it - 1) } ?: e }
        val req = okhttp3.Request.Builder().url(url).header("Range", "bytes=$start-$end").header("User-Agent", "Mozilla/5.0 (Linux; Android 14) Xstream").build()
        val bytes = runCatching { http.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null } }.getOrNull() ?: return null
        runCatching { f.writeBytes(bytes) }
        // Keep the cache small: newest ~400 MB.
        runCatching { dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(400)?.forEach { it.delete() } }
        return bytes
    }

    private val totals = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun totalOf(url: String): Long? = totals[url] ?: runCatching {
        http.newCall(okhttp3.Request.Builder().url(url).header("Range", "bytes=0-0").build()).execute().use { r ->
            r.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: r.header("Content-Length")?.toLongOrNull()
        }
    }.getOrNull()?.also { totals[url] = it }

    /** HLS playlists: every address inside points back to this phone (/p/<token>?u=...). */
    private fun rewritePlaylist(base: String, text: String): String {
        fun abs(u: String) = runCatching { URL(URL(base), u).toString() }.getOrDefault(u)
        fun local(u: String) = "/p/$token?u=" + URLEncoder.encode(abs(u), "UTF-8")
        return text.lines().joinToString("\n") { line ->
            when {
                line.isBlank() -> line
                line.startsWith("#") -> Regex("URI=\"([^\"]+)\"").replace(line) { m -> "URI=\"${local(m.groupValues[1])}\"" }
                else -> local(line.trim())
            }
        }
    }

    private fun serveProxy(out: BufferedOutputStream, target: String, range: String?, head: Boolean) {
        val isList = target.contains(".m3u8", true)
        if (isList) {
            val text = runCatching { http.newCall(okhttp3.Request.Builder().url(target).build()).execute().use { it.body?.string() } }.getOrNull()
            val body = (text?.let { rewritePlaylist(target, it) } ?: "").toByteArray()
            out.write("HTTP/1.1 ${if (text != null) "200 OK" else "502 Bad Gateway"}\r\nContent-Type: application/vnd.apple.mpegurl\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
            if (!head) out.write(body); out.flush(); return
        }
        val total = totalOf(target)
        var start = 0L; var end = (total ?: Long.MAX_VALUE) - 1
        range?.removePrefix("bytes=")?.split('-')?.let { p -> p.getOrNull(0)?.toLongOrNull()?.let { start = it }; p.getOrNull(1)?.toLongOrNull()?.let { end = minOf(it, end) } }
        if (total == null && range == null) end = Long.MAX_VALUE - 1
        val len = if (total != null) end - start + 1 else null
        val type = if (target.contains(".ts", true)) "video/mp2t" else "video/mp4"
        val headLine = if (range != null && total != null) "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes $start-$end/$total\r\n" else "HTTP/1.1 200 OK\r\n"
        out.write((headLine + "Content-Type: $type\r\nAccept-Ranges: bytes\r\n" + (len?.let { "Content-Length: $it\r\n" } ?: "") + "Connection: close\r\n\r\n").toByteArray())
        if (head) { out.flush(); return }
        var pos = start
        while (pos <= end) {
            val idx = pos / BLOCK
            val block = fetchBlock(target, idx, total) ?: break
            val from = (pos - idx * BLOCK).toInt()
            if (from >= block.size) break
            val n = minOf(block.size - from, (end - pos + 1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            out.write(block, from, n); pos += n
            if (block.size < BLOCK) break
        }
        out.flush()
    }

    private fun serveFile(c: Socket) {
        runCatching {
            c.use { s ->
                val input = BufferedReader(InputStreamReader(s.getInputStream()))
                val first = input.readLine() ?: return@use
                var range: String? = null
                while (true) { val l = input.readLine() ?: break; if (l.isEmpty()) break; if (l.startsWith("Range:", true)) range = l.substringAfter(':').trim() }
                val out = BufferedOutputStream(s.getOutputStream())
                val path = first.split(' ').getOrNull(1).orEmpty()
                val up = upstream
                if (up != null) {
                    val target = when {
                        path == "/v/$token" -> up
                        path.startsWith("/p/$token?u=") -> URLDecoder.decode(path.substringAfter("?u="), "UTF-8")
                        else -> null
                    }
                    if (target == null) { out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray()); out.flush(); return@use }
                    serveProxy(out, target, range, first.startsWith("HEAD"))
                    return@use
                }
                val f = file
                if (f == null || path != "/v/$token" || !f.exists()) { out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray()); out.flush(); return@use }
                val len = f.length()
                var start = 0L; var end = len - 1
                range?.removePrefix("bytes=")?.split('-')?.let { p -> p.getOrNull(0)?.toLongOrNull()?.let { start = it }; p.getOrNull(1)?.toLongOrNull()?.let { end = minOf(it, len - 1) } }
                val type = when (f.extension.lowercase()) { "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "ts" -> "video/mp2t"; else -> "video/mp4" }
                val head = if (range != null) "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes $start-$end/$len\r\n" else "HTTP/1.1 200 OK\r\n"
                out.write((head + "Content-Type: $type\r\nAccept-Ranges: bytes\r\nContent-Length: ${end - start + 1}\r\nConnection: close\r\n\r\n").toByteArray())
                if (!first.startsWith("HEAD")) RandomAccessFile(f, "r").use { raf ->
                    raf.seek(start); val buf = ByteArray(64 * 1024); var left = end - start + 1
                    while (left > 0) { val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt()); if (n <= 0) break; out.write(buf, 0, n); left -= n }
                }
                out.flush()
            }
        }
    }

    private fun syncGuest(c: Socket) {
        val w = BufferedWriter(OutputStreamWriter(c.getOutputStream()))
        runCatching {
            val r = BufferedReader(InputStreamReader(c.getInputStream()))
            val hello = JSONObject(r.readLine() ?: "{}")
            if (hello.optString("hello") == token) {
                guests.add(w); _peers.value = guests.size; _status.value = "${guests.size} joined"
                last?.let { send(w, it) }
                while (true) {
                    val o = JSONObject(r.readLine() ?: break)
                    if (o.optString("op") == "ask") {
                        val cmd = SyncCmd(o.optBoolean("playing"), o.optLong("pos"))
                        _remote.tryEmit(cmd); broadcast(cmd)
                    }
                }
            }
        }
        guests.remove(w); _peers.value = guests.size; runCatching { c.close() }
    }

    private fun stateLine(cmd: SyncCmd) = JSONObject().put("op", "state").put("playing", cmd.playing).put("pos", cmd.posMs).put("at", System.currentTimeMillis()).toString()
    private fun send(w: BufferedWriter, cmd: SyncCmd) = runCatching { synchronized(w) { w.write(stateLine(cmd)); w.newLine(); w.flush() } }.isSuccess
    private fun broadcast(cmd: SyncCmd) { last = cmd; scope.launch { guests.forEach { if (!send(it, cmd)) guests.remove(it) }; _peers.value = guests.size } }

    /** Guest: connect to the host from its join text. Returns (stream url, title). */
    suspend fun join(text: String): Pair<String, String>? = withContext(Dispatchers.IO) {
        try {
            val u = URI(text.trim().replaceFirst("xstg://", "http://"))
            val ip = u.host ?: return@withContext null
            val tok = u.path.trim('/').substringAfterLast('/')
            val title = u.rawQuery?.split('&')?.firstOrNull { it.startsWith("n=") }?.let { URLDecoder.decode(it.removePrefix("n="), "UTF-8") } ?: "Watch together"
            stop(); scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val s = Socket(); s.connect(InetSocketAddress(ip, SYNC_PORT), 5000)
            hostSocket = s
            val w = BufferedWriter(OutputStreamWriter(s.getOutputStream())); hostOut = w
            w.write(JSONObject().put("hello", tok).toString()); w.newLine(); w.flush()
            _role.value = "guest"; _status.value = "Connected"
            scope.launch {
                runCatching {
                    val r = BufferedReader(InputStreamReader(s.getInputStream()))
                    while (isActive) {
                        val o = JSONObject(r.readLine() ?: break)
                        if (o.optString("op") != "state") continue
                        val playing = o.optBoolean("playing")
                        val pos = o.optLong("pos") + if (playing) (System.currentTimeMillis() - o.optLong("at")).coerceIn(0L, 5000L) else 0L
                        _remote.tryEmit(SyncCmd(playing, pos))
                    }
                }
                _status.value = "The other phone left"; _role.value = "off"
            }
            "http://$ip:$FILE_PORT/v/$tok" to title
        } catch (e: Exception) { _status.value = "Could not join: ${e.message}"; null }
    }

    /** The player reports its state. Host: shares it. Guest: asks the host only when the person acted. */
    fun local(playing: Boolean, posMs: Long, user: Boolean) {
        when (_role.value) {
            "host" -> broadcast(SyncCmd(playing, posMs))
            "guest" -> if (user) scope.launch {
                runCatching { hostOut?.let { w -> synchronized(w) { w.write(JSONObject().put("op", "ask").put("playing", playing).put("pos", posMs).toString()); w.newLine(); w.flush() } } }
            }
        }
    }

    /** Nearby hosts on this Wi-Fi: (name, join text). */
    fun discover(ctx: Context): Flow<List<Pair<String, String>>> = callbackFlow {
        val mgr = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
        val found = linkedMapOf<String, String>()
        val lock = (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager)
            ?.createMulticastLock("xstg")?.apply { setReferenceCounted(false); runCatching { acquire() } }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) {}
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(i: NsdServiceInfo) { found.remove(i.serviceName); trySend(found.toList()) }
            @Suppress("DEPRECATION")
            override fun onServiceFound(i: NsdServiceInfo) {
                runCatching {
                    mgr.resolveService(i, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(x: NsdServiceInfo, e: Int) {}
                        override fun onServiceResolved(x: NsdServiceInfo) {
                            val ip = x.host?.hostAddress ?: return
                            val t = x.attributes["t"]?.let { String(it) } ?: return
                            val n = x.attributes["n"]?.let { String(it) } ?: x.serviceName
                            found[x.serviceName] = "xstg://$ip:$FILE_PORT/$t?n=" + URLEncoder.encode(n, "UTF-8")
                            trySend(found.toList())
                        }
                    })
                }
            }
        }
        runCatching { mgr.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
        trySend(emptyList())
        awaitClose { runCatching { mgr.stopServiceDiscovery(listener) }; runCatching { lock?.release() } }
    }

    fun stop() {
        runCatching { reg?.let { nsd?.unregisterService(it) } }; reg = null
        runCatching { fileServer?.close() }; runCatching { syncServer?.close() }; fileServer = null; syncServer = null
        runCatching { hostSocket?.close() }; hostSocket = null; hostOut = null
        guests.clear(); _peers.value = 0; last = null; upstream = null
        runCatching { cacheDir?.deleteRecursively() }; cacheDir = null
        scope.cancel(); _role.value = "off"
    }
}

private val TgBg = Color(0xFF0F1014)
private val TgRed = Color(0xFFE50914)

@Composable
fun OfflineHostSheet(file: File, title: String, onClose: () -> Unit, onStart: () -> Unit) {
    val ctx = LocalContext.current
    val code = remember { OfflineTogether.host(ctx, file, title) }
    val peers by OfflineTogether.peers.collectAsState()
    val status by OfflineTogether.status.collectAsState()
    val qr = remember(code) {
        code?.let { runCatching { com.journeyapps.barcodescanner.BarcodeEncoder().encodeBitmap(it, com.google.zxing.BarcodeFormat.QR_CODE, 640, 640).asImageBitmap() }.getOrNull() }
    }
    Dialog({ OfflineTogether.stop(); onClose() }, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(TgBg).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("Watch together · offline", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(title, Modifier.padding(top = 4.dp), fontSize = 14.sp, color = Color(0xFF9AA3B5))
            Spacer(Modifier.height(20.dp))
            if (qr == null) Text(status.ifBlank { "Turn on Wi-Fi or your hotspot first" }, color = Color(0xFFFF8A80))
            else {
                Image(qr, "Join code", Modifier.size(240.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(10.dp))
                Text("Same Wi-Fi or your hotspot · no internet needed", Modifier.padding(top = 14.dp), fontSize = 13.sp, color = Color(0xFF9AA3B5))
                Text("On the other phone: Downloads › Join nearby", fontSize = 13.sp, color = Color(0xFF9AA3B5))
                Text(if (peers == 0) "Nobody joined yet" else "$peers joined", Modifier.padding(top = 12.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
            Spacer(Modifier.height(24.dp))
            Button(onStart, enabled = qr != null, colors = ButtonDefaults.buttonColors(containerColor = TgRed)) { Text("Start movie", fontSize = 16.sp) }
            TextButton({ OfflineTogether.stop(); onClose() }) { Text("Stop", color = Color(0xFFB6BDCC)) }
        }
    }
}

@Composable
fun OfflineJoinSheet(onClose: () -> Unit, onJoined: (url: String, title: String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val nearby by remember { OfflineTogether.discover(ctx) }.collectAsState(emptyList())
    var msg by remember { mutableStateOf<String?>(null) }
    fun go(text: String) {
        scope.launch {
            msg = "Joining…"
            val r = OfflineTogether.join(text)
            if (r != null) onJoined(r.first, r.second) else msg = OfflineTogether.status.value.ifBlank { "Could not join" }
        }
    }
    val scan = rememberLauncherForActivityResult(com.journeyapps.barcodescanner.ScanContract()) { r -> r.contents?.takeIf { it.startsWith("xstg://") }?.let { go(it) } }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(TgBg).padding(24.dp)) {
            Text("Join nearby", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("Same Wi-Fi or the other phone's hotspot · no internet needed", Modifier.padding(top = 4.dp, bottom = 18.dp), fontSize = 13.sp, color = Color(0xFF9AA3B5))
            Button({
                scan.launch(com.journeyapps.barcodescanner.ScanOptions().setPrompt("Scan the code on the other phone").setBeepEnabled(false)
                    .setOrientationLocked(true).setCaptureActivity(PortraitScanActivity::class.java))
            }, colors = ButtonDefaults.buttonColors(containerColor = TgRed)) { Text("Scan QR code") }
            Text("Found nearby", Modifier.padding(top = 22.dp, bottom = 8.dp), fontSize = 13.sp, color = Color(0xFF8A94A8))
            if (nearby.isEmpty()) Text("Looking… (both phones on the same Wi-Fi or hotspot)", fontSize = 14.sp, color = Color(0xFF9AA3B5))
            nearby.forEach { (name, text) ->
                Text(name, Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x14FFFFFF))
                    .clickable { go(text) }.padding(14.dp), fontSize = 15.sp, color = Color.White)
            }
            msg?.let { Text(it, Modifier.padding(top = 14.dp), color = Color(0xFFFFC46B)) }
            Spacer(Modifier.weight(1f))
            TextButton(onClose) { Text("Close", color = Color(0xFFB6BDCC)) }
        }
    }
}


/** Player › Watch together › "Share with people nearby": one phone's internet for everyone on its hotspot. */
@Composable
fun NearbyStreamSheet(url: String, title: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val code = remember { OfflineTogether.hostStream(ctx, url, title) }
    val peers by OfflineTogether.peers.collectAsState()
    val status by OfflineTogether.status.collectAsState()
    val qr = remember(code) {
        code?.let { runCatching { com.journeyapps.barcodescanner.BarcodeEncoder().encodeBitmap(it, com.google.zxing.BarcodeFormat.QR_CODE, 640, 640).asImageBitmap() }.getOrNull() }
    }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(TgBg).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("Share with people nearby", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("They watch through this phone · only your internet is used", Modifier.padding(top = 4.dp), fontSize = 13.sp, color = Color(0xFF9AA3B5))
            Spacer(Modifier.height(20.dp))
            if (qr == null) Text(status.ifBlank { "Turn on your hotspot (or join the same Wi-Fi) first" }, color = Color(0xFFFF8A80))
            else {
                Image(qr, "Join code", Modifier.size(240.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(10.dp))
                Text("Friends: connect to your hotspot, then Watch together › Nearby", Modifier.padding(top = 14.dp), fontSize = 13.sp, color = Color(0xFF9AA3B5))
                Text(if (peers == 0) "Nobody joined yet" else "$peers joined", Modifier.padding(top = 12.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
            Spacer(Modifier.height(24.dp))
            Button(onClose, colors = ButtonDefaults.buttonColors(containerColor = TgRed)) { Text("Keep sharing · back to the movie") }
            TextButton({ OfflineTogether.stop(); onClose() }) { Text("Stop sharing", color = Color(0xFFB6BDCC)) }
        }
    }
}
