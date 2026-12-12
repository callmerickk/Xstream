package com.example.streamnest.ios

import com.example.streamnest.Addon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the iPhone screens share: the installed addons (saved on the phone) and the addon client. */
class AppState(val client: AddonClient = AddonClient()) {
    private val _addons = MutableStateFlow(AddonStore.load())
    val addons: StateFlow<List<Addon>> = _addons.asStateFlow()

    suspend fun addAddon(url: String): Result<Addon> = runCatching {
        val a = client.install(url)
        _addons.value = _addons.value.filter { it.baseUrl != a.baseUrl } + a
        AddonStore.save(_addons.value)
        a
    }

    fun removeAddon(baseUrl: String) {
        _addons.value = _addons.value.filter { it.baseUrl != baseUrl }
        AddonStore.save(_addons.value)
    }

    /** Addons with catalogues (Home rows); addons that only play are left out, as on Android. */
    fun catalogAddons(): List<Addon> = _addons.value.filter { it.manifest.catalogs.isNotEmpty() && !it.streams }

    /** The first addon that has full title info for [id]. */
    fun metaAddon(type: String, id: String): Addon? = _addons.value.firstOrNull { it.supports("meta", type, id) }
}
