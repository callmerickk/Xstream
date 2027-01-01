package com.lagradost.cloudstream3

object APIHolder {
    val unixTime: Long get() = System.currentTimeMillis() / 1000L
    val unixTimeMS: Long get() = System.currentTimeMillis()
    private val atomic = com.lagradost.cloudstream3.utils.AtomicMutableList<MainAPI>()
    val allProviders: MutableList<MainAPI> get() = atomic
    /** The same list under the type newer plugins ask for. */
    @JvmName("getAllProviders") fun allProvidersAtomic(): com.lagradost.cloudstream3.utils.AtomicMutableList<MainAPI> = atomic
    fun removePluginMapping(plugin: MainAPI) { atomic.remove(plugin) }
    /** A site that wants a captcha answered gets none: that source gives no link. */
    suspend fun getCaptchaToken(url: String, key: String, referer: String? = null): String? { CsBridge.note("captcha wanted by ${url.take(60)}: not answered"); return null }
    val apis: MutableList<MainAPI> get() = allProviders
    fun getApiFromNameNull(apiName: String?): MainAPI? = allProviders.firstOrNull { it.name == apiName }
    fun capitalize(str: String): String = str.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
}
