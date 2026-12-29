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
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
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
import android.view.animation.LinearInterpolator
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

    init {
        isFocusable = true
        isClickable = true
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val bar = h * 0.24f
        val cy = h / 2f
        p.color = Color.argb(90, 255, 255, 255)
        c.drawRoundRect(0f, cy - bar / 2f, w, cy + bar / 2f, bar / 2f, bar / 2f, p)
        val foc = isFocused
        val r = h * (if (foc) 0.48f else 0.34f)
        val x = (w * frac).coerceIn(r, w - r)
        p.color = yellow
        c.drawRoundRect(0f, cy - bar / 2f, x, cy + bar / 2f, bar / 2f, bar / 2f, p)
        if (foc) {
            p.color = Color.WHITE
            c.drawCircle(x, cy, r, p)
            p.color = yellow
            c.drawCircle(x, cy, r * 0.72f, p)
        } else {
            c.drawCircle(x, cy, r, p)
        }
    }
}

/**
 * Animação de carregamento: um ponto brilhante cresce até virar um arco que gira e encolhe de volta;
 * depois surge um anel cheio que brilha e apaga. Ciclo de 3,2 s.
 *
 * Fluidez: cada camada é desenhada uma vez só e o movimento (girar, crescer, acender) é feito por
 * ViewPropertyAnimator, que o Android roda em outra thread (RenderThread). Assim a animação não
 * trava quando o player está carregando e ocupando a thread principal.
 */
private class LoadingRingView(ctx: Context) : FrameLayout(ctx) {
    /** Camada desenhada uma vez: arco em "C", anel cheio ou faísca. */
    private class Layer(ctx: Context, private val kind: Int) : View(ctx) {
        private val glowColor = Color.rgb(255, 201, 40)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val rect = RectF()

        override fun onDraw(c: Canvas) {
            val size = Math.min(width, height).toFloat()
            val cx = width / 2f
            val cy = height / 2f
            val r = size * 0.30f
            val base = size * 0.09f
            rect.set(cx - r, cy - r, cx + r, cy + r)
            val start: Float
            val sweep: Float
            val sw: Float
            val core: Int
            when (kind) {
                0 -> { // arco em "C"
                    start = -60f
                    sweep = 290f
                    sw = base * 0.95f
                    core = Color.rgb(255, 240, 170)
                }
                1 -> { // anel cheio
                    start = 0f
                    sweep = 359.5f
                    sw = base * 1.15f
                    core = Color.rgb(255, 236, 150)
                }
                else -> { // faísca clara
                    start = 0f
                    sweep = 55f
                    sw = base * 1.15f
                    core = Color.rgb(255, 255, 236)
                }
            }
            if (kind != 2) {
                for (i in 3 downTo 1) {
                    paint.color = glowColor
                    paint.alpha = 34 / i
                    paint.strokeWidth = sw + base * 0.9f * i
                    c.drawArc(rect, start, sweep, false, paint)
                }
            }
            paint.color = core
            paint.alpha = 255
            paint.strokeWidth = sw
            c.drawArc(rect, start, sweep, false, paint)
        }
    }

    /** Curva de um ciclo (3,2 s) repetida; o ViewPropertyAnimator amostra isso quadro a quadro. */
    private class Shape(private val kind: Int) : android.animation.TimeInterpolator {
        private fun smooth(u: Float): Float {
            val x = u.coerceIn(0f, 1f)
            return x * x * (3f - 2f * x)
        }

        override fun getInterpolation(input: Float): Float {
            val v = input * CYCLES
            val ph = v - Math.floor(v.toDouble()).toFloat()
            val t = ph * PERIOD
            if (kind == 0) {
                // arco: ponto (0,12) -> cresce até 1 -> segura -> encolhe até sumir
                return when {
                    t < 0.2f -> 0.12f * smooth(t / 0.2f)
                    t < 0.9f -> {
                        val u = (t - 0.2f) / 0.7f
                        0.12f + 0.88f * (1f - (1f - u) * (1f - u) * (1f - u))
                    }
                    t < 1.0f -> 1f
                    t < 1.45f -> 1f - smooth((t - 1.0f) / 0.45f)
                    else -> 0f
                }
            }
            // anel: some -> aparece fino -> estoura -> segura -> apaga
            return when {
                t < 1.75f -> 0f
                t < 1.85f -> 0.35f * smooth((t - 1.75f) / 0.1f)
                t < 1.97f -> 0.35f + 0.65f * smooth((t - 1.85f) / 0.12f)
                t < 2.45f -> 1f
                t < 2.8f -> 1f - smooth((t - 2.45f) / 0.35f)
                else -> 0f
            }
        }
    }

    private val spinner = FrameLayout(ctx)
    private val arc = Layer(ctx, 0)
    private val sparkSpinner = FrameLayout(ctx)
    private val spark = Layer(ctx, 2)
    private val ring = Layer(ctx, 1)

    init {
        spinner.addView(arc, FrameLayout.LayoutParams(MATCH_P, MATCH_P))
        sparkSpinner.addView(spark, FrameLayout.LayoutParams(MATCH_P, MATCH_P))
        addView(ring, FrameLayout.LayoutParams(MATCH_P, MATCH_P))
        addView(sparkSpinner, FrameLayout.LayoutParams(MATCH_P, MATCH_P))
        addView(spinner, FrameLayout.LayoutParams(MATCH_P, MATCH_P))
        resetState()
    }

    private fun resetState() {
        arc.scaleX = 0f
        arc.scaleY = 0f
        spinner.rotation = 0f
        ring.alpha = 0f
        ring.scaleX = 0.9f
        ring.scaleY = 0.9f
        spark.alpha = 0f
        sparkSpinner.rotation = 0f
    }

    /** Só a bolinha girando, sem piscar (arco fixo, volta a cada 1 s). */
    private fun begin() {
        cancelAll()
        resetState()
        arc.scaleX = 1f
        arc.scaleY = 1f
        val turns = 600f
        spinner.animate().rotation(360f * turns).setDuration((turns * 1000f).toLong())
            .setInterpolator(LinearInterpolator()).start()
    }

    private fun cancelAll() {
        spinner.animate().cancel()
        arc.animate().cancel()
        sparkSpinner.animate().cancel()
        spark.animate().cancel()
        ring.animate().cancel()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        begin()
    }

    override fun onDetachedFromWindow() {
        cancelAll()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val PERIOD = 3.2f
        private const val CYCLES = 8f
    }
}

/** Fundo oval do botão redondo: escuro com contorno; amarelo quando selecionado. */
private object GradientStates {
    fun oval(yellow: Int, strokeW: Int): StateListDrawable {
        fun o(fill: Int, stroke: Int, w: Int): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            if (w > 0) setStroke(w, stroke)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), o(yellow, yellow, 0))
            addState(intArrayOf(), o(Color.argb(200, 14, 18, 30), Color.argb(150, 255, 255, 255), Math.max(2, strokeW)))
        }
    }
}

/** Ícone do botão central: triângulo (dar play) ou duas barras (pausar). */
/** Estouro de raios (animação de sucesso). t = 0..1 */
private class BurstView(ctx: Context, private val col: Int) : View(ctx) {
    var t = 0f
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val R = width / 2f
        p.color = col
        p.alpha = ((1f - t) * 255).toInt().coerceIn(0, 255)
        p.strokeWidth = Math.max(2f, width * 0.025f)
        val r0 = R * (0.30f + 0.45f * t)
        val r1 = R * (0.42f + 0.55f * t) - R * 0.25f * t
        for (k in 0 until 12) {
            val ang = Math.toRadians(k * 30.0)
            val ca = Math.cos(ang).toFloat(); val sa = Math.sin(ang).toFloat()
            c.drawLine(cx + ca * r0, cy + sa * r0, cx + ca * Math.max(r0, r1), cy + sa * Math.max(r0, r1), p)
        }
    }
}

/** Chave liga/desliga (como no menu do Instagram). */
private class ToggleView(ctx: Context) : View(ctx) {
    var on = false
        set(v) { field = v; invalidate() }
    var onColor = Color.WHITE
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val r = h / 2f
        p.color = if (on) onColor else Color.argb(90, 255, 255, 255)
        c.drawRoundRect(0f, 0f, w, h, r, r, p)
        p.color = if (on) Color.BLACK else Color.WHITE
        val cx = if (on) w - r else r
        c.drawCircle(cx, r, r * 0.72f, p)
    }
}

/** Ícone ⏮ / ⏭ desenhado (sem emoji). */
private class SkipIconView(ctx: Context, private val forward: Boolean) : View(ctx) {
    var color: Int = Color.WHITE
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    override fun onDraw(c: Canvas) {
        p.color = color
        val w = width.toFloat(); val h = height.toFloat()
        path.reset()
        if (forward) {
            path.moveTo(w * 0.14f, h * 0.14f); path.lineTo(w * 0.70f, h * 0.5f); path.lineTo(w * 0.14f, h * 0.86f); path.close()
            c.drawPath(path, p)
            c.drawRect(w * 0.74f, h * 0.14f, w * 0.88f, h * 0.86f, p)
        } else {
            path.moveTo(w * 0.86f, h * 0.14f); path.lineTo(w * 0.30f, h * 0.5f); path.lineTo(w * 0.86f, h * 0.86f); path.close()
            c.drawPath(path, p)
            c.drawRect(w * 0.12f, h * 0.14f, w * 0.26f, h * 0.86f, p)
        }
    }
}

private class StateIconView(ctx: Context) : View(ctx) {
    var showPlay: Boolean = false
        set(v) {
            field = v
            invalidate()
        }
    var color: Int = Color.WHITE
        set(v) {
            field = v
            invalidate()
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onDraw(c: Canvas) {
        p.color = color
        val w = width.toFloat()
        val h = height.toFloat()
        if (!showPlay) {
            c.drawRoundRect(w * 0.22f, h * 0.16f, w * 0.43f, h * 0.84f, 4f, 4f, p)
            c.drawRoundRect(w * 0.57f, h * 0.16f, w * 0.78f, h * 0.84f, 4f, 4f, p)
        } else {
            path.reset()
            path.moveTo(w * 0.26f, h * 0.14f)
            path.lineTo(w * 0.84f, h * 0.5f)
            path.lineTo(w * 0.26f, h * 0.86f)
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
        const val EXTRA_START_SEC = "start_sec"       // começa neste ponto do 1º vídeo (canal 24h)
        const val EXTRA_TV24 = "tv24"                 // tocando o canal W2TV 24h
        const val EXTRA_QUEUE_TIMES = "queue_times"   // horário de cada vídeo da grade (canal 24h)
        private const val READY_TIMEOUT_MS = 20_000L
        private const val OVERLAY_HIDE_MS = 5_000L
        private const val SEEK_APPLY_MS = 450L
        private const val COUNTDOWN_SECONDS = 5
        private val RATES = doubleArrayOf(0.75, 1.0, 1.25, 1.5, 2.0)
        private val SEEK_STEPS = intArrayOf(10, 20, 30)
        private val QUALITIES = arrayOf("auto", "hd1080", "hd720", "large", "medium")
        private val QUALITY_NAMES = arrayOf("Automática", "1080p", "720p", "480p", "360p")
    }

    private val yellow = Color.rgb(255, 201, 40)
    private val muted = Color.rgb(176, 186, 202)
    private var s = 1f

    private lateinit var webView: WebView
    private val handler = Handler(Looper.getMainLooper())
    private var videoId: String? = null
    private var playlistId: String? = null
    private var fallbackDone = false
    private var skipCount = 0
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
    private lateinit var videoCover: View
    private lateinit var topMask: View
    private lateinit var bottomMask: View
    private lateinit var endCover: View
    private var maskPaused = false
    private lateinit var pauseBadge: View
    private lateinit var controls: View
    private lateinit var titleTv: TextView
    private lateinit var subTv: TextView
    private lateinit var legBtn: TextView
    private lateinit var velBtn: TextView
    private lateinit var optBtn: View
    private lateinit var listIcon: ListIconView
    private lateinit var listBox: View
    private lateinit var prevBtn: View
    private lateinit var nextBtn: View
    private lateinit var backSeekBtn: TextView
    private lateinit var fwdSeekBtn: TextView
    private lateinit var playBtn: FrameLayout
    private lateinit var playIcon: StateIconView
    private lateinit var curTimeTv: TextView
    private lateinit var totalTimeTv: TextView
    private lateinit var seekBar: SeekBarView
    private lateinit var liveBtn: TextView
    private lateinit var seekToast: TextView
    private lateinit var menuBox: View
    private val menuItems = ArrayList<TextView>()
    private val menuRows = ArrayList<Triple<TextView, TextView, ToggleView>>()
    private lateinit var nextBox: View
    private lateinit var nextCountTv: TextView
    private lateinit var nextTitleTv: TextView
    private var plIndex = -1
    private var plLen = 0

    private var controlsVisible = false
    private var pendingSeek = 0
    private var scrubT = -1.0
    private var menuOpen = false
    private var menuIndex = 0
    private var actualQuality = ""
    private var countdownLeft = 0
    private var countdownActive = false
    private var centerHandled = false

    private val hideOverlayR = Runnable { hideOverlay() }
    private val hideSeekToastR = Runnable { seekToast.visibility = View.GONE }
    private lateinit var msgView: TextView

    // ---- canal 24h, patrocinador e pular abertura
    private var tv24 = false
    private var tv24Name = "W2TV 24h"
    private var startSec = 0
    private var queueTimes = arrayOf<String>()
    private lateinit var sponsorBox: LinearLayout
    private lateinit var skipIntroBtn: TextView
    private var introEnd = 0
    private var introFor = ""

    // ---- fileira "vídeos desta lista" embaixo do player (aparece um pedaço com os botões; ↓ abre)
    private lateinit var bottomBarV: LinearLayout
    private lateinit var bottomWrap: LinearLayout
    private lateinit var relBox: LinearLayout
    private lateinit var relRow: LinearLayout
    private lateinit var relScroll: android.widget.HorizontalScrollView
    private lateinit var relLabel: TextView
    private var relMode = 0 // 1 = fila, 2 = playlist do programa, 3 = últimos vídeos do canal
    private var relIds = arrayOf<String>()
    private var relTitles = arrayOf<String>()
    private var relKey = ""
    private var relExpanded = false
    private var relSig = ""
    private var relCurPos = 0
    private val relPeek get() = u(112)
    private val hideMsgR = Runnable {
        msgView.animate().alpha(0f).setDuration(250).withEndAction { msgView.visibility = View.GONE }.start()
    }
    private val hideMaskR = Runnable { if (!maskPaused) setMasks(View.GONE) }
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
        fun onQuality(q: String) {
            runOnUiThread {
                actualQuality = q
                if (menuOpen) refreshMenu()
            }
        }

        @JavascriptInterface
        fun onError(code: Int) {
            runOnUiThread { onPlayerError(code) }
        }

        /** Chamado a cada 0,5 s: estado, tempo, duração, se é live, id e título do vídeo atual. */
        @JavascriptInterface
        fun onTick(state: Int, t: Double, dur: Double, live: Int, id: String, title: String, plIdx: Int, plCount: Int) {
            runOnUiThread { onTickUi(state, t, dur, live == 1, id, title, plIdx, plCount) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        s = (Math.min(resources.displayMetrics.heightPixels, resources.displayMetrics.widthPixels) / 941f).coerceAtLeast(0.5f)
        hideSystemUi()

        webView = WebView(this)
        webView.setBackgroundColor(Color.BLACK)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.mediaPlaybackRequiresUserGesture = false
        webView.settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            // o player nunca sai da página dele (links do YouTube não abrem dentro do app)
            override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean =
                request.isForMainFrame
            @Deprecated("Android 6")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = true
        }
        webView.isFocusable = false
        webView.isFocusableInTouchMode = false
        webView.addJavascriptInterface(Bridge(), "W2TV")
        setContentView(buildUi())

        videoId = intent.getStringExtra(EXTRA_VIDEO_ID)?.takeIf { safeId(it) }
        playlistId = intent.getStringExtra(EXTRA_PLAYLIST_ID)
        queueIds = intent.getStringArrayExtra(EXTRA_QUEUE_IDS) ?: emptyArray()
        queueTitles = intent.getStringArrayExtra(EXTRA_QUEUE_TITLES) ?: emptyArray()
        tv24 = intent.getBooleanExtra(EXTRA_TV24, false)
        PlayerWarmup.release() // o player de verdade já vai abrir: libera a memória do pré-aquecido
        startSec = intent.getIntExtra(EXTRA_START_SEC, 0)
        queueTimes = intent.getStringArrayExtra(EXTRA_QUEUE_TIMES) ?: emptyArray()
        tv24Name = DataFeed.cfg().tv24Name
        loadSponsor()
        if (queueIds.isNotEmpty() && queueIds[0] == videoId) {
            queueIndex = 0
            curTitle = queueTitles.getOrNull(0) ?: ""
            titleTv.text = curTitle
        } else {
            queueIds = emptyArray()
        }

        if (Settings.shouldShowPlayerHint()) {
            handler.postDelayed({ toast("OK: pausa e botões  •  ← →: pular  •  CH ∧ ∨: próximo/anterior", 4500) }, 300)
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

    // ---------- interface própria por cima do vídeo (estilo app de streaming)
    private fun btnBg(): StateListDrawable {
        fun box(fill: Int, stroke: Int, w: Int): GradientDrawable = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = u(12).toFloat()
            if (w > 0) setStroke(w, stroke)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), box(yellow, yellow, 0))
            addState(intArrayOf(), box(Color.argb(200, 14, 18, 30), Color.argb(110, 255, 255, 255), Math.max(2, u(2))))
        }
    }

    /** Botão redondo (fundo claro transparente; amarelo com o seletor). */
    private fun roundBtn(size: Int, big: Boolean, onClick: () -> Unit): FrameLayout = FrameLayout(this).apply {
        isFocusable = true
        isClickable = true
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(yellow) })
            addState(intArrayOf(), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(46, 255, 255, 255)) })
        }
        setOnClickListener { onClick(); scheduleHide() }
        setOnFocusChangeListener { v, f ->
            v.animate().scaleX(if (f) 1.1f else 1f).scaleY(if (f) 1.1f else 1f).setDuration(120).start()
            for (k in 0 until childCount) (getChildAt(k) as? SkipIconView)?.color = if (f) Color.BLACK else Color.WHITE
        }
    }

    /** Botão redondo com texto (-30 / +30). */
    private fun roundText(onClick: () -> Unit): TextView = TextView(this).apply {
        setTextColor(Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD
        px(22)
        gravity = Gravity.CENTER
        isFocusable = true
        isClickable = true
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(yellow) })
            addState(intArrayOf(), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(46, 255, 255, 255)) })
        }
        setOnClickListener { onClick(); scheduleHide() }
        setOnFocusChangeListener { v, f ->
            setTextColor(if (f) Color.BLACK else Color.WHITE)
            v.animate().scaleX(if (f) 1.1f else 1f).scaleY(if (f) 1.1f else 1f).setDuration(120).start()
        }
    }

    /** Botão "pílula" (Voltar, Minha Lista, Opções). */
    private fun pillBtn(iconRes: Int?, label: String, onClick: () -> Unit): View {
        val tv = TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(24)
        }
        val ic = iconRes?.let { ImageView(this).apply { setImageResource(it); setColorFilter(Color.WHITE) } }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(24), u(10), u(26), u(10))
            isFocusable = true
            isClickable = true
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { setColor(yellow); cornerRadius = u(30).toFloat() })
                addState(intArrayOf(), GradientDrawable().apply { setColor(Color.argb(46, 255, 255, 255)); cornerRadius = u(30).toFloat() })
            }
            if (ic != null) addView(ic, LinearLayout.LayoutParams(u(26), u(26)).also { it.rightMargin = u(10) })
            addView(tv)
            setOnClickListener { onClick(); scheduleHide() }
            setOnFocusChangeListener { v, f ->
                tv.setTextColor(if (f) Color.BLACK else Color.WHITE)
                ic?.setColorFilter(if (f) Color.BLACK else Color.WHITE)
                v.animate().scaleX(if (f) 1.06f else 1f).scaleY(if (f) 1.06f else 1f).setDuration(120).start()
            }
        }
    }

    private lateinit var listLabelTv: TextView
    private val listLabelBackR = Runnable { swapListLabel("Minha Lista") }

    private fun toggleMyList() {
        if (curId.isEmpty()) { toast("Aguarde o vídeo carregar"); return }
        val added = MyList.toggle(curId, if (curTitle.isNotEmpty()) curTitle else "Vídeo")
        successMorph(added)
    }

    /**
     * Animação "Success Morph": o botão afunda e volta, sai um estouro de raios em volta do ícone,
     * o ✓ (ou o +) se desenha, e o texto troca por "Adicionado!"/"Removido!" por uns segundos.
     * O botão não muda de tamanho (o resto da linha não se mexe).
     */
    private fun successMorph(added: Boolean) {
        val pill = listBox
        // trava a largura atual: o texto novo cabe no mesmo espaço
        if (pill.width > 0) pill.layoutParams = pill.layoutParams.also { it.width = pill.width }
        pill.animate().cancel()
        pill.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).withEndAction {
            pill.animate().scaleX(if (pill.isFocused) 1.06f else 1f).scaleY(if (pill.isFocused) 1.06f else 1f)
                .setDuration(320).setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
        }.start()
        // ícone: some, troca e se desenha de novo crescendo
        listIcon.checked = added
        listIcon.draw = 0f
        listIcon.scaleX = 0.4f; listIcon.scaleY = 0.4f
        listIcon.animate().scaleX(1f).scaleY(1f).setDuration(380)
            .setInterpolator(android.view.animation.OvershootInterpolator(2.5f)).start()
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420; startDelay = 80
            addUpdateListener { listIcon.draw = it.animatedValue as Float }
        }.start()
        burstAt(listIcon)
        swapListLabel(if (added) "Adicionado!" else "Removido!")
        handler.removeCallbacks(listLabelBackR)
        handler.postDelayed(listLabelBackR, 2500)
    }

    /** Troca o texto do botão deslizando: o antigo sobe e some, o novo vem de baixo. */
    private fun swapListLabel(text: String) {
        val tv = listLabelTv
        if (tv.text == text) return
        tv.animate().cancel()
        tv.animate().translationY(-u(16).toFloat()).alpha(0f).setDuration(130).withEndAction {
            tv.text = text
            tv.translationY = u(16).toFloat()
            tv.animate().translationY(0f).alpha(1f).setDuration(200)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }.start()
    }

    /** Raios saindo em volta de um ícone (por cima de tudo, sem mexer no layout). */
    private fun burstAt(anchor: View) {
        val root = listBox.rootView.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0) as? FrameLayout ?: return
        val size = u(130)
        val b = BurstView(this, yellow)
        val r = IntArray(2); root.getLocationInWindow(r)
        val a = IntArray(2); anchor.getLocationInWindow(a)
        root.addView(b, FrameLayout.LayoutParams(size, size))
        b.x = (a[0] - r[0] + anchor.width / 2f - size / 2f)
        b.y = (a[1] - r[1] + anchor.height / 2f - size / 2f)
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { b.t = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(an: android.animation.Animator) { root.removeView(b) }
            })
        }.start()
    }

    private fun btn(label: String, textPx: Int, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        setTextColor(Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD
        px(textPx)
        gravity = Gravity.CENTER
        setPadding(u(22), u(12), u(22), u(12))
        isFocusable = true
        isClickable = true
        background = btnBg()
        setOnClickListener {
            onClick()
            scheduleHide()
        }
        setOnFocusChangeListener { v, f -> (v as TextView).setTextColor(if (f) Color.BLACK else Color.WHITE) }
    }

    private fun buildUi(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(webView, FrameLayout.LayoutParams(MATCH_P, MATCH_P))
        // tampa o ícone de play/pausa que o próprio YouTube desenha no meio do vídeo
        pauseBadge = object : View(this) {
            val bg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(235, 12, 14, 20) }
            val fg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            override fun onDraw(c: android.graphics.Canvas) {
                val w = width.toFloat(); val h = height.toFloat(); val r = Math.min(w, h) / 2f
                c.drawCircle(w / 2f, h / 2f, r, bg)
                val bw = r * 0.16f; val bh = r * 0.62f; val gap = r * 0.14f
                c.drawRoundRect(w / 2f - gap - bw, h / 2f - bh / 2f, w / 2f - gap, h / 2f + bh / 2f, bw / 3f, bw / 3f, fg)
                c.drawRoundRect(w / 2f + gap, h / 2f - bh / 2f, w / 2f + gap + bw, h / 2f + bh / 2f, bw / 3f, bw / 3f, fg)
            }
        }.apply { visibility = View.GONE; isFocusable = false }
        root.addView(pauseBadge, FrameLayout.LayoutParams(u(190), u(190), Gravity.CENTER))

        // capa preta: esconde a tela de carregamento do YouTube (capa + play vermelho)
        // ao trocar de vídeo, até ele começar a tocar de verdade
        videoCover = View(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }
        root.addView(videoCover, FrameLayout.LayoutParams(MATCH_P, MATCH_P))

        // camada invisível por cima do vídeo: o toque nunca chega ao player do YouTube
        // (assim ele não mostra a interface dele); um toque abre/fecha os botões do W2TV
        val touchBlock = View(this).apply {
            isClickable = true
            isFocusable = false
            setOnClickListener { if (controlsVisible) hideControlsNow() else showControls(null) }
        }
        root.addView(touchBlock, FrameLayout.LayoutParams(MATCH_P, MATCH_P))

        // tarja preta por cima do título/botões do YouTube (aparecem nos primeiros segundos e na pausa)
        topMask = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.BLACK, Color.BLACK, Color.argb(0, 0, 0, 0))
            )
            visibility = View.GONE
        }
        root.addView(topMask, FrameLayout.LayoutParams(MATCH_P, u(96), Gravity.TOP))
        // tarja embaixo: esconde "Mais vídeos" e a logo do YouTube (aparecem no começo e na pausa)
        bottomMask = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(Color.BLACK, Color.BLACK, Color.argb(0, 0, 0, 0))
            )
            visibility = View.GONE
        }
        root.addView(bottomMask, FrameLayout.LayoutParams(MATCH_P, u(170), Gravity.BOTTOM))
        // cobre as sugestões de vídeo que o YouTube mostra quando o vídeo termina
        endCover = View(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }
        root.addView(endCover, FrameLayout.LayoutParams(MATCH_P, MATCH_P))

        // ---- topo: só Voltar e o patrocinador (o resto fica embaixo)
        val backBtn = pillBtn(null, "‹  Voltar") { finish() }
        titleTv = TextView(this).apply {
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(32)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        subTv = TextView(this).apply {
            setTextColor(muted)
            px(22)
            maxLines = 1
        }
        legBtn = btn("", 24) { setCaptions(!ccOn) }
        velBtn = btn("", 24) { cycleRate() }

        // botão redondo "+" (Minha Lista), com o nome embaixo
        listIcon = ListIconView(this)

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(56), u(30), u(56), u(60))
            clipChildren = false
            clipToPadding = false
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(190, 0, 0, 0), Color.argb(0, 0, 0, 0))
            )
            addView(backBtn, LinearLayout.LayoutParams(WRAP_P, WRAP_P))
            addView(View(this@PlayerActivity), LinearLayout.LayoutParams(0, 1, 1f))
            sponsorBox = LinearLayout(this@PlayerActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(u(14), u(8), u(10), u(8))
                background = GradientDrawable().apply {
                    setColor(Color.argb(160, 0, 0, 0)); cornerRadius = u(10).toFloat()
                    setStroke(Math.max(1, u(1)), Color.argb(70, 255, 255, 255))
                }
                visibility = View.GONE
            }
            addView(sponsorBox, LinearLayout.LayoutParams(WRAP_P, WRAP_P))
        }

        // ---- laterais: Anterior | Próximo
        prevBtn = roundBtn(u(64), false) { prevAction() }.also { it.addView(SkipIconView(this, false), FrameLayout.LayoutParams(u(26), u(26), Gravity.CENTER)) }
        nextBtn = roundBtn(u(64), false) { nextAction() }.also { it.addView(SkipIconView(this, true), FrameLayout.LayoutParams(u(26), u(26), Gravity.CENTER)) }

        // ---- base: -N s, Play, +N s, tempo, barra, tempo total, ao vivo
        backSeekBtn = roundText { seekKey(-1, 0) }
        fwdSeekBtn = roundText { seekKey(1, 0) }
        playIcon = StateIconView(this)
        playBtn = FrameLayout(this).apply {
            isFocusable = true
            isClickable = true
            background = StateListDrawable().apply {
                // só fica amarelo com o seletor em cima (igual aos outros botões)
                addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(yellow) })
                addState(intArrayOf(), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(46, 255, 255, 255)) })
            }
            playIcon.color = Color.WHITE
            addView(playIcon, FrameLayout.LayoutParams(u(40), u(40), Gravity.CENTER))
            setOnClickListener {
                togglePlay(false)
                scheduleHide()
            }
            setOnFocusChangeListener { v, f ->
                playIcon.color = if (f) Color.BLACK else Color.WHITE
                v.animate().scaleX(if (f) 1.1f else 1f).scaleY(if (f) 1.1f else 1f).setDuration(120).start()
            }
        }
        curTimeTv = TextView(this).apply {
            setTextColor(Color.WHITE)
            px(24)
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
        }
        totalTimeTv = TextView(this).apply {
            setTextColor(Color.WHITE)
            px(24)
            gravity = Gravity.CENTER_VERTICAL
        }
        seekBar = SeekBarView(this, yellow)
        seekBar.setOnFocusChangeListener { _, f -> if (!f) cancelScrub() }
        seekBar.setOnClickListener { commitScrub() }
        // celular/tablet: arrastar a bolinha com o dedo e soltar para ir ao ponto
        seekBar.setOnTouchListener { v, e ->
            if (curDur <= 0 || curLive) return@setOnTouchListener false
            val frac = (e.x / v.width).coerceIn(0f, 1f)
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    handler.removeCallbacks(hideSeekToastR)
                    scrubT = frac * curDur
                    seekToast.text = fmt(scrubT) + " / " + fmt(curDur)
                    seekToast.visibility = View.VISIBLE
                    refreshOverlay()
                    showControls(null)
                }
                android.view.MotionEvent.ACTION_UP -> commitScrub()
                android.view.MotionEvent.ACTION_CANCEL -> cancelScrub()
            }
            true
        }
        liveBtn = btn("● AO VIVO", 22) { goLive() }
        // ---- base (estilo Netflix): título, barra de tempo e uma linha de botões
        val seekRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(curTimeTv, LinearLayout.LayoutParams(u(110), WRAP_P))
            addView(seekBar, LinearLayout.LayoutParams(0, u(40), 1f).also { it.leftMargin = u(14); it.rightMargin = u(14) })
            addView(totalTimeTv, LinearLayout.LayoutParams(u(120), WRAP_P))
            addView(liveBtn, LinearLayout.LayoutParams(WRAP_P, WRAP_P).also { it.leftMargin = u(14) })
        }
        listBox = pillBtn(null, "Minha Lista") { toggleMyList() }.also { pill ->
            listIcon.color = Color.WHITE
            (pill as LinearLayout).addView(listIcon, 0, LinearLayout.LayoutParams(u(26), u(26)).also { it.rightMargin = u(10) })
            listLabelTv = pill.getChildAt(1) as TextView
            listLabelTv.maxLines = 1
            listLabelTv.ellipsize = TextUtils.TruncateAt.END
            pill.setOnFocusChangeListener { _, f -> listIcon.color = if (f) Color.BLACK else Color.WHITE; listLabelTv.setTextColor(if (f) Color.BLACK else Color.WHITE) }
        }
        optBtn = pillBtn(R.drawable.ic_settings, "Opções") { openMenu() }
        fun sep() = View(this).apply { setBackgroundColor(Color.argb(70, 255, 255, 255)) }
        val ctlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
            setPadding(0, u(8), 0, u(8)) // espaço para o botão crescer com o seletor sem cortar
            addView(listBox, LinearLayout.LayoutParams(WRAP_P, u(58)))
            addView(sep(), LinearLayout.LayoutParams(Math.max(1, u(1)), u(38)).also { it.leftMargin = u(22); it.rightMargin = u(22) })
            addView(prevBtn, LinearLayout.LayoutParams(u(64), u(64)))
            addView(backSeekBtn, LinearLayout.LayoutParams(u(64), u(64)).also { it.leftMargin = u(16) })
            addView(playBtn, LinearLayout.LayoutParams(u(86), u(86)).also { it.leftMargin = u(16) })
            addView(fwdSeekBtn, LinearLayout.LayoutParams(u(64), u(64)).also { it.leftMargin = u(16) })
            addView(nextBtn, LinearLayout.LayoutParams(u(64), u(64)).also { it.leftMargin = u(16) })
            addView(sep(), LinearLayout.LayoutParams(Math.max(1, u(1)), u(38)).also { it.leftMargin = u(22); it.rightMargin = u(22) })
            addView(optBtn, LinearLayout.LayoutParams(WRAP_P, u(58)))
        }
        titleTv.px(40)
        titleTv.maxLines = 2
        subTv.px(22)
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(u(64), u(90), u(64), u(30))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(200, 0, 0, 0), Color.argb(240, 0, 0, 0))
            )
            addView(titleTv, LinearLayout.LayoutParams(u(1100), WRAP_P))
            addView(subTv, LinearLayout.LayoutParams(MATCH_P, WRAP_P).also { it.topMargin = u(4) })
            addView(seekRow, LinearLayout.LayoutParams(MATCH_P, WRAP_P).also { it.topMargin = u(16) })
            addView(ctlRow, LinearLayout.LayoutParams(MATCH_P, WRAP_P).also { it.topMargin = u(10) })
        }

        val c = FrameLayout(this)
        c.addView(topBar, FrameLayout.LayoutParams(MATCH_P, WRAP_P, Gravity.TOP))
        bottomBarV = ctlRow
        relLabel = TextView(this).apply {
            setTextColor(Color.argb(235, 255, 255, 255))
            typeface = Typeface.DEFAULT_BOLD
            px(22)
        }
        relRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(u(64), u(10), u(64), u(10))
            clipChildren = false
            clipToPadding = false
        }
        relScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
            clipChildren = false
            clipToPadding = false
            addView(relRow)
        }
        relBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(215, 0, 0, 0))
            setPadding(0, 0, 0, u(30))
            clipChildren = false
            clipToPadding = false
            val ll = LinearLayout.LayoutParams(WRAP_P, WRAP_P)
            ll.leftMargin = u(64)
            addView(relLabel, ll)
            addView(relScroll, LinearLayout.LayoutParams(MATCH_P, WRAP_P))
            visibility = View.GONE
        }
        bottomWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            addView(bottomBar, LinearLayout.LayoutParams(MATCH_P, WRAP_P))
            addView(relBox, LinearLayout.LayoutParams(MATCH_P, WRAP_P))
        }
        c.clipChildren = false
        c.addView(bottomWrap, FrameLayout.LayoutParams(MATCH_P, WRAP_P, Gravity.BOTTOM))
        controls = c
        controls.visibility = View.GONE
        root.addView(controls, FrameLayout.LayoutParams(MATCH_P, MATCH_P))

        // ---- aviso de pulo (+10 s / -30 s)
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

        // ---- avisos (Próximo vídeo, Minha Lista...) com a marca do W2TV
        msgView = TextView(this).apply {
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(26)
            gravity = Gravity.CENTER
            setPadding(u(30), u(14), u(30), u(14))
            background = GradientDrawable().apply {
                setColor(Color.argb(215, 12, 12, 12))
                cornerRadius = u(40).toFloat()
                setStroke(u(3), yellow)
            }
            elevation = u(8).toFloat()
            visibility = View.GONE
        }
        root.addView(msgView, FrameLayout.LayoutParams(WRAP_P, WRAP_P, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = u(48) })

        // ---- "Pular abertura" (aparece durante a vinheta; OK pula)
        skipIntroBtn = TextView(this).apply {
            text = "Pular abertura  »"
            setTextColor(Color.BLACK)
            typeface = Typeface.DEFAULT_BOLD
            px(26)
            setPadding(u(30), u(16), u(30), u(16))
            background = GradientDrawable().apply { setColor(yellow); cornerRadius = u(14).toFloat() }
            elevation = u(10).toFloat()
            isClickable = true
            setOnClickListener { skipIntro() }
            visibility = View.GONE
        }
        root.addView(skipIntroBtn, FrameLayout.LayoutParams(WRAP_P, WRAP_P, Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = u(64); bottomMargin = u(230)
        })

        // ---- menu Opções
        // estilo compacto (igual ao menu "…" do Instagram/YouTube na TV): rótulo à esquerda, valor ou chave à direita
        val menuCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(10), u(10), u(10), u(10))
            background = GradientDrawable().apply {
                setColor(Color.argb(235, 28, 32, 42))
                cornerRadius = u(20).toFloat()
                setStroke(Math.max(1, u(1)), Color.argb(40, 255, 255, 255))
            }
        }
        for (i in 0 until 5) {
            val label = TextView(this).apply { px(22); setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD }
            val value = TextView(this).apply { px(20); setTextColor(Color.argb(200, 255, 255, 255)) }
            val sw = ToggleView(this).apply { onColor = yellow }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(u(18), u(11), u(16), u(11))
                addView(label, LinearLayout.LayoutParams(0, WRAP_P, 1f))
                addView(value, LinearLayout.LayoutParams(WRAP_P, WRAP_P).also { it.leftMargin = u(16) })
                addView(sw, LinearLayout.LayoutParams(u(46), u(26)).also { it.leftMargin = u(16) })
            }
            menuRows.add(Triple(label, value, sw))
            menuItems.add(label)
            menuCol.addView(row, LinearLayout.LayoutParams(u(440), WRAP_P).also { if (i > 0) it.topMargin = u(2) })
        }
        menuBox = menuCol
        menuBox.visibility = View.GONE
        menuBox.elevation = u(12).toFloat()
        root.addView(menuBox, FrameLayout.LayoutParams(WRAP_P, WRAP_P, Gravity.TOP or Gravity.START))

        // ---- contagem para o próximo vídeo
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
                setColor(Color.argb(240, 12, 16, 26))
                cornerRadius = u(16).toFloat()
                setStroke(Math.max(2, u(3)), yellow)
            }
            addView(nextCountTv)
            addView(nextTitleTv)
            addView(nextHint)
        }
        nextBox = nb
        nextBox.visibility = View.GONE
        val nbp = FrameLayout.LayoutParams(u(560), WRAP_P, Gravity.BOTTOM or Gravity.END)
        nbp.rightMargin = u(64)
        nbp.bottomMargin = u(260)
        root.addView(nextBox, nbp)

        // ---- tela de carregamento da marca (some quando o vídeo começa)
        val loading = LoadingRingView(this)
        val sp = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.BLACK)
            addView(loading, LinearLayout.LayoutParams(u(170), u(170)))
            addView(TextView(this@PlayerActivity).apply {
                text = "Carregando…"
                setTextColor(Color.argb(220, 255, 255, 255))
                px(28)
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(WRAP_P, WRAP_P).apply { topMargin = u(6) })
        }
        splash = sp
        root.addView(splash, FrameLayout.LayoutParams(MATCH_P, MATCH_P))

        refreshMenu()
        refreshOverlay()
        return root
    }

    private fun setMasks(v: Int) {
        // sombras desligadas: o player maior que a tela já deixa o título e o "Mais vídeos" do YouTube de fora
        topMask.visibility = View.GONE
        if (::bottomMask.isInitialized) bottomMask.visibility = View.GONE
    }

    /** Mantém a tarja do topo por `ms` milissegundos (título do YouTube some sozinho depois). */
    private fun maskTop(ms: Long) {
        setMasks(View.VISIBLE)
        handler.removeCallbacks(hideMaskR)
        handler.postDelayed(hideMaskR, ms)
    }

    private fun hideSplash() {
        if (splash.visibility != View.VISIBLE) return
        maskTop(4500)
        splash.animate().alpha(0f).setDuration(250).withEndAction { splash.visibility = View.GONE }.start()
    }

    // ---------- barra de controle
    private fun fmt(sec: Double): String {
        val t = Math.max(0, sec.toInt())
        val h = t / 3600
        val m = (t % 3600) / 60
        val ss = t % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, ss) else String.format("%02d:%02d", m, ss)
    }

    private fun behindLive(): Boolean = curLive && curDur > 0 && (curDur - curT) > 20

    /** Mostra os controles; `focusOn` é o botão que recebe o seletor (null = não mexe no foco). */
    private fun showControls(focusOn: View?) {
        controls.animate().cancel()
        controls.alpha = 1f
        controls.visibility = View.VISIBLE
        controlsVisible = true
        refreshOverlay()
        refreshRelated()
        if (focusOn != null) focusOn.requestFocus()
        scheduleHide()
    }

    private fun scheduleHide() {
        handler.removeCallbacks(hideOverlayR)
        handler.postDelayed(hideOverlayR, OVERLAY_HIDE_MS)
    }

    /** Esconde sozinho depois de uns segundos, mas não enquanto está pausado ou com menu aberto. */
    private fun hideOverlay() {
        if ((curState == 2 && scrubT < 0) || menuOpen || countdownActive) return
        cancelScrub()
        controls.animate().alpha(0f).setDuration(250).withEndAction {
            controls.visibility = View.GONE
            controlsVisible = false
            setRelExpanded(false, false)
        }.start()
    }

    // ================= patrocinador e pular abertura =================

    private fun loadSponsor() {
        val c = DataFeed.cfg()
        if (true) return // selo "Oferecimento" retirado do player (a pedido)
        if (!c.sponsorOn || c.sponsorImg.isEmpty()) return
        SponsorImg.load(this, c.sponsorImg) { bmp ->
            if (isFinishing) return@load
            sponsorBox.removeAllViews()
            sponsorBox.addView(TextView(this).apply {
                text = c.sponsorLabel.uppercase()
                setTextColor(Color.argb(220, 255, 255, 255))
                typeface = Typeface.DEFAULT_BOLD
                px(15)
                letterSpacing = 0.12f
            })
            val h = u(30)
            val w = (h * bmp.width / Math.max(1, bmp.height)).coerceAtMost(u(220))
            sponsorBox.addView(ImageView(this).apply {
                setImageBitmap(bmp)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = c.sponsorName
            }, LinearLayout.LayoutParams(w, h).apply { leftMargin = u(12) })
            sponsorBox.visibility = View.VISIBLE
        }
    }

    /** Mostra "Pular abertura" nos primeiros segundos do vídeo (tempo vindo do site, por programa). */
    private fun updateSkipIntro(t: Double, live: Boolean) {
        if (!::skipIntroBtn.isInitialized) return
        if (introFor != curId) {
            introFor = curId
            introEnd = if (live) 0 else DataFeed.cfg().introFor(curTitle)
        }
        val show = !live && introEnd > 0 && t >= 0.5 && t < introEnd - 1
        if (show && skipIntroBtn.visibility != View.VISIBLE) {
            skipIntroBtn.alpha = 0f
            skipIntroBtn.visibility = View.VISIBLE
            skipIntroBtn.animate().alpha(1f).setDuration(200).start()
        } else if (!show && skipIntroBtn.visibility == View.VISIBLE) {
            skipIntroBtn.visibility = View.GONE
        }
    }

    /** Pulou de vídeo na mão: sai da grade do 24h (os horários de "A seguir" deixam de valer). */
    private fun leaveTv24() {
        if (!tv24) return
        tv24 = false
        queueTimes = emptyArray()
        relSig = ""
    }

    private fun skipIntro() {
        if (introEnd <= 0) return
        webView.evaluateJavascript("seekTo($introEnd)", null)
        curT = introEnd.toDouble()
        skipIntroBtn.visibility = View.GONE
    }

    // ================= fileira de vídeos da lista =================

    /** Monta a fileira com os vídeos da mesma lista (fila, programa ou últimos do canal). */
    private fun refreshRelated() {
        if (!::relBox.isInitialized) return
        val pl = playlistId
        val mode = when { hasQueue() -> 1; !pl.isNullOrEmpty() -> 2; else -> 3 }
        if (mode == 1) {
            fillRelated(1, queueIds, queueTitles)
            return
        }
        val key = "$mode|$pl|$curId"
        if (relMode == mode && relKey.startsWith("$mode|$pl|") && relIds.isNotEmpty()) {
            fillRelated(mode, relIds, relTitles)
            return
        }
        Thread {
            val list = try {
                if (mode == 2) DataFeed.playlist(pl!!) else DataFeed.recent(400)
            } catch (e: Exception) { emptyList() }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                relKey = key
                fillRelated(mode, list.map { it.id }.toTypedArray(), list.map { it.title }.toTypedArray())
            }
        }.start()
    }

    private fun fillRelated(mode: Int, ids: Array<String>, titles: Array<String>) {
        val cur = ids.indexOf(curId)
        val sig = "$mode|${playlistId}|$curId|${ids.size}"
        if (sig == relSig && relRow.childCount > 0) return
        relSig = sig
        relMode = mode
        relIds = ids
        relTitles = titles
        relKey = "$mode|${playlistId}|$curId"
        if (ids.size < 2) {
            relBox.visibility = View.GONE
            applyRelPosition(false)
            return
        }
        relLabel.text = when (mode) {
            1 -> if (tv24) "Grade do $tv24Name" else "Vídeos desta lista"
            2 -> "Mais deste programa"
            else -> "Últimos vídeos"
        }
        relRow.removeAllViews()
        // mostra até 60 vídeos, começando um pouco antes do atual
        val from = if (cur < 0) 0 else Math.max(0, cur - 3)
        val to = Math.min(ids.size, from + 60)
        relCurPos = if (cur < 0) 0 else cur - from
        for (i in from until to) {
            val tm = if (tv24 && mode == 1) queueTimes.getOrNull(i) else null
            val ttl = titles.getOrNull(i) ?: ""
            relRow.addView(relCard(i, ids[i], if (tm != null) "$tm • $ttl" else ttl, i == cur))
        }
        relBox.visibility = View.VISIBLE
        relBox.post {
            applyRelPosition(false)
            val cv = relRow.getChildAt(Math.max(0, cur - from))
            if (cv != null) relScroll.scrollTo(Math.max(0, cv.left - u(64)), 0)
        }
    }

    private fun relCard(i: Int, id: String, title: String, current: Boolean): View {
        val w = u(300)
        val h = u(169)
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.rgb(20, 24, 36))
        }
        val frame = FrameLayout(this).apply {
            isDuplicateParentStateEnabled = true
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) {
                    o.setRoundRect(0, 0, v.width, v.height, u(12).toFloat())
                }
            }
            addView(img, FrameLayout.LayoutParams(MATCH_P, MATCH_P))
            foreground = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                    cornerRadius = u(12).toFloat(); setStroke(u(5), yellow)
                })
                addState(intArrayOf(), GradientDrawable().apply {
                    cornerRadius = u(12).toFloat()
                    setStroke(if (current) u(3) else 0, Color.argb(200, 255, 255, 255))
                })
            }
            if (current) addView(TextView(this@PlayerActivity).apply {
                text = "ASSISTINDO"
                setTextColor(Color.BLACK)
                typeface = Typeface.DEFAULT_BOLD
                px(16)
                setPadding(u(10), u(4), u(10), u(4))
                background = GradientDrawable().apply { setColor(yellow); cornerRadius = u(6).toFloat() }
            }, FrameLayout.LayoutParams(WRAP_P, WRAP_P, Gravity.TOP or Gravity.START).apply {
                leftMargin = u(10); topMargin = u(10)
            })
        }
        val t = TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            px(19)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isClickable = true
            addView(frame, LinearLayout.LayoutParams(w, h))
            addView(t, LinearLayout.LayoutParams(w, WRAP_P).apply { topMargin = u(8) })
            setOnFocusChangeListener { v, f ->
                v.animate().scaleX(if (f) 1.06f else 1f).scaleY(if (f) 1.06f else 1f).setDuration(120).start()
                if (f) {
                    setRelExpanded(true, true)
                    scheduleHide()
                } else v.post {
                    if (currentFocus?.parent !== relRow) setRelExpanded(false, true)
                }
            }
            setOnClickListener { relPlay(i) }
        }
        col.pivotY = 0f
        Thumbs.loadUrl("https://i.ytimg.com/vi/$id/mqdefault.jpg", "https://i.ytimg.com/vi/$id/hqdefault.jpg") { img.setImageBitmap(it) }
        val lp = LinearLayout.LayoutParams(w, WRAP_P)
        lp.rightMargin = u(22)
        col.layoutParams = lp
        return col
    }

    /** Toca o vídeo escolhido na fileira. */
    private fun relPlay(i: Int) {
        if (i !in relIds.indices) return
        if (tv24) { tv24 = false; queueTimes = emptyArray() } // escolheu outro vídeo: sai da grade
        if (relMode != 1) {
            // vira a fila do player (Próximo/Anterior e CH passam a seguir esta lista)
            queueIds = relIds
            queueTitles = relTitles
            playlistId = null
        }
        setRelExpanded(false, true)
        playQueue(i)
        relKey = ""
        showControls(playBtn)
    }

    private fun setRelExpanded(on: Boolean, anim: Boolean) {
        if (!::relBox.isInitialized) return
        if (relExpanded == on) return
        relExpanded = on
        applyRelPosition(anim)
    }

    /** Fechada: só um pedaço da fileira aparece embaixo. Aberta: sobe tudo. */
    private fun applyRelPosition(anim: Boolean) {
        val vis = relBox.visibility == View.VISIBLE
        val relH = if (vis) relBox.height else 0
        val off = if (!vis || relH == 0) relH.toFloat() else if (relExpanded) 0f else (relH - relPeek).coerceAtLeast(0).toFloat()
        if (anim) {
            bottomWrap.animate().translationY(off).setDuration(200).start()
        } else {
            bottomWrap.animate().cancel()
            bottomWrap.translationY = off
        }
    }

    private fun hideControlsNow() {
        if (::relBox.isInitialized) setRelExpanded(false, false)
        cancelScrub()
        handler.removeCallbacks(hideOverlayR)
        controls.animate().cancel()
        controls.visibility = View.GONE
        controlsVisible = false
    }

    private fun controlsHasFocus(): Boolean {
        val f = currentFocus
        return controlsVisible && f != null && f !== webView
    }

    private fun showOverlay() = showControls(null)

    private fun refreshOverlay() {
        titleTv.text = if (curTitle.isNotEmpty()) curTitle else "W2TV"
        subTv.text = when {
            tv24 && hasQueue() -> "● $tv24Name  •  A seguir: " + (queueTitles.getOrNull(queueIndex + 1) ?: "") +
                (queueTimes.getOrNull(queueIndex + 1)?.let { " às $it" } ?: "")
            isPlaylist() && plLen > 0 && plIndex >= 0 -> "Vídeo " + (plIndex + 1) + " de " + plLen
            hasQueue() -> "Vídeo " + (queueIndex + 1) + " de " + queueIds.size
            curLive -> "Ao vivo"
            else -> "W2TV"
        }
        listIcon.checked = curId.isNotEmpty() && MyList.has(curId)
        legBtn.text = "CC  Legenda: " + (if (ccOn) "ligada" else "desligada")
        velBtn.text = "Velocidade: " + rateLabel()
        backSeekBtn.text = "-" + Settings.seekStep
        fwdSeekBtn.text = "+" + Settings.seekStep
        playIcon.showPlay = curState == 2
        val queueMode = (isPlaylist() || hasQueue()) && !curLive
        prevBtn.visibility = if (queueMode) View.VISIBLE else View.GONE
        nextBtn.visibility = if (queueMode) View.VISIBLE else View.GONE
        val maxT = if (curDur > 0) curDur else Double.MAX_VALUE
        val t = (if (scrubT >= 0) scrubT else curT + pendingSeek).coerceIn(0.0, maxT)
        if (curLive) {
            seekBar.frac = if (curDur > 0) (t / curDur).toFloat() else 1f
            curTimeTv.text = ""
            totalTimeTv.text = if (behindLive()) "-" + fmt(curDur - t) else ""
            liveBtn.visibility = View.VISIBLE
            liveBtn.text = if (behindLive()) "● VOLTAR AO VIVO" else "● AO VIVO"
        } else {
            seekBar.frac = if (curDur > 0) (t / curDur).toFloat() else 0f
            curTimeTv.text = fmt(t)
            totalTimeTv.text = fmt(curDur)
            liveBtn.visibility = View.GONE
        }
    }

    private fun onTickUi(state: Int, t: Double, dur: Double, live: Boolean, id: String, title: String, plIdx: Int, plCount: Int) {
        if (isFinishing) return
        if (state == 1) skipCount = 0 // tocou: zera o contador de vídeos pulados
        if (state == 2 && !maskPaused) {
            maskPaused = true
            handler.removeCallbacks(hideMaskR)
            setMasks(View.VISIBLE)
        } else if (state != 2 && maskPaused) {
            maskPaused = false
            maskTop(2500)
        }
        // pausado: mostra o nosso ícone por cima do play do YouTube; ao voltar a tocar, some aos poucos
        if (state == 2 && splash.visibility != View.VISIBLE) {
            if (pauseBadge.visibility != View.VISIBLE) { pauseBadge.animate().cancel(); pauseBadge.alpha = 1f; pauseBadge.visibility = View.VISIBLE }
        } else if (pauseBadge.visibility == View.VISIBLE && pauseBadge.alpha == 1f) {
            pauseBadge.animate().alpha(0f).setStartDelay(900).setDuration(250).withEndAction { pauseBadge.visibility = View.GONE }.start()
        }
        if (state == 0) endCover.visibility = View.VISIBLE else if (state == 1) endCover.visibility = View.GONE
        curState = state
        curT = t
        curDur = dur
        curLive = live
        plIndex = plIdx
        plLen = plCount
        if (id.isNotEmpty()) curId = id
        if (title.isNotEmpty()) curTitle = title
        updateSkipIntro(t, live)
        // só tira a tela de carregamento quando o vídeo TOCA (pausado no começo = tela do YouTube com o play vermelho)
        if (state == 1) {
            hideSplash()
            if (videoCover.visibility == View.VISIBLE) videoCover.animate().alpha(0f).setDuration(200).withEndAction { videoCover.visibility = View.GONE }.start()
        } else if (state == 2 && splash.visibility == View.VISIBLE) {
            webView.evaluateJavascript("playV()", null) // autoplay travou: dá o play por baixo da capa
        } else if ((state == -1 || state == 5 || (state == 3 && t < 1.0)) && splash.visibility != View.VISIBLE && !curLive) {
            if (videoCover.visibility != View.VISIBLE) {
                videoCover.animate().cancel(); videoCover.alpha = 1f; videoCover.visibility = View.VISIBLE
                handler.postDelayed({ videoCover.visibility = View.GONE }, 10_000L) // segurança: nunca fica preso
            }
        }

        // guarda o ponto do vídeo (continuar de onde parou), no máx. a cada 5 s
        val now = System.currentTimeMillis()
        if ((state == 1 || state == 2) && now - lastSave >= 5000) {
            lastSave = now
            // salva o ponto também no canal 24h: ao abrir o episódio depois, ele continua de onde parou
            if (Settings.resume && !live && curId.isNotEmpty() && dur > 0.0) {
                if (t > dur - 20.0) {
                    Settings.clearResume(curId)
                } else if (t >= 10.0) {
                    Settings.saveResume(curId, t.toInt())
                    Settings.saveWatch(curId, if (curTitle.isNotEmpty()) curTitle else "Vídeo", t.toInt(), dur.toInt())
                }
            }
        }

        if (state == 1) endedHandled = false
        if (state == 0 && !endedHandled) {
            endedHandled = true
            onEnded()
        }
        if (controlsVisible) refreshOverlay()
    }

    /** Aviso próprio do W2TV (sem o ícone do Android que o aviso do sistema mostra). */
    private fun toast(msg: String, ms: Long = 2000) {
        if (!::msgView.isInitialized) return
        msgView.text = msg
        msgView.animate().cancel()
        if (msgView.visibility != View.VISIBLE) {
            msgView.alpha = 0f
            msgView.visibility = View.VISIBLE
        }
        msgView.animate().alpha(1f).setDuration(150).start()
        handler.removeCallbacks(hideMsgR)
        handler.postDelayed(hideMsgR, ms)
    }

    /**
     * CH ∧ (dir = 1): próximo vídeo; CH ∨ (dir = -1): anterior.
     * Se o vídeo foi aberto sozinho (sem fila), usa a lista do canal: próximo = o mais antigo seguinte.
     */
    private fun channelStep(dir: Int) {
        leaveTv24()
        if (isPlaylist()) {
            if (dir > 0) nextAction() else prevAction()
            chShow(dir)
            return
        }
        if (hasQueue()) {
            val n = queueIndex + dir
            if (n in queueIds.indices) {
                playQueue(n)
                chShow(dir)
            } else chShow(dir)
            return
        }
        val id = curId
        Thread {
            val list = try { DataFeed.recent(400) } catch (e: Exception) { emptyList() }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                val i = list.indexOfFirst { it.id == id }
                val n = if (i < 0) (if (dir > 0) 0 else -1) else i + dir
                if (list.isEmpty() || n !in list.indices) {
                    chShow(dir)
                    return@runOnUiThread
                }
                // vira uma fila com todos os vídeos do canal, para os próximos CH também funcionarem
                queueIds = list.map { it.id }.toTypedArray()
                queueTitles = list.map { it.title }.toTypedArray()
                queueIndex = if (i < 0) 0 else i
                playQueue(n)
                chShow(dir)
            }
        }.start()
    }

    /** Depois do CH: mostra a barra do player com o seletor em Próximo/Anterior (sem aviso extra). */
    private fun chShow(dir: Int) {
        handler.postDelayed({
            if (!isFinishing) showControls(if (dir > 0) nextBtn else prevBtn)
        }, 150)
    }

    // ---------- fila e próximo vídeo automático
    private fun hasQueue(): Boolean = queueIds.isNotEmpty()

    private fun nextAction() {
        leaveTv24()
        when {
            isPlaylist() -> {
                webView.evaluateJavascript("nextV()", null)
                showOverlay()
            }
            hasQueue() && queueIndex + 1 < queueIds.size -> playQueue(queueIndex + 1)
            else -> showOverlay()
        }
    }

    private fun prevAction() {
        leaveTv24()
        when {
            isPlaylist() -> {
                webView.evaluateJavascript("prevV()", null)
                showOverlay()
            }
            hasQueue() && queueIndex > 0 -> playQueue(queueIndex - 1)
            else -> showOverlay()
        }
    }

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
        val start = if (Settings.resume && !tv24) Settings.getResume(id) else 0
        if (!safeId(id)) return
        webView.evaluateJavascript("loadId('$id', $start)", null)
        endCover.visibility = View.GONE
        maskTop(5000)
        showOverlay()
    }

    private fun onEnded() {
        if (isPlaylist()) return
        // canal 24h: emenda o próximo da grade na hora, como uma TV
        if (tv24 && hasQueue() && queueIndex + 1 < queueIds.size) { playQueue(queueIndex + 1); return } // a playlist do YouTube já passa para o próximo sozinha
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
    private fun togglePlay(focusPlay: Boolean) {
        webView.evaluateJavascript("toggle()", null)
        curState = if (curState == 1 || curState == 3) 2 else 1
        showControls(if (focusPlay) playBtn else null)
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

    /** Move a bolinha da barra (← →). Segurando a seta, anda mais rápido. */
    private fun scrubMove(dir: Int, repeat: Int) {
        if (curDur <= 0) return
        if (repeat > 0 && repeat % 2 != 0) return
        if (scrubT < 0) scrubT = curT
        val mult = when {
            repeat >= 24 -> 12
            repeat >= 12 -> 6
            repeat >= 4 -> 3
            else -> 1
        }
        val base = Math.max(Settings.seekStep.toDouble(), curDur / 150.0)
        scrubT = (scrubT + dir * base * mult).coerceIn(0.0, curDur)
        seekToast.text = fmt(scrubT) + " / " + fmt(curDur)
        seekToast.visibility = View.VISIBLE
        handler.removeCallbacks(hideSeekToastR)
        scheduleHide()
        refreshOverlay()
    }

    /** OK na barra: vai para o ponto escolhido. */
    private fun commitScrub() {
        val t = scrubT
        if (t < 0) return
        scrubT = -1.0
        webView.evaluateJavascript("seekTo($t)", null)
        curT = t
        pendingSeek = 0
        handler.postDelayed(hideSeekToastR, 500)
        refreshOverlay()
        scheduleHide()
    }

    private fun cancelScrub() {
        if (scrubT < 0) return
        scrubT = -1.0
        seekToast.visibility = View.GONE
        if (controlsVisible) refreshOverlay()
    }

    private fun goLive() {
        webView.evaluateJavascript("goLive()", null)
        curT = curDur
        showOverlay()
    }

    private fun setCaptions(on: Boolean) {
        ccOn = on
        webView.evaluateJavascript("setCC($ccOn)", null)
        refreshOverlay()
    }

    private fun toggleCaptions() {
        setCaptions(!ccOn)
        toast(if (ccOn) "Legendas ligadas" else "Legendas desligadas")
    }

    private fun cycleRate() {
        rateIndex = (rateIndex + 1) % RATES.size
        webView.evaluateJavascript("setRate(${RATES[rateIndex]})", null)
        refreshOverlay()
    }

    private fun rateLabel(): String {
        val r = RATES[rateIndex]
        return if (r == 1.0) "normal" else String.format("%sx", r.toString().removeSuffix(".0"))
    }

    // ---------- menu
    private fun menuLabel(i: Int): String = when (i) {
        0 -> "Legenda:  " + (if (ccOn) "ligada" else "desligada")
        1 -> "Velocidade:  " + rateLabel()
        2 -> "Pulo das setas:  " + Settings.seekStep + " s"
        3 -> "Próximo vídeo automático:  " + (if (Settings.autoNext) "ligado" else "desligado")
        4 -> {
            val qi = Math.max(0, QUALITIES.indexOf(Settings.quality))
            var l = "Qualidade:  " + QUALITY_NAMES[qi]
            val real = qualityName(actualQuality)
            if (real.isNotEmpty() && (qi == 0 || real != QUALITY_NAMES[qi])) l += "  (agora: " + real + ")"
            l
        }
        else -> "Fechar"
    }

    private fun qualityName(q: String): String = when (q) {
        "highres", "hd2880", "hd2160", "hd1440" -> "4K/2K"
        "hd1080" -> "1080p"
        "hd720" -> "720p"
        "large" -> "480p"
        "medium" -> "360p"
        "small" -> "240p"
        "tiny" -> "144p"
        else -> ""
    }

    private fun refreshMenu() {
        for ((i, r) in menuRows.withIndex()) {
            val (label, value, sw) = r
            val sel = i == menuIndex
            when (i) {
                0 -> { label.text = "Legenda"; value.visibility = View.GONE; sw.visibility = View.VISIBLE; sw.on = ccOn }
                1 -> { label.text = "Velocidade"; value.text = rateLabel().replaceFirstChar { it.uppercase() } + "  ›" }
                2 -> { label.text = "Pulo das setas"; value.text = "" + Settings.seekStep + " s  ›" }
                3 -> { label.text = "Próximo automático"; value.visibility = View.GONE; sw.visibility = View.VISIBLE; sw.on = Settings.autoNext }
                else -> {
                    val qi = Math.max(0, QUALITIES.indexOf(Settings.quality))
                    label.text = "Qualidade"; value.text = QUALITY_NAMES[qi] + "  ›"
                }
            }
            if (i == 1 || i == 2 || i == 4) { value.visibility = View.VISIBLE; sw.visibility = View.GONE }
            (label.parent as View).background = GradientDrawable().apply {
                setColor(if (sel) Color.argb(46, 255, 255, 255) else Color.TRANSPARENT)
                cornerRadius = u(12).toFloat()
            }
        }
    }

    /** Abre as Opções "saindo" do botão Opções (cresce a partir dele, logo acima). */
    private fun openMenu() {
        if (menuOpen) return
        menuOpen = true
        menuIndex = 0
        refreshMenu()
        handler.removeCallbacks(hideOverlayR)
        showControls(null)
        menuBox.alpha = 0f
        menuBox.visibility = View.VISIBLE
        menuBox.post {
            val root = menuBox.parent as View
            val r = IntArray(2); root.getLocationInWindow(r)
            val o = IntArray(2); optBtn.getLocationInWindow(o)
            val w = menuBox.width; val h = menuBox.height
            val anchored = optBtn.isShown && optBtn.width > 0
            if (anchored) {
                val right = o[0] - r[0] + optBtn.width
                menuBox.x = (right - w).toFloat().coerceAtLeast(u(20).toFloat())
                menuBox.y = (o[1] - r[1] - h - u(14)).toFloat().coerceAtLeast(u(20).toFloat())
                menuBox.pivotX = (right - optBtn.width / 2f - menuBox.x)
                menuBox.pivotY = h.toFloat() + u(14) + optBtn.height / 2f
            } else {
                menuBox.x = ((root.width - w) / 2).toFloat(); menuBox.y = ((root.height - h) / 2).toFloat()
                menuBox.pivotX = w / 2f; menuBox.pivotY = h / 2f
            }
            // nasce pequenininho em cima do botão e cresce até o tamanho do menu
            menuBox.scaleX = 0.12f; menuBox.scaleY = 0.12f
            menuBox.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240)
                .setInterpolator(android.view.animation.OvershootInterpolator(0.8f)).start()
        }
    }

    private fun closeMenu() {
        menuOpen = false
        menuBox.animate().cancel()
        menuBox.animate().alpha(0f).scaleX(0.12f).scaleY(0.12f).setDuration(160)
            .setInterpolator(android.view.animation.AccelerateInterpolator())
            .withEndAction { menuBox.visibility = View.GONE }.start()
        showOverlay()
        if (::optBtn.isInitialized && optBtn.isShown) optBtn.requestFocus()
    }

    private fun activateMenu() {
        when (menuIndex) {
            0 -> setCaptions(!ccOn)
            1 -> cycleRate()
            2 -> {
                val i = SEEK_STEPS.indexOf(Settings.seekStep)
                Settings.seekStep = SEEK_STEPS[(i + 1) % SEEK_STEPS.size]
            }
            3 -> Settings.autoNext = !Settings.autoNext
            4 -> {
                val i = Math.max(0, QUALITIES.indexOf(Settings.quality))
                Settings.quality = QUALITIES[(i + 1) % QUALITIES.size]
                webView.evaluateJavascript("setQuality('" + Settings.quality + "')", null)
            }
            else -> {
                closeMenu()
                return
            }
        }
        refreshMenu()
        refreshOverlay()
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
        if (startSec > 0 && !videoId.isNullOrEmpty()) return startSec.also { startSec = 0 }
        if (tv24) return 0
        if (!Settings.resume || !playlistId.isNullOrEmpty() || videoId.isNullOrEmpty()) return 0
        return Settings.getResume(videoId)
    }

    private fun loadPlayer() {
        val wasTv24Start = startSec > 0
        // lido uma vez só (no canal 24h o ponto da grade é usado uma única vez)
        val r = resumeFor(videoId, playlistId)
        if (r > 0 && !wasTv24Start) {
            toast(String.format("Continuando de %d:%02d", r / 60, r % 60))
        }
        val origin = "https://" + packageName
        webView.loadDataWithBaseURL(origin, buildHtml(videoId, playlistId, origin, r), "text/html", "UTF-8", null)
    }

    private fun isPlaylist(): Boolean = !playlistId.isNullOrEmpty()

    /** IDs de vídeo/playlist do YouTube: só letras, números, - e _ (evita código estranho no player). */
    private fun safeId(s: String?): Boolean = s != null && Regex("^[A-Za-z0-9_-]{1,64}$").matches(s)

    private fun buildHtml(videoId0: String?, playlistId0: String?, origin: String, resume: Int): String {
        val videoId = videoId0?.takeIf { safeId(it) }
        val playlistId = playlistId0?.takeIf { safeId(it) }
        val cc = if (Settings.captions) "&cc_load_policy=1&cc_lang_pref=pt&hl=pt" else ""
        val params = "autoplay=1&playsinline=1&rel=0&enablejsapi=1&fs=0&modestbranding=1&iv_load_policy=3&controls=0&disablekb=1&origin=$origin$cc"
        val src = when {
            !playlistId.isNullOrEmpty() -> "https://www.youtube.com/embed/videoseries?list=$playlistId&$params"
            videoId.isNullOrEmpty() -> "https://www.youtube.com/embed/live_stream?channel=${Config.CHANNEL_ID}&$params"
            else -> "https://www.youtube.com/embed/$videoId?$params" + (if (resume > 0) "&start=$resume" else "")
        }
        return """
            <!DOCTYPE html><html><head>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <link rel="preconnect" href="https://www.youtube.com">
            <link rel="preconnect" href="https://i.ytimg.com">
            <link rel="preconnect" href="https://www.google.com">
            <link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
            <style>
              html,body{margin:0;height:100%;background:#000;overflow:hidden}
              iframe{position:absolute;top:-16vh;left:0;width:100%;height:132vh;border:0}
            </style></head><body>
            <iframe id="yt" src="$src" referrerpolicy="strict-origin"
              allow="autoplay; encrypted-media; picture-in-picture" allowfullscreen></iframe>
            <script async src="https://www.youtube.com/iframe_api"></script>
            <script>
              var player;
              var curRate = 1;
              var ccWanted = ${Settings.captions};
              var qWanted = '${Settings.quality}';
              var qApplied = '';
              function applyQ(force){
                if (qWanted === 'auto' && !force) return;
                var vid = '';
                try { vid = player.getVideoData().video_id || ''; } catch(e) {}
                if (!force && vid === qApplied) return;
                qApplied = vid;
                try {
                  if (qWanted === 'auto') {
                    try { player.setPlaybackQualityRange('auto', 'auto'); } catch(e) {}
                    player.setPlaybackQuality('default');
                  } else {
                    try { player.setPlaybackQualityRange(qWanted, qWanted); } catch(e) {}
                    player.setPlaybackQuality(qWanted);
                  }
                } catch(e) {}
                setTimeout(function(){ try { W2TV.onQuality(player.getPlaybackQuality() || ''); } catch(e) {} }, 2500);
              }
              function setQuality(q){ qWanted = q; applyQ(true); }
              function applyCC(){
                try {
                  if (ccWanted) {
                    player.loadModule('captions');
                    try { player.setOption('captions', 'track', {languageCode: 'pt'}); } catch(e) {}
                  } else { player.unloadModule('captions'); }
                } catch(e) {}
              }
              function onYouTubeIframeAPIReady(){
                player = new YT.Player('yt', { events: {
                  onReady: function(){ W2TV.onReady(); applyCC(); },
                  onStateChange: function(e){ if (e.data === 1 || e.data === 3) { applyCC(); }
                    if (e.data === 1) { applyQ(); } },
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
              function seekTo(t){ try { player.seekTo(t, true); } catch(e) {} }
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
              function setCC(on){ ccWanted = on; applyCC(); }
              setInterval(function(){
                try {
                  var d = player.getVideoData();
                  var pi = -1, pn = 0;
                  try { pi = player.getPlaylistIndex(); pn = (player.getPlaylist() || []).length; } catch(e) {}
                  W2TV.onTick(player.getPlayerState(), player.getCurrentTime(), player.getDuration(),
                              d.isLive ? 1 : 0, d.video_id || '', d.title || '', pi, pn);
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
    /** Id do vídeo que está (ou deveria estar) tocando: o do player, senão o pedido na abertura. */
    private fun knownId(): String = if (curId.isNotEmpty()) curId else (videoId ?: "")

    /**
     * Erro do YouTube. 101/150 = o dono do vídeo não deixa tocar fora do YouTube;
     * 100 = vídeo removido/privado. Numa playlist ou fila, pula para o próximo
     * (até 3 seguidos) em vez de sair do app; senão, abre no app do YouTube.
     */
    private fun onPlayerError(code: Int) {
        val id = knownId()
        val why = when (code) {
            100 -> "vídeo removido ou privado"
            101, 150 -> "o dono não permite tocar fora do YouTube"
            2 -> "endereço do vídeo inválido"
            5 -> "erro do player"
            else -> "erro desconhecido"
        }
        ErrorLog.log("Player", "Erro $code ($why) no vídeo " + (if (id.isEmpty()) "da playlist" else id))
        val canSkip = skipCount < 3 && (
            (isPlaylist() && plLen > 1) || (hasQueue() && queueIndex + 1 < queueIds.size))
        if (canSkip) {
            skipCount++
            toast("Este vídeo não pode tocar aqui. Indo para o próximo...")
            if (isPlaylist()) webView.evaluateJavascript("nextV()", null) else playQueue(queueIndex + 1)
            return
        }
        fallbackToYouTube()
    }

    private fun fallbackToYouTube() {
        if (fallbackDone || isFinishing) return
        fallbackDone = true
        handler.removeCallbacks(readyTimeout)

        val id = knownId()
        val pl = playlistId
        ErrorLog.log("Player", "Abriu no app do YouTube (" + (if (id.isNotEmpty()) "vídeo $id" else if (!pl.isNullOrEmpty()) "playlist $pl" else "live do canal") + ")")
        val links = when {
            // endereço normal primeiro: o app do YouTube para TV fecha com o "vnd.youtube:" em alguns aparelhos
            id.isNotEmpty() -> listOf("https://www.youtube.com/watch?v=$id", "vnd.youtube:$id")
            !pl.isNullOrEmpty() -> listOf("https://www.youtube.com/playlist?list=$pl")
            else -> listOf("https://www.youtube.com/channel/${Config.CHANNEL_ID}/live")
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
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show() // a tela fecha logo em seguida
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

        // Atalhos do controle da TV: CH ∧/∨ = próximo/anterior, ≡ = Opções, busca = Buscar
        when (code) {
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> {
                if (first && !curLive) channelStep(1)
                return true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> {
                if (first && !curLive) channelStep(-1)
                return true
            }
            KeyEvent.KEYCODE_MENU -> {
                if (first) openMenu()
                return true
            }
            KeyEvent.KEYCODE_SEARCH -> {
                if (first) startActivity(Intent(this, SearchActivity::class.java))
                return true
            }
        }

        // Com o seletor nos botões da tela: as setas andam entre os botões e o OK aperta o botão.
        if (controlsHasFocus() && currentFocus === seekBar) {
            when (code) {
                KeyEvent.KEYCODE_BACK -> {
                    if (first) {
                        if (scrubT >= 0) cancelScrub() else hideControlsNow()
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (down) {
                        if (scrubT <= 0.0 && curT <= 0.5 && first) fwdSeekBtn.requestFocus() else scrubMove(-1, event.repeatCount)
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (down) {
                        val atEnd = curDur > 0 && (if (scrubT >= 0) scrubT else curT) >= curDur - 0.5
                        if (atEnd && first && liveBtn.visibility == View.VISIBLE) liveBtn.requestFocus()
                        else scrubMove(1, event.repeatCount)
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (first) {
                        if (scrubT >= 0) commitScrub() else togglePlay(false)
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (down) {
                        cancelScrub()
                        scheduleHide()
                    }
                    return super.dispatchKeyEvent(event)
                }
            }
        }

        // "Pular abertura" na tela e botões escondidos: OK pula a abertura
        if (::skipIntroBtn.isInitialized && skipIntroBtn.visibility == View.VISIBLE && !controlsVisible &&
            (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)) {
            if (!down) skipIntro()
            return true
        }

        // ↓ nos botões de baixo abre a fileira de vídeos; ↑ (ou Voltar) dentro dela volta ao Play
        if (controlsHasFocus() && ::relBox.isInitialized && relBox.visibility == View.VISIBLE) {
            val fcs = currentFocus
            val inRel = fcs?.parent === relRow
            if (!inRel && code == KeyEvent.KEYCODE_DPAD_DOWN && fcs?.parent === bottomBarV) {
                if (down) {
                    relRow.getChildAt(relCurPos.coerceIn(0, Math.max(0, relRow.childCount - 1)))?.requestFocus()
                    scheduleHide()
                }
                return true
            }
            if (inRel && (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_BACK)) {
                if (down && event.repeatCount == 0) {
                    setRelExpanded(false, true)
                    playBtn.requestFocus()
                    scheduleHide()
                }
                return true
            }
            if (inRel && code == KeyEvent.KEYCODE_DPAD_DOWN) return true
        }

        if (controlsHasFocus()) {
            when (code) {
                KeyEvent.KEYCODE_BACK -> {
                    if (first) hideControlsNow()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER -> {
                    if (down) scheduleHide()
                    return super.dispatchKeyEvent(event)
                }
            }
        }

        when (code) {
            // OK sem botão selecionado: toque rápido pausa/retoma e mostra os botões; segurar abre o menu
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
                    if (!centerHandled) togglePlay(true)
                    centerHandled = false
                }
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (first) togglePlay(false)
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
                if (first) {
                    setCaptions(!ccOn)
                    toast(if (ccOn) "Legendas ligadas" else "Legendas desligadas")
                }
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
            // cima mostra os botões do topo (Legenda, Velocidade, Opções); baixo mostra o Play
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (first) showControls(playBtn)
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (first) showControls(playBtn)
                return true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                if (first) nextAction()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                if (first) prevAction()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private var pausedByApp = false

    override fun onPause() {
        // ao sair do app (botão Home, outro app), pausa o vídeo: o som não continua tocando escondido
        pausedByApp = curState == 1 || curState == 3
        if (pausedByApp) webView.evaluateJavascript("pauseV()", null)
        if (Settings.resume && !curLive && curId.isNotEmpty() && curDur > 0.0) {
            // mesma regra do salvamento normal: perto do fim conta como visto (não volta para o final)
            if (curT > curDur - 20.0) Settings.clearResume(curId)
            else if (curT >= 10.0) Settings.saveResume(curId, curT.toInt())
        }
        super.onPause()
        webView.onPause()
        // "Continuar assistindo" da tela inicial da TV
        if (!curLive && curId.isNotEmpty()) {
            val id = curId; val title = curTitle; val t = curT; val d = curDur
            val app = applicationContext
            Thread { TvHome.updateWatchNext(app, id, title, t, d) }.start()
        }
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        if (pausedByApp) { pausedByApp = false; webView.evaluateJavascript("playV()", null) }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        webView.loadUrl("about:blank")
        webView.destroy()
        super.onDestroy()
    }
}
