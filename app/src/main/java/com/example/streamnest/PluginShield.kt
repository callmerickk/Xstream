package com.example.streamnest

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * 0.9.36: a plugin's mistake never closes the app.
 *  1. As the outermost interceptor of the plugins' network client: anything a plugin throws inside a request (a missing
 *     class, a null…) becomes a normal failed request. OkHttp rethrows everything that isn't an IOException on its own
 *     thread, and that ended the process.
 *  2. [contain], asked by CrashLog: an error on a background thread that comes from a plugin's own code is written down
 *     and the app goes on. Errors on the main thread and out-of-memory still end the app as before.
 */
object PluginShield : Interceptor {
    /** Every plugin's class loader (weak: a removed plugin's goes away). */
    val loaders: MutableSet<ClassLoader> = java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(java.util.WeakHashMap<ClassLoader, Boolean>()))

    private val told = ConcurrentHashMap<String, Int>()

    override fun intercept(chain: Interceptor.Chain): Response = try {
        chain.proceed(chain.request())
    } catch (e: IOException) { throw e
    } catch (e: VirtualMachineError) { throw e
    } catch (e: Throwable) {
        note(culprit(e) ?: "a plugin", e, chain.request().url.host)
        throw IOException("plugin error: ${e.javaClass.simpleName}", e)
    }

    /** true = the error came from a plugin on a background thread: it is logged, the app stays open. */
    fun contain(thread: Thread, e: Throwable): Boolean {
        if (thread === android.os.Looper.getMainLooper().thread) return false
        if (generateSequence(e) { it.cause }.take(8).any { it is VirtualMachineError }) return false
        val who = culprit(e) ?: return false
        note(who, e, thread.name)
        return true
    }

    /** The plugin whose own code is in the stack (each plugin has its own class loader), or null. */
    private fun culprit(e: Throwable): String? = runCatching {
        val names = generateSequence(e) { it.cause }.take(8).flatMap { it.stackTrace.asSequence().take(60) }.map { it.className }
            .filterNot { n -> SYSTEM.any { n.startsWith(it) } }.distinct().take(80).toList()
        if (names.isEmpty()) return@runCatching null
        val own = PluginShield::class.java.classLoader
        CsPlugins.loaded.entries.firstOrNull { (_, reg) ->
            val cl = reg.plugin.javaClass.classLoader
            cl != null && cl !== own && names.any { n -> runCatching { Class.forName(n, false, cl).classLoader === cl }.getOrDefault(false) }
        }?.value?.pluginName
    }.getOrNull()

    private fun note(who: String, e: Throwable, where: String) {
        val key = "$who|${e.javaClass.name}|${e.message}"
        val n = told.merge(key, 1) { a, b -> a + b } ?: 1
        // The first one with details, then a short line every 25th time.
        if (n == 1) ActLog.add("ERROR", "plugin error stopped · $who · $where · ${e.javaClass.simpleName}: ${e.message?.take(140)} · app kept open")
        else if (n % 25 == 0) ActLog.add("ERROR", "plugin error stopped · $who · $n times")
    }

    private val SYSTEM = listOf("java.", "javax.", "android.", "androidx.", "kotlin.", "kotlinx.", "okhttp3.", "okio.", "dalvik.", "com.android.", "com.example.streamnest.")
}
