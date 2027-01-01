package com.lagradost.cloudstream3.plugins

/** Plugins are managed by Xstream's own list (CsPlugins), not by themselves. */
class PluginData(val internalName: String, val url: String?, val isOnline: Boolean, val filePath: String, val version: Int)

object PluginManager {
    fun getPluginsOnline(): Array<PluginData> = emptyArray()
    fun unloadPlugin(absolutePath: String) {}
}
