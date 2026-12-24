package br.com.w2tv.app

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.os.Build
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

// Altura (em pixels) do layout de referência. Todas as medidas abaixo foram tiradas
// dele e escalam com a altura da tela, então a tela fica igual em TV 720p, 1080p, 4K.
private const val REF_H = 941f

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val yellow = Color.rgb(255, 201, 40)
    private val bg = Color.rgb(8, 11, 18)
    private val muted = Color.rgb(176, 186, 202)
    private var s = 1f

    private lateinit var liveButton: View
    private lateinit var tagline: TextView
    private lateinit var liveBadge: TextView
    private lateinit var liveRowCards: LinearLayout
    private lateinit var liveImg: ImageView
    private lateinit var liveTitle: TextView
    private var liveVideoId: String? = null
    private var prewarmed = false
    private lateinit var continueWrap: View
    private lateinit var continueRow: LinearLayout
    private var continueClicked = false
    private lateinit var myListWrap: View
    private lateinit var myListRow: LinearLayout
    private var shownLiveThumb: String? = null
    private var upcomingKey = ""
    private val upcomingViews = ArrayList<View>()
    private lateinit var videosRow: LinearLayout
    private var recentAll: List<Video> = emptyList()
    private var recentShown = 0
    private var recentMoreCard: View? = null
    private lateinit var topRow: LinearLayout
    private var topLoaded = false
    private var topAll: List<Video> = emptyList()
    private var loadingTop = false

    private var autoOpened = false
    private var lastLive: Boolean? = null
    private lateinit var alertBanner: View
    private lateinit var alertWatch: View
    private val hideAlert = Runnable { hideLiveAlert() }
    private var loadingVideos = false
    private var videosLoaded = false
    private var running = false

    private val liveCheck = object : Runnable {
        override fun run() {
            checkLive()
            handler.postDelayed(this, Settings.liveCheckMs)
        }
    }

    private fun u(v: Int): Int = Math.round(v * s)

    private fun TextView.px(v: Int) {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u(v).toFloat())
    }

    private fun lp(w: Int, h: Int) = LinearLayout.LayoutParams(w, h)

    private fun cardLp(w: Int, h: Int): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(w, h)
        p.rightMargin = u(16)
        return p
    }

    /** Celular/tablet em pé: fileiras com o título em cima e capa no tamanho da largura. */
    private var portrait = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        s = (Math.min(resources.displayMetrics.heightPixels, resources.displayMetrics.widthPixels) / REF_H).coerceAtLeast(0.5f)
        portrait = resources.displayMetrics.heightPixels > resources.displayMetrics.widthPixels
        hideSystemUi()
        setContentView(buildUi())
        liveButton.requestFocus()
        loadVideos()
        askNotificationPermission()
        LiveAlert.schedule(this)
        prewarmPlayer()
        checkForUpdate()
    }

    /** Uma vez por abertura: se há versão nova publicada, avisa com um aviso rápido. */
    private fun checkForUpdate() {
        if (Updater.checkedOnce) return
        Updater.checkedOnce = true
        Thread {
            try {
                val r = Updater.check()
                if (r != null && r.code > Updater.currentCode(this)) {
                    runOnUiThread {
                        if (!isFinishing) {
                            Toast.makeText(this, "Nova versão " + r.name + " disponível: Configurações > Atualização do app", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            } catch (e: Exception) {
                // sem internet agora; tenta na próxima abertura
            }
        }.start()
    }

    /**
     * Aquece o player enquanto você olha a capa: sobe o motor do WebView e baixa/guarda em cache
     * os scripts do YouTube, para o vídeo abrir mais rápido depois. Roda uma vez por abertura do app.
     */
    private fun prewarmPlayer() {
        if (prewarmed) return
        prewarmed = true
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        h.postDelayed({
            try {
                val w = android.webkit.WebView(applicationContext)
                w.settings.javaScriptEnabled = true
                w.settings.domStorageEnabled = true
                val html = "<html><head>" +
                    "<link rel=\"preconnect\" href=\"https://www.youtube.com\">" +
                    "<link rel=\"preconnect\" href=\"https://s.ytimg.com\">" +
                    "<link rel=\"preconnect\" href=\"https://i.ytimg.com\">" +
                    "<link rel=\"preconnect\" href=\"https://www.google.com\">" +
                    "<script src=\"https://www.youtube.com/iframe_api\"></script>" +
                    "</head><body style=\"background:#000\"></body></html>"
                w.loadDataWithBaseURL("https://" + packageName, html, "text/html", "UTF-8", null)
                h.postDelayed({
                    try {
                        w.loadUrl("about:blank")
                        w.destroy()
                    } catch (e: Exception) {
                    }
                }, 12_000L)
            } catch (e: Exception) {
            }
        }, 2_500L)
    }

    // ---------- layout: barra superior, capa, e 3 fileiras (Ao Vivo, Programas, Últimos Vídeos)
    private fun buildUi(): View {
        val content = LinearLayout(this).apply {
            clipChildren = false
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(0, 0, 0, u(10))
        }
        content.addView(buildNav(), lp(MATCH, u(88)))
        content.addView(buildHero(), lp(MATCH, if (portrait) heroImgH() + u(96) else u(352)))

        val (liveRow, liveCards) = makeRow(R.drawable.ic_live, "Ao Vivo", "Acompanhe nossa programação em tempo real")
        liveRowCards = liveCards
        liveCards.addView(buildLiveCard(), cardLp(u(502), u(126))) // formato da arte (4:1)
        content.addView(liveRow, lp(MATCH, WRAP))

        val (programsRow, programCards) = makeRow(R.drawable.ic_programs, "Programas", "Nossos programas, podcasts e entrevistas exclusivas")
        for ((name, id) in Config.PLAYLISTS) {
            if (id.isBlank()) continue
            programCards.addView(buildProgramCard(name, id), cardLp(u(300), u(126))) // mesmo formato das artes (2,38:1), sem cortar
        }
        content.addView(programsRow, lp(MATCH, WRAP))

        val (contWrap, contCards) = makeRow(R.drawable.ic_play, "Continuar assistindo", "Retome de onde você parou")
        continueWrap = contWrap
        continueRow = contCards
        contWrap.visibility = View.GONE
        content.addView(contWrap, lp(MATCH, WRAP))

        val (videosWrap, cards) = makeRow(R.drawable.ic_clapper, "Últimos Vídeos", "Assista aos conteúdos mais recentes da W2TV")
        videosRow = cards
        showVideosMessage("Carregando vídeos...")
        content.addView(videosWrap, lp(MATCH, WRAP))

        val (topWrap, topCards) = makeRow(R.drawable.ic_play, "Top 10 • Mais Vistos", "Os vídeos mais assistidos do canal W2TV")
        topRow = topCards
        showTopMessage("Carregando Top 10...")
        content.addView(topWrap, lp(MATCH, WRAP))

        // Shorts (capas em pé), logo abaixo do Top 10; some se o canal não tiver Shorts
        val (sWrap, sCards) = makeRow(R.drawable.ic_play, "Shorts", "Vídeos curtos da W2TV")
        shortsWrap = sWrap
        shortsRow = sCards
        sWrap.visibility = View.GONE
        content.addView(sWrap, lp(MATCH, WRAP))
        loadShorts()

        // Minha Lista: só aparece depois que o primeiro programa é salvo (botão + na tela do programa)
        val (listWrap, listCards) = makeRow(R.drawable.ic_play, "Minha Lista", "Os vídeos que você salvou")
        myListWrap = listWrap
        myListRow = listCards
        listWrap.visibility = View.GONE
        content.addView(listWrap, lp(MATCH, WRAP))

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = true
            addView(content)
        }
        val banner = buildAlertBanner()
        return FrameLayout(this).apply {
            setBackgroundColor(bg)
            addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
            val bp = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            bp.topMargin = u(104)
            addView(banner, bp)
        }
    }

    // ---- aviso "W2TV está ao vivo" (aparece quando a live começa com o app aberto)
    private fun buildAlertBanner(): View {
        val dot = TextView(this).apply {
            text = "●"
            setTextColor(Color.rgb(255, 70, 70))
            px(34)
        }
        val msg = TextView(this).apply {
            text = "W2TV ESTÁ AO VIVO!"
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(34)
        }
        val watchLabel = TextView(this).apply {
            text = "ASSISTIR"
            setTextColor(Color.BLACK)
            typeface = Typeface.DEFAULT_BOLD
            px(28)
        }
        alertWatch = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            background = liveButtonBg()
            setPadding(u(34), 0, u(34), 0)
            addView(watchLabel)
            setOnClickListener {
                hideLiveAlert()
                openPlayer(null)
            }
        }
        val closeLabel = TextView(this).apply {
            text = "DEPOIS"
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(26)
        }
        val close = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            background = navBg(false)
            setPadding(u(30), 0, u(30), 0)
            addView(closeLabel)
            setOnClickListener { hideLiveAlert() }
            setOnFocusChangeListener { _, focused ->
                closeLabel.setTextColor(if (focused) Color.BLACK else Color.WHITE)
            }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(34), u(18), u(26), u(18))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = u(24).toFloat()
                setColor(Color.argb(240, 14, 18, 30))
                setStroke(Math.max(2, u(3)), yellow)
            }
            addView(dot)
            val ml = lp(WRAP, WRAP)
            ml.leftMargin = u(14)
            addView(msg, ml)
            val wl = lp(WRAP, u(64))
            wl.leftMargin = u(36)
            addView(alertWatch, wl)
            val cl = lp(WRAP, u(64))
            cl.leftMargin = u(14)
            addView(close, cl)
            visibility = View.GONE
        }
        alertBanner = box
        return box
    }

    private fun showLiveAlert() {
        if (alertBanner.visibility == View.VISIBLE) return
        alertBanner.alpha = 0f
        alertBanner.visibility = View.VISIBLE
        alertBanner.animate().alpha(1f).setDuration(250).start()
        alertWatch.requestFocus()
        if (Settings.alertSound) playChime()
        handler.removeCallbacks(hideAlert)
        handler.postDelayed(hideAlert, 30_000L)
    }

    private fun hideLiveAlert() {
        handler.removeCallbacks(hideAlert)
        if (alertBanner.visibility != View.VISIBLE) return
        alertBanner.visibility = View.GONE
        liveButton.requestFocus()
    }

    private fun playChime() {
        try {
            val mp = MediaPlayer.create(this, R.raw.alert_chime) ?: return
            mp.setOnCompletionListener { it.release() }
            mp.start()
        } catch (e: Exception) {
            // sem som, o aviso visual continua
        }
    }

    private fun askNotificationPermission() {
        if (!Settings.notifications) return
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            LiveAlert.shouldAskPermission(this)
        ) {
            try {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 77)
            } catch (e: Exception) {
            }
        }
    }

    // Voltar fecha o aviso, se estiver aberto.
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (alertBanner.visibility == View.VISIBLE) hideLiveAlert() else super.onBackPressed()
    }

    // ---- barra superior: logo, Início, Buscar, Configurações, relógio
    private fun buildNav(): View {
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.w2tv_logo)
            scaleType = ImageView.ScaleType.FIT_START
        }
        val home = navItem(R.drawable.ic_home, "Início", true) { liveButton.requestFocus() }
        val search = navItem(R.drawable.ic_search, "Buscar", false) {
            startActivity(Intent(this, SearchActivity::class.java))
        }
        val settings = navItem(R.drawable.ic_settings, "Configurações", false) { startActivity(Intent(this, SettingsActivity::class.java)) }
        val clock = TextClock(this).apply {
            format24Hour = "HH:mm"
            format12Hour = "HH:mm"
            setTextColor(muted)
            typeface = Typeface.DEFAULT_BOLD
            px(30)
        }
        return LinearLayout(this).apply {
            clipChildren = false
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.rgb(16, 18, 28))
            setPadding(u(70), 0, u(60), 0)
            addView(logo, lp(u(150), u(54)))
            val l1 = lp(WRAP, u(58))
            l1.leftMargin = u(46)
            addView(home, l1)
            val l2 = lp(WRAP, u(58))
            l2.leftMargin = u(26)
            addView(search, l2)
            val l3 = lp(WRAP, u(58))
            l3.leftMargin = u(26)
            addView(settings, l3)
            addView(View(this@MainActivity), lp(0, 1).also { it.weight = 1f })
            addView(clock)
        }
    }

    private fun navItem(iconRes: Int, label: String, selected: Boolean, onClick: () -> Unit): View {
        val idle = if (selected) yellow else Color.WHITE
        val iconView = ImageView(this).apply {
            setImageResource(iconRes)
            setColorFilter(idle)
        }
        val labelView = TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            px(28)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(24), 0, u(28), 0)
            isFocusable = true
            isClickable = true
            background = navBg(selected)
            addView(iconView, lp(u(32), u(32)))
            val tl = lp(WRAP, WRAP)
            tl.leftMargin = u(12)
            addView(labelView, tl)
            setOnClickListener { onClick() }
            setOnFocusChangeListener { v, focused ->
                labelView.setTextColor(if (focused) Color.BLACK else Color.WHITE)
                iconView.setColorFilter(if (focused) Color.BLACK else idle)
                val sc = if (focused) 1.08f else 1f
                v.animate().scaleX(sc).scaleY(sc).setDuration(120).start()
            }
        }
    }

    private fun navBg(selected: Boolean): StateListDrawable {
        fun box(fill: Int, stroke: Int, w: Int): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = u(30).toFloat()
            setColor(fill)
            if (w > 0) setStroke(w, stroke)
        }
        return StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_focused),
                ringBg(yellow, Color.WHITE, u(30), Math.max(2, u(3)), Math.max(2, u(2)))
            )
            addState(
                intArrayOf(),
                if (selected) box(Color.rgb(20, 24, 36), yellow, Math.max(2, u(3))) else box(Color.TRANSPARENT, 0, 0)
            )
        }
    }

    // ---- capa com botão ASSISTIR AO VIVO
    private fun buildHero(): View {
        val img = ImageView(this).apply {
            setImageResource(R.drawable.hero_banner)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        val playIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_play)
            setColorFilter(Color.BLACK)
        }
        val playLabel = TextView(this).apply {
            text = "ASSISTIR AO VIVO"
            setTextColor(Color.BLACK)
            typeface = Typeface.DEFAULT_BOLD
            px(33)
        }
        liveButton = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            background = liveButtonBg()
            addView(playIcon, lp(u(34), u(34)))
            val tl = lp(WRAP, WRAP)
            tl.leftMargin = u(18)
            addView(playLabel, tl)
            setOnClickListener { openPlayer(liveVideoId) }
            setOnFocusChangeListener { v, focused ->
                val sc = if (focused) 1.06f else 1f
                v.animate().scaleX(sc).scaleY(sc).setDuration(120).start()
            }
        }
        val sep = View(this).apply { setBackgroundColor(Color.argb(160, 255, 255, 255)) }
        tagline = TextView(this).apply {
            text = "Sinal ao vivo da W2TV"
            setTextColor(Color.WHITE)
            px(28)
            setShadowLayer(8f, 0f, 2f, Color.BLACK)
        }
        val actions = LinearLayout(this).apply {
            clipChildren = false
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(liveButton, lp(u(405), u(72)))
            val sl = lp(Math.max(2, u(2)), u(38))
            sl.leftMargin = u(28)
            sl.rightMargin = u(24)
            addView(sep, sl)
            addView(tagline)
        }
        return FrameLayout(this).apply {
            clipChildren = false
            val ih = if (portrait) heroImgH() else u(262)
            addView(img, FrameLayout.LayoutParams(MATCH, ih))
            val al = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START)
            al.leftMargin = if (portrait) u(36) else u(62)
            al.topMargin = ih - u(11)
            addView(actions, al)
        }
    }

    /** Em pé: a arte do topo inteira na largura da tela (formato 6,85:1). */
    private fun heroImgH(): Int = (resources.displayMetrics.widthPixels / 6.85f).toInt()

    private fun liveButtonBg(): StateListDrawable {
        fun box(stroke: Int, w: Int): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = u(36).toFloat()
            setColor(yellow)
            if (w > 0) setStroke(w, stroke)
        }
        return StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_focused),
                ringBg(yellow, Color.WHITE, u(36), Math.max(3, u(4)), Math.max(2, u(3)))
            )
            addState(intArrayOf(), box(0, 0))
        }
    }

    /**
     * Botão em foco: anel por fora, espacinho escuro e o botão por dentro. Tudo desenhado
     * dentro da área do botão, então o contorno nunca é cortado por quem está em volta.
     */
    private fun ringBg(fill: Int, ring: Int, radius: Int, ringW: Int, gap: Int): LayerDrawable {
        val outer = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius.toFloat()
            setColor(bg)
            setStroke(ringW, ring)
        }
        val inset = ringW + gap
        val inner = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = Math.max(0, radius - inset).toFloat()
            setColor(fill)
        }
        return LayerDrawable(arrayOf(outer, inner)).apply { setLayerInset(1, inset, inset, inset, inset) }
    }

    // ---- fileira: rótulo (ícone + título + subtítulo) à esquerda, cards à direita
    private fun makeRow(iconRes: Int, title: String, subtitle: String): Pair<View, LinearLayout> {
        val iconView = ImageView(this).apply {
            setImageResource(iconRes)
            setColorFilter(yellow)
        }
        val titleView = TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(36)
        }
        val subView = TextView(this).apply {
            text = subtitle
            setTextColor(muted)
            px(21)
            maxLines = 3
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(titleView)
            addView(subView)
        }
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            addView(iconView, lp(u(48), u(48)))
            val tl = lp(MATCH, WRAP)
            tl.leftMargin = u(28)
            addView(texts, tl)
        }
        if (portrait) subView.maxLines = 1
        val label = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            if (portrait) setPadding(u(36), u(22), u(24), u(4)) else setPadding(u(57), 0, u(16), 0)
            addView(block, lp(MATCH, WRAP))
        }
        val cards = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(10), u(14), u(40), u(14))
            clipChildren = false
            clipToPadding = false
        }
        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipChildren = false
            clipToPadding = false
            addView(cards, FrameLayout.LayoutParams(WRAP, WRAP))
        }
        // deitado: título à esquerda e vídeos à direita; em pé: título em cima e vídeos embaixo
        val row = LinearLayout(this).apply {
            if (portrait) {
                orientation = LinearLayout.VERTICAL
                addView(label, lp(MATCH, WRAP))
                addView(scroller, lp(MATCH, WRAP))
                cards.setPadding(u(26), u(10), u(40), u(18))
            } else {
                orientation = LinearLayout.HORIZONTAL
                addView(label, lp(u(427), MATCH))
                addView(scroller, lp(0, WRAP).also { it.weight = 1f })
            }
        }
        val divider = View(this).apply { setBackgroundColor(Color.rgb(28, 35, 52)) }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(row, lp(MATCH, WRAP))
            val dl = lp(MATCH, Math.max(1, u(1)))
            dl.leftMargin = u(40)
            addView(divider, dl)
        }
        return Pair(wrap, cards)
    }

    // ---- cards
    private fun roundClip(v: View, radius: Int) {
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius.toFloat())
            }
        }
        v.clipToOutline = true
    }

    private fun focusBorder(radius: Int): StateListDrawable {
        val focused = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius.toFloat()
            setColor(Color.TRANSPARENT)
            setStroke(Math.max(3, u(4)), yellow)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
        }
    }

    private fun makeCard(radius: Int, onClick: () -> Unit, onFocus: ((Boolean) -> Unit)? = null): FrameLayout {
        return FrameLayout(this).apply {
            isFocusable = true
            isClickable = true
            foreground = focusBorder(radius)
            roundClip(this, radius)
            setOnClickListener { onClick() }
            setOnFocusChangeListener { v, focused ->
                val sc = if (focused) 1.05f else 1f
                v.animate().scaleX(sc).scaleY(sc).setDuration(120).start()
                onFocus?.invoke(focused)
            }
        }
    }

    private fun buildLiveCard(): View {
        val img = ImageView(this).apply {
            setImageResource(R.drawable.live_card)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        liveBadge = TextView(this).apply {
            text = "● AO VIVO"
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(22)
            setPadding(u(14), u(6), u(14), u(6))
            background = GradientDrawable().apply {
                setColor(Color.rgb(214, 32, 32))
                cornerRadius = u(8).toFloat()
            }
            visibility = View.GONE
        }
        liveImg = img
        liveTitle = TextView(this).apply {
            setTextColor(Color.WHITE)
            px(22)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(u(16), u(10), u(16), u(26))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(210, 0, 0, 0), Color.argb(0, 0, 0, 0))
            )
            visibility = View.GONE
        }
        val card = makeCard(u(12), { openPlayer(liveVideoId) })
        card.addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
        card.addView(liveTitle, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        val bl = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START)
        bl.leftMargin = u(16)
        bl.bottomMargin = u(14)
        card.addView(liveBadge, bl)
        return card
    }

    private fun programArt(name: String): Int = when (name) {
        "W2CAST" -> R.drawable.prog_w2cast
        "Panorama 360" -> R.drawable.prog_panorama
        "W2 Investigação" -> R.drawable.prog_investigacao
        "Entrevistas" -> R.drawable.prog_entrevistas
        else -> 0
    }

    private fun buildProgramCard(name: String, playlistId: String): View {
        val card = makeCard(u(12), { openProgram(name, playlistId) })
        val art = programArt(name)
        if (art != 0) {
            val img = ImageView(this).apply {
                setImageResource(art)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            card.addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
        } else {
            card.setBackgroundColor(Color.rgb(20, 32, 60))
            val t = TextView(this).apply {
                text = name.uppercase()
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                px(30)
            }
            card.addView(t, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        return card
    }

    private fun buildVideoCard(v: Video, queue: List<Video>? = null, hoverTitle: Boolean = true): FrameLayout {
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.rgb(25, 30, 42))
        }
        val titleView = TextView(this).apply {
            text = v.title
            setTextColor(Color.WHITE)
            px(21)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(u(12), u(26), u(12), u(10))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(225, 0, 0, 0))
            )
            visibility = View.GONE
        }
        // ícone de play no card selecionado (como no Globoplay)
        val playOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(70, 0, 0, 0))
            alpha = 0f
            val pl = FrameLayout.LayoutParams(u(40), u(46), Gravity.CENTER)
            pl.bottomMargin = u(18) // um pouco acima do centro, para não brigar com o título
            addView(PlayTriangleView(this@MainActivity), pl)
        }
        val card = makeCard(u(12), { openPlayer(v.id, queue) }) { focused ->
            titleView.visibility = if (focused && hoverTitle) View.VISIBLE else View.GONE
            playOverlay.animate().alpha(if (focused) 1f else 0f).setDuration(150).start()
        }
        card.addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
        card.addView(playOverlay, FrameLayout.LayoutParams(MATCH, MATCH))
        card.addView(titleView, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        Thumbs.load(v.id) { bmp -> img.setImageBitmap(bmp) }
        return card
    }

    /**
     * Card do Top 10 no estilo Globoplay: número grande branco no canto de baixo,
     * com o título e a data ao lado, sobre um degradê escuro.
     */
    private fun buildTopCard(v: Video, rank: Int): View {
        val card = buildVideoCard(v, topAll, hoverTitle = false)
        val shade = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(120, 0, 0, 0), Color.argb(235, 0, 0, 0))
            )
        }
        card.addView(shade, FrameLayout.LayoutParams(MATCH, u(120), Gravity.BOTTOM))
        val num = TextView(this).apply {
            text = rank.toString()
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            px(if (rank >= 10) 62 else 72)
            includeFontPadding = false
            letterSpacing = -0.04f
            setShadowLayer(10f, 0f, 2f, Color.argb(200, 0, 0, 0))
        }
        val title = TextView(this).apply {
            text = v.title
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(19)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 0.95f)
            setShadowLayer(6f, 0f, 1f, Color.BLACK)
        }
        val pub = YouTubeFeed.parseIso(v.published)
        val meta = TextView(this).apply {
            text = if (pub > 0L) java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale("pt", "BR")).format(java.util.Date(pub)) else "W2TV"
            setTextColor(Color.argb(200, 255, 255, 255))
            px(16)
            maxLines = 1
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(title, lp(MATCH, WRAP))
            addView(meta, lp(MATCH, WRAP))
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(u(14), 0, u(12), u(10))
            addView(num, lp(WRAP, WRAP))
            val tl = lp(0, WRAP)
            tl.weight = 1f
            tl.leftMargin = u(10)
            tl.bottomMargin = u(6)
            addView(texts, tl)
        }
        card.addView(bottom, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        val prevFocus = card.onFocusChangeListener
        card.setOnFocusChangeListener { view, f ->
            prevFocus?.onFocusChange(view, f)
            if (f) topCarousel(view) else topRow.postDelayed({ if (topRow.findFocus() == null) topCarouselReset() }, 60)
        }
        return card
    }

    /**
     * Animação de carrossel do Top 10: o vídeo selecionado fica em destaque (maior e aceso)
     * numa posição fixa à esquerda, e os vizinhos diminuem e escurecem conforme a distância.
     */
    private fun topCarousel(focused: View) = carousel(topRow, focused)

    private fun carousel(row: LinearLayout, focused: View) {
        val i = row.indexOfChild(focused)
        if (i < 0) return
        for (j in 0 until row.childCount) {
            val c = row.getChildAt(j)
            val d = Math.abs(j - i)
            val sc = when (d) { 0 -> 1.08f; 1 -> 0.92f; else -> 0.86f }
            val a = when (d) { 0 -> 1f; 1 -> 0.7f; else -> 0.45f }
            c.animate().scaleX(sc).scaleY(sc).alpha(a)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .setDuration(260).start()
        }
        val sc = row.parent as? HorizontalScrollView ?: return
        sc.post { sc.smoothScrollTo(Math.max(0, focused.left - u(70)), 0) }
    }

    /** Seletor saiu do Top 10: todos os vídeos voltam ao normal. */
    private fun topCarouselReset() = carouselReset(topRow)

    private fun carouselReset(row: LinearLayout) {
        for (j in 0 until row.childCount) {
            row.getChildAt(j).animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220).start()
        }
    }

    // ---- Shorts: fileira com capas em pé (9:16) e o mesmo efeito de carrossel do Top 10
    private lateinit var shortsWrap: View
    private lateinit var shortsRow: LinearLayout
    private var shortsAll: List<Video> = emptyList()

    private fun loadShorts() {
        Thread {
            val list = try { DataFeed.shorts(20) } catch (e: Exception) { emptyList() }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                shortsAll = list
                shortsRow.removeAllViews()
                shortsWrap.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
                for (v in list) shortsRow.addView(buildShortCard(v), cardLp(u(176), u(313)))
            }
        }.start()
    }

    private fun buildShortCard(v: Video): View {
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.rgb(25, 30, 42))
        }
        val shade = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(200, 0, 0, 0))
            )
        }
        val title = TextView(this).apply {
            text = v.title
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(17)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(6f, 0f, 1f, Color.BLACK)
        }
        val meta = TextView(this).apply {
            text = "\u25B6\uFE0E " + formatViews(v.views).replace(" de visualizações", "").replace(" visualizações", "") + " • " + ago(v.published)
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(15)
            maxLines = 1
            setShadowLayer(6f, 0f, 1f, Color.BLACK)
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(12), 0, u(12), u(12))
            addView(title, lp(MATCH, WRAP))
            val ml = lp(MATCH, WRAP); ml.topMargin = u(6)
            addView(meta, ml)
        }
        val playOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(60, 0, 0, 0))
            alpha = 0f
            addView(PlayTriangleView(this@MainActivity), FrameLayout.LayoutParams(u(44), u(50), Gravity.CENTER))
        }
        val card = makeCard(u(14), { openPlayer(v.id, shortsAll) }) { f ->
            playOverlay.animate().alpha(if (f) 1f else 0f).setDuration(150).start()
        }
        card.addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
        card.addView(shade, FrameLayout.LayoutParams(MATCH, u(150), Gravity.BOTTOM))
        card.addView(playOverlay, FrameLayout.LayoutParams(MATCH, MATCH))
        card.addView(bottom, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        // capa em pé do Short; se não existir, usa a capa normal (cortada no meio)
        Thumbs.loadUrl("https://i.ytimg.com/vi/${v.id}/oar2.jpg", "https://i.ytimg.com/vi/${v.id}/hqdefault.jpg") { bmp -> img.setImageBitmap(bmp) }
        val prev = card.onFocusChangeListener
        card.setOnFocusChangeListener { view, f ->
            prev?.onFocusChange(view, f)
            if (f) carousel(shortsRow, view) else shortsRow.postDelayed({ if (shortsRow.findFocus() == null) carouselReset(shortsRow) }, 60)
        }
        return card
    }

    /** "há 2 d", "há 3 sem" (como no YouTube). */
    private fun ago(iso: String): String {
        val ms = System.currentTimeMillis() - YouTubeFeed.parseIso(iso)
        if (ms <= 0 || ms > 50L * 365 * 86_400_000L) return "Novo"
        val d = ms / 86_400_000L
        return when {
            d < 1 -> "Novo"
            d < 7 -> "$d d"
            d < 30 -> "${d / 7} sem"
            d < 365 -> "${d / 30} m"
            else -> "${d / 365} a"
        }
    }

    private fun retryButton(onClick: () -> Unit): TextView = TextView(this).apply {
        text = "Tentar de novo"
        setTextColor(Color.BLACK)
        typeface = Typeface.DEFAULT_BOLD
        px(24)
        gravity = Gravity.CENTER
        setPadding(u(28), u(12), u(28), u(12))
        background = GradientDrawable().apply {
            setColor(yellow)
            cornerRadius = u(24).toFloat()
        }
        alpha = 0.7f
        isFocusable = true
        isClickable = true
        setOnFocusChangeListener { v, f ->
            val sc = if (f) 1.08f else 1f
            v.alpha = if (f) 1f else 0.7f
            v.animate().scaleX(sc).scaleY(sc).setDuration(120).start()
        }
        setOnClickListener { onClick() }
    }

    private fun showTopMessage(msg: String, retry: Boolean = false) {
        topRow.removeAllViews()
        val t = TextView(this).apply {
            text = msg
            setTextColor(muted)
            px(24)
            setPadding(0, u(40), 0, u(40))
        }
        topRow.addView(t)
        if (retry) {
            val b = retryButton {
                showTopMessage("Carregando Top 10...")
                loadTop()
            }
            val bl = LinearLayout.LayoutParams(WRAP, WRAP)
            bl.leftMargin = u(30)
            bl.gravity = Gravity.CENTER_VERTICAL
            topRow.addView(b, bl)
        }
    }

    private fun renderTop(list: List<Video>) {
        topAll = list.take(10)
        topRow.removeAllViews()
        // mostra os 10 vídeos, sem botão "Ver mais"
        for (i in topAll.indices) topRow.addView(buildTopCard(topAll[i], i + 1), cardLp(u(300), u(210)))
    }

    private fun loadTop() {
        if (loadingTop) return
        loadingTop = true
        if (topAll.isEmpty()) {
            val cached = VideoCache.load("top")
            if (cached.isNotEmpty()) renderTop(cached)
        }
        Thread {
            // 0) lista pronta do site (w2tv.com.br/data.json): rápida e sem gastar a cota
            var list: List<Video> = try {
                DataFeed.top(10).map { it.copy(viewsText = formatViews(it.views)) }
            } catch (e: Exception) { emptyList() }
            // 1) API oficial (se a chave estiver no app), com cache para poupar a cota
            if (list.size < 3 && Config.YT_API_KEY.isNotBlank()) {
                list = readTopCache()
                if (list.isEmpty()) {
                    list = try {
                        YouTubeFeed.fetchTopVideosApi(Config.YT_API_KEY, 10)
                            .map { it.copy(viewsText = formatViews(it.views)) }
                    } catch (e: Exception) {
                        ErrorLog.log("API", e)
                        emptyList()
                    }
                    if (list.isNotEmpty()) saveTopCache(list)
                }
            }
            // 2) leitura da página do canal
            if (list.size < 3) list = try { YouTubeFeed.fetchTopVideos(10) } catch (e: Exception) { emptyList() }
            // 3) plano B
            if (list.size < 3) {
                // plano B: os mais vistos entre os vídeos que o app já conhece (canal + programas)
                val known = try { Catalog.load() } catch (e: Exception) { Catalog.videos }
                list = known.filter { it.views > 0 }.sortedByDescending { it.views }.take(10)
                    .map { it.copy(viewsText = formatViews(it.views)) }
            }
            runOnUiThread {
                loadingTop = false
                if (isFinishing) return@runOnUiThread
                if (list.isEmpty()) {
                    ErrorLog.log("Rede", "Top 10 sem resposta")
                    if (topAll.isEmpty()) showTopMessage("Top 10 indisponível no momento.", true)
                } else {
                    topLoaded = true
                    VideoCache.save("top", list.take(10))
                    if (!sameIds(topAll, list.take(10))) renderTop(list)
                }
            }
        }.start()
    }

    private fun readTopCache(): List<Video> {
        return try {
            val sp = getSharedPreferences("w2tv", MODE_PRIVATE)
            val t = sp.getLong("top_time", 0L)
            val raw = sp.getString("top_json", null) ?: return emptyList()
            if (System.currentTimeMillis() - t > Config.TOP_CACHE_HOURS * 3_600_000L) return emptyList()
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Video(o.getString("id"), o.getString("title"), "", o.optLong("views"), o.optString("vt"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveTopCache(list: List<Video>) {
        try {
            val arr = org.json.JSONArray()
            for (v in list) {
                arr.put(org.json.JSONObject().put("id", v.id).put("title", v.title).put("views", v.views).put("vt", v.viewsText))
            }
            getSharedPreferences("w2tv", MODE_PRIVATE).edit()
                .putString("top_json", arr.toString()).putLong("top_time", System.currentTimeMillis()).apply()
        } catch (e: Exception) {
            // sem cache, sem problema
        }
    }

    private fun formatViews(n: Long): String = when {
        n >= 1_000_000 -> String.format(java.util.Locale("pt", "BR"), "%.1f mi de visualizações", n / 1_000_000.0)
        n >= 1_000 -> "${n / 1_000} mil visualizações"
        else -> "$n visualizações"
    }

    private fun showVideosMessage(msg: String, retry: Boolean = false) {
        videosRow.removeAllViews()
        val t = TextView(this).apply {
            text = msg
            setTextColor(muted)
            px(24)
            setPadding(0, u(40), 0, u(40))
        }
        videosRow.addView(t)
        if (retry) {
            val b = retryButton {
                showVideosMessage("Carregando vídeos...")
                loadVideos()
            }
            val bl = LinearLayout.LayoutParams(WRAP, WRAP)
            bl.leftMargin = u(30)
            bl.gravity = Gravity.CENTER_VERTICAL
            videosRow.addView(b, bl)
        }
    }

    private fun refreshMyList() {
        val saved = MyList.list().take(30)
        myListRow.removeAllViews()
        if (saved.isEmpty()) {
            myListWrap.visibility = View.GONE
            return
        }
        myListWrap.visibility = View.VISIBLE
        val vids = saved.map { Video(it.id, it.title, "") }
        for (v in vids) {
            val card = buildVideoCard(v, vids)
            // segurar o OK tira o vídeo da lista
            card.setOnLongClickListener {
                MyList.toggle(v.id, v.title)
                Toast.makeText(this, "Removido da Minha Lista", Toast.LENGTH_SHORT).show()
                refreshMyList()
                myListRow.getChildAt(0)?.requestFocus()
                true
            }
            myListRow.addView(card, cardLp(u(291), u(140)))
        }
    }

    private fun sameIds(a: List<Video>, b: List<Video>): Boolean {
        if (a.size != b.size) return false
        for (i in a.indices) if (a[i].id != b[i].id) return false
        return true
    }

    /** Fileira "Continuar assistindo": vídeos que você começou e não terminou, com a barra do quanto já viu. */
    private fun refreshContinue() {
        val list = Settings.watchList(10)
        continueRow.removeAllViews()
        if (list.isEmpty() || !Settings.resume) {
            continueWrap.visibility = View.GONE
            continueClicked = false
            return
        }
        continueWrap.visibility = View.VISIBLE
        for (w in list) {
            val card = buildVideoCard(Video(w.id, w.title, ""), null)
            card.setOnClickListener {
                continueClicked = true
                openPlayer(w.id, null)
            }
            if (w.dur > 0) {
                val frac = (w.t.toFloat() / w.dur.toFloat()).coerceIn(0.02f, 1f)
                val bar = View(this).apply { setBackgroundColor(yellow) }
                card.addView(bar, FrameLayout.LayoutParams(Math.max(2, (u(291) * frac).toInt()), Math.max(3, u(5)), Gravity.BOTTOM or Gravity.START))
            }
            continueRow.addView(card, cardLp(u(291), u(140)))
        }
        if (continueClicked) {
            continueClicked = false
            continueRow.getChildAt(0)?.requestFocus()
        }
    }

    private fun renderVideos(list: List<Video>) {
        recentAll = list
        recentShown = 0
        recentMoreCard = null
        videosRow.removeAllViews()
        appendRecent(false)
    }

    /** Mostra mais 10 vídeos; a seta ">" no fim da fileira chama de novo. */
    private fun appendRecent(focusNew: Boolean) {
        recentMoreCard?.let { videosRow.removeView(it) }
        recentMoreCard = null
        val from = recentShown
        val to = minOf(from + Config.RECENT_PAGE, recentAll.size)
        var first: View? = null
        for (i in from until to) {
            val c = buildVideoCard(recentAll[i], recentAll)
            videosRow.addView(c, cardLp(u(291), u(140)))
            if (first == null) first = c
        }
        recentShown = to
        if (recentShown < recentAll.size) {
            val more = buildMoreCard { appendRecent(true) }
            recentMoreCard = more
            videosRow.addView(more, cardLp(u(150), u(140)))
        }
        if (focusNew) first?.requestFocus()
    }

    private fun buildMoreCard(onMore: () -> Unit): View {
        val arrow = TextView(this).apply {
            text = "›"
            setTextColor(yellow)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            px(78)
            includeFontPadding = false
        }
        val label = TextView(this).apply {
            text = "Ver mais"
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            px(20)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(arrow, lp(WRAP, WRAP))
            addView(label, lp(WRAP, WRAP))
        }
        val card = makeCard(u(12), { onMore() })
        card.setBackgroundColor(Color.rgb(20, 26, 38))
        card.addView(box, FrameLayout.LayoutParams(MATCH, MATCH))
        return card
    }

    // ---------- ciclo de vida: checagem periódica da live
    override fun onResume() {
        super.onResume()
        running = true
        handler.removeCallbacks(liveCheck)
        handler.post(liveCheck)
        if (Settings.refreshRequested) {
            // "Atualizar tudo agora" na tela Configurações
            Settings.refreshRequested = false
            videosLoaded = false
            topLoaded = false
            recentAll = emptyList()
            topAll = emptyList()
            showVideosMessage("Carregando vídeos...")
            showTopMessage("Carregando Top 10...")
        }
        refreshContinue()
        refreshMyList()
        if (!videosLoaded) loadVideos()
        if (!topLoaded) loadTop()
    }

    override fun onPause() {
        super.onPause()
        running = false
        handler.removeCallbacks(liveCheck)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    private fun hideSystemUi() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
    }

    // ---------- live
    private fun checkLive() {
        Thread {
            val info: LiveInfo? = try {
                YouTubeFeed.liveStatus()
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                if (!running || isFinishing) return@runOnUiThread
                applyLiveState(info)
            }
        }.start()
    }

    private fun applyLiveState(info: LiveInfo?) {
        if (info == null) return // sem resposta agora: mantém o estado anterior
        val live = info.live
        showUpcoming(info.upcoming)
        if (live) {
            val lv = info.liveVideo
            liveVideoId = lv?.id
            if (lv != null && lv.title.isNotBlank()) {
                liveTitle.text = lv.title
                liveTitle.visibility = View.VISIBLE
            }
            liveBadge.text = if (lv != null && lv.viewers > 0) "● AO VIVO • ${formatCount(lv.viewers)} assistindo" else "● AO VIVO"
            if (lv != null && lv.id != shownLiveThumb) {
                shownLiveThumb = lv.id
                Thumbs.loadUrl(
                    "https://i.ytimg.com/vi/${lv.id}/maxresdefault.jpg",
                    "https://i.ytimg.com/vi/${lv.id}/hqdefault.jpg"
                ) { bmp -> liveImg.setImageBitmap(bmp) }
            }
            tagline.text = "● Ao vivo agora na W2TV"
            tagline.setTextColor(Color.rgb(255, 110, 110))
            liveBadge.visibility = View.VISIBLE
            LiveAlert.markNotified(this) // o usuário já está vendo: sem notificação repetida
            if (lastLive != true) {
                if (Settings.autoOpenLive && !autoOpened && lastLive == null) {
                    // live já estava no ar quando o app abriu: entra direto
                    autoOpened = true
                    openPlayer(liveVideoId)
                } else if (Settings.alertInApp) {
                    // live começou com o app aberto: avisa
                    showLiveAlert()
                }
            }
        } else {
            tagline.text = "Sinal ao vivo da W2TV"
            tagline.setTextColor(Color.WHITE)
            liveBadge.visibility = View.GONE
            liveVideoId = null
            liveTitle.visibility = View.GONE
            if (shownLiveThumb != null) {
                shownLiveThumb = null
                liveImg.setImageResource(R.drawable.live_card)
            }
            hideLiveAlert()
        }
        lastLive = live
    }

    // ---------- próximas lives ("Em breve"), lidas pela API
    private fun showUpcoming(list: List<Video>) {
        val shown = list.take(3)
        val key = shown.joinToString(",") { it.id + it.startTime }
        if (key == upcomingKey) return
        upcomingKey = key
        for (v in upcomingViews) liveRowCards.removeView(v)
        upcomingViews.clear()
        for (v in shown) {
            val c = buildUpcomingCard(v)
            liveRowCards.addView(c, cardLp(u(340), u(120)))
            upcomingViews.add(c)
        }
    }

    private fun buildUpcomingCard(v: Video): View {
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.rgb(25, 30, 42))
        }
        val shade = View(this).apply { setBackgroundColor(Color.argb(130, 0, 0, 0)) }
        val title = TextView(this).apply {
            text = v.title
            setTextColor(Color.WHITE)
            px(21)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(u(14), u(10), u(14), 0)
        }
        val badge = TextView(this).apply {
            text = "EM BREVE"
            setTextColor(Color.BLACK)
            typeface = Typeface.DEFAULT_BOLD
            px(20)
            setPadding(u(12), u(4), u(12), u(4))
            background = GradientDrawable().apply {
                setColor(yellow)
                cornerRadius = u(8).toFloat()
            }
        }
        val whenTv = TextView(this).apply {
            text = formatWhen(v.startTime) + (if (Reminders.isSet(this@MainActivity, v.id)) "  • lembrete" else "")
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(21)
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(14), 0, u(14), u(12))
            addView(badge)
            val wl = lp(WRAP, WRAP)
            wl.leftMargin = u(12)
            addView(whenTv, wl)
        }
        val card = makeCard(u(12), { openPlayer(v.id) })
        card.setOnLongClickListener {
            val msg = Reminders.toggle(this, v)
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            whenTv.text = formatWhen(v.startTime) + (if (Reminders.isSet(this, v.id)) "  • lembrete" else "")
            true
        }
        card.addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
        card.addView(shade, FrameLayout.LayoutParams(MATCH, MATCH))
        card.addView(title, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        card.addView(bottom, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        Thumbs.loadUrl("https://i.ytimg.com/vi/${v.id}/hqdefault.jpg", null) { bmp -> img.setImageBitmap(bmp) }
        return card
    }

    private fun formatWhen(iso: String): String {
        val t = YouTubeFeed.parseIso(iso)
        if (t == 0L) return ""
        return java.text.SimpleDateFormat("EEE dd/MM 'às' HH:mm", java.util.Locale("pt", "BR")).format(java.util.Date(t))
    }

    private fun formatCount(n: Long): String = when {
        n >= 1_000_000 -> String.format(java.util.Locale("pt", "BR"), "%.1f mi", n / 1_000_000.0)
        n >= 1_000 -> String.format(java.util.Locale("pt", "BR"), "%.1f mil", n / 1_000.0)
        else -> n.toString()
    }

    // ---------- últimos vídeos (API oficial; se falhar, feed RSS do canal)
    private fun loadVideos() {
        if (loadingVideos) return
        loadingVideos = true
        if (recentAll.isEmpty()) {
            // mostra na hora a última lista guardada; a internet atualiza em seguida
            val cached = VideoCache.load("recent")
            if (cached.isNotEmpty()) renderVideos(cached)
        }
        Thread {
            var api: List<Video> = try { DataFeed.recent(Config.RECENT_FETCH) } catch (e: Exception) { emptyList() }
            if (api.isEmpty() && Config.YT_API_KEY.isNotBlank()) {
                api = try {
                    YouTubeFeed.fetchRecentUploadsApi(Config.YT_API_KEY, Config.RECENT_FETCH)
                        .filter { it.status == "none" && (it.durationSec == 0 || it.durationSec > Config.SHORTS_MAX_SEC) }
                        .sortedByDescending { it.published }
                } catch (e: Exception) {
                    ErrorLog.log("API", e)
                    emptyList()
                }
            }
            val result: List<Video>? = if (api.isNotEmpty()) api else try {
                YouTubeFeed.fetchChannelVideos()
            } catch (e: Exception) {
                null
            }
            // fileira "W2TV" na tela inicial da TV (live + últimos vídeos)
            if (!result.isNullOrEmpty()) {
                val live = try { DataFeed.get()?.videos?.firstOrNull { it.status == "live" } } catch (e: Exception) { null }
                TvHome.syncChannel(applicationContext, live, result)
            }
            runOnUiThread {
                loadingVideos = false
                if (isFinishing) return@runOnUiThread
                if (result == null) {
                    ErrorLog.log("Rede", "Sem conexão ao carregar Últimos Vídeos")
                    if (recentAll.isEmpty()) {
                        showVideosMessage("Sem conexão. Verifique a internet da TV.", true)
                    } else {
                        Toast.makeText(this, "Sem conexão: mostrando a última lista salva", Toast.LENGTH_SHORT).show()
                    }
                } else if (result.isEmpty()) {
                    if (recentAll.isEmpty()) showVideosMessage("Nenhum vídeo encontrado.", true)
                } else {
                    videosLoaded = true
                    VideoCache.save("recent", result)
                    if (!sameIds(recentAll, result)) renderVideos(result)
                }
            }
            // deixa o catálogo completo (canal + playlists) pronto para a busca
            Catalog.load()
        }.start()
    }

    // ---------- navegação
    private fun openPlayer(videoId: String?, queue: List<Video>? = null) {
        val intent = Intent(this, PlayerActivity::class.java)
        if (videoId != null) intent.putExtra(PlayerActivity.EXTRA_VIDEO_ID, videoId)
        if (videoId != null && queue != null) {
            // fila: a partir do vídeo clicado, o player passa sozinho para os seguintes
            val idx = queue.indexOfFirst { it.id == videoId }
            if (idx >= 0) {
                val sub = queue.subList(idx, minOf(queue.size, idx + 100))
                intent.putExtra(PlayerActivity.EXTRA_QUEUE_IDS, sub.map { it.id }.toTypedArray())
                intent.putExtra(PlayerActivity.EXTRA_QUEUE_TITLES, sub.map { it.title }.toTypedArray())
            }
        }
        startActivity(intent)
    }

    private fun openProgram(name: String, playlistId: String) {
        val intent = Intent(this, ProgramActivity::class.java)
        intent.putExtra(ProgramActivity.EXTRA_NAME, name)
        intent.putExtra(ProgramActivity.EXTRA_PLAYLIST_ID, playlistId)
        startActivity(intent)
    }

    private fun soon() {
        Toast.makeText(this, "Em breve", Toast.LENGTH_SHORT).show()
    }
}
