package com.lagradost.cloudstream3.network

import com.lagradost.cloudstream3.CsBridge
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/**
 * Plugins use this to run a page in a hidden browser and catch an address from it. Xstream doesn't do that (heavy on the
 * phone): a source that needs it simply gives no link, and the plugin's other sources go on.
 */
class WebViewResolver(
    val interceptUrl: Regex, val additionalUrls: List<Regex> = emptyList(), val userAgent: String? = null, val useOkhttp: Boolean = true,
    val script: String? = null, val scriptCallback: ((String) -> Unit)? = null, val timeout: Long = 60_000L,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response = chain.proceed(chain.request())
    suspend fun resolveUsingWebView(url: String, referer: String? = null, headers: Map<String, String> = emptyMap(), method: String = "GET",
                                    requestCallBack: (Request) -> Boolean = { false }): Pair<Request?, List<Request>> {
        CsBridge.note("hidden browser page wanted for ${url.take(80)}: not done")
        return null to emptyList()
    }
}
