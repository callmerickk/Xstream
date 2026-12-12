package com.example.streamnest.ios

import com.example.streamnest.Addon
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import platform.Foundation.NSUserDefaults

const val CINEMETA = "https://v3-cinemeta.strem.io/manifest.json"

object AddonStore {
    private const val KEY = "xstream.addons"
    private val json = Json

    fun load(): List<Addon> = try {
        val value = NSUserDefaults.standardUserDefaults.stringForKey(KEY) ?: return emptyList()
        json.decodeFromString(ListSerializer(Addon.serializer()), value)
    } catch (_: Throwable) {
        emptyList()
    }

    fun save(list: List<Addon>) {
        NSUserDefaults.standardUserDefaults.setObject(
            json.encodeToString(ListSerializer(Addon.serializer()), list),
            forKey = KEY
        )
    }
}
