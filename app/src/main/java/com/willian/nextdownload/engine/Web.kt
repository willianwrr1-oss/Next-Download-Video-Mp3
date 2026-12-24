package com.willian.nextdownload.engine

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import java.util.Collections

data class Found(
    val url: String,
    val title: String = "",
    val image: String? = null,
    val media: List<String> = emptyList(),
    val photos: List<Photo> = emptyList(),
    val agent: String? = null,
    /** Página que pediu cada vídeo; alguns servidores só respondem com ela. */
    val referers: Map<String, String> = emptyMap(),
)

/** Abre a página como um navegador e anota os vídeos e fotos que ela carrega. */
class Sniffer(private val context: Context) {
    private val media: MutableMap<String, String> = Collections.synchronizedMap(LinkedHashMap())
    private val script by lazy { context.assets.open("scan.js").bufferedReader().readText() }
    private var photos = emptyList<Photo>()

    @Volatile
    private var page = ""

    var onMedia: (Int) -> Unit = {}
    var onUrl: (String) -> Unit = {}

    @SuppressLint("SetJavaScriptEnabled")
    fun attach(web: WebView) {
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme?.lowercase()
                return scheme != "http" && scheme != "https"
            }

            // chamado fora da thread da tela
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url.toString()
                if (isMedia(url) && !media.containsKey(url)) {
                    media[url] = request.requestHeaders["Referer"] ?: page
                    view.post { onMedia(media.size) }
                }
                return null
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (url != page) {
                    media.clear()
                    photos = emptyList()
                    onMedia(0)
                }
                page = url
                onUrl(url)
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                page = url
                onUrl(url)
            }
        }
    }

    /** Fotografa o estado atual da página. Chamar na thread da tela. */
    suspend fun read(web: WebView): Found {
        val answer = CompletableDeferred<String>()
        web.evaluateJavascript(script) { answer.complete(it ?: "null") }
        val raw = withTimeoutOrNull(8000) { answer.await() } ?: "null"
        val base = Found(web.url ?: page, web.title.orEmpty(), agent = web.settings.userAgentString)
        val json = runCatching { JSONObject(JSONTokener(raw).nextValue() as String) }.getOrNull()
            ?: return base.copy(media = orderMedia(media.keys.toList()), referers = media.toMap())
        val a = json.getJSONArray("photos")
        val now = (0 until a.length()).map { i ->
            val p = a.getJSONObject(i)
            Photo(p.getString("u"), p.getString("t"), p.optInt("w"), p.optInt("h"))
        }
        // páginas com rolagem infinita removem fotos antigas: guardamos todas as que já passaram
        photos = mergePhotos(photos, now)
        val m = json.getJSONArray("media")
        val listed = (0 until m.length()).map { m.getString(it) }
        return base.copy(
            title = json.optString("title"), image = json.optString("image").ifBlank { null },
            media = orderMedia(media.keys.toList() + listed), photos = photos, referers = media.toMap(),
        )
    }
}

object HiddenPage {
    /** Carrega a página sem mostrá-la, rola até o fim e devolve o que encontrou. */
    suspend fun load(context: Context, url: String, wantPhotos: Boolean, onUpdate: (Found) -> Unit = {}): Found = withContext(Dispatchers.Main) {
        val web = WebView(context)
        try {
            web.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY),
            )
            web.layout(0, 0, 1080, 2340)
            val sniffer = Sniffer(context)
            sniffer.attach(web)
            web.loadUrl(url)
            var found = Found(url)
            var quiet = 0
            for (second in 1..(if (wantPhotos) 25 else 18)) {
                delay(1000)
                val next = sniffer.read(web)
                val before = if (wantPhotos) found.photos.size else found.media.size
                val after = if (wantPhotos) next.photos.size else next.media.size
                quiet = if (after == before) quiet + 1 else 0
                found = next
                onUpdate(found)
                if (after > 0 && quiet >= (if (wantPhotos) 5 else 3)) break
                val action = if (wantPhotos) "window.scrollBy(0, window.innerHeight * 1.5)"
                else "document.querySelectorAll('video').forEach(function(v){v.muted=true;var p=v.play();if(p)p.catch(function(){})})"
                web.evaluateJavascript(action, null)
            }
            found
        } finally {
            web.stopLoading()
            web.destroy()
        }
    }
}
