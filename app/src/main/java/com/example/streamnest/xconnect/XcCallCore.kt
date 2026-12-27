package com.example.streamnest.xconnect

/*
 * Xconnect calls v1 (claude/duet-xconnect-calls.md): what a one-to-one call is doing, as a plain state machine with no
 * Android in it, so every rule can be checked without two phones (JVM test). XcCalls.kt feeds it events (taps, the
 * friend's call messages, the room, the connection) and carries out the effects it returns (send a message, open or
 * close the room, mic and camera, ringtone, call history).
 *
 * How a call goes: the caller opens a private two-person room (Together, no video) and sends the friend a `call`
 * message ("ring") with the room code. The friend's phone rings for 40 seconds; Accept joins the room and WebRTC
 * (Call.kt) connects the two phones. Decline, hang up, busy and "missed" are `call` messages too, and hanging up also
 * closes the room, so both phones end together.
 */

enum class XcCallPhase {
    Calling, Ringing, Connecting, Connected, Reconnecting, Busy, Declined, Missed, Ended;
    /** The call is over; the screen shows how it ended for a moment, then closes. */
    val over: Boolean get() = this == Busy || this == Declined || this == Missed || this == Ended
}

/** How a call ended, for the Calls tab. */
enum class XcCallOutcome { Answered, Missed, Declined, Busy, NoAnswer, Cancelled, Failed }

data class XcCallInfo(
    val id: String,
    /** The friend's uid and name. */
    val peer: String,
    val peerName: String,
    val video: Boolean,
    val incoming: Boolean,
    val phase: XcCallPhase,
    val startedAt: Long,
    /** The room's 4-letter code ("" until the caller's room is open). */
    val code: String = "",
    /** When [phase] started (timeouts count from here). */
    val phaseAt: Long = startedAt,
    /** When the call first connected (0 = never), for the timer and the call's length. */
    val connectedAt: Long = 0L,
    val endedAt: Long = 0L,
    /** Shown under the name when the call is over ("No answer", "Riya hung up"…). */
    val reason: String = "",
    /** A normal phone call is on: this call is held. */
    val held: Boolean = false,
    /** 0.9.40: the friend's phone said it rings: "Ringing…" instead of "Calling…". */
    val remoteRinging: Boolean = false,
)

data class XcCallRecord(
    val id: String, val peer: String, val name: String, val incoming: Boolean, val video: Boolean,
    val at: Long, val durationMs: Long, val outcome: XcCallOutcome,
)

/** The `call` message actions (field `plan` of the Social message). */
object XcCallAction {
    const val RING = "ring"; const val ACCEPT = "accept"; const val DECLINE = "decline"; const val BUSY = "busy"
    /** 0.9.40: the friend's phone is really ringing (older apps ignore it). */
    const val RINGING = "ringing"
    const val CANCEL = "cancel"; const val MISSED = "missed"; const val END = "end"
}

sealed class XcCallEvent {
    /** You start a call (the mic, and the camera for video, were already allowed). */
    data class Dial(val id: String, val peer: String, val name: String, val video: Boolean) : XcCallEvent()
    data class RoomOpened(val code: String) : XcCallEvent()
    data class RoomFailed(val why: String) : XcCallEvent()
    /** A friend's ring. [age]: how old the message is (ms, this phone's clock). [busyElsewhere]: in a watch party. */
    data class IncomingRing(val id: String, val from: String, val name: String, val code: String, val video: Boolean,
                            val age: Long, val busyElsewhere: Boolean = false) : XcCallEvent()
    /** accept / decline / busy / cancel / missed / end from the friend. */
    data class Remote(val id: String, val from: String, val action: String) : XcCallEvent()
    object Accept : XcCallEvent()
    object Decline : XcCallEvent()
    object Hangup : XcCallEvent()
    /** The mic permission was refused (or the mic couldn't start). */
    data class MediaRefused(val why: String) : XcCallEvent()
    data class PeerJoined(val uid: String) : XcCallEvent()
    data class PeerLeft(val uid: String) : XcCallEvent()
    data class Linked(val uid: String) : XcCallEvent()
    data class Unlinked(val uid: String) : XcCallEvent()
    /** The room closed under the call (the host ended it, or it timed out). */
    object RoomClosed : XcCallEvent()
    data class Interrupted(val on: Boolean) : XcCallEvent()
    object Tick : XcCallEvent()
}

sealed class XcCallEffect {
    data class Send(val to: String, val action: String, val id: String, val code: String, val video: Boolean) : XcCallEffect()
    object OpenRoom : XcCallEffect()
    data class JoinRoom(val code: String, val caller: String, val callerName: String) : XcCallEffect()
    object CloseRoom : XcCallEffect()
    /** Mic (and camera for video) on, call sound, the foreground service; off = all released. */
    data class Media(val on: Boolean, val video: Boolean) : XcCallEffect()
    data class Ring(val on: Boolean) : XcCallEffect()
    data class ShowIncoming(val call: XcCallInfo) : XcCallEffect()
    data class Hold(val on: Boolean) : XcCallEffect()
    data class Log(val record: XcCallRecord) : XcCallEffect()
}

class XcCallMachine(private val now: () -> Long) {
    companion object {
        /** A call rings for 40 seconds, then it's a missed call on both phones. */
        const val RING_MS = 40_000L
        /** Answered but not connected after 30 s: "Couldn't connect". */
        const val CONNECT_MS = 30_000L
        /** Connected, then lost for 60 s (0.9.49, was 30): "Call dropped". */
        const val RECONNECT_MS = 60_000L
        /** How long the screen shows how the call ended. */
        const val LINGER_MS = 2_500L
        /** A ring older than this (the app wasn't running) is only a missed call. */
        const val STALE_MS = 60_000L
    }

    var call: XcCallInfo? = null
        private set
    /** Calls already handled (a message can come twice: the live listener and the 20 s inbox check). */
    private val seen = LinkedHashSet<String>()

    /** A new call can start (none, or the last one is only showing how it ended). */
    fun idle(): Boolean = call?.phase?.over ?: true

    fun handle(e: XcCallEvent): List<XcCallEffect> {
        val t = now()
        val c = call
        return when (e) {
            is XcCallEvent.Dial -> {
                if (!idle()) return emptyList()
                remember(e.id)
                call = XcCallInfo(e.id, e.peer, e.name, e.video, incoming = false, phase = XcCallPhase.Calling, startedAt = t)
                listOf(XcCallEffect.Media(true, e.video), XcCallEffect.OpenRoom)
            }
            is XcCallEvent.RoomOpened -> {
                if (c == null || c.phase != XcCallPhase.Calling || c.code.isNotEmpty()) return emptyList()
                call = c.copy(code = e.code)
                listOf(XcCallEffect.Send(c.peer, XcCallAction.RING, c.id, e.code, c.video))
            }
            is XcCallEvent.RoomFailed -> {
                if (c == null || c.phase.over) return emptyList()
                when (c.phase) {
                    XcCallPhase.Calling -> end(c, XcCallPhase.Ended, e.why, XcCallOutcome.Failed, send = null)
                    XcCallPhase.Connecting -> end(c, XcCallPhase.Ended, e.why, XcCallOutcome.Failed, send = XcCallAction.END)
                    else -> emptyList()
                }
            }
            is XcCallEvent.IncomingRing -> {
                if (e.id in seen) return emptyList()
                remember(e.id)
                val rec = XcCallRecord(e.id, e.from, e.name, incoming = true, video = e.video, at = t - e.age.coerceAtLeast(0), durationMs = 0, outcome = XcCallOutcome.Missed)
                when {
                    e.age > STALE_MS -> listOf(XcCallEffect.Log(rec))
                    !idle() || e.busyElsewhere -> listOf(XcCallEffect.Send(e.from, XcCallAction.BUSY, e.id, e.code, e.video), XcCallEffect.Log(rec))
                    else -> {
                        val n = XcCallInfo(e.id, e.from, e.name, e.video, incoming = true, phase = XcCallPhase.Ringing, startedAt = t, code = e.code)
                        call = n
                        listOf(XcCallEffect.Ring(true), XcCallEffect.ShowIncoming(n), XcCallEffect.Send(e.from, XcCallAction.RINGING, e.id, e.code, e.video))
                    }
                }
            }
            is XcCallEvent.Remote -> {
                if (c == null || c.id != e.id || c.peer != e.from || c.phase.over) {
                    // The caller gave up before this phone saw the ring: it's still a missed call here.
                    return emptyList()
                }
                when (e.action) {
                    XcCallAction.RINGING -> { if (c.phase == XcCallPhase.Calling) call = c.copy(remoteRinging = true); emptyList() }
                    XcCallAction.ACCEPT -> if (c.phase == XcCallPhase.Calling) { call = c.copy(phase = XcCallPhase.Connecting, phaseAt = t); emptyList() } else emptyList()
                    XcCallAction.DECLINE -> if (c.phase == XcCallPhase.Calling) end(c, XcCallPhase.Declined, "${c.peerName} declined", XcCallOutcome.Declined, send = null) else emptyList()
                    XcCallAction.BUSY -> if (c.phase == XcCallPhase.Calling) end(c, XcCallPhase.Busy, "${c.peerName} is on another call", XcCallOutcome.Busy, send = null) else emptyList()
                    XcCallAction.CANCEL, XcCallAction.MISSED ->
                        if (c.phase == XcCallPhase.Ringing) end(c, XcCallPhase.Missed, "Missed call", XcCallOutcome.Missed, send = null) else emptyList()
                    XcCallAction.END -> when (c.phase) {
                        XcCallPhase.Ringing -> end(c, XcCallPhase.Missed, "Missed call", XcCallOutcome.Missed, send = null)
                        XcCallPhase.Calling -> end(c, XcCallPhase.Ended, "${c.peerName} hung up", XcCallOutcome.Declined, send = null)
                        else -> end(c, XcCallPhase.Ended, "${c.peerName} hung up", answeredOr(c, XcCallOutcome.Failed), send = null)
                    }
                    else -> emptyList()
                }
            }
            XcCallEvent.Accept -> {
                if (c == null || c.phase != XcCallPhase.Ringing) return emptyList()
                call = c.copy(phase = XcCallPhase.Connecting, phaseAt = t)
                listOf(XcCallEffect.Ring(false), XcCallEffect.Media(true, c.video),
                    XcCallEffect.Send(c.peer, XcCallAction.ACCEPT, c.id, c.code, c.video), XcCallEffect.JoinRoom(c.code, c.peer, c.peerName))
            }
            XcCallEvent.Decline -> {
                if (c == null || c.phase != XcCallPhase.Ringing) return emptyList()
                end(c, XcCallPhase.Declined, "You declined", XcCallOutcome.Declined, send = XcCallAction.DECLINE)
            }
            XcCallEvent.Hangup -> when {
                c == null || c.phase.over -> emptyList()
                c.phase == XcCallPhase.Ringing -> end(c, XcCallPhase.Declined, "You declined", XcCallOutcome.Declined, send = XcCallAction.DECLINE)
                c.phase == XcCallPhase.Calling -> end(c, XcCallPhase.Ended, "Call cancelled", XcCallOutcome.Cancelled, send = XcCallAction.CANCEL)
                else -> end(c, XcCallPhase.Ended, "Call ended", answeredOr(c, XcCallOutcome.Cancelled), send = XcCallAction.END)
            }
            is XcCallEvent.MediaRefused -> when {
                c == null || c.phase.over -> emptyList()
                c.phase == XcCallPhase.Ringing -> end(c, XcCallPhase.Ended, e.why, XcCallOutcome.Declined, send = XcCallAction.DECLINE)
                c.phase == XcCallPhase.Calling -> end(c, XcCallPhase.Ended, e.why, XcCallOutcome.Cancelled, send = if (c.code.isEmpty()) null else XcCallAction.CANCEL)
                else -> end(c, XcCallPhase.Ended, e.why, answeredOr(c, XcCallOutcome.Failed), send = XcCallAction.END)
            }
            is XcCallEvent.PeerJoined -> {
                // The friend's "accept" can come after they are already in the room.
                if (c != null && !c.incoming && e.uid == c.peer && c.phase == XcCallPhase.Calling) call = c.copy(phase = XcCallPhase.Connecting, phaseAt = t)
                emptyList()
            }
            is XcCallEvent.PeerLeft -> {
                if (c == null || e.uid != c.peer) return emptyList()
                when (c.phase) {
                    XcCallPhase.Connecting, XcCallPhase.Connected, XcCallPhase.Reconnecting ->
                        end(c, XcCallPhase.Ended, "${c.peerName} hung up", answeredOr(c, XcCallOutcome.Failed), send = null)
                    else -> emptyList()
                }
            }
            is XcCallEvent.Linked -> {
                if (c == null || e.uid != c.peer) return emptyList()
                if (c.phase == XcCallPhase.Connecting || c.phase == XcCallPhase.Reconnecting || (c.phase == XcCallPhase.Calling && !c.incoming))
                    call = c.copy(phase = XcCallPhase.Connected, phaseAt = t, connectedAt = if (c.connectedAt > 0) c.connectedAt else t)
                emptyList()
            }
            is XcCallEvent.Unlinked -> {
                if (c != null && e.uid == c.peer && c.phase == XcCallPhase.Connected) call = c.copy(phase = XcCallPhase.Reconnecting, phaseAt = t)
                emptyList()
            }
            XcCallEvent.RoomClosed -> when {
                c == null || c.phase.over -> emptyList()
                c.phase == XcCallPhase.Calling && c.code.isEmpty() -> emptyList()
                c.phase == XcCallPhase.Ringing -> emptyList()
                else -> end(c, XcCallPhase.Ended, "Call ended", answeredOr(c, if (c.phase == XcCallPhase.Calling) XcCallOutcome.Cancelled else XcCallOutcome.Failed), send = XcCallAction.END, closeRoom = false)
            }
            is XcCallEvent.Interrupted -> {
                if (c == null || c.phase.over || c.held == e.on) return emptyList()
                call = c.copy(held = e.on)
                listOf(XcCallEffect.Hold(e.on))
            }
            XcCallEvent.Tick -> {
                if (c == null) return emptyList()
                val since = t - c.phaseAt
                when (c.phase) {
                    XcCallPhase.Calling -> if (t - c.startedAt >= RING_MS) end(c, XcCallPhase.Missed, "No answer", XcCallOutcome.NoAnswer, send = if (c.code.isEmpty()) null else XcCallAction.MISSED) else emptyList()
                    XcCallPhase.Ringing -> if (t - c.startedAt >= RING_MS) end(c, XcCallPhase.Missed, "Missed call", XcCallOutcome.Missed, send = null) else emptyList()
                    XcCallPhase.Connecting -> if (since >= CONNECT_MS) end(c, XcCallPhase.Ended, "Couldn't connect", XcCallOutcome.Failed, send = XcCallAction.END) else emptyList()
                    XcCallPhase.Reconnecting -> if (since >= RECONNECT_MS) end(c, XcCallPhase.Ended, "Call dropped", answeredOr(c, XcCallOutcome.Failed), send = XcCallAction.END) else emptyList()
                    XcCallPhase.Connected -> emptyList()
                    else -> { if (t - c.endedAt >= LINGER_MS) call = null; emptyList() }
                }
            }
        }
    }

    private fun answeredOr(c: XcCallInfo, o: XcCallOutcome) = if (c.connectedAt > 0) XcCallOutcome.Answered else o

    /** Ends [c]: tells the friend ([send]), closes the room, releases mic / camera, stops ringing, writes the history. */
    private fun end(c: XcCallInfo, phase: XcCallPhase, reason: String, outcome: XcCallOutcome, send: String?, closeRoom: Boolean = true): List<XcCallEffect> {
        val t = now()
        call = c.copy(phase = phase, phaseAt = t, endedAt = t, reason = reason, held = false)
        val out = ArrayList<XcCallEffect>()
        if (c.phase == XcCallPhase.Ringing) out += XcCallEffect.Ring(false)
        if (send != null) out += XcCallEffect.Send(c.peer, send, c.id, c.code, c.video)
        val inRoom = !(c.incoming && c.phase == XcCallPhase.Ringing)
        if (inRoom) {
            if (closeRoom) out += XcCallEffect.CloseRoom
            out += XcCallEffect.Media(false, c.video)
        }
        val dur = if (c.connectedAt > 0) (t - c.connectedAt).coerceAtLeast(0) else 0L
        out += XcCallEffect.Log(XcCallRecord(c.id, c.peer, c.peerName, c.incoming, c.video, c.startedAt, dur, outcome))
        return out
    }

    private fun remember(id: String) {
        seen += id
        if (seen.size > 200) seen.remove(seen.first())
    }
}
