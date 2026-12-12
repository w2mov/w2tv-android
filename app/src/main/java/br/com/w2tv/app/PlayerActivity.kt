package br.com.w2tv.app

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient

class PlayerActivity : Activity() {
    companion object {
        const val EXTRA_VIDEO_ID = "video_id" // ausente = live do canal
    }

    private lateinit var webView: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemUi()

        webView = WebView(this)
        webView.setBackgroundColor(Color.BLACK)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.mediaPlaybackRequiresUserGesture = false
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = WebViewClient()
        setContentView(webView)

        val videoId = intent.getStringExtra(EXTRA_VIDEO_ID)
        webView.loadDataWithBaseURL(
            "https://www.youtube.com", buildHtml(videoId), "text/html", "UTF-8", null
        )
    }

    private fun buildHtml(videoId: String?): String {
        val params = "autoplay=1&playsinline=1&rel=0&enablejsapi=1&fs=0&modestbranding=1&iv_load_policy=3"
        val src = if (videoId.isNullOrEmpty()) {
            "https://www.youtube.com/embed/live_stream?channel=${Config.CHANNEL_ID}&$params"
        } else {
            "https://www.youtube.com/embed/$videoId?$params"
        }
        return """
            <!DOCTYPE html><html><head>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
              html,body{margin:0;height:100%;background:#000;overflow:hidden}
              iframe{position:absolute;top:0;left:0;width:100%;height:100%;border:0}
            </style></head><body>
            <iframe id="yt" src="$src" allow="autoplay; encrypted-media; picture-in-picture" allowfullscreen></iframe>
            <script src="https://www.youtube.com/iframe_api"></script>
            <script>
              var player;
              function onYouTubeIframeAPIReady(){ player = new YT.Player('yt'); }
              function toggle(){
                try { if (player.getPlayerState() === 1) { player.pauseVideo(); } else { player.playVideo(); } }
                catch(e) {}
              }
            </script>
            </body></html>
        """.trimIndent()
    }

    private fun hideSystemUi() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    // OK / Play-Pause do controle alterna pausar e reproduzir.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    webView.evaluateJavascript("toggle()", null)
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onPause() {
        super.onPause()
        webView.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onDestroy() {
        webView.loadUrl("about:blank")
        webView.destroy()
        super.onDestroy()
    }
}
