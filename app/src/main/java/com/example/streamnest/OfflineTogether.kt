package com.example.streamnest

import android.content.Context
import android.graphics.Bitmap
import android.net.NetworkInterface
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Base64
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUrlEncoded
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.*
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface as JNetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

object OfflineTogether {

    private val TAG = "OfflineTogether"

    // State
    private val _role = MutableStateFlow("off")
    val role: StateFlow<String> = _role

    private val _peers = MutableStateFlow(0)
    val peers: StateFlow<Int> = _peers

    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status

    // Sync
    data class SyncCmd(val playing: Boolean, val posMs: Long)

    private val _remote = MutableSharedFlow<SyncCmd>(replay = 1)
    val remote: SharedFlow<SyncCmd> = _remote

    // Internal state
    private var httpServerJob: Job? = null
    private var syncServerJob: Job? = null
    private var nsdRegistrationJob: Job? = null
    private var nsdDiscoveryJob: Job? = null
    private var hostBroadcastJob: Job? = null
    private var clientSyncJob: Job? = null

    private val httpExecutor = Executors.newCachedThreadPool()
    private val syncExecutor = Executors.newCachedThreadPool()

    private var currentToken: String? = null
    private var currentFile: File? = null
    private var currentTitle: String? = null
    private var hostIp: String? = null
    private var hostPort = 8765
    private var syncPort = 8766

    private val connectedClients = mutableListOf<Socket>()
    private val connectedClientsLock = Any()

    private var connectedClientOutputs = mutableListOf<BufferedWriter>()
    private val connectedClientOutputsLock = Any()

    private var nsdManager: NsdManager? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var resolveListener: NsdManager.ResolveListener? = null

    private var lastHostState: SyncCmd? = null
    private var lastHostStateAt: Long = 0
    private var lastGuestAsk: SyncCmd? = null

    private val secureRandom = SecureRandom()

    private var clientSyncSocket: Socket? = null
    private var clientSyncOutput: BufferedWriter? = null

    private fun generateToken(): String {
        val bytes = ByteArray(9)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING)
            .take(12)
    }

    private fun getLocalIp(): String? {
        try {
            val interfaces = JNetworkInterface.getNetworkInterfaces()
            val candidates = mutableListOf<InetAddress>()
            while (interfaces.hasMoreElements()) {
                val ni = interfaces.nextElement()
                val name = ni.name.lowercase()
                val isPreferred = name.startsWith("wlan") || name.startsWith("ap") ||
                    name.startsWith("swlan") || name.startsWith("softap")
                val addresses = ni.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        if (isPreferred) return addr.hostAddress
                        candidates.add(addr)
                    }
                }
            }
            return candidates.firstOrNull()?.hostAddress
        } catch (e: SocketException) {
            Log.e(TAG, "getLocalIp error", e)
            return null
        }
    }

    private fun guessContentType(file: File): String {
        val name = file.name.lowercase()
        return when {
            name.endsWith(".mp4") -> "video/mp4"
            name.endsWith(".mkv") -> "video/x-matroska"
            name.endsWith(".webm") -> "video/webm"
            name.endsWith(".avi") -> "video/x-msvideo"
            name.endsWith(".mov") -> "video/quicktime"
            name.endsWith(".flv") -> "video/x-flv"
            name.endsWith(".ts") -> "video/mp2t"
            name.endsWith(".m3u8") -> "application/vnd.apple.mpegurl"
            else -> "video/*"
        }
    }

    fun host(ctx: Context, file: File, title: String): String? {
        if (_role.value != "off") {
            _status.value = "Already running"
            return null
        }
        val ip = getLocalIp() ?: run {
            _status.value = "No Wi-Fi/hotspot address found"
            return null
        }
        hostIp = ip
        currentToken = generateToken()
        currentFile = file
        currentTitle = title.take(40)

        _role.value = "host"
        _status.value = "Starting servers..."
        _peers.value = 0

        // HTTP file server
        httpServerJob = CoroutineScope(Dispatchers.IO).launch {
            try {
                val serverSocket = ServerSocket(hostPort)
                serverSocket.setReuseAddress(true)
                _status.value = "HTTP server on port $hostPort"
                while (true) {
                    val socket = serverSocket.accept()
                    httpExecutor.execute { handleHttpRequest(socket) }
                }
            } catch (e: IOException) {
                if (_role.value != "off") _status.value = "HTTP server error: ${e.message}"
            }
        }

        // Sync server
        syncServerJob = CoroutineScope(Dispatchers.IO).launch {
            try {
                val serverSocket = ServerSocket(syncPort)
                serverSocket.setReuseAddress(true)
                _status.value = "Sync server on port $syncPort"
                while (true) {
                    val socket = serverSocket.accept()
                    syncExecutor.execute { handleSyncClient(socket) }
                }
            } catch (e: IOException) {
                if (_role.value != "off") _status.value = "Sync server error: ${e.message}"
            }
        }

        // NSD registration
        nsdManager = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
        val serviceInfo = NsdServiceInfo().apply {
            serviceType = "_xstreamtg._tcp"
            serviceName = "Xstream · $currentTitle"
            port = syncPort
            setAttribute("t", currentToken!!)
        }
        registrationListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                _status.value = "Hosting: ${serviceInfo.serviceName}"
            }
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                _status.value = "NSD registration failed: $errorCode"
            }
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        nsdManager?.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, registrationListener!!)

        // Host broadcast loop
        hostBroadcastJob = CoroutineScope(Dispatchers.IO).launch {
            var lastSent: SyncCmd? = null
            var lastSentAt = 0L
            while (_role.value == "host") {
                kotlinx.coroutines.delay(2000)
                val now = System.currentTimeMillis()
                lastHostState?.let { state ->
                    if (lastSent == null || state != lastSent || now - lastSentAt >= 2000) {
                        broadcastState(state, now)
                        lastSent = state
                        lastSentAt = now
                    }
                }
            }
        }

        return "xstg://$ip:$hostPort/$currentToken?n=${currentTitle!!.toUrlEncoded()}"
    }

    private fun handleHttpRequest(socket: Socket) {
        socket.use { s ->
            try {
                val input = BufferedReader(InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII))
                val output = s.getOutputStream()
                val requestLine = input.readLine() ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 3) return

                val method = parts[0]
                val path = parts[1]
                if (method != "GET") {
                    sendResponse(output, 405, "Method Not Allowed", "text/plain", "Method Not Allowed".toByteArray())
                    return
                }

                // Parse path: /v/<token>
                val pathParts = path.split('/').filter { it.isNotBlank() }
                if (pathParts.size != 2 || pathParts[0] != "v" || pathParts[1] != currentToken) {
                    sendResponse(output, 404, "Not Found", "text/plain", "Not Found".toByteArray())
                    return
                }

                currentFile?.let { file ->
                    val fileLen = file.length()
                    val contentType = guessContentType(file)
                    var rangeStart = 0L
                    var rangeEnd = fileLen - 1
                    var isRange = false

                    // Read headers
                    var headerLine: String?
                    while (input.readLine().also { headerLine = it } != null && headerLine.isNotBlank()) {
                        if (headerLine.lowercase().startsWith("range:")) {
                            val rangeHeader = headerLine.substringAfter(":").trim()
                            if (rangeHeader.startsWith("bytes=")) {
                                val rangeSpec = rangeHeader.substringAfter("bytes=")
                                val rangeParts = rangeSpec.split('-')
                                if (rangeParts.size == 2) {
                                    rangeStart = rangeParts[0].toLongOrNull() ?: 0
                                    rangeEnd = if (rangeParts[1].isNotBlank()) rangeParts[1].toLongOrNull()!! else fileLen - 1
                                    isRange = true
                                }
                            }
                        }
                    }

                    rangeEnd = minOf(rangeEnd, fileLen - 1)
                    val contentLength = rangeEnd - rangeStart + 1

                    val statusCode = if (isRange) 206 else 200
                    val statusText = if (isRange) "Partial Content" else "OK"

                    val headers = StringBuilder()
                    headers.append("HTTP/1.1 $statusCode $statusText\r\n")
                    headers.append("Content-Type: $contentType\r\n")
                    headers.append("Content-Length: $contentLength\r\n")
                    headers.append("Accept-Ranges: bytes\r\n")
                    if (isRange) {
                        headers.append("Content-Range: bytes $rangeStart-$rangeEnd/$fileLen\r\n")
                    }
                    headers.append("Connection: close\r\n")
                    headers.append("\r\n")
                    output.write(headers.toString().toByteArray(StandardCharsets.ISO_8859_1))

                    FileInputStream(file).use { fis ->
                        fis.skip(rangeStart)
                        val buffer = ByteArray(64 * 1024)
                        var remaining = contentLength
                        while (remaining > 0) {
                            val read = fis.read(buffer, 0, minOf(buffer.size, remaining).toInt())
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            remaining -= read
                        }
                    }
                    output.flush()
                }
            } catch (e: IOException) {
                // Client disconnected, ignore
            } catch (e: Exception) {
                Log.e(TAG, "HTTP request error", e)
            }
        }
    }

    private fun sendResponse(output: OutputStream, code: Int, text: String, contentType: String, body: ByteArray) {
        val headers = "HTTP/1.1 $code $text\r\nContent-Type: $contentType\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        output.write(headers.toByteArray(StandardCharsets.ISO_8859_1))
        output.write(body)
        output.flush()
    }

    private fun handleSyncClient(socket: Socket) {
        val output = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8))
        synchronized(connectedClientOutputsLock) {
            connectedClientOutputs.add(output)
        }
        synchronized(connectedClientsLock) {
            connectedClients.add(socket)
            _peers.value = connectedClients.size
        }
        
        try {
            val input = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
            var line: String?
            while (input.readLine().also { line = it } != null) {
                line?.let { parseSyncMessage(it, output) }
            }
        } catch (e: IOException) {
            // Client disconnected
        } finally {
            synchronized(connectedClientsLock) {
                connectedClients.remove(socket)
                _peers.value = connectedClients.size
            }
            synchronized(connectedClientOutputsLock) {
                connectedClientOutputs.remove(output)
            }
            try { socket.close() } catch (e: Exception) {}
        }
    }

    private fun parseSyncMessage(s: String, output: BufferedWriter) {
        try {
            val json = Json.decodeFromString<Map<String, Any>>(s)
            val op = json["op"] as? String
            when (op) {
                "hello" -> {
                    val token = json["hello"] as? String
                    if (token == currentToken) {
                        // Send welcome and current state
                        output.write("{\"op\":\"welcome\"}\n")
                        output.flush()
                        // Send current state immediately
                        lastHostState?.let { state ->
                            sendState(output, state, lastHostStateAt)
                        }
                    } else {
                        output.write("{\"op\":\"error\",\"msg\":\"invalid token\"}\n")
                        output.flush()
                    }
                }
                "state" -> {
                    // Host receives state from guest - should not happen per spec, but handle gracefully
                }
                "ask" -> {
                    val playing = (json["playing"] as? Boolean) ?: false
                    val pos = (json["pos"] as? Number)?.toLong() ?: 0L
                    val cmd = SyncCmd(playing, pos)
                    lastGuestAsk = cmd
                    // Host applies and rebroadcasts
                    lastHostState = cmd
                    lastHostStateAt = System.currentTimeMillis()
                    broadcastState(cmd, lastHostStateAt)
                    // Emit for host's own player if needed
                    CoroutineScope(Dispatchers.IO).launch { _remote.emit(cmd) }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Parse sync message error", e)
        }
    }

    private fun sendState(output: BufferedWriter, state: SyncCmd, at: Long) {
        try {
            val json = Json.encodeToString(
                mapOf(
                    "op" to "state",
                    "playing" to state.playing,
                    "pos" to state.posMs,
                    "at" to at
                )
            )
            output.write("$json\n")
            output.flush()
        } catch (e: IOException) {
            // ignore
        }
    }

    private fun broadcastState(state: SyncCmd, at: Long) {
        synchronized(connectedClientOutputsLock) {
            connectedClientOutputs.toList().forEach { output ->
                sendState(output, state, at)
