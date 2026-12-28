package br.com.w2tv.app

import android.app.Activity
import android.graphics.Color
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Player "pré-aquecido": logo que o app abre, carrega escondido (sem som e sem tocar)
 * o player do YouTube. Assim o navegador interno já está ligado, as conexões abertas
 * e o código do player (o arquivo mais pesado) fica guardado no cache. Quando a
 * pessoa abre um vídeo, o player de verdade só precisa buscar o vídeo.
 */
object PlayerWarmup {
    private var wv: WebView? = null
    private var warmedAt = 0L

    /** Libera o player escondido (o app volta a aquecê-lo na próxima vez que carregar a tela inicial). */
    fun release() {
        val w = wv ?: return
        wv = null
        warmedAt = 0L
        try { w.loadUrl("about:blank"); w.destroy() } catch (e: Throwable) {}
    }

    fun start(a: Activity, videoId: String?) {
        val now = System.currentTimeMillis()
        if (wv != null && now - warmedAt < 30 * 60_000L) return
        try {
            val w = wv ?: WebView(a.applicationContext).also {
                it.setBackgroundColor(Color.BLACK)
                it.settings.javaScriptEnabled = true
                it.settings.domStorageEnabled = true
                it.settings.mediaPlaybackRequiresUserGesture = true // nunca toca sozinho
                it.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean =
                        request.isForMainFrame
                    @Deprecated("Android 6")
                    override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = true
                }
            }
            val origin = "https://" + a.packageName
            val params = "autoplay=0&mute=1&playsinline=1&rel=0&enablejsapi=1&controls=0&origin=$origin"
            val src = if (!videoId.isNullOrEmpty()) "https://www.youtube.com/embed/$videoId?$params"
                      else "https://www.youtube.com/embed/live_stream?channel=${Config.CHANNEL_ID}&$params"
            val html = """
                <!DOCTYPE html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
                <link rel="preconnect" href="https://i.ytimg.com">
                <link rel="preconnect" href="https://www.google.com">
                </head><body style="margin:0;background:#000">
                <iframe src="$src" width="640" height="360" style="border:0" allow="autoplay; encrypted-media"></iframe>
                <script async src="https://www.youtube.com/iframe_api"></script>
                </body></html>
            """.trimIndent()
            w.loadDataWithBaseURL(origin, html, "text/html", "UTF-8", null)
            wv = w
            warmedAt = now
        } catch (e: Throwable) {
            wv = null
        }
    }
}
