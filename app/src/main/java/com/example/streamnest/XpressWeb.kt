package com.example.streamnest

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The backup when the direct source gets nothing (YouTube limits this connection): YouTube's own official player (IFrame API)
 * in the same frame, driven by Xpress' controls. It is shown as YouTube sends it: nothing is taken out of it or read from it
 * but the time and the state, so it can show an advert. Then the touches go to it ([needsTouch]).
 */
@SuppressLint("SetJavaScriptEnabled")
class XpressWeb(ctx: Context, val videoId: String, startMs: Long, private val on: Events) {
    interface Events { fun playing(); fun paused(); fun buffering(); fun ended(); fun failed(code: Int) }

    @Volatile var posMs = startMs; private set
    @Volatile var durMs = 0L; private set
    /** Something of YouTube's own is showing (the time stands still while it plays): the finger belongs to it. */
    var needsTouch by mutableStateOf(true); private set
    private var state = -1
    private var movedAt = 0L
    private var gone = false
    private val main = Handler(Looper.getMainLooper())

    val view: WebView = WebView(ctx).apply {
        setBackgroundColor(android.graphics.Color.BLACK)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false
        webChromeClient = object : WebChromeClient() { override fun getDefaultVideoPoster(): Bitmap? = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }
        webViewClient = object : WebViewClient() {
            // A link tapped inside opens outside; the player itself stays.
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                if (!r.isForMainFrame) return false
                if (r.hasGesture()) runCatching { v.context.startActivity(Intent(Intent.ACTION_VIEW, r.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                return true
            }
        }
        addJavascriptInterface(object {
            @JavascriptInterface fun state(s: Int) { main.post { if (!gone) changed(s) } }
            @JavascriptInterface fun time(at: Double, long: Double) { main.post { if (!gone) tick((at * 1000).toLong(), (long * 1000).toLong()) } }
            @JavascriptInterface fun error(code: Int) { main.post { if (!gone) on.failed(code) } }
        }, "Android")
        val origin = "https://${ctx.packageName}"
        loadDataWithBaseURL("$origin/", page(videoId, origin, startMs / 1000), "text/html", "utf-8", null)
    }

    private fun changed(s: Int) {
        state = s
        when (s) { 1 -> on.playing(); 2 -> on.paused(); 3 -> on.buffering(); 0 -> on.ended() }
    }
    private fun tick(at: Long, long: Long) {
        val now = System.currentTimeMillis()
        if (long > 0) durMs = long
        if (at != posMs) { posMs = at; if (at > 0) { movedAt = now; needsTouch = false } }
        else if (state == 1 && now - movedAt > 2_000) needsTouch = true
    }
    private fun js(s: String) { if (!gone) runCatching { view.evaluateJavascript(s, null) } }
    fun play() = js("p&&p.playVideo()")
    fun pause() = js("p&&p.pauseVideo()")
    fun seekTo(ms: Long) { posMs = ms; movedAt = System.currentTimeMillis(); js("p&&p.seekTo(${ms / 1000.0},true)") }
    fun speed(s: Float) = js("p&&p.setPlaybackRate($s)")
    fun volume(v: Float) = js("p&&p.setVolume(${(v * 100).toInt()})")
    fun close() {
        gone = true
        runCatching { view.stopLoading(); view.loadUrl("about:blank"); view.removeJavascriptInterface("Android") }
        // After Compose has let go of the view.
        main.postDelayed({ runCatching { (view.parent as? android.view.ViewGroup)?.removeView(view); view.destroy() } }, 600)
    }

    private fun page(id: String, origin: String, from: Long) = """
<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="referrer" content="strict-origin-when-cross-origin">
<style>html,body{margin:0;background:#000;height:100%;overflow:hidden}#p{position:absolute;inset:0;width:100%;height:100%;border:0}</style></head><body><div id="p"></div>
<script src="https://www.youtube.com/iframe_api"></script><script>
var p=null;
function onYouTubeIframeAPIReady(){
  p=new YT.Player('p',{width:'100%',height:'100%',videoId:'${id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }}',
    playerVars:{autoplay:1,controls:0,rel:0,playsinline:1,fs:0,disablekb:1,iv_load_policy:3,start:$from,origin:'$origin',widget_referrer:'$origin'},
    events:{onReady:function(e){e.target.playVideo();setInterval(function(){try{Android.time(p.getCurrentTime()||0,p.getDuration()||0)}catch(x){}},400)},
      onStateChange:function(e){Android.state(e.data)},onError:function(e){Android.error(e.data)}}});
}
</script></body></html>""".trimIndent()
}
