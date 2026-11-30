package com.example.streamnest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Listen together: the live music-room data that rides on Together's room (rooms/<code>/mq = shared queue,
 * rooms/<code>/ctl/all = "everyone controls"). Together hands every room update to [onTree]; with the switch
 * off nothing here runs. Song / play / seek sync is added in the next part.
 */
object ListenRoom {
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** The shared queue, oldest first (each item knows who added it). */
    val queue = MutableStateFlow<List<MqItem>>(emptyList())
    /** The host allowed everyone to control playback. Off for every new room. */
    val everyone = MutableStateFlow(false)
    /** The room this phone is in is a music room. */
    val isMusicRoom = MutableStateFlow(false)
    @Volatile private var fresh = true
    @Volatile private var lastMq: JsonElement? = null
    @Volatile private var lastCtl: JsonElement? = null

    /** Called by Together for every change of the room. Reads the queue and the control flag only when they changed. */
    fun onTree(c: String, root: JsonObject) {
        if (!Feature.listenTogether) return
        val type = runCatching { (root["state"] as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull }.getOrNull()
        if (type != "music") { if (isMusicRoom.value) reset(); return }
        if (!isMusicRoom.value) { isMusicRoom.value = true; ActLog.add("TOGETHER", "room $c is a music room") }
        val mq = root["mq"]; val ctl = root["ctl"]
        if (fresh || mq != lastMq) { lastMq = mq; queue.value = ListenTogether.parseQueue(root) }
        if (fresh || ctl != lastCtl) {
            lastCtl = ctl
            val all = ListenTogether.parseEveryone(root)
            if (!fresh && all != everyone.value) ActLog.add("TOGETHER", "room $c: everyone controls is now ${if (all) "on" else "off"}")
            everyone.value = all
        }
        fresh = false
    }

    /** Together calls this when this phone leaves, starts or ends a room. */
    fun reset() {
        fresh = true; lastMq = null; lastCtl = null
        queue.value = emptyList(); everyone.value = false; isMusicRoom.value = false
    }

    /** The host, or anyone when "everyone controls" is on. */
    fun canControl(): Boolean = Together.isHost || everyone.value
    /** The host, anyone when "everyone controls" is on, or the person who added the song. */
    fun canRemove(item: MqItem): Boolean = canControl() || item.entry.by == Together.me

    private fun problem(msg: String) { io.launch { withContext(Dispatchers.Main) { Snack.show(msg) } } }

    /** The host turns "everyone controls" on or off (only the host's phone writes it). */
    fun setEveryone(on: Boolean) {
        if (!Feature.listenTogether || !Together.isHost) return
        val c = Together.code.value ?: return
        everyone.value = on
        ActLog.add("TOGETHER", "room $c: everyone controls ${if (on) "on" else "off"} (set by you)")
        io.launch {
            if (Together.call("PUT", "${Together.base(c)}/ctl/all", on.toString()) == null) {
                everyone.value = !on
                ActLog.add("TOGETHER", "room $c: couldn't save 'everyone controls' (check the Firebase rules for ctl)")
                problem("Couldn't change that — check your connection")
            }
        }
    }

    /** Anyone adds a YouTube Music song to the shared queue (shown at once, taken back if the cloud refuses). */
    fun addTrack(t: LiveServer.Track) {
        if (!Feature.listenTogether || Together.code.value == null) return
        val e = ListenTogether.fromTrack(t, Together.me, Together.myName, Together.serverNow())
        if (e == null) { problem("Only YouTube Music songs can be shared in a room"); return }
        add(e)
    }

    fun add(e: MqEntry) {
        val c = Together.code.value ?: return
        val key = ListenTogether.newKey(Together.serverNow(), Together.me)
        queue.value = (queue.value + MqItem(key, e)).sortedBy { it.key }
        io.launch {
            if (Together.call("PUT", "${Together.base(c)}/mq/$key", ListenTogether.toJson(e).toString()) == null) {
                queue.value = queue.value.filter { it.key != key }
                ActLog.add("TOGETHER", "room $c: couldn't add '${e.title}' to the shared queue (check the Firebase rules for mq)")
                problem("Couldn't add that song to the room's queue")
            } else ActLog.add("TOGETHER", "room $c: ${e.name.ifBlank { "someone" }} added '${e.title}' to the shared queue")
        }
    }

    fun remove(item: MqItem) {
        val c = Together.code.value ?: return
        if (!canRemove(item)) return
        queue.value = queue.value.filter { it.key != item.key }
        io.launch { Together.call("DELETE", "${Together.base(c)}/mq/${item.key}") }
    }
}
