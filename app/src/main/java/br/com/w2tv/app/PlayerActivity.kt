package br.com.w2tv.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

private const val MATCH_P = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP_P = ViewGroup.LayoutParams.WRAP_CONTENT

/** Barra de progresso do player (trilho, parte já vista em amarelo e a bolinha). */
private class SeekBarView(ctx: Context, private val yellow: Int) : View(ctx) {
    var frac: Float = 0f
        set(v) {
            field = v.coerceIn(0f, 1f)
            invalidate()
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val bar = h * 0.24f
        val cy = h / 2f
        p.color = Color.argb(90, 255, 255, 255)
        c.drawRoundRect(0f, cy - bar / 2f, w, cy + bar / 2f, bar / 2f, bar / 2f, p)
        val r = h * 0.34f
        val x = (w * frac).coerceIn(r, w - r)
        p.color = yellow
        c.drawRoundRect(0f, cy - bar / 2f, x, cy + bar / 2f, bar / 2f, bar / 2f, p)
        c.drawCircle(x, cy, r, p)
    }
}

/** Ícone de estado: triângulo (tocando) ou duas barras (pausado). */
private class StateIconView(ctx: Context) : View(ctx) {
    var paused: Boolean = false
        set(v) {
            field = v
            invalidate()
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val path = Path()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (paused) {
            c.drawRoundRect(w * 0.2f, h * 0.12f, w * 0.43f, h * 0.88f, 4f, 4f, p)
            c.drawRoundRect(w * 0.57f, h * 0.12f, w * 0.8f, h * 0.88f, 4f, 4f, p)
        } else {
            path.reset()
            path.moveTo(w * 0.22f, h * 0.1f)
            path.lineTo(w * 0.86f, h * 0.5f)
            path.lineTo(w * 0.22f, h * 0.9f)
            path.close()
            c.drawPath(path, p)
        }
    }
}

class PlayerActivity : Activity() {
    companion object {
        const val EXTRA_VIDEO_ID = "video_id" // ausente (e sem playlist) = live do canal
        const val EXTRA_PLAYLIST_ID = "playlist_id" // toca a playlist inteira (programa)
        const val EXTRA_QUEUE_IDS = "queue_ids" // fila de vídeos (ex.: Últimos Vídeos, Top 10)
        const val EXTRA_QUEUE_TITLES = "queue_titles"
        private const val READY_TIMEOUT_MS = 20_000L
        private const val OVERLAY_HIDE_MS = 4_000L
        private const val SEEK_APPLY_MS = 450L
        private const val COUNTDOWN_SECONDS = 5
        private val RATES = doubleArrayOf(0.75, 1.0, 1.25, 1.5, 2.0)
        private val SEEK_STEPS = intArrayOf(10, 20, 30)
    }

    private val yellow = Color.rgb(255, 201, 40)
    private val muted = Color.rgb(176, 186, 202)
    private var s = 1f

    private lateinit var webView: WebView
    private val handler = Handler(Looper.getMainLooper())
    private var videoId: String? = null
    private var playlistId: String? = null
    private var fallbackDone = false
    private var ccOn = Settings.captions
    private var rateIndex = 1
    private val readyTimeout = Runnable { fallbackToYouTube() }

    // fila de vídeos
    private var queueIds: Array<String> = emptyArray()
    private var queueTitles: Array<String> = emptyArray()
    private var queueIndex = 0

    // estado do player (atualizado pelo JS a cada 0,5 s)
    private var curState = -1 // -1 nada, 0 fim, 1 tocando, 2 pausado, 3 carregando
    private var curT = 0.0
    private var curDur = 0.0
    private var curLive = false
    private var curId = ""
    private var curTitle = ""
    private var lastSave = 0L
    private var endedHandled = false

    // interface própria
    private lateinit var splash: View
    private lateinit var overlay: View
    private lateinit var titleTv: TextView
    private lateinit var stateIcon: StateIconView
    private lateinit var seekBar: SeekBarView
    private lateinit var timeTv: TextView
    private lateinit var liveChip: TextView
    private lateinit var seekToast: TextView
    private lateinit var menuBox: View
    private val menuItems = ArrayList<TextView>()
    private lateinit var nextBox: View
    private lateinit var nextCountTv: TextView
    private lateinit var nextTitleTv: TextView

    private var overlayVisible = false
    private var pendingSeek = 0
    private var menuOpen = false
    private var menuIndex = 0
    private var countdownLeft = 0
    private var countdownActive = false
    private var centerHandled = false

    private val hideOverlayR = Runnable { hideOverlay() }
    private val hideSeekToastR = Runnable { seekToast.visibility = View.GONE }
    private val hideSplashR = Runnable { hideSplash() }
    private val applySeekR = Runnable { applySeek() }
    private val countdownR = object : Runnable {
        override fun run() {
            countdownLeft--
            if (countdownLeft <= 0) {
                stopCountdown()
                playQueue(queueIndex + 1)
            } else {
                nextCountTv.text = "Próximo vídeo em $countdownLeft"
                handler.postDelayed(this, 1000)
            }
        }
    }

    private fun u(v: Int): Int = Math.round(v * s)

    private fun TextView.px(v: Int) {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u(v).toFloat())
    }

    /** Ponte JS -> Kotlin: avisa quando o player carregou, deu erro ou o estado mudou. */
    inner class Bridge {
        @JavascriptInterface
        fun onReady() {
            runOnUiThread { handler.removeCallbacks(readyTimeout) }
        }

        @JavascriptInterface
        fun onError(code: Int) {
            runOnUiThread { fallbackToYouTube() }
        }

        /** Chamado a cada 0,5 s: estado, tempo, duração, se é live, id e título do vídeo atual. */
        @JavascriptInterface
        fun onTick(state: Int, t: Double, dur: Double, live: Int, id: String, title: String) {
            runOnUiThread { onTickUi(state, t, dur, live == 1, id, title) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        s = (resources.displayMetrics.heightPixels / 941f).coerceAtLeast(0.5f)
        hideSystemUi()

        webView = WebView(this)
        webView.setBackgroundColor(Color.BLACK)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.mediaPlaybackRequiresUserGesture = false
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = WebViewClient()
        webView.addJavascriptInterface(Bridge(), "W2TV")
        setContentView(buildUi())

        videoId = intent.getStringExtra(EXTRA_VIDEO_ID)
        playlistId = intent.getStringExtra(EXTRA_PLAYLIST_ID)
        queueIds = intent.getStringArrayExtra(EXTRA_QUEUE_IDS) ?: emptyArray()
        queueTitles = intent.getStringArrayExtra(EXTRA_QUEUE_TITLES) ?: emptyArray()
        if (queueIds.isNotEmpty() && queueIds[0] == videoId) {
            queueIndex = 0
            curTitle = queueTitles.getOrNull(0) ?: ""
            titleTv.text = curTitle
        } else {
            queueIds = emptyArray()
        }

        if (Settings.shouldShowPlayerHint()) {
            var hint = "OK: pausa  •  ← →: pular  •  segure OK: menu"
            if (isPlaylist() || hasQueue()) hint += "  •  ↑ ↓: próximo/anterior"
            Toast.makeText(this, hint, Toast.LENGTH_LONG).show()
        }
        handler.postDelayed(hideSplashR, 25_000L)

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

    // ---------- interface própria por cima do vídeo
    private fun buildUi(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(webView, FrameLayout.LayoutParams(MATCH_P, MATCH_P))

        // barra de controle (embaixo)
        titleTv = TextView(this).apply {
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(34)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        stateIcon = StateIconView(this)
        seekBar = SeekBarView(this, yellow)
        timeTv = TextView(this).apply {
            setTextColor(Color.WHITE)
            px(26)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(stateIcon, LinearLayout.LayoutParams(u(40), u(40)))
            val bl = LinearLayout.LayoutParams(0, u(40), 1f)
            bl.leftMargin = u(20)
            bl.rightMargin = u(20)
            addView(seekBar, bl)
            addView(timeTv, LinearLayout.LayoutParams(u(240), WRAP_P))
        }
        val hintTv = TextView(this).apply {
            text = "OK pausa  •  ← → pular  •  segure OK: menu"
            setTextColor(muted)
            px(20)
        }
        liveChip = TextView(this).apply {
            text = "● VOLTAR AO VIVO  (↑)"
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(20)
            setPadding(u(12), u(4), u(12), u(4))
            background = GradientDrawable().apply {
                setColor(Color.rgb(214, 32, 32))
                cornerRadius = u(8).toFloat()
            }
            visibility = View.GONE
        }
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(hintTv, LinearLayout.LayoutParams(0, WRAP_P, 1f))
            addView(liveChip, LinearLayout.LayoutParams(WRAP_P, WRAP_P))
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(64), u(60), u(64), u(36))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(215, 0, 0, 0))
            )
            addView(titleTv, LinearLayout.LayoutParams(MATCH_P, WRAP_P))
            val rl = LinearLayout.LayoutParams(MATCH_P, WRAP_P)
            rl.topMargin = u(14)
            addView(row, rl)
            val bl = LinearLayout.LayoutParams(MATCH_P, WRAP_P)
            bl.topMargin = u(10)
            addView(bottomRow, bl)
        }
        overlay = panel
        overlay.visibility = View.GONE
        root.addView(overlay, FrameLayout.LayoutParams(MATCH_P, WRAP_P, Gravity.BOTTOM))

        // aviso de pulo (+10 s / -30 s)
        seekToast = TextView(this).apply {
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(54)
            gravity = Gravity.CENTER
            setPadding(u(36), u(14), u(36), u(14))
            background = GradientDrawable().apply {
                setColor(Color.argb(170, 0, 0, 0))
                cornerRadius = u(18).toFloat()
            }
            visibility = View.GONE
        }
        root.addView(seekToast, FrameLayout.LayoutParams(WRAP_P, WRAP_P, Gravity.CENTER))

        // menu (segure OK ou tecla Menu)
        val menuTitle = TextView(this).apply {
            text = "Opções do player"
            setTextColor(yellow)
            typeface = Typeface.DEFAULT_BOLD
            px(28)
            setPadding(u(8), 0, 0, u(10))
        }
        val menuCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(24), u(22), u(24), u(22))
            background = GradientDrawable().apply {
                setColor(Color.argb(235, 12, 16, 26))
                cornerRadius = u(18).toFloat()
            }
            addView(menuTitle)
        }
        for (i in 0 until 5) {
            val tv = TextView(this).apply {
                px(26)
                setPadding(u(20), u(12), u(20), u(12))
            }
            menuItems.add(tv)
            val lp = LinearLayout.LayoutParams(u(620), WRAP_P)
            lp.topMargin = u(6)
            menuCol.addView(tv, lp)
        }
        val menuHint = TextView(this).apply {
            text = "↑ ↓ escolhe  •  OK muda  •  Voltar fecha"
            setTextColor(muted)
            px(20)
            setPadding(u(8), u(12), 0, 0)
        }
        menuCol.addView(menuHint)
        menuBox = menuCol
        menuBox.visibility = View.GONE
        val mp = FrameLayout.LayoutParams(WRAP_P, WRAP_P, Gravity.CENTER)
        root.addView(menuBox, mp)

        // contagem para o próximo vídeo
        nextCountTv = TextView(this).apply {
            setTextColor(yellow)
            typeface = Typeface.DEFAULT_BOLD
            px(28)
        }
        nextTitleTv = TextView(this).apply {
            setTextColor(Color.WHITE)
            px(24)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val nextHint = TextView(this).apply {
            text = "OK: ir agora  •  Voltar: cancelar"
            setTextColor(muted)
            px(20)
        }
        val nb = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(26), u(20), u(26), u(20))
            background = GradientDrawable().apply {
                setColor(Color.argb(235, 12, 16, 26))
                cornerRadius = u(16).toFloat()
                setStroke(Math.max(2, u(3)), yellow)
            }
            addView(nextCountTv)
            addView(nextTitleTv)
            addView(nextHint)
        }
        nextBox = nb
        nextBox.visibility = View.GONE
        val np = FrameLayout.LayoutParams(u(560), WRAP_P, Gravity.BOTTOM or Gravity.END)
        np.rightMargin = u(64)
        np.bottomMargin = u(190)
        root.addView(nextBox, np)

        // tela de carregamento da marca (some quando o vídeo começa)
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.w2tv_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val loading = TextView(this).apply {
            text = "Carregando..."
            setTextColor(muted)
            px(26)
            gravity = Gravity.CENTER
            setPadding(0, u(24), 0, 0)
        }
        val sp = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.BLACK)
            addView(logo, LinearLayout.LayoutParams(u(360), u(130)))
            addView(loading, LinearLayout.LayoutParams(WRAP_P, WRAP_P))
        }
        splash = sp
        root.addView(splash, FrameLayout.LayoutParams(MATCH_P, MATCH_P))

        refreshMenu()
        return root
    }

    private fun hideSplash() {
        if (splash.visibility != View.VISIBLE) return
        splash.animate().alpha(0f).setDuration(250).withEndAction { splash.visibility = View.GONE }.start()
    }

    // ---------- barra de controle
    private fun fmt(sec: Double): String {
        val t = Math.max(0, sec.toInt())
        val h = t / 3600
        val m = (t % 3600) / 60
        val ss = t % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, ss) else String.format("%d:%02d", m, ss)
    }

    private fun behindLive(): Boolean = curLive && curDur > 0 && (curDur - curT) > 20

    private fun showOverlay() {
        overlay.animate().cancel()
        overlay.alpha = 1f
        overlay.visibility = View.VISIBLE
        overlayVisible = true
        refreshOverlay()
        handler.removeCallbacks(hideOverlayR)
        handler.postDelayed(hideOverlayR, OVERLAY_HIDE_MS)
    }

    private fun hideOverlay() {
        // pausado ou com menu aberto: a barra fica na tela
        if (curState == 2 || menuOpen || countdownActive) return
        overlay.animate().alpha(0f).setDuration(250).withEndAction {
            overlay.visibility = View.GONE
            overlayVisible = false
        }.start()
    }

    private fun refreshOverlay() {
        titleTv.text = if (curTitle.isNotEmpty()) curTitle else "W2TV"
        stateIcon.paused = curState == 2
        val maxT = if (curDur > 0) curDur else Double.MAX_VALUE
        val t = (curT + pendingSeek).coerceIn(0.0, maxT)
        if (curLive) {
            seekBar.frac = if (curDur > 0) (t / curDur).toFloat() else 1f
            timeTv.text = if (behindLive()) "-" + fmt(curDur - t) else "AO VIVO"
        } else {
            seekBar.frac = if (curDur > 0) (t / curDur).toFloat() else 0f
            timeTv.text = fmt(t) + " / " + fmt(curDur)
        }
        liveChip.visibility = if (behindLive()) View.VISIBLE else View.GONE
    }

    private fun onTickUi(state: Int, t: Double, dur: Double, live: Boolean, id: String, title: String) {
        if (isFinishing) return
        curState = state
        curT = t
        curDur = dur
        curLive = live
        if (id.isNotEmpty()) curId = id
        if (title.isNotEmpty()) curTitle = title
        if (state == 1 || state == 2) hideSplash()

        // guarda o ponto do vídeo (continuar de onde parou), no máx. a cada 5 s
        val now = System.currentTimeMillis()
        if ((state == 1 || state == 2) && now - lastSave >= 5000) {
            lastSave = now
            if (Settings.resume && !live && curId.isNotEmpty() && dur > 0.0) {
                if (t > dur - 20.0) Settings.clearResume(curId) else if (t >= 10.0) Settings.saveResume(curId, t.toInt())
            }
        }

        if (state == 1) endedHandled = false
        if (state == 0 && !endedHandled) {
            endedHandled = true
            onEnded()
        }
        if (overlayVisible) refreshOverlay()
    }

    // ---------- fila e próximo vídeo automático
    private fun hasQueue(): Boolean = queueIds.isNotEmpty()

    private fun playQueue(index: Int) {
        if (index < 0 || index >= queueIds.size) {
            showOverlay()
            return
        }
        stopCountdown()
        queueIndex = index
        val id = queueIds[index]
        videoId = id
        curId = id
        curTitle = queueTitles.getOrNull(index) ?: ""
        curT = 0.0
        endedHandled = false
        val start = if (Settings.resume) Settings.getResume(id) else 0
        webView.evaluateJavascript("loadId('$id', $start)", null)
        showOverlay()
    }

    private fun onEnded() {
        if (isPlaylist()) return // a playlist do YouTube já passa para o próximo sozinha
        if (hasQueue() && queueIndex + 1 < queueIds.size && Settings.autoNext) startCountdown() else showOverlay()
    }

    private fun startCountdown() {
        countdownActive = true
        countdownLeft = COUNTDOWN_SECONDS
        nextCountTv.text = "Próximo vídeo em $countdownLeft"
        nextTitleTv.text = queueTitles.getOrNull(queueIndex + 1) ?: ""
        nextBox.visibility = View.VISIBLE
        handler.removeCallbacks(countdownR)
        handler.postDelayed(countdownR, 1000)
        showOverlay()
    }

    private fun stopCountdown() {
        countdownActive = false
        handler.removeCallbacks(countdownR)
        nextBox.visibility = View.GONE
    }

    // ---------- comandos do player
    private fun togglePlay() {
        webView.evaluateJavascript("toggle()", null)
        curState = if (curState == 1 || curState == 3) 2 else 1
        showOverlay()
    }

    private fun setPlaying(play: Boolean) {
        webView.evaluateJavascript(if (play) "playV()" else "pauseV()", null)
        curState = if (play) 1 else 2
        showOverlay()
    }

    /** Soma os apertos das setas e faz um único pulo (sem travar o player). */
    private fun seekKey(dir: Int, repeat: Int) {
        if (repeat > 0 && repeat % 4 != 0) return
        val mult = when {
            repeat >= 16 -> 4
            repeat >= 4 -> 2
            else -> 1
        }
        pendingSeek += dir * Settings.seekStep * mult
        seekToast.text = (if (pendingSeek >= 0) "+" else "-") + Math.abs(pendingSeek) + " s"
        seekToast.visibility = View.VISIBLE
        handler.removeCallbacks(hideSeekToastR)
        showOverlay()
        handler.removeCallbacks(applySeekR)
        handler.postDelayed(applySeekR, SEEK_APPLY_MS)
    }

    private fun applySeek() {
        val d = pendingSeek
        pendingSeek = 0
        if (d != 0) {
            webView.evaluateJavascript("seek($d)", null)
            curT = (curT + d).coerceAtLeast(0.0)
        }
        showOverlay()
        handler.postDelayed(hideSeekToastR, 600)
    }

    private fun goLive() {
        webView.evaluateJavascript("goLive()", null)
        curT = curDur
        showOverlay()
    }

    private fun setCaptions(on: Boolean) {
        ccOn = on
        webView.evaluateJavascript("setCC($ccOn)", null)
    }

    private fun toggleCaptions() {
        setCaptions(!ccOn)
        Toast.makeText(this, if (ccOn) "Legendas ligadas" else "Legendas desligadas", Toast.LENGTH_SHORT).show()
    }

    private fun rateLabel(): String {
        val r = RATES[rateIndex]
        return if (r == 1.0) "normal" else String.format("%sx", r.toString().removeSuffix(".0"))
    }

    // ---------- menu
    private fun menuLabel(i: Int): String = when (i) {
        0 -> "Legendas:  " + (if (ccOn) "ligadas" else "desligadas")
        1 -> "Velocidade:  " + rateLabel()
        2 -> "Pulo das setas:  " + Settings.seekStep + " s"
        3 -> "Próximo vídeo automático:  " + (if (Settings.autoNext) "ligado" else "desligado")
        else -> "Fechar"
    }

    private fun refreshMenu() {
        for ((i, tv) in menuItems.withIndex()) {
            tv.text = menuLabel(i)
            val sel = i == menuIndex
            tv.setTextColor(if (sel) Color.BLACK else Color.WHITE)
            tv.typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            tv.background = GradientDrawable().apply {
                setColor(if (sel) yellow else Color.TRANSPARENT)
                cornerRadius = u(10).toFloat()
            }
        }
    }

    private fun openMenu() {
        if (menuOpen) return
        menuOpen = true
        menuIndex = 0
        refreshMenu()
        menuBox.visibility = View.VISIBLE
        showOverlay()
    }

    private fun closeMenu() {
        menuOpen = false
        menuBox.visibility = View.GONE
        showOverlay()
    }

    private fun activateMenu() {
        when (menuIndex) {
            0 -> setCaptions(!ccOn)
            1 -> {
                rateIndex = (rateIndex + 1) % RATES.size
                webView.evaluateJavascript("setRate(${RATES[rateIndex]})", null)
            }
            2 -> {
                val i = SEEK_STEPS.indexOf(Settings.seekStep)
                Settings.seekStep = SEEK_STEPS[(i + 1) % SEEK_STEPS.size]
            }
            3 -> Settings.autoNext = !Settings.autoNext
            else -> {
                closeMenu()
                return
            }
        }
        refreshMenu()
    }

    private fun handleMenuKey(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        if (!down) {
            centerHandled = false
            return true
        }
        if (event.repeatCount > 0) return true
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                menuIndex = (menuIndex + menuItems.size - 1) % menuItems.size
                refreshMenu()
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                menuIndex = (menuIndex + 1) % menuItems.size
                refreshMenu()
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> activateMenu()
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS -> closeMenu()
        }
        return true
    }

    // ---------- player (HTML + YouTube IFrame API)
    /** Segundos salvos para retomar (só vídeos avulsos, nunca live nem playlist). */
    private fun resumeFor(videoId: String?, playlistId: String?): Int {
        if (!Settings.resume || !playlistId.isNullOrEmpty() || videoId.isNullOrEmpty()) return 0
        return Settings.getResume(videoId)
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
        val params = "autoplay=1&playsinline=1&rel=0&enablejsapi=1&fs=0&modestbranding=1&iv_load_policy=3&controls=0&origin=$origin$cc"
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
              var curRate = 1;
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
              function playV(){ try { player.playVideo(); } catch(e) {} }
              function pauseV(){ try { player.pauseVideo(); } catch(e) {} }
              function seek(d){
                try {
                  var t = player.getCurrentTime() + d;
                  var dur = player.getDuration();
                  if (t < 0) { t = 0; }
                  if (dur > 0 && t > dur - 1) { t = dur - 1; }
                  player.seekTo(t, true);
                } catch(e) {}
              }
              function goLive(){ try { player.seekTo(player.getDuration(), true); player.playVideo(); } catch(e) {} }
              function nextV(){ try { player.nextVideo(); } catch(e) {} }
              function prevV(){ try { player.previousVideo(); } catch(e) {} }
              function loadId(id, start){
                try {
                  player.loadVideoById({videoId: id, startSeconds: start});
                  if (curRate !== 1) { player.setPlaybackRate(curRate); }
                } catch(e) {}
              }
              function setRate(r){ try { curRate = r; player.setPlaybackRate(r); } catch(e) {} }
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
                  var d = player.getVideoData();
                  W2TV.onTick(player.getPlayerState(), player.getCurrentTime(), player.getDuration(),
                              d.isLive ? 1 : 0, d.video_id || '', d.title || '');
                } catch(e) {}
              }, 500);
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

    // ---------- controle remoto
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val first = down && event.repeatCount == 0
        val code = event.keyCode

        if (menuOpen) return handleMenuKey(event)

        if (countdownActive) {
            when (code) {
                KeyEvent.KEYCODE_BACK -> {
                    if (first) {
                        stopCountdown()
                        showOverlay()
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (first) playQueue(queueIndex + 1)
                    return true
                }
            }
        }

        when (code) {
            // OK: toque rápido pausa/retoma; segurar abre o menu
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER -> {
                if (down) {
                    if (event.repeatCount == 0) {
                        centerHandled = false
                    } else if (!centerHandled && event.eventTime - event.downTime >= 600) {
                        centerHandled = true
                        openMenu()
                    }
                } else {
                    if (!centerHandled) togglePlay()
                    centerHandled = false
                }
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (first) togglePlay()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                if (first) setPlaying(true)
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if (first) setPlaying(false)
                return true
            }
            KeyEvent.KEYCODE_CAPTIONS -> {
                if (first) toggleCaptions()
                return true
            }
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_SETTINGS -> {
                if (first) openMenu()
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (down) seekKey(-1, event.repeatCount)
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (down) seekKey(1, event.repeatCount)
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                if (first) {
                    when {
                        behindLive() -> goLive()
                        isPlaylist() -> {
                            webView.evaluateJavascript("nextV()", null)
                            showOverlay()
                        }
                        hasQueue() && queueIndex + 1 < queueIds.size -> playQueue(queueIndex + 1)
                        else -> showOverlay()
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                if (first) {
                    when {
                        isPlaylist() -> {
                            webView.evaluateJavascript("prevV()", null)
                            showOverlay()
                        }
                        hasQueue() && queueIndex > 0 -> playQueue(queueIndex - 1)
                        else -> showOverlay()
                    }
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
        handler.removeCallbacksAndMessages(null)
        webView.loadUrl("about:blank")
        webView.destroy()
        super.onDestroy()
    }
}
