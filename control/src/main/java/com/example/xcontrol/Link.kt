package com.example.xcontrol

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger

/** The line to Xstream, on this phone only. Only the app "com.example.xstream" with the same signature may speak here, and
 *  when it lets go (the call ended, or it was closed) the control ends. */
class Link : Service() {
    companion object {
        const val APP = "com.example.xstream"
        const val HELLO = 1; const val START = 2; const val TOUCH = 3; const val NAV = 4; const val END = 5
        const val READY = 10; const val COVER = 11; const val STOP = 12
        @Volatile private var app: Messenger? = null
        fun tell(what: Int, arg: Int = 0, text: String = "") { val m = Message.obtain(null, what, arg, 0).apply { data = Bundle().apply { putString("t", text) } }; runCatching { app?.send(m) }.onFailure { app = null; Handler(Looper.getMainLooper()).post { Hand.live?.end() } } }
    }
    private fun known(uid: Int) = packageManager.getPackagesForUid(uid)?.contains(APP) == true && packageManager.checkSignatures(packageName, APP) == android.content.pm.PackageManager.SIGNATURE_MATCH
    private val ear = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(m: Message) {
            if (!known(m.sendingUid)) return
            val h = Hand.live; val d = m.data
            when (m.what) {
                HELLO -> { app = m.replyTo; tell(READY, if (h != null) 1 else 0) }
                START -> if (h == null) tell(READY, 0) else h.start(d.getString("t").orEmpty(), m.arg1, m.arg2)
                TOUCH -> h?.touch(d.getString("t").orEmpty(), d.getFloat("x"), d.getFloat("y"), d.getLong("at"))
                NAV -> h?.nav(d.getString("t").orEmpty())
                END -> h?.end()
            }
        }
    })
    override fun onBind(i: Intent?): IBinder = ear.binder
    override fun onUnbind(i: Intent?): Boolean { app = null; Hand.live?.end(); return false }
}
