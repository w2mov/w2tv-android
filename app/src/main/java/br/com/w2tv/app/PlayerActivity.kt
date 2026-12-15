package br.com.w2tv.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast

class PlayerActivity : Activity() {
    companion object {
        const val EXTRA_VIDEO_ID = "video_id" // ausente (e sem playlist) = live do canal
        const val EXTRA_PLAYLIST_ID = "playlist_id" // toca a playlist inteira (programa)
        private const val READY_TIMEOUT_MS = 20_000L
    }

    private lateinit var webView: WebView
    private val handler = Handler(Looper.getMainLooper())
    private var videoId: String? = null
    private var playlistId: String? = null
    private var fallbackDone = false
    private var ccOn = Settings.captions
    private val readyTimeout = Runnable { fallbackToYouTube() }

    /** Ponte JS -> Kotlin: avisa quando o player carregou ou deu erro. */
    inner class Bridge {
        @JavascriptInterface
        fun onReady() {
            runOnUiThread { handler.removeCallbacks(readyTimeout) }
        }

        @JavascriptInterface
        fun onError(code: Int) {
            runOnUiThread { fallbackToYouTube() }
        }

        /** Chamado a cada 5 s pelo player: guarda o ponto do vídeo para "continuar de onde parou". */
        @JavascriptInterface
        fun onProgress(id: String, t: Double, dur: Double, live: Int) {
            if (!Settings.resume || live == 1 || id.isEmpty() || dur <= 0.0) return
            if (t > dur - 20.0) Settings.clearResume(id) else if (t >= 10.0) Settings.saveResume(id, t.toInt())
        }
    }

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
        webView.addJavascriptInterface(Bridge(), "W2TV")
        setContentView(webView)

        videoId = intent.getStringExtra(EXTRA_VIDEO_ID)
        playlistId = intent.getStringExtra(EXTRA_PLAYLIST_ID)
        if (isPlaylist()) {
            Toast.makeText(
                this, "Cima: próximo vídeo • Baixo: anterior • Esquerda/Direita: 10 s", Toast.LENGTH_LONG
            ).show()
        }
        // Origem própria do app (https://br.com.w2tv.app): o YouTube exige que o
        // player incorporado saiba quem está incorporando.
        handler.postDelayed(readyTimeout, READY_TIMEOUT_MS)
        if (videoId.isNullOrEmpty() && !isPlaylist()) {
            // Live do canal: descobre o ID real da transmissão e toca como vídeo normal
            // (o endereço genérico live_stream?channel= costuma falhar no player embutido).
            Thread {
                val id = try { YouTubeFeed.liveVideoId() } catch (e: Exception) { null }
                runOnUiThread {
                    if (isFinishing) return@runOnUiThread
                    if (!id.isNullOrEmpty()) videoId = id
                    loadPlayer()
                }
            }.start()
        } else {
            loadPlayer()
        }
    }

    /** Segundos salvos para retomar (só vídeos avulsos, nunca live nem playlist). */
    private fun resumeFor(videoId: String?, playlistId: String?): Int {
        if (!Settings.resume || !playlistId.isNullOrEmpty() || videoId.isNullOrEmpty()) return 0
        return Settings.getResume(videoId)
    }

    private fun toggleCaptions() {
        ccOn = !ccOn
        webView.evaluateJavascript("setCC($ccOn)", null)
        Toast.makeText(this, if (ccOn) "Legendas ligadas" else "Legendas desligadas", Toast.LENGTH_SHORT).show()
    }

    private fun loadPlayer() {
        val r = resumeFor(videoId, playlistId)
        if (r > 0) {
            Toast.makeText(this, String.format("Continuando de %d:%02d", r / 60, r % 60), Toast.LENGTH_SHORT).show()
        }
        val origin = "https://" + packageName
        webView.loadDataWithBaseURL(origin, buildHtml(videoId, playlistId, origin), "text/html", "UTF-8", null)
    }

    private fun isPlaylist(): Boolean = !playlistId.isNullOrEmpty()

    private fun buildHtml(videoId: String?, playlistId: String?, origin: String): String {
        val cc = if (Settings.captions) "&cc_load_policy=1&cc_lang_pref=pt&hl=pt" else ""
        val params = "autoplay=1&playsinline=1&rel=0&enablejsapi=1&fs=0&modestbranding=1&iv_load_policy=3&origin=$origin$cc"
        val resume = resumeFor(videoId, playlistId)
        val src = when {
            !playlistId.isNullOrEmpty() -> "https://www.youtube.com/embed/videoseries?list=$playlistId&$params"
            videoId.isNullOrEmpty() -> "https://www.youtube.com/embed/live_stream?channel=${Config.CHANNEL_ID}&$params"
            else -> "https://www.youtube.com/embed/$videoId?$params" + (if (resume > 0) "&start=$resume" else "")
        }
        return """
            <!DOCTYPE html><html><head>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
              html,body{margin:0;height:100%;background:#000;overflow:hidden}
              iframe{position:absolute;top:0;left:0;width:100%;height:100%;border:0}
            </style></head><body>
            <iframe id="yt" src="$src" referrerpolicy="strict-origin"
              allow="autoplay; encrypted-media; picture-in-picture" allowfullscreen></iframe>
            <script src="https://www.youtube.com/iframe_api"></script>
            <script>
              var player;
              function onYouTubeIframeAPIReady(){
                player = new YT.Player('yt', { events: {
                  onReady: function(){ W2TV.onReady(); },
                  onError: function(e){ W2TV.onError(e.data); }
                }});
              }
              function toggle(){
                try { if (player.getPlayerState() === 1) { player.pauseVideo(); } else { player.playVideo(); } }
                catch(e) {}
              }
              function seek(d){ try { player.seekTo(player.getCurrentTime() + d, true); } catch(e) {} }
              function nextV(){ try { player.nextVideo(); } catch(e) {} }
              function prevV(){ try { player.previousVideo(); } catch(e) {} }
              function setCC(on){
                try {
                  if (on) {
                    player.loadModule('captions');
                    try { player.setOption('captions', 'track', {languageCode: 'pt'}); } catch(e) {}
                  } else { player.unloadModule('captions'); }
                } catch(e) {}
              }
              setInterval(function(){
                try {
                  var st = player.getPlayerState();
                  if (st === 1 || st === 2) {
                    var d = player.getVideoData();
                    W2TV.onProgress(d.video_id, player.getCurrentTime(), player.getDuration(), d.isLive ? 1 : 0);
                  }
                } catch(e) {}
              }, 5000);
            </script>
            </body></html>
        """.trimIndent()
    }

    /**
     * Se o YouTube bloquear a reprodução embutida (vídeo com incorporação
     * desativada, erro 152/153, etc.), abre no app oficial do YouTube da TV.
     */
    private fun fallbackToYouTube() {
        if (fallbackDone || isFinishing) return
        fallbackDone = true
        handler.removeCallbacks(readyTimeout)

        val id = videoId
        val pl = playlistId
        val links = when {
            !pl.isNullOrEmpty() -> listOf("https://www.youtube.com/playlist?list=$pl")
            id.isNullOrEmpty() -> listOf("https://www.youtube.com/channel/${Config.CHANNEL_ID}/live")
            else -> listOf("vnd.youtube:$id", "https://www.youtube.com/watch?v=$id")
        }
        var opened = false
        for (link in links) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                opened = true
                break
            } catch (e: ActivityNotFoundException) {
                // tenta o próximo link
            }
        }
        val msg = if (opened) "Abrindo no app do YouTube..." else "Instale o app YouTube na TV para assistir."
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        finish()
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

    // Controle remoto: OK/Play-Pause pausa e retoma; esquerda/direita voltam e avançam 10 s;
    // em playlists, cima = próximo vídeo e baixo = anterior.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if (down && event.repeatCount == 0) webView.evaluateJavascript("toggle()", null)
                return true
            }
            KeyEvent.KEYCODE_CAPTIONS,
            KeyEvent.KEYCODE_MENU -> {
                if (down && event.repeatCount == 0) toggleCaptions()
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (down) webView.evaluateJavascript("seek(-10)", null)
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (down) webView.evaluateJavascript("seek(10)", null)
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                if (isPlaylist() || event.keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) {
                    if (down && event.repeatCount == 0) webView.evaluateJavascript("nextV()", null)
                    return true
                }
            }
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                if (isPlaylist() || event.keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
                    if (down && event.repeatCount == 0) webView.evaluateJavascript("prevV()", null)
                    return true
                }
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
        handler.removeCallbacks(readyTimeout)
        webView.loadUrl("about:blank")
        webView.destroy()
        super.onDestroy()
    }
}
