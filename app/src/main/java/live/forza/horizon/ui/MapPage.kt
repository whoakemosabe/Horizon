package live.forza.horizon.ui

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import live.forza.horizon.R
import live.forza.horizon.data.Prefs
import live.forza.horizon.data.Spot
import live.forza.horizon.data.TempUnit
import org.json.JSONObject

/**
 * The map itself is a small web page inside the app (source in /map): MapLibre with our own rain and wind
 * layers. It is served from the app's files and can't open anything else. [hear] gets its messages.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class MapPage(context: Context, spot: Spot, still: Boolean, extra: JSONObject = JSONObject(), private val hear: (JSONObject) -> Unit) : WebView(context) {
    private val main = Handler(Looper.getMainLooper())
    var gone = false
        private set

    init {
        // Without this a WebView in Compose counts as "as tall as its content", and the page gets no height.
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setBackgroundColor(0xFF0D1628.toInt())
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true // so it can keep the last map
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        val start = JSONObject().put("lat", spot.lat).put("lon", spot.lon).put("name", spot.name)
            .put("zoom", if (still) 4.4 else ZOOM).put("still", still).put("calm", Prefs.calm).put("fahrenheit", Prefs.temp == TempUnit.F)
        for (k in extra.keys()) start.put(k, extra.get(k))
        if (still) {
            // What the full map will need, so that it can open at once.
            val metrics = context.resources.displayMetrics
            val free = !context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
            start.put("ahead", if (free) 3 else 0)
                .put("view", JSONObject().put("w", metrics.widthPixels / metrics.density).put("h", metrics.heightPixels / metrics.density).put("zoom", ZOOM))
        }
        addJavascriptInterface(
            object {
                @JavascriptInterface
                fun post(message: String) {
                    val m = runCatching { JSONObject(message) }.getOrNull() ?: return
                    main.post {
                        if (gone) return@post
                        if (m.optString("what") == "hello") tell("start($start)") else hear(m)
                    }
                }
            },
            "App",
        )
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (request.url.host != HOST) return null
                val name = request.url.path.orEmpty().trimStart('/')
                val type = when (name.substringAfterLast('.')) {
                    "html" -> "text/html"
                    "js" -> "text/javascript"
                    "css" -> "text/css"
                    "wasm" -> "application/wasm"
                    "svg" -> "image/svg+xml"
                    else -> "application/octet-stream"
                }
                // The page uses the app's own font.
                if (name == "hanken.ttf") return WebResourceResponse("font/ttf", null, context.resources.openRawResource(R.font.hanken_grotesk))
                return runCatching { WebResourceResponse(type, if (type.startsWith("text") || type.endsWith("xml")) "utf-8" else null, context.assets.open("map/$name")) }
                    .getOrElse { WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), "".byteInputStream()) }
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (!gone) hear(JSONObject().put("what", "problem"))
                close()
                return true
            }
        }
        loadUrl("https://$HOST/index.html")
    }

    /** Calls one of the functions of H on the page. */
    fun tell(call: String) {
        if (!gone) evaluateJavascript("H.$call", null)
    }

    fun close() {
        if (gone) return
        gone = true
        (parent as? ViewGroup)?.removeView(this)
        destroy()
    }

    private companion object {
        const val ZOOM = 5.2
        const val HOST = "appassets.androidplatform.net" // reserved by Google for pages inside apps
    }
}
