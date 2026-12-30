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
    private var liveRowWrap: View? = null

    // ---- destaque rotativo, patrocinador e canal 24h
    private class Slide(val kind: Int, val id: String?, val title: String, val badge: String, val meta: String)
    private var slides: List<Slide> = emptyList()
    private var slideIdx = 0
    private var heroFeat: FrameLayout? = null
    private lateinit var featImg: ImageView
    private lateinit var heroBadge: TextView
    private lateinit var heroTitle: TextView
    private lateinit var heroMeta: TextView
    private lateinit var heroDots: LinearLayout
    private lateinit var heroBtnLabel: TextView
    private lateinit var navSponsor: LinearLayout
    private lateinit var tv24Box: LinearLayout
    private lateinit var tv24Title: TextView
    private lateinit var tv24Bar: View
    private var tv24Now: Tv24.Now? = null
    private var heroLiveLabel: TextView? = null
    private var heroLiveIcon: ImageView? = null
    private var curLiveOn = false
    private val rotateR = Runnable { nextSlide() }
    private val tv24TickR = object : Runnable {
        override fun run() { refreshTv24(); handler.postDelayed(this, 60_000L) }
    }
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

    /** Fileiras da tela inicial, na ordem (para o CH ∧/∨ pular de fileira). */
    private val rowCards = ArrayList<LinearLayout>()

    /** Atalhos do controle da TV: CH ∧/∨ pulam de fileira, ≡ abre o menu ☰, busca abre Buscar. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val first = event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0
        // painel de opções aberto: as setas ficam dentro dele
        optBox?.let { box ->
            val k = event.keyCode
            if (k == android.view.KeyEvent.KEYCODE_DPAD_UP || k == android.view.KeyEvent.KEYCODE_DPAD_DOWN ||
                k == android.view.KeyEvent.KEYCODE_DPAD_LEFT || k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (event.action == android.view.KeyEvent.ACTION_DOWN && (k == android.view.KeyEvent.KEYCODE_DPAD_UP || k == android.view.KeyEvent.KEYCODE_DPAD_DOWN)) {
                    val cur = currentFocus
                    val dir = if (k == android.view.KeyEvent.KEYCODE_DPAD_DOWN) View.FOCUS_DOWN else View.FOCUS_UP
                    val next = if (cur != null && isInside(cur, box)) android.view.FocusFinder.getInstance().findNextFocus(box, cur, dir) else null
                    (next ?: if (cur == null || !isInside(cur, box)) optFirst else null)?.requestFocus()
                }
                return true
            }
        }
        // TV: ↑/↓ no conteúdo não entram no menu lateral (para ir ao menu, use ←)
        if (!portrait && event.action == android.view.KeyEvent.ACTION_DOWN &&
            (event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN || event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP)) {
            val side = sideCol
            val cur = currentFocus
            if (side != null && cur != null && !isInside(cur, side)) {
                val dir = if (event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN) View.FOCUS_DOWN else View.FOCUS_UP
                val root = window.decorView as? ViewGroup
                val next = root?.let { android.view.FocusFinder.getInstance().findNextFocus(it, cur, dir) }
                if (next == null || isInside(next, side)) return true
            }
        }
        when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_CHANNEL_UP, android.view.KeyEvent.KEYCODE_CHANNEL_DOWN,
            android.view.KeyEvent.KEYCODE_PAGE_UP, android.view.KeyEvent.KEYCODE_PAGE_DOWN -> {
                if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                    val up = event.keyCode == android.view.KeyEvent.KEYCODE_CHANNEL_UP || event.keyCode == android.view.KeyEvent.KEYCODE_PAGE_UP
                    jumpRow(if (up) -1 else 1)
                }
                return true
            }
            android.view.KeyEvent.KEYCODE_MENU -> {
                if (first) { if (portrait) openDrawer(!drawerOpen()) else sideFirst?.requestFocus() }
                return true
            }
            android.view.KeyEvent.KEYCODE_SEARCH -> {
                if (first) startActivity(Intent(this, SearchActivity::class.java))
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun rowVisible(r: LinearLayout): Boolean {
        if (r.childCount == 0) return false
        var v: View? = r
        while (v != null) {
            if (v.visibility != View.VISIBLE) return false
            v = v.parent as? View
        }
        return true
    }

    private fun jumpRow(dir: Int) {
        val rows = rowCards.filter { rowVisible(it) }
        if (rows.isEmpty()) return
        val cur = rows.indexOfFirst { it.findFocus() != null }
        val target = when {
            cur < 0 -> if (dir > 0) 0 else rows.size - 1
            else -> (cur + dir).coerceIn(0, rows.size - 1)
        }
        if (target == cur) return
        val row = rows[target]
        (0 until row.childCount).map { row.getChildAt(it) }.firstOrNull { it.isFocusable }?.requestFocus()
            ?: row.getChildAt(0).requestFocus()
    }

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
        if (!BuildConfig.UPDATER || Updater.checkedOnce) return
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
        if (portrait) {
            content.addView(buildNav(), lp(MATCH, u(74)))
            content.addView(buildHeroTv(), lp(MATCH, heroImgH16() + u(215))) // mesmo destaque com slides da TV
        } else {
            // TV: destaque grande (texto à esquerda, imagem à direita) + linha "Ao vivo agora" e "Programas"
            content.addView(buildHeroTv(), lp(MATCH, u(600)))
            content.addView(buildLiveProgramsRow(), lp(MATCH, WRAP))
        }

        val (liveRow, liveCards) = makeRow(R.drawable.ic_live, if (portrait) "Em breve" else "Próximas lives", "As próximas lives da W2TV")
        liveRowCards = liveCards
        buildLiveCard() // o card antigo do Ao Vivo virou a capa; a fileira fica só para as lives "Em breve"
        liveRowWrap = liveRow
        liveRow.visibility = View.GONE
        content.addView(liveRow, lp(MATCH, WRAP))

        val (programsRow, programCards) = makeRow(R.drawable.ic_programs, "Programas", "Nossos programas, podcasts e entrevistas exclusivas")
        for ((name, id) in Config.PLAYLISTS) {
            if (id.isBlank()) continue
            programCards.addView(buildProgramCard(name, id), cardLp(u(300), u(126))) // mesmo formato das artes (2,38:1), sem cortar
        }
        if (portrait) content.addView(programsRow, lp(MATCH, WRAP)) // na TV os programas ficam ao lado do "Ao vivo agora"

        val (contWrap, contCards) = makeRow(R.drawable.ic_play, "Continuar assistindo", "Retome de onde você parou")
        continueWrap = contWrap
        continueRow = contCards
        contWrap.visibility = View.GONE
        content.addView(contWrap, lp(MATCH, WRAP))

        val (videosWrap, cards) = makeRow(R.drawable.ic_clapper, "Novos episódios", "Assista aos conteúdos mais recentes da W2TV")
        videosRow = cards
        showVideosMessage("Carregando vídeos...")
        content.addView(videosWrap, lp(MATCH, WRAP))

        val (topWrap, topCards) = makeRow(R.drawable.ic_play, "Top 10 • Mais Vistos", "Os vídeos mais assistidos do canal W2TV")
        topRow = topCards
        showTopMessage("Carregando Top 10...")
        content.addView(topWrap, lp(MATCH, WRAP))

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
        homeContent = scroll
        homeScroll = scroll
        if (!portrait) {
            // TV: menu fixo à esquerda + busca, patrocinador e relógio no canto de cima
            // o menu fica AO LADO do conteúdo: as fileiras começam depois dele e não passam por baixo
            val area = FrameLayout(this).apply { clipChildren = true; clipToPadding = true }
            area.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
            return FrameLayout(this).apply {
                setBackgroundColor(bg)
                addView(area, FrameLayout.LayoutParams(MATCH, MATCH).also { it.leftMargin = SIDE_MIN() })
                // véu escuro por cima do conteúdo quando o menu abre
                sideScrim = View(this@MainActivity).apply {
                    setBackgroundColor(Color.argb(170, 0, 0, 0)); alpha = 0f; visibility = View.GONE
                    // tablet: tocar fora fecha o menu
                    isClickable = true; isFocusable = false
                    setOnClickListener { setSideOpen(false) }
                }
                addView(sideScrim, FrameLayout.LayoutParams(MATCH, MATCH))
                buildTopRight() // não vai para a tela: a lupa e o relógio em cima do destaque saíram (a busca fica no menu)
                addView(buildSidebar(), FrameLayout.LayoutParams(SIDE_MIN(), MATCH, Gravity.START))
                // o menu abre quando o seletor entra nele e fecha quando sai
                viewTreeObserver.addOnGlobalFocusChangeListener { of, nf ->
                    val sc = sideCol ?: return@addOnGlobalFocusChangeListener
                    if (nf == null) return@addOnGlobalFocusChangeListener
                    val inSide = isInside(nf, sc)
                    // vindo do conteúdo, o seletor entra sempre no "Início"
                    if (inSide && (of == null || !isInside(of, sc)) && nf !== sideFirst) { sideFirst?.requestFocus(); return@addOnGlobalFocusChangeListener }
                    setSideOpen(inSide)
                }
                post { setSideOpen(false, anim = false) }
                val bp = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
                bp.topMargin = u(40)
                addView(banner, bp)
            }
        }
        val dw = buildDrawer()
        drawer = dw
        return FrameLayout(this).apply {
            setBackgroundColor(bg)
            addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
            val bp = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            bp.topMargin = u(104)
            addView(banner, bp)
            addView(dw, FrameLayout.LayoutParams(MATCH, MATCH))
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
        if (optPanel != null) closeOptions()
        else if (drawerOpen()) openDrawer(false)
        else if (alertBanner.visibility == View.VISIBLE) hideLiveAlert() else super.onBackPressed()
    }

    // ---- barra superior: logo, Início, Buscar, Configurações, relógio
    private fun buildNav(): View {
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.w2tv_logo)
            scaleType = ImageView.ScaleType.FIT_START
            setColorFilter(Color.WHITE) // logo branca
        }
        val clock = TextClock(this).apply {
            format24Hour = "HH:mm"
            format12Hour = "HH:mm"
            setTextColor(muted)
            typeface = Typeface.DEFAULT_BOLD
            px(26)
        }
        hamb = HambView(this).apply {
            isFocusable = true
            isClickable = true
            contentDescription = "Menu"
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { setColor(yellow); cornerRadius = u(12).toFloat() })
                addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
            }
            setOnClickListener { openDrawer(true) }
        }
        return LinearLayout(this).apply {
            clipChildren = false
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.rgb(16, 18, 28))
            setPadding(u(52), 0, u(60), 0)
            addView(hamb, lp(u(54), u(54)))
            addView(logo, lp(u(130), u(46)).also { it.leftMargin = u(14) })
            addView(View(this@MainActivity), lp(0, 1).also { it.weight = 1f })
            navSponsor = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(u(11), u(5), u(9), u(5))
                background = GradientDrawable().apply {
                    setColor(Color.argb(255, 22, 26, 40)); cornerRadius = u(9).toFloat()
                    setStroke(Math.max(1, u(1)), Color.argb(60, 255, 255, 255))
                }
                visibility = View.GONE
            }
            addView(navSponsor, lp(WRAP, WRAP).also { it.rightMargin = u(24) })
            addView(clock)
        }
    }

    /** Ícone ☰ (três linhas): brancas; pretas quando o seletor está em cima. */
    private inner class HambView(c: android.content.Context) : View(c) {
        private val pnt = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { strokeCap = android.graphics.Paint.Cap.ROUND }
        override fun onDraw(cv: android.graphics.Canvas) {
            super.onDraw(cv)
            pnt.color = if (isFocused) Color.BLACK else Color.WHITE
            pnt.strokeWidth = u(3).toFloat()
            val w = u(26).toFloat(); val x0 = (width - w) / 2; val cy = height / 2f; val g = u(8).toFloat()
            for (k in -1..1) cv.drawLine(x0, cy + k * g, x0 + w, cy + k * g, pnt)
        }
        override fun onFocusChanged(gain: Boolean, dir: Int, prev: android.graphics.Rect?) { super.onFocusChanged(gain, dir, prev); invalidate() }
    }

    // ---------- menu lateral (☰)
    private lateinit var hamb: View
    private var drawer: FrameLayout? = null
    private var drawerPanel: LinearLayout? = null
    private var homeContent: ViewGroup? = null

    private fun buildDrawer(): FrameLayout {
        val red = Color.rgb(242, 107, 107)
        val textW = Color.rgb(241, 243, 247)
        val grey = Color.rgb(139, 147, 165)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(18), u(20), u(18), u(24))
        }
        fun focusBg() = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                setColor(Color.argb(26, 255, 255, 255)); cornerRadius = u(10).toFloat(); setStroke(Math.max(2, u(2)), yellow)
            })
            addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
        }
        fun divider() = panel.addView(View(this).apply { setBackgroundColor(Color.argb(28, 255, 255, 255)) },
            lp(MATCH, Math.max(1, u(1))).also { it.topMargin = u(8); it.bottomMargin = u(8); it.leftMargin = u(4); it.rightMargin = u(4) })
        fun header(label: String) = panel.addView(TextView(this).apply {
            text = label.uppercase(); px(15); letterSpacing = 0.06f; typeface = Typeface.DEFAULT_BOLD; setTextColor(grey)
            setPadding(u(10), u(12), u(10), u(4))
        }, lp(MATCH, WRAP))
        fun item(icon: Int, label: String, color: Int = textW, sub: Boolean = false, badge: String? = null, onClick: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                isClickable = true
                background = focusBg()
                setPadding(if (sub) u(18) else u(10), u(11), u(10), u(11))
                addView(ImageView(this@MainActivity).apply { setImageResource(icon); setColorFilter(color) }, lp(if (sub) u(22) else u(24), if (sub) u(22) else u(24)))
                addView(TextView(this@MainActivity).apply {
                    text = label; setTextColor(color); typeface = Typeface.DEFAULT_BOLD; px(if (sub) 21 else 22)
                }, LinearLayout.LayoutParams(0, WRAP, 1f).also { it.leftMargin = u(16) })
                if (badge != null) addView(TextView(this@MainActivity).apply {
                    text = badge; setTextColor(color); typeface = Typeface.DEFAULT_BOLD; px(16)
                    setPadding(u(10), u(3), u(10), u(3))
                    background = GradientDrawable().apply { setColor(Color.argb(46, 229, 36, 43)); cornerRadius = u(14).toFloat() }
                }, lp(WRAP, WRAP))
                setOnClickListener { openDrawer(false, focusHamb = false); onClick() }
            }
            panel.addView(row, lp(MATCH, WRAP))
        }
        // topo: logo + ✕
        panel.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(6), 0, 0, u(8))
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.w2tv_logo); setColorFilter(Color.WHITE); scaleType = ImageView.ScaleType.FIT_START
            }, LinearLayout.LayoutParams(0, u(36), 1f))
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_m_close); setColorFilter(Color.rgb(207, 213, 226))
                setPadding(u(9), u(9), u(9), u(9))
                isFocusable = true; isClickable = true
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(40, 255, 255, 255)); setStroke(Math.max(2, u(2)), yellow) })
                    addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
                }
                setOnClickListener { openDrawer(false) }
            }, lp(u(44), u(44)))
        }, lp(MATCH, WRAP))
        divider()
        item(R.drawable.ic_m_home, "Início") { liveButton.requestFocus() }
        item(R.drawable.ic_m_live, "AO VIVO", color = red, badge = "24h") { if (!curLiveOn && tv24Now != null) openTv24() else openPlayer(liveVideoId) }
        item(R.drawable.ic_m_search, "Buscar") { startActivity(Intent(this, SearchActivity::class.java)) }
        item(R.drawable.ic_m_list, "Minha Lista") {
            if (myListWrap.visibility == View.VISIBLE) jumpToRow(myListRow)
            else Toast.makeText(this, "Sua lista está vazia. Use o + para salvar vídeos.", Toast.LENGTH_SHORT).show()
        }
        divider()
        header("Programação")
        val progIcons = listOf(R.drawable.ic_m_mic, R.drawable.ic_m_screen, R.drawable.ic_m_inv, R.drawable.ic_m_chat)
        Config.PLAYLISTS.forEachIndexed { i, (name, id) ->
            if (id.isNotBlank()) item(progIcons.getOrElse(i) { R.drawable.ic_m_screen }, name, sub = true) { openProgram(name, id) }
        }
        divider()
        header("Sobre a W2TV")
        item(R.drawable.ic_m_gear, "Configurações") { startActivity(Intent(this, SettingsActivity::class.java)) }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            background = GradientDrawable().apply {
                setColor(Color.rgb(15, 18, 27))
                val r = u(18).toFloat(); cornerRadii = floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
            }
            elevation = u(12).toFloat()
            addView(panel)
        }
        drawerPanel = panel
        return FrameLayout(this).apply {
            setBackgroundColor(Color.argb(170, 0, 0, 0))
            isClickable = true
            setOnClickListener { openDrawer(false) }
            addView(scroll, FrameLayout.LayoutParams(u(380), MATCH, Gravity.START))
            visibility = View.GONE
        }
    }

    private fun jumpToRow(r: LinearLayout) {
        (0 until r.childCount).map { r.getChildAt(it) }.firstOrNull { it.isFocusable }?.requestFocus()
    }

    private fun drawerOpen() = drawer?.visibility == View.VISIBLE

    private fun openDrawer(on: Boolean, focusHamb: Boolean = true) {
        val d = drawer ?: return
        val panel = (d.getChildAt(0))
        if (on) {
            homeContent?.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            d.visibility = View.VISIBLE
            d.alpha = 0f; d.animate().alpha(1f).setDuration(180).start()
            panel.translationX = -u(380).toFloat(); panel.animate().translationX(0f).setDuration(220).start()
            drawerPanel?.let { p -> (0 until p.childCount).map { p.getChildAt(it) }.firstOrNull { it.isFocusable }?.requestFocus() }
        } else {
            homeContent?.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            d.animate().alpha(0f).setDuration(150).withEndAction { d.visibility = View.GONE }.start()
            if (focusHamb) hamb.requestFocus()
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
            maxLines = 1
            // em pé (celular) não cabe tudo: só o botão da tela atual mostra o nome
            if (portrait && !selected) visibility = View.GONE
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            if (portrait && !selected) setPadding(u(20), 0, u(20), 0) else setPadding(u(24), 0, u(28), 0)
            isFocusable = true
            isClickable = true
            background = navBg(selected)
            addView(iconView, lp(u(32), u(32)))
            val tl = lp(WRAP, WRAP)
            tl.leftMargin = u(12)
            addView(labelView, tl)
            contentDescription = label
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
    private fun buildHero(): View = buildHeroBanner() // capa fixa (o destaque rotativo foi retirado)

    /**
     * Destaque rotativo (TV): à direita a capa do vídeo, à esquerda selo, título e o botão.
     * Troca sozinho a cada 8 s: canal 24h/live, último episódio e o último de cada programa.
     */
    private fun buildHeroFeatured(): View {
        val h = u(352)
        val imgW = h * 16 / 9
        featImg = ImageView(this).apply {
            setImageResource(R.drawable.hero_banner)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        val fadeL = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(bg, Color.argb(0, 8, 11, 18)))
        }
        val fadeB = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.argb(0, 8, 11, 18), bg))
        }
        heroBadge = TextView(this).apply {
            setTextColor(Color.BLACK)
            typeface = Typeface.DEFAULT_BOLD
            px(18)
            letterSpacing = 0.06f
            setPadding(u(12), u(5), u(12), u(5))
            background = GradientDrawable().apply { setColor(yellow); cornerRadius = u(6).toFloat() }
        }
        heroTitle = TextView(this).apply {
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(44)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 0.95f)
        }
        heroMeta = TextView(this).apply {
            setTextColor(muted)
            px(22)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val playIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_play)
            setColorFilter(Color.BLACK)
        }
        heroBtnLabel = TextView(this).apply {
            text = "ASSISTIR AO VIVO"
            setTextColor(Color.BLACK)
            typeface = Typeface.DEFAULT_BOLD
            px(30)
        }
        liveButton = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            background = liveButtonBg()
            setPadding(u(40), 0, u(44), 0)
            addView(playIcon, lp(u(30), u(30)))
            addView(heroBtnLabel, lp(WRAP, WRAP).also { it.leftMargin = u(16) })
            setOnClickListener { heroAction() }
            setOnFocusChangeListener { v, focused ->
                val sc = if (focused) 1.06f else 1f
                v.animate().scaleX(sc).scaleY(sc).setDuration(120).start()
            }
        }
        tagline = TextView(this) // usado pela live; aqui o selo e o título fazem esse papel
        heroDots = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            addView(heroBadge, lp(WRAP, WRAP))
            addView(heroTitle, lp(MATCH, WRAP).also { it.topMargin = u(12) })
            addView(heroMeta, lp(MATCH, WRAP).also { it.topMargin = u(8) })
            addView(liveButton, lp(WRAP, u(68)).also { it.topMargin = u(20) })
            addView(heroDots, lp(WRAP, u(16)).also { it.topMargin = u(18) })
        }
        heroTitle.text = "W2TV"
        heroBadge.text = "AO VIVO"
        heroMeta.text = "Sinal ao vivo da W2TV"
        return FrameLayout(this).apply {
            clipChildren = false
            setBackgroundColor(bg)
            addView(featImg, FrameLayout.LayoutParams(imgW, h, Gravity.END or Gravity.TOP))
            addView(fadeL, FrameLayout.LayoutParams(u(300), h, Gravity.END or Gravity.TOP).also { it.rightMargin = imgW - u(300) })
            addView(fadeB, FrameLayout.LayoutParams(MATCH, u(70), Gravity.BOTTOM))
            addView(col, FrameLayout.LayoutParams(u(760), WRAP, Gravity.START or Gravity.TOP).also {
                it.leftMargin = u(62); it.topMargin = u(26)
            })
            heroFeat = this
        }
    }

    private fun heroAction() {
        val sl = slides.getOrNull(slideIdx)
        when {
            sl == null || sl.kind == 0 -> openPlayer(liveVideoId)
            sl.kind == 1 -> openTv24()
            else -> openPlayer(sl.id, recentAll.takeIf { list -> list.any { it.id == sl.id } })
        }
    }

    private fun showSlide(i: Int, anim: Boolean) {
        val sl = slides.getOrNull(i) ?: return
        slideIdx = i
        heroBadge.text = sl.badge
        heroBadge.background = GradientDrawable().apply {
            setColor(if (sl.kind == 0) Color.rgb(214, 32, 32) else yellow); cornerRadius = u(6).toFloat()
        }
        heroBadge.setTextColor(if (sl.kind == 0) Color.WHITE else Color.BLACK)
        heroTitle.text = sl.title
        heroMeta.text = sl.meta
        heroBtnLabel.text = when (sl.kind) { 0 -> "ASSISTIR AO VIVO"; 1 -> "ASSISTIR AGORA"; else -> "ASSISTIR" }
        heroDots.removeAllViews()
        for (k in slides.indices) {
            heroDots.addView(View(this).apply {
                background = GradientDrawable().apply {
                    setColor(if (k == i) yellow else Color.argb(90, 255, 255, 255)); cornerRadius = u(4).toFloat()
                }
            }, lp(if (k == i) u(46) else u(12), u(7)).also { it.rightMargin = u(8) })
        }
        val id = sl.id
        if (id != null) {
            if (anim) featImg.animate().alpha(0.15f).setDuration(180).start()
            Thumbs.loadUrl("https://i.ytimg.com/vi/$id/maxresdefault.jpg", "https://i.ytimg.com/vi/$id/hqdefault.jpg") { bmp ->
                if (slides.getOrNull(slideIdx)?.id != id) return@loadUrl
                featImg.setImageBitmap(bmp)
                featImg.animate().alpha(1f).setDuration(300).start()
            }
        } else {
            featImg.setImageResource(R.drawable.hero_banner); featImg.alpha = 1f
        }
        handler.removeCallbacks(rotateR)
        if (slides.size > 1) handler.postDelayed(rotateR, 8_000L)
    }

    private fun nextSlide() {
        if (!running || slides.size < 2) return
        showSlide((slideIdx + 1) % slides.size, true)
    }

    /** Monta os destaques (em thread: lê a lista do site). */
    private fun rebuildSlides() {
        if (heroFeat == null) return
        val liveOn = curLiveOn
        val liveId = liveVideoId
        Thread {
            val list = ArrayList<Slide>()
            val cfg = DataFeed.cfg()
            if (liveOn) {
                val t = liveId?.let { DataFeed.find(it)?.title } ?: "W2TV ao vivo"
                list.add(Slide(0, liveId, t, "● AO VIVO AGORA", "Transmissão ao vivo da W2TV"))
            } else if (cfg.tv24On) {
                val now = try { Tv24.now(cfg) } catch (e: Exception) { null }
                if (now != null) {
                    val next = now.list.getOrNull(1)
                    list.add(Slide(1, now.current.id, now.current.title, cfg.tv24Name.uppercase() + " • NO AR",
                        "Termina em ${now.remainingMin()} min" + (next?.let { "  •  A seguir: " + it.title } ?: "")))
                }
            }
            val seen = HashSet<String>()
            list.forEach { it.id?.let { id -> seen.add(id) } }
            val recent = try { DataFeed.recent(5) } catch (e: Exception) { emptyList() }
            recent.firstOrNull()?.let {
                if (seen.add(it.id)) list.add(Slide(2, it.id, it.title, "NOVO EPISÓDIO", metaOf(it)))
            }
            for ((name, pid) in Config.PLAYLISTS) {
                if (list.size >= 5 || pid.isBlank()) continue
                val v = try {
                    DataFeed.playlist(pid).maxByOrNull { YouTubeFeed.parseIso(it.published) }
                } catch (e: Exception) { null } ?: continue
                if (seen.add(v.id)) list.add(Slide(2, v.id, v.title, name.uppercase(), metaOf(v)))
            }
            runOnUiThread {
                if (isFinishing || list.isEmpty()) return@runOnUiThread
                val keep = slides.getOrNull(slideIdx)?.id
                slides = list
                val idx = list.indexOfFirst { it.id == keep }.takeIf { it >= 0 && !liveOn } ?: 0
                showSlide(idx, false)
            }
        }.start()
    }

    private fun metaOf(v: Video): String {
        val d = v.durationSec
        val dur = if (d >= 3600) "${d / 3600}h ${(d % 3600) / 60}min" else if (d > 0) "${d / 60} min" else ""
        val t = YouTubeFeed.parseIso(v.published)
        val date = if (t > 0) java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale("pt", "BR")).format(java.util.Date(t)) else ""
        return listOf(dur, date).filter { it.isNotEmpty() }.joinToString("  •  ")
    }

    /** Patrocinador na barra de cima (logo vinda do site). */
    private fun loadSponsor() {
        val c = DataFeed.cfg()
        // selo "Oferecimento" retirado de todas as versões (TV e celular)
        if (true || !c.sponsorOn || c.sponsorImg.isEmpty()) { navSponsor.visibility = View.GONE; return }
        SponsorImg.load(this, c.sponsorImg) { bmp ->
            if (isFinishing) return@load
            navSponsor.removeAllViews()
            navSponsor.addView(TextView(this).apply {
                text = c.sponsorLabel.uppercase()
                setTextColor(muted)
                typeface = Typeface.DEFAULT_BOLD
                px(12)
                letterSpacing = 0.1f
            })
            val h = u(22)
            val w = (h * bmp.width / Math.max(1, bmp.height)).coerceAtMost(u(170))
            navSponsor.addView(ImageView(this).apply {
                setImageBitmap(bmp)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = c.sponsorName
            }, lp(w, h).also { it.leftMargin = u(9) })
            navSponsor.visibility = View.VISIBLE
        }
    }

    /** Botão da capa: "AO VIVO AGORA" (vermelho, piscando) na live; fora dela, "ASSISTIR W2TV 24H". */
    private var liveBtnState = -1
    private fun updateLiveButton() {
        if (!portrait) return // na TV o destaque novo cuida do botão (fillHeroTv)
        val label = heroLiveLabel ?: return
        val st = when { curLiveOn -> 0; tv24Now != null -> 1; else -> 2 }
        if (st == liveBtnState) return
        liveBtnState = st
        val red = Color.rgb(229, 36, 43)
        val fg = if (st == 0) Color.WHITE else Color.BLACK
        label.text = when (st) {
            0 -> "ASSISTIR AO VIVO"
            1 -> "ASSISTIR AGORA"
            else -> "ASSISTIR AO VIVO"
        }
        label.setTextColor(fg)
        heroLiveIcon?.setColorFilter(fg)
        liveButton.background = liveButtonBg(if (st == 0) red else yellow)
        heroLiveIcon?.animate()?.cancel()
        heroLiveIcon?.alpha = 1f
        if (st == 0) pulseIcon()
    }
    private fun pulseIcon() {
        val ic = heroLiveIcon ?: return
        if (liveBtnState != 0 || isFinishing) return
        ic.animate().alpha(if (ic.alpha > 0.5f) 0.25f else 1f).setDuration(700).withEndAction { pulseIcon() }.start()
    }

    /** Card "W2TV 24h • Agora" na fileira Ao Vivo (quando não tem live). */
    private fun refreshTv24() {
        if (!::tv24Box.isInitialized) return
        Thread {
            val cfg = DataFeed.cfg()
            val now = if (cfg.tv24On) try { Tv24.now(cfg) } catch (e: Exception) { null } else null
            val heroId = if (curLiveOn) liveVideoId else now?.current?.id
            val pi = try { progIndexOf(heroId) } catch (e: Exception) { -1 }
            // TV: o destaque mostra a live, a live agendada (até 2 h antes) ou o episódio mais novo
            val latest = try {
                // destaque: a última LIVE publicada (se não achar, o vídeo mais novo)
                DataFeed.recent(60).let { l ->
                    val ok = l.filter { it.status != "live" && it.status != "upcoming" && it.durationSec > Config.SHORTS_MAX_SEC }
                    heroLives = ok.filter { it.wasLive }.take(3)
                    ok.firstOrNull { it.wasLive }
                }
            } catch (e: Exception) { null }
            val soon = upcomingList.filter { val st = YouTubeFeed.parseIso(it.startTime); st > System.currentTimeMillis() - 10 * 60_000L && st - System.currentTimeMillis() < 2 * 3600_000L }
                .minByOrNull { YouTubeFeed.parseIso(it.startTime) }
            val heroV = if (curLiveOn) liveVideo else soon ?: latest
            val hpi = try { progIndexOf(heroV?.id) } catch (e: Exception) { -1 }
            val npi = try { progIndexOf(now?.current?.id) } catch (e: Exception) { -1 }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                tv24Now = now
                updateLiveButton()
                fillHero(now, pi)
                fillHeroTv(now, npi, latest, soon, hpi)
                if (now == null || curLiveOn) { tv24Box.visibility = View.GONE; return@runOnUiThread }
                tv24Title.text = now.current.title
                (tv24Bar.layoutParams as? FrameLayout.LayoutParams)?.let {
                    it.width = (u(220) * now.progress()).toInt().coerceAtLeast(u(4)); tv24Bar.layoutParams = it
                }
                tv24Box.visibility = View.VISIBLE
            }
        }.start()
    }

    /** Abre o canal 24h no ponto da grade de agora. */
    private fun openTv24() {
        Thread {
            val cfg = DataFeed.cfg()
            val now = try { Tv24.now(cfg) } catch (e: Exception) { null }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (now == null) { openPlayer(null); return@runOnUiThread }
                val intent = Intent(this, PlayerActivity::class.java)
                intent.putExtra(PlayerActivity.EXTRA_VIDEO_ID, now.current.id)
                intent.putExtra(PlayerActivity.EXTRA_QUEUE_IDS, now.list.map { it.id }.toTypedArray())
                intent.putExtra(PlayerActivity.EXTRA_QUEUE_TITLES, now.list.map { it.title }.toTypedArray())
                intent.putExtra(PlayerActivity.EXTRA_QUEUE_TIMES, now.times().toTypedArray())
                intent.putExtra(PlayerActivity.EXTRA_START_SEC, now.offsetSec)
                intent.putExtra(PlayerActivity.EXTRA_TV24, true)
                startActivity(intent)
            }
        }.start()
    }

    // ---------- capa nova: card grande com o que está passando agora (live ou W2TV 24h)
    private lateinit var hxBg: ImageView
    private lateinit var hxTag: TextView
    private lateinit var hxHr: TextView
    private lateinit var hxPg: TextView
    private lateinit var hxProg: TextView
    private lateinit var hxTitle: TextView
    private lateinit var hxNext: TextView
    private lateinit var hxBarW: FrameLayout
    private lateinit var hxBar: View
    private lateinit var hxList: TextView
    private lateinit var hxInfo: TextView
    private lateinit var hxPeek: ImageView
    private var hxVideo: Video? = null
    private var hxProgIdx = -1
    private var hxBgId: String? = null
    private var hxPeekId: String? = null
    private var liveVideo: Video? = null

    private fun pill(color: Int, txtColor: Int): TextView = TextView(this).apply {
        setTextColor(txtColor)
        typeface = Typeface.DEFAULT_BOLD
        px(14)
        setPadding(u(8), u(3), u(8), u(3))
        background = GradientDrawable().apply { setColor(color); cornerRadius = u(5).toFloat() }
    }

    private fun roundBtn(label: String, italic: Boolean, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        typeface = if (italic) Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC) else Typeface.DEFAULT
        px(if (italic) 20 else 26)
        isFocusable = true
        isClickable = true
        setTextColor(android.content.res.ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(Color.BLACK, Color.WHITE)))
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) })
            addState(intArrayOf(), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(46, 255, 255, 255)) })
        }
        setOnClickListener { onClick() }
        setOnFocusChangeListener { v, f -> val sc = if (f) 1.1f else 1f; v.animate().scaleX(sc).scaleY(sc).setDuration(120).start() }
    }

    private fun buildHeroBanner(): View {
        val sw = resources.displayMetrics.widthPixels
        val dark = Color.rgb(5, 7, 13)
        val card = FrameLayout(this).apply { setBackgroundColor(dark) }
        roundClip(card, u(22))
        hxBg = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageResource(R.drawable.live_card) }
        // em pé (celular): imagem em cima (16:9) e as informações embaixo, sem nada por cima da imagem
        card.addView(hxBg, if (portrait) FrameLayout.LayoutParams(MATCH, heroImgH16(), Gravity.TOP) else FrameLayout.LayoutParams(MATCH, MATCH))
        card.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(Color.argb(240, 5, 7, 13), Color.argb(150, 5, 7, 13), Color.TRANSPARENT, Color.TRANSPARENT))
        }, FrameLayout.LayoutParams(MATCH, MATCH))

        hxTag = pill(Color.rgb(229, 36, 43), Color.WHITE)
        hxPg = pill(Color.rgb(27, 111, 245), Color.WHITE)
        hxHr = pill(Color.argb(40, 255, 255, 255), Color.rgb(230, 233, 240))
        val tags = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(hxTag, lp(WRAP, WRAP))
            addView(hxPg, lp(WRAP, WRAP).also { it.leftMargin = u(6) })
            addView(hxHr, lp(WRAP, WRAP).also { it.leftMargin = u(6) })
        }
        hxProg = TextView(this).apply { setTextColor(yellow); typeface = Typeface.DEFAULT_BOLD; px(18); letterSpacing = 0.14f }
        hxTitle = TextView(this).apply {
            text = "W2TV"; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; px(26)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }
        hxNext = TextView(this).apply { setTextColor(Color.rgb(195, 202, 216)); px(17); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        hxBarW = FrameLayout(this).apply { background = GradientDrawable().apply { setColor(Color.argb(80, 255, 255, 255)); cornerRadius = u(3).toFloat() } }
        hxBar = View(this).apply { background = GradientDrawable().apply { setColor(Color.rgb(229, 36, 43)); cornerRadius = u(3).toFloat() } }
        hxBarW.addView(hxBar, FrameLayout.LayoutParams(u(4), MATCH))

        // botão principal (o mesmo "liveButton" de antes: o controle começa nele)
        val playIcon = ImageView(this).apply { setImageResource(R.drawable.ic_play); setColorFilter(Color.BLACK) }
        val playLabel = TextView(this).apply { text = "ASSISTIR AGORA"; setTextColor(Color.BLACK); typeface = Typeface.DEFAULT_BOLD; px(17) }
        heroLiveLabel = playLabel
        heroLiveIcon = playIcon
        liveBtnState = -1
        liveButton = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            background = liveButtonBg()
            setPadding(u(18), 0, u(22), 0)
            addView(playIcon, lp(u(16), u(16)))
            addView(playLabel, lp(WRAP, WRAP).also { it.leftMargin = u(9) })
            setOnClickListener { if (!curLiveOn && tv24Now != null) openTv24() else openPlayer(liveVideoId) }
            setOnFocusChangeListener { v, focused -> val sc = if (focused) 1.05f else 1f; v.animate().scaleX(sc).scaleY(sc).setDuration(120).start() }
        }
        hxList = roundBtn("+", false) {
            val v = hxVideo ?: return@roundBtn
            val on = MyList.toggle(v.id, v.title)
            hxList.text = if (on) "✓" else "+"
            Toast.makeText(this, if (on) "Adicionado à Minha Lista" else "Removido da Minha Lista", Toast.LENGTH_SHORT).show()
            refreshMyList()
        }
        hxInfo = roundBtn("i", true) {
            val i = hxProgIdx
            if (i >= 0) { val (n, id) = Config.PLAYLISTS[i]; openProgram(n, id) }
        }
        val btns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            addView(liveButton, lp(WRAP, u(46)))
            addView(hxList, lp(u(46), u(46)).also { it.leftMargin = u(10) })
            addView(hxInfo, lp(u(46), u(46)).also { it.leftMargin = u(10) })
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            // botões em cima; embaixo, as informações da programação (estilo Globoplay)
            addView(btns, lp(WRAP, WRAP))
            addView(tags, lp(WRAP, WRAP).also { it.topMargin = u(16) })
            addView(hxTitle, lp(MATCH, WRAP).also { it.topMargin = u(6) })
            // barra de progresso + "A seguir" embaixo do nome do vídeo no ar
            addView(hxBarW, lp(u(300), u(5)).also { it.topMargin = u(10) })
            addView(hxNext, lp(MATCH, WRAP).also { it.topMargin = u(8) })
        }
        card.clipChildren = false
        card.addView(col, FrameLayout.LayoutParams(if (portrait) MATCH else (sw * 0.6f).toInt(), WRAP, Gravity.BOTTOM or Gravity.START).also {
            it.leftMargin = if (portrait) u(26) else u(34); it.rightMargin = if (portrait) u(26) else 0; it.bottomMargin = u(26)
        })

        hxPeek = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0.5f; setBackgroundColor(Color.rgb(20, 26, 38)) }
        roundClip(hxPeek, u(22))
        // os antigos (texto ao lado do botão): continuam existindo, mas escondidos
        tagline = TextView(this).apply { visibility = View.GONE }
        fillHero(null, -1)
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(u(62), u(8), 0, u(8))
            addView(card, LinearLayout.LayoutParams(0, MATCH, 1f))
            if (portrait) setPadding(u(31), u(8), u(31), u(8))
            else addView(hxPeek, LinearLayout.LayoutParams(u(58), MATCH).also { it.leftMargin = u(14) })
        }
    }

    // =====================================================================
    // LAYOUT DA TV: menu lateral + destaque + "Ao vivo agora" e "Programas"
    // =====================================================================
    private var homeScroll: ScrollView? = null
    private var sideFirst: View? = null
    private var sideCol: View? = null
    private var sideScrim: View? = null
    private var sideLogo: ImageView? = null
    private val sideLabels = ArrayList<TextView>()
    private var sideCurrent: View? = null
    private var sideGrad: android.graphics.drawable.Drawable? = null
    private var sideSolid: android.graphics.drawable.Drawable? = null
    private var sideOpen = true
    private var sideAnim: android.animation.ValueAnimator? = null
    private fun CONTENT_L() = u(56) // margem do conteúdo depois do menu
    private fun SIDE_MIN() = u(96)   // menu fechado: só os ícones
    private fun SIDE_MAX() = u(300)  // menu aberto: ícones + nomes

    /** Abre/fecha o menu lateral (abre por cima do conteúdo, com o fundo escurecido). */
    private fun setSideOpen(open: Boolean, anim: Boolean = true) {
        val col = sideCol ?: return
        if (open == sideOpen && anim) return
        sideOpen = open
        sideAnim?.cancel()
        val from = col.layoutParams.width
        val to = if (open) SIDE_MAX() else SIDE_MIN()
        for (l in sideLabels) { l.animate().cancel(); if (open) { l.visibility = View.VISIBLE; l.alpha = 0f; l.animate().alpha(1f).setStartDelay(90).setDuration(160).start() } else { l.alpha = 0f; l.visibility = View.GONE } }
        sideCurrent?.background = if (open) sideGrad else sideSolid
        sideLogo?.layoutParams = (sideLogo?.layoutParams as LinearLayout.LayoutParams).also { it.width = if (open) u(140) else u(64) }
        sideScrim?.let { s ->
            s.animate().cancel()
            if (open) { s.visibility = View.VISIBLE; s.animate().alpha(1f).setDuration(200).start() }
            else s.animate().alpha(0f).setDuration(180).withEndAction { s.visibility = View.GONE }.start()
        }
        if (!anim) { col.layoutParams = col.layoutParams.also { it.width = to }; return }
        sideAnim = android.animation.ValueAnimator.ofInt(from, to).apply {
            duration = 200
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { va -> col.layoutParams = col.layoutParams.also { it.width = va.animatedValue as Int } }
            start()
        }
    }
    private fun isInside(v: View, parent: View): Boolean {
        var p: android.view.ViewParent? = v.parent
        if (v === parent) return true
        while (p != null) { if (p === parent) return true; p = p.parent }
        return false
    }
    private var sideLiveDot: View? = null
    private var upcomingList: List<Video> = emptyList()
    private var firstProgCard: View? = null

    private lateinit var tvImg: ImageView
    private lateinit var tvKick: TextView
    private lateinit var tvTitle: TextView
    private lateinit var tvSoon: LinearLayout
    private lateinit var tvSoonTxt: TextView
    private lateinit var tvMeta: TextView
    private lateinit var tvBtn1Icon: ImageView
    private lateinit var tvBtn1Label: TextView
    private lateinit var tvBtn2: LinearLayout
    private lateinit var tvBtn2Icon: ImageView
    private lateinit var tvBtn2Label: TextView
    private lateinit var tvBtn3: LinearLayout
    private var tvAction1: () -> Unit = { openTv24() }
    private var tvAction2: () -> Unit = {}
    private var tvHeroVideo: Video? = null
    private var tvHeroProg = -1
    private var tvImgId: String? = null
    private var tvImgOk = false

    private lateinit var lvImg: ImageView
    private lateinit var lvBadge: TextView
    private lateinit var lvTitle: TextView
    private lateinit var lvSub: TextView
    private lateinit var lvBar: View
    private lateinit var lvBarW: FrameLayout
    private var lvImgId: String? = null

    private val tvTxt = Color.rgb(242, 244, 248)
    private val tvMuted = Color.rgb(174, 181, 195)
    private val liveRed = Color.rgb(229, 36, 43)

    private fun ring(fill: Int, radius: Int, stroke: Int = Color.WHITE): StateListDrawable = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
            setColor(fill); cornerRadius = radius.toFloat(); setStroke(Math.max(2, u(3)), stroke)
        })
        addState(intArrayOf(), GradientDrawable().apply { setColor(fill); cornerRadius = radius.toFloat() })
    }

    /** Menu fixo à esquerda (Início com degradê amarelo). */
    private fun buildSidebar(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(14), u(50), u(14), u(40))
            background = android.graphics.drawable.LayerDrawable(arrayOf(
                ColorDrawable(Color.rgb(7, 9, 14)),
                GradientDrawable(GradientDrawable.Orientation.RIGHT_LEFT, intArrayOf(Color.argb(22, 255, 255, 255), Color.TRANSPARENT)).apply { }
            )).apply { setLayerInset(1, 0, 0, 0, 0) }
        }
        sideLogo = ImageView(this).apply {
            setImageResource(R.drawable.w2tv_logo); setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.FIT_START
        }
        col.addView(sideLogo, lp(u(140), u(44)).also { it.leftMargin = u(4); it.bottomMargin = u(56) })
        fun item(icon: Int, label: String, current: Boolean = false, red: Boolean = false, onClick: () -> Unit): LinearLayout {
            val idle = when { current -> Color.rgb(11, 13, 18); red -> Color.rgb(255, 111, 111); else -> tvMuted }
            val iv = ImageView(this).apply { setImageResource(icon); setColorFilter(idle) }
            val tv = TextView(this).apply {
                text = label; px(20); setTextColor(idle)
                typeface = if (current) Typeface.DEFAULT_BOLD else Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                isClickable = true
                setPadding(u(21), 0, u(14), 0)
                val r = u(12).toFloat()
                val grad = { GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(
                    yellow, yellow, Color.argb(217, 255, 201, 40), Color.argb(153, 255, 201, 40), Color.argb(60, 255, 201, 40), Color.TRANSPARENT)).apply { cornerRadius = r } }
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused),
                        if (current) android.graphics.drawable.LayerDrawable(arrayOf(grad(), GradientDrawable().apply { cornerRadius = r; setStroke(Math.max(2, u(3)), Color.WHITE) }))
                        else GradientDrawable().apply { setColor(Color.argb(36, 255, 255, 255)); cornerRadius = r; setStroke(Math.max(2, u(2)), yellow) })
                    addState(intArrayOf(), if (current) grad() else ColorDrawable(Color.TRANSPARENT))
                }
                addView(iv, lp(u(26), u(26)))
                addView(tv, LinearLayout.LayoutParams(0, WRAP, 1f).also { it.leftMargin = u(18) })
                sideLabels.add(tv)
                if (current) { sideCurrent = this; sideGrad = background; sideSolid = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { setColor(yellow); cornerRadius = r; setStroke(Math.max(2, u(3)), Color.WHITE) })
                    addState(intArrayOf(), GradientDrawable().apply { setColor(yellow); cornerRadius = r }) } }
                setOnFocusChangeListener { _, f ->
                    if (!current) { val c = if (f) Color.WHITE else idle; tv.setTextColor(c); iv.setColorFilter(c) }
                }
                setOnClickListener { if (isInTouchMode && sideOpen) setSideOpen(false); onClick() }
            }
        }
        // Buscar fica em cima do Início (mas ao entrar no menu o seletor cai no Início)
        val busca = item(R.drawable.ic_m_search, "Buscar") { startActivity(Intent(this, SearchActivity::class.java)) }
        col.addView(busca, lp(MATCH, u(56)).also { it.bottomMargin = u(4) })
        val home = item(R.drawable.ic_m_home, "Início", current = true) { homeScroll?.smoothScrollTo(0, 0); liveButton.requestFocus() }
        sideFirst = home
        col.addView(home, lp(MATCH, u(56)).also { it.bottomMargin = u(4) })
        val live = item(R.drawable.ic_m_live, "Ao Vivo", red = true) { if (curLiveOn) openPlayer(liveVideoId) else openTv24() }
        sideLiveDot = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(liveRed); setStroke(u(4), Color.argb(70, 229, 36, 43)) }
            visibility = View.GONE
        }
        live.addView(sideLiveDot, lp(u(16), u(16)))
        col.addView(live, lp(MATCH, u(56)).also { it.bottomMargin = u(4) })
        col.addView(item(R.drawable.ic_m_programs, "Programas") { firstProgCard?.requestFocus() }, lp(MATCH, u(56)).also { it.bottomMargin = u(4) })
        val minha = item(R.drawable.ic_m_list, "Minha Lista") {
            if (myListWrap.visibility == View.VISIBLE) jumpToRow(myListRow)
            else Toast.makeText(this, "Sua lista está vazia. Use o + para salvar vídeos.", Toast.LENGTH_SHORT).show()
        }
        col.addView(minha, lp(MATCH, u(56)))
        col.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        val config = item(R.drawable.ic_m_gear, "Configurações") { startActivity(Intent(this, SettingsActivity::class.java)) }
        col.addView(config, lp(MATCH, u(56)))
        // ↓ em "Minha Lista" vai direto para "Configurações" (e ↑ volta), mesmo com o espaço entre eles
        minha.id = View.generateViewId(); config.id = View.generateViewId(); busca.id = View.generateViewId()
        minha.nextFocusDownId = config.id; config.nextFocusUpId = minha.id
        busca.nextFocusUpId = busca.id
        config.nextFocusDownId = config.id
        // tablet (toque): tocar na barra abre/fecha o menu com os nomes
        col.isClickable = true
        col.setOnClickListener { if (col.isInTouchMode) setSideOpen(!sideOpen) }
        sideCol = col
        return col
    }

    /** Canto de cima: patrocinador, busca e relógio. */
    private fun buildTopRight(): View {
        navSponsor = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(11), u(5), u(9), u(5))
            background = GradientDrawable().apply {
                setColor(Color.argb(170, 12, 14, 22)); cornerRadius = u(9).toFloat()
                setStroke(Math.max(1, u(1)), Color.argb(50, 255, 255, 255))
            }
            visibility = View.GONE
        }
        val search = ImageView(this).apply {
            setImageResource(R.drawable.ic_m_search); setColorFilter(Color.rgb(217, 221, 230))
            setPadding(u(10), u(10), u(10), u(10))
            isFocusable = true; isClickable = true
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(40, 255, 255, 255)); setStroke(Math.max(2, u(2)), yellow) })
                addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
            }
            setOnClickListener { startActivity(Intent(this@MainActivity, SearchActivity::class.java)) }
        }
        val clock = TextClock(this).apply {
            format24Hour = "HH:mm"; format12Hour = "HH:mm"
            setTextColor(Color.rgb(217, 221, 230)); typeface = Typeface.DEFAULT_BOLD; px(26)
            setShadowLayer(u(8).toFloat(), 0f, 0f, Color.argb(160, 0, 0, 0))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // selo "Oferecimento" retirado da TV (navSponsor continua existindo, só não aparece)
            addView(search, lp(u(50), u(50)).also { it.rightMargin = u(20) })
            addView(clock)
        }
    }

    private fun tvButton(icon: Int, label: String, primary: Boolean, onClick: () -> Unit): Triple<LinearLayout, ImageView, TextView> {
        val fg = if (primary) Color.rgb(11, 13, 18) else tvTxt
        val iv = ImageView(this).apply { setImageResource(icon); setColorFilter(fg) }
        val tv = TextView(this).apply { text = label; setTextColor(fg); typeface = Typeface.DEFAULT_BOLD; px(19) }
        val b = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            setPadding(u(24), 0, u(28), 0)
            background = ring(if (primary) yellow else Color.argb(36, 255, 255, 255), u(12))
            addView(iv, lp(u(20), u(20)))
            addView(tv, lp(WRAP, WRAP).also { it.leftMargin = u(12) })
            setOnClickListener { onClick() }
            setOnFocusChangeListener { v, f ->
                val sc = if (f) 1.05f else 1f; v.animate().scaleX(sc).scaleY(sc).setDuration(120).start()
                if (f) homeScroll?.post { homeScroll?.smoothScrollTo(0, 0) } // voltou ao destaque: tela sobe até o topo
            }
        }
        return Triple(b, iv, tv)
    }

    // ---------- DESTAQUE ESTILO GLOBOPLAY: card grande com slides (programação ao vivo, live agendada, última live)
    private class HeroSlide(val kind: Int, val video: Video, val tag: String, val tagRed: Boolean, val prog: String,
                            val hour: String, val title: String, val sub: String, val progress: Float)
    private val SL_LIVE = 0; private val SL_SOON = 1; private val SL_LAST = 2; private val SL_NEW = 3
    private var heroSlides: List<HeroSlide> = emptyList()
    private var heroIdx = 0
    private lateinit var hcCard: FrameLayout
    private lateinit var hcImg: ImageView
    private lateinit var hcTag: TextView
    private lateinit var hcProg: TextView
    private lateinit var hcHour: TextView
    private lateinit var hcTitle: TextView
    private lateinit var hcSub: TextView
    private lateinit var hcBarW: FrameLayout
    private lateinit var hcBar: View
    private lateinit var hcHint: TextView
    private lateinit var hcDots: LinearLayout
    private lateinit var hcText: LinearLayout
    private lateinit var hcPeek: ImageView
    private lateinit var hcPeekL: ImageView
    private var hcPeekLId: String? = null
    private var heroLives: List<Video> = emptyList()
    private var hcImgId: String? = null
    private var hcPeekId: String? = null
    private val heroAuto = object : Runnable {
        override fun run() {
            handler.removeCallbacks(this)
            if (!::hcCard.isInitialized) return
            if (!hcCard.isFocused && heroSlides.size > 1 && running) showHeroSlide((heroIdx + 1) % heroSlides.size, true)
            handler.postDelayed(this, 9000)
        }
    }

    private fun hcPill(color: Int, txt: Int): TextView = TextView(this).apply {
        setTextColor(txt); typeface = Typeface.DEFAULT_BOLD; px(15)
        setPadding(u(10), u(4), u(10), u(4))
        background = GradientDrawable().apply { setColor(color); cornerRadius = u(6).toFloat() }
    }

    private fun buildHeroTv(): View {
        val contentW = resources.displayMetrics.widthPixels - (if (portrait) 0 else SIDE_MIN())
        val peekW = if (portrait) 0 else u(70)
        val box = FrameLayout(this).apply { clipChildren = false; clipToPadding = false; setPadding(0, u(24), 0, u(10)) }
        // pedaço do próximo slide (na direita)
        hcPeek = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0.45f; setBackgroundColor(Color.rgb(20, 24, 34)) }
        roundClip(hcPeek, u(20))
        if (!portrait) box.addView(hcPeek, FrameLayout.LayoutParams(peekW + u(40), MATCH, Gravity.END).also { it.rightMargin = -u(40) })
        // pedaço do slide anterior (na esquerda) — o AO VIVO fica no meio, como no Globoplay
        hcPeekL = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0.45f; setBackgroundColor(Color.rgb(20, 24, 34)); visibility = View.INVISIBLE }
        roundClip(hcPeekL, u(20))
        if (!portrait) box.addView(hcPeekL, FrameLayout.LayoutParams(peekW + u(40), MATCH, Gravity.START).also { it.leftMargin = -u(40) })
        // card principal
        hcCard = FrameLayout(this).apply {
            isFocusable = true; isClickable = true
            setBackgroundColor(Color.rgb(12, 15, 22))
        }
        roundClip(hcCard, u(22))
        hcImg = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageResource(R.drawable.live_card) }
        val d = { al: Int -> Color.argb(al, 8, 10, 16) }
        if (portrait) {
            // celular em pé: imagem em cima (16:9) e as informações embaixo, sem nada por cima da imagem
            val imgH = heroImgH16()
            hcCard.addView(hcImg, FrameLayout.LayoutParams(MATCH, imgH, Gravity.TOP))
            hcCard.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(d(255), d(0))) }, FrameLayout.LayoutParams(MATCH, u(70), Gravity.TOP).also { it.topMargin = imgH - u(70) })
        } else {
            hcCard.addView(hcImg, FrameLayout.LayoutParams(MATCH, MATCH))
            hcCard.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(d(235), d(200), d(110), d(20), d(0))) }, FrameLayout.LayoutParams(MATCH, MATCH))
            hcCard.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(d(230), d(120), d(0), d(0))) }, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        hcTag = hcPill(liveRed, Color.WHITE)
        hcProg = hcPill(Color.rgb(27, 111, 245), Color.WHITE)
        hcHour = hcPill(Color.argb(60, 255, 255, 255), Color.rgb(230, 233, 240))
        val tags = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(hcTag, lp(WRAP, WRAP))
            addView(hcProg, lp(WRAP, WRAP).also { it.leftMargin = u(8) })
            addView(hcHour, lp(WRAP, WRAP).also { it.leftMargin = u(8) })
        }
        hcTitle = TextView(this).apply {
            setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; px(46); maxLines = 2
            ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 0.95f)
        }
        hcSub = TextView(this).apply { setTextColor(Color.rgb(200, 206, 218)); px(19); maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        hcBarW = FrameLayout(this).apply { background = GradientDrawable().apply { setColor(Color.argb(70, 255, 255, 255)); cornerRadius = u(3).toFloat() } }
        hcBar = View(this).apply { background = GradientDrawable().apply { setColor(liveRed); cornerRadius = u(3).toFloat() } }
        hcBarW.addView(hcBar, FrameLayout.LayoutParams(u(4), MATCH))
        hcHint = TextView(this).apply { setTextColor(yellow); typeface = Typeface.DEFAULT_BOLD; px(16); visibility = View.GONE }
        hcText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(tags, lp(WRAP, WRAP))
            addView(hcTitle, lp(MATCH, WRAP).also { it.topMargin = u(14) })
            addView(hcSub, lp(MATCH, WRAP).also { it.topMargin = u(8) })
            addView(hcBarW, lp(u(320), u(5)).also { it.topMargin = u(16) })
            addView(hcHint, lp(WRAP, WRAP).also { it.topMargin = u(16) })
        }
        val cardW = if (portrait) contentW - u(62) else contentW - 2 * (peekW + u(24))
        if (portrait) {
            hcTitle.px(34); hcSub.px(18)
            hcCard.addView(hcText, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP).also { it.topMargin = heroImgH16() - u(30); it.leftMargin = u(26); it.rightMargin = u(26) })
        } else hcCard.addView(hcText, FrameLayout.LayoutParams((cardW * 0.56f).toInt(), WRAP, Gravity.BOTTOM or Gravity.START).also { it.leftMargin = u(44); it.bottomMargin = u(38) })
        hcDots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        hcCard.addView(hcDots, if (portrait) FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).also { it.rightMargin = u(22); it.topMargin = u(20) }
            else FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).also { it.rightMargin = u(36); it.bottomMargin = u(40) })
        // celular e tablet: arrastar com o dedo troca o slide (o card acompanha o dedo)
        var downX = 0f; var downY = 0f; var dragging = false
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        hcCard.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY; dragging = false
                    handler.removeCallbacks(heroAuto)
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX; val dy = ev.rawY - downY
                    if (!dragging && heroSlides.size > 1 && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) {
                        dragging = true
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        v.isPressed = false; v.cancelLongPress()
                    }
                    if (dragging) {
                        v.translationX = dx * 0.85f
                        v.alpha = 1f - Math.min(0.45f, Math.abs(dx) / Math.max(1, v.width).toFloat())
                        return@setOnTouchListener true
                    }
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(heroAuto); handler.postDelayed(heroAuto, 9000)
                    if (dragging) {
                        dragging = false
                        val dx = ev.rawX - downX
                        val go = ev.actionMasked == android.view.MotionEvent.ACTION_UP && Math.abs(dx) > Math.max(u(60), v.width / 8)
                        if (go) {
                            val dir = if (dx < 0) 1 else -1
                            val off = v.width * 0.35f
                            v.animate().translationX(-dir * off).alpha(0f).setDuration(110).withEndAction {
                                showHeroSlide((heroIdx + dir + heroSlides.size) % heroSlides.size, true)
                                v.translationX = dir * off
                                v.animate().translationX(0f).alpha(1f).setDuration(200).start()
                            }.start()
                        } else v.animate().translationX(0f).alpha(1f).setDuration(180).start()
                        return@setOnTouchListener true
                    }
                }
            }
            false
        }
        // toque nas pontas (slides do lado) também troca
        hcPeek.setOnClickListener { if (heroSlides.size > 1) showHeroSlide((heroIdx + 1) % heroSlides.size, true) }
        hcPeekL.setOnClickListener { if (heroSlides.size > 1) showHeroSlide((heroIdx - 1 + heroSlides.size) % heroSlides.size, true) }
        // borda branca quando o seletor está no card
        val ring = GradientDrawable().apply { cornerRadius = u(22).toFloat(); setStroke(Math.max(3, u(4)), Color.WHITE) }
        hcCard.setOnFocusChangeListener { _, f ->
            hcCard.foreground = if (f) ring else null
            hcHint.visibility = View.GONE
            if (f) homeScroll?.post { homeScroll?.smoothScrollTo(0, 0) }
        }
        hcCard.setOnClickListener { heroTvAction() }
        hcCard.setOnKeyListener { _, code, ev ->
            if (ev.action != android.view.KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (code) {
                android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { if (heroSlides.size > 1) showHeroSlide((heroIdx + 1) % heroSlides.size, true); true }
                android.view.KeyEvent.KEYCODE_DPAD_LEFT -> if (heroIdx > 0) { showHeroSlide(heroIdx - 1, true); true } else false // no 1º slide, ← vai para o menu
                else -> false
            }
        }
        box.addView(hcCard, FrameLayout.LayoutParams(cardW, MATCH, Gravity.START).also { it.leftMargin = if (portrait) u(31) else peekW + u(24) })
        liveButton = hcCard
        tagline = TextView(this) // usado pelo aviso de live; na TV o destaque faz esse papel
        hcTag.text = "W2TV"; hcProg.visibility = View.GONE; hcHour.visibility = View.GONE
        hcTitle.text = "Carregando…"; hcSub.text = ""; hcBarW.visibility = View.GONE
        handler.postDelayed(heroAuto, 9000)
        return box
    }

    private fun heroTvAction() {
        val s = heroSlides.getOrNull(heroIdx) ?: run { openTv24(); return }
        when (s.kind) {
            SL_LIVE -> if (curLiveOn) openPlayer(liveVideoId) else openTv24()
            SL_SOON -> {
                Toast.makeText(this, Reminders.toggle(this, s.video), Toast.LENGTH_SHORT).show()
                showHeroSlide(heroIdx, false)
            }
            else -> openPlayer(s.video.id)
        }
    }

    private fun showHeroSlide(i: Int, anim: Boolean) {
        val s = heroSlides.getOrNull(i) ?: return
        heroIdx = i
        val apply = {
            // etiquetas só no destaque ao vivo / W2TV 24h ("Agora no…" e horário); nos outros, só o nome
            val isLive = s.kind == SL_LIVE
            hcTag.text = s.tag
            (hcTag.background as GradientDrawable).setColor(if (s.tagRed) liveRed else Color.argb(70, 255, 255, 255))
            hcTag.visibility = if (isLive) View.VISIBLE else View.GONE
            (hcTag.parent as? View)?.visibility = if (isLive) View.VISIBLE else View.GONE
            hcProg.text = s.prog; hcProg.visibility = View.GONE
            hcHour.text = s.hour; hcHour.visibility = if (!isLive || s.hour.isBlank()) View.GONE else View.VISIBLE
            hcTitle.text = s.title
            hcSub.text = s.sub
            hcSub.visibility = if (s.sub.isNotBlank()) View.VISIBLE else View.GONE
            if (isLive && s.progress >= 0f) {
                hcBarW.visibility = View.VISIBLE
                (hcBar.layoutParams as? FrameLayout.LayoutParams)?.let { it.width = (u(320) * s.progress).toInt().coerceAtLeast(u(4)); hcBar.layoutParams = it }
            } else hcBarW.visibility = View.GONE
            hcHint.text = when (s.kind) {
                SL_SOON -> if (Reminders.isSet(this, s.video.id)) "OK  •  Aviso ativado ✓" else "OK  •  Me avise quando começar"
                SL_LIVE -> "OK  •  Assistir agora"
                else -> "OK  •  Assistir"
            } + if (heroSlides.size > 1) "      ◀ ▶  trocar" else ""
            if (s.video.id != hcImgId) {
                hcImgId = s.video.id
                Thumbs.loadUrl("https://i.ytimg.com/vi/${s.video.id}/maxresdefault.jpg", "https://i.ytimg.com/vi/${s.video.id}/hqdefault.jpg") { bmp ->
                    if (hcImgId == s.video.id) hcImg.setImageBitmap(bmp)
                }
            }
            // pedaço do próximo slide
            val nx = if (heroSlides.size > 1) heroSlides[(i + 1) % heroSlides.size] else null
            hcPeek.visibility = if (nx != null) View.VISIBLE else View.INVISIBLE
            if (nx != null && nx.video.id != hcPeekId) {
                hcPeekId = nx.video.id
                Thumbs.loadUrl("https://i.ytimg.com/vi/${nx.video.id}/hqdefault.jpg", null) { bmp -> hcPeek.setImageBitmap(bmp) }
            }
            val pv = if (heroSlides.size > 1 && i > 0) heroSlides[i - 1] else null
            hcPeekL.visibility = if (pv != null) View.VISIBLE else View.INVISIBLE
            if (pv != null && pv.video.id != hcPeekLId) {
                hcPeekLId = pv.video.id
                Thumbs.loadUrl("https://i.ytimg.com/vi/${pv.video.id}/hqdefault.jpg", null) { bmp -> hcPeekL.setImageBitmap(bmp) }
            }
            hcDots.removeAllViews()
            if (heroSlides.size > 1) for (k in heroSlides.indices) hcDots.addView(View(this).apply {
                background = GradientDrawable().apply { cornerRadius = u(4).toFloat(); setColor(if (k == i) Color.WHITE else Color.argb(90, 255, 255, 255)) }
            }, lp(if (k == i) u(26) else u(8), u(8)).also { it.leftMargin = u(8) })
        }
        if (!anim) { apply(); return }
        hcText.animate().cancel(); hcImg.animate().cancel()
        hcText.animate().alpha(0f).translationX(-u(20).toFloat()).setDuration(160).withEndAction {
            apply()
            hcText.translationX = u(20).toFloat()
            hcText.animate().alpha(1f).translationX(0f).setDuration(220).start()
        }.start()
        hcImg.animate().alpha(0.25f).setDuration(160).withEndAction { hcImg.animate().alpha(1f).setDuration(300).start() }.start()
    }

    /** Linha "Programas" (o "Ao vivo agora" foi para o destaque). */
    private fun buildLiveProgramsRow(): View {
        val progs = AnchorRow(this).apply {
            orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false
            setPadding(u(14), u(10), u(52), u(14))
        }
        for ((name, id) in Config.PLAYLISTS) {
            if (id.isBlank()) continue
            val c = buildProgramCard(name, id)
            if (firstProgCard == null) firstProgCard = c
            progs.addView(c, cardLp(u(357), u(150)))
        }
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
            clipChildren = true; clipToPadding = false
            addView(progs, FrameLayout.LayoutParams(WRAP, WRAP))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; clipChildren = true
            addView(TextView(this@MainActivity).apply {
                text = "Programas"; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; px(28)
                setPadding(CONTENT_L(), u(14), u(24), 0)
            }, lp(MATCH, WRAP))
            addView(hsv, lp(MATCH, WRAP).also { it.leftMargin = CONTENT_L() - u(14) })
        }
    }

    private fun shortTitle(raw: String): Pair<String, String?> {
        val t = raw.trim()
        val k = Math.max(t.lastIndexOf(" - "), t.lastIndexOf(" | "))
        return if (k > 3) Pair(t.substring(0, k).trim(), t.substring(k + 3).trim()) else Pair(t, null)
    }

    private fun fmtDur(sec: Int): String {
        if (sec <= 0) return ""
        val h = sec / 3600; val m = (sec % 3600) / 60
        return if (h > 0) "${h}h ${m}min" else "${m} min"
    }

    /** Monta os slides do destaque: programação ao vivo (live ou W2TV 24h), live agendada e última live publicada. */
    private fun fillHeroTv(now: Tv24.Now?, nowProg: Int, latest: Video?, soon: Video?, heroProg: Int) {
        if (!::hcCard.isInitialized) return
        sideLiveDot?.visibility = if (curLiveOn) View.VISIBLE else View.GONE
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale("pt", "BR"))
        val list = ArrayList<HeroSlide>()
        val lv = if (curLiveOn) liveVideo else null
        if (lv != null) {
            val (t, p) = shortTitle(lv.title)
            list.add(HeroSlide(SL_LIVE, lv, "● Ao vivo agora", true, p ?: "W2TV", "", t, "Transmissão ao vivo no canal da W2TV", -1f))
        } else if (now != null) {
            val (t, p) = shortTitle(now.current.title)
            val start = now.startsAt[0]; val end = start + now.current.durationSec * 1000L
            val nx = now.list.getOrNull(1)
            list.add(HeroSlide(SL_LIVE, now.current, "● Agora no " + DataFeed.cfg().tv24Name, true, p ?: "W2TV",
                fmt.format(java.util.Date(start)) + " – " + fmt.format(java.util.Date(end)), t,
                if (nx != null) "A seguir, às " + fmt.format(java.util.Date(end)) + ": " + shortTitle(nx.title).first else "Programação ao vivo da W2TV",
                now.progress()))
        }
        if (soon != null && lv == null) {
            val st = YouTubeFeed.parseIso(soon.startTime)
            val mins = Math.max(0L, (st - System.currentTimeMillis()) / 60_000L)
            val (t, p) = shortTitle(soon.title)
            val falta = if (mins <= 0) "Começa agora" else if (mins >= 60) "Começa em ${mins / 60}h ${mins % 60}min" else "Começa em $mins min"
            list.add(HeroSlide(SL_SOON, soon, "Live agendada", true, p ?: "W2TV", "Hoje às " + fmt.format(java.util.Date(st)), t, falta + "  •  ao vivo no canal da W2TV", -1f))
        }
        if (latest != null && latest.id != lv?.id) {
            val (t, p) = shortTitle(latest.title)
            val date = YouTubeFeed.parseIso(latest.published).let { if (it > 0) java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale("pt", "BR")).format(java.util.Date(it)) else "" }
            list.add(HeroSlide(SL_LAST, latest, if (latest.wasLive) "Última live" else "Novo episódio", false, p ?: "W2TV", date, t,
                listOf(if (latest.wasLive) "Gravado ao vivo" else "", fmtDur(latest.durationSec)).filter { it.isNotBlank() }.joinToString("  •  "), -1f))
        }
        // mais um card: o episódio mais novo que não foi live
        // lives anteriores (só transmissões ao vivo nos destaques)
        for (ep in heroLives.drop(1)) {
            if (ep.id == lv?.id || ep.id == latest?.id) continue
            val (t, p) = shortTitle(ep.title)
            val date = YouTubeFeed.parseIso(ep.published).let { if (it > 0) java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale("pt", "BR")).format(java.util.Date(it)) else "" }
            list.add(HeroSlide(SL_NEW, ep, "Última live", false, p ?: "W2TV", date, t,
                listOf("Gravado ao vivo", fmtDur(ep.durationSec)).filter { it.isNotBlank() }.joinToString("  •  "), -1f))
        }
        // ordem estilo Globoplay: última live à esquerda, AO VIVO no meio, agendada / novo episódio à direita
        val order = listOf(SL_LAST, SL_LIVE, SL_SOON, SL_NEW)
        val sorted = list.sortedBy { order.indexOf(it.kind) }
        val sameKinds = sorted.map { it.kind } == heroSlides.map { it.kind }
        heroSlides = sorted
        if (sorted.isEmpty()) return
        val mid = sorted.indexOfFirst { it.kind == SL_LIVE }.coerceAtLeast(0)
        showHeroSlide(if (sameKinds) heroIdx.coerceIn(0, sorted.size - 1) else mid, false)
    }

    /** Preenche a capa com a live (se tiver) ou com o que está passando no W2TV 24h. */
    private fun fillHero(now: Tv24.Now?, progIdx: Int) {
        if (!::hxTitle.isInitialized) return
        val lv = if (curLiveOn) liveVideo else null
        val v = lv ?: now?.current
        hxVideo = v
        hxProgIdx = progIdx
        if (v == null) {
            hxTag.text = "W2TV"; hxHr.visibility = View.GONE; hxProg.text = ""; hxPg.visibility = View.GONE
            hxTitle.text = "Sinal ao vivo da W2TV"; hxNext.text = ""; hxBarW.visibility = View.GONE
            hxInfo.visibility = View.GONE; hxPeek.visibility = View.GONE
            return
        }
        val raw = v.title.trim()
        val k = Math.max(raw.lastIndexOf(" - "), raw.lastIndexOf(" | "))
        val t = if (k > 3) raw.substring(0, k) else raw
        val p = if (progIdx >= 0) Config.PLAYLISTS[progIdx].first else if (k > 3) raw.substring(k + 3) else "W2TV"
        hxProg.text = p.uppercase()
        hxPg.text = p
        hxPg.visibility = View.VISIBLE
        hxTitle.text = t
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale("pt", "BR"))
        if (lv != null || now == null) {
            hxTag.text = "Ao vivo"
            hxHr.visibility = View.GONE
            hxBarW.visibility = View.GONE
            hxNext.text = "Ao vivo agora no canal da W2TV"
            hxPeek.visibility = View.GONE
        } else {
            hxTag.text = "Agora no " + DataFeed.cfg().tv24Name
            val start = now.startsAt[0]
            val end = start + now.current.durationSec * 1000L
            hxHr.text = fmt.format(java.util.Date(start)) + " – " + fmt.format(java.util.Date(end))
            hxHr.visibility = View.VISIBLE
            hxBarW.visibility = View.VISIBLE
            (hxBar.layoutParams as? FrameLayout.LayoutParams)?.let { it.width = (u(300) * now.progress()).toInt().coerceAtLeast(u(4)); hxBar.layoutParams = it }
            val nx = now.list.getOrNull(1)
            if (nx != null) {
                val nk = Math.max(nx.title.lastIndexOf(" - "), nx.title.lastIndexOf(" | "))
                val nt = if (nk > 3) nx.title.substring(0, nk) else nx.title
                val pre = "A seguir, às " + fmt.format(java.util.Date(end)) + ": "
                hxNext.text = android.text.SpannableString(pre + nt).apply {
                    setSpan(android.text.style.StyleSpan(Typeface.BOLD), pre.length, pre.length + nt.length, 0)
                    setSpan(android.text.style.ForegroundColorSpan(Color.WHITE), pre.length, pre.length + nt.length, 0)
                }
                if (nx.id != hxPeekId) {
                    hxPeekId = nx.id
                    // mostra o começo (lado esquerdo) da capa do próximo
                    Thumbs.loadUrl("https://i.ytimg.com/vi/${nx.id}/hqdefault.jpg", null) { bmp ->
                        val w = Math.max(1, bmp.width / 4)
                        hxPeek.setImageBitmap(try { android.graphics.Bitmap.createBitmap(bmp, 0, bmp.height / 8, w, bmp.height * 3 / 4) } catch (e: Exception) { bmp })
                    }
                }
                hxPeek.visibility = View.VISIBLE
            } else { hxNext.text = ""; hxPeek.visibility = View.GONE }
        }
        if (v.id != hxBgId) {
            hxBgId = v.id
            Thumbs.loadUrl("https://i.ytimg.com/vi/${v.id}/maxresdefault.jpg", "https://i.ytimg.com/vi/${v.id}/hqdefault.jpg") { bmp -> hxBg.setImageBitmap(bmp) }
        }
        hxList.text = if (MyList.has(v.id)) "✓" else "+"
        hxInfo.visibility = if (progIdx >= 0) View.VISIBLE else View.GONE
    }

    /** Em qual programa (playlist) está o vídeo. Bloqueante: chame em thread. */
    private fun progIndexOf(id: String?): Int {
        if (id == null) return -1
        Config.PLAYLISTS.forEachIndexed { i, (_, pl) -> if (pl.isNotBlank() && DataFeed.playlist(pl).any { it.id == id }) return i }
        return -1
    }

    /** Em pé: altura da imagem da capa (16:9 na largura do card). */
    private fun heroImgH16(): Int = ((resources.displayMetrics.widthPixels - u(62)) * 9f / 16f).toInt()

    /** Em pé: a arte do topo inteira na largura da tela (formato 6,85:1). */
    private fun heroImgH(): Int = (resources.displayMetrics.widthPixels / 6.85f).toInt()

    private fun liveButtonBg(fill: Int = yellow): StateListDrawable {
        fun box(stroke: Int, w: Int): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = u(16).toFloat()
            setColor(fill)
            if (w > 0) setStroke(w, stroke)
        }
        return StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_focused),
                ringBg(fill, Color.WHITE, u(16), Math.max(3, u(4)), Math.max(2, u(3)))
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
        // só o nome da fileira, em cima dos cards (estilo Globoplay)
        val titleView = TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(28)
            setPadding(if (portrait) u(62) else CONTENT_L(), u(14), u(24), 0)
        }
        val cards = AnchorRow(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // TV: a fileira tem uma borda fixa na esquerda (alinhada ao título); o card que passa dela é cortado
            // enquanto anda — some por inteiro sem deixar buraco
            setPadding(if (portrait) u(52) else u(14), u(10), u(52), u(14))
            clipChildren = false
            clipToPadding = false
        }
        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipChildren = portrait.not()
            clipToPadding = false
            addView(cards, FrameLayout.LayoutParams(WRAP, WRAP))
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = !portrait // TV: corta a fileira na borda esquerda (o card anterior some por inteiro)
            addView(titleView, lp(MATCH, WRAP))
            addView(scroller, lp(MATCH, WRAP).also { if (!portrait) it.leftMargin = CONTENT_L() - u(14) })
        }
        cards.rowWrap = wrap
        rowCards.add(cards)
        return Pair(wrap, cards)
    }

    /**
     * Fileira estilo Globoplay (só na horizontal): o card selecionado fica parado no começo da fileira,
     * os anteriores saem pela esquerda e os próximos entram. No fim a fileira para (não passa do último)
     * e o seletor segue até o botão "Mostrar mais". A tela NÃO sobe junto.
     */
    private inner class AnchorRow(c: android.content.Context, val horizontal: Boolean = true) : LinearLayout(c) {
        var rowWrap: View? = null
        override fun requestChildFocus(child: View?, focused: View?) {
            super.requestChildFocus(child, focused)
            if (child == null || !horizontal) return
            val sc = parent as? HorizontalScrollView ?: return
            sc.post {
                val max = Math.max(0, width - sc.width)
                val target = (child.left - paddingLeft).coerceIn(0, max) // para no fim da fileira
                sc.smoothScrollTo(target, 0)
            }
        }
    }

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
        val card = makeCard(u(12), { if (!curLiveOn && tv24Now != null) openTv24() else openPlayer(liveVideoId) })
        card.addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
        // canal 24h: "W2TV 24h • Agora" + título + barrinha de progresso
        tv24Title = TextView(this).apply {
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(22)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val barBg = FrameLayout(this).apply {
            background = GradientDrawable().apply { setColor(Color.argb(80, 255, 255, 255)); cornerRadius = u(3).toFloat() }
        }
        tv24Bar = View(this).apply {
            background = GradientDrawable().apply { setColor(Color.rgb(229, 9, 20)); cornerRadius = u(3).toFloat() }
        }
        barBg.addView(tv24Bar, FrameLayout.LayoutParams(u(4), MATCH))
        tv24Box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(18), 0, u(18), 0)
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.argb(240, 6, 9, 20), Color.argb(200, 6, 9, 20), Color.argb(40, 6, 9, 20)))
            addView(TextView(this@MainActivity).apply {
                text = DataFeed.cfg().tv24Name.uppercase() + "  •  AGORA"
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                px(16)
                setPadding(u(10), u(3), u(10), u(3))
                background = GradientDrawable().apply { setColor(Color.rgb(229, 9, 20)); cornerRadius = u(5).toFloat() }
            }, lp(WRAP, WRAP))
            addView(tv24Title, lp(MATCH, WRAP).also { it.topMargin = u(8) })
            addView(barBg, lp(u(220), u(6)).also { it.topMargin = u(10) })
            visibility = View.GONE
        }
        card.addView(tv24Box, FrameLayout.LayoutParams(MATCH, MATCH))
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
            // Top 10 agora usa o mesmo efeito das outras fileiras (card no começo, trava no fim)
        }
        return card
    }

    /**
     * Animação de carrossel do Top 10: o vídeo selecionado fica em destaque (maior e aceso)
     * numa posição fixa à esquerda, e os vizinhos diminuem e escurecem conforme a distância.
     */
    private fun topCarousel(focused: View) {
        val i = topRow.indexOfChild(focused)
        if (i < 0) return
        for (j in 0 until topRow.childCount) {
            val c = topRow.getChildAt(j)
            val d = Math.abs(j - i)
            val sc = when (d) { 0 -> 1.08f; 1 -> 0.92f; else -> 0.86f }
            val a = when (d) { 0 -> 1f; 1 -> 0.7f; else -> 0.45f }
            c.animate().scaleX(sc).scaleY(sc).alpha(a)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .setDuration(260).start()
        }
        val sc = topRow.parent as? HorizontalScrollView ?: return
        sc.post { sc.smoothScrollTo(Math.max(0, focused.left - topRow.paddingLeft), 0) } // não passa por baixo do menu lateral
    }

    /** Seletor saiu do Top 10: todos os vídeos voltam ao normal. */
    private fun topCarouselReset() {
        for (j in 0 until topRow.childCount) {
            topRow.getChildAt(j).animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220).start()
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
        val saved = MyList.list()
        myListRow.removeAllViews()
        if (saved.isEmpty()) {
            myListWrap.visibility = View.GONE
            return
        }
        myListWrap.visibility = View.VISIBLE
        val vids = saved.map { Video(it.id, it.title, "") }
        fillPaged(myListRow, vids, 0, false) { v ->
            val card = buildVideoCard(v, vids)
            // segurar o OK abre as opções do vídeo
            card.setOnLongClickListener { showOptions(v.id, v.title, false, card); true }
            card
        }
    }

    private fun sameIds(a: List<Video>, b: List<Video>): Boolean {
        if (a.size != b.size) return false
        for (i in a.indices) if (a[i].id != b[i].id) return false
        return true
    }

    /** Fileira "Continuar assistindo": vídeos que você começou e não terminou, com a barra do quanto já viu. */
    /** Põe os cards de 10 em 10; no fim aparece o botão "Mostrar mais" (ele carrega mais 10 e some quando acabar). */
    private fun <T> fillPaged(row: LinearLayout, items: List<T>, from: Int, focusNew: Boolean, build: (T) -> View) {
        if (from > 0 && row.childCount > 0) row.removeViewAt(row.childCount - 1) // tira o "Mostrar mais" anterior
        val to = minOf(from + Config.RECENT_PAGE, items.size)
        var first: View? = null
        for (i in from until to) { val c = build(items[i]); row.addView(c, cardLp(u(291), u(140))); if (first == null) first = c }
        if (to < items.size) row.addView(buildMoreCard { fillPaged(row, items, to, true, build) }, cardLp(u(150), u(140)))
        if (focusNew) first?.requestFocus()
    }

    private fun refreshContinue() {
        val list = Settings.watchList(60)
        continueRow.removeAllViews()
        if (list.isEmpty() || !Settings.resume) {
            continueWrap.visibility = View.GONE
            continueClicked = false
            return
        }
        continueWrap.visibility = View.VISIBLE
        fillPaged(continueRow, list, 0, false) { w ->
            val card = buildVideoCard(Video(w.id, w.title, ""), null)
            card.setOnClickListener {
                continueClicked = true
                openPlayer(w.id, null)
            }
            // segurar o OK abre as opções (continuar, voltar ao início, episódios, remover)
            card.setOnLongClickListener { showOptions(w.id, w.title, true, card); true }
            if (w.dur > 0) {
                val frac = (w.t.toFloat() / w.dur.toFloat()).coerceIn(0.02f, 1f)
                val bar = View(this).apply { setBackgroundColor(yellow) }
                card.addView(bar, FrameLayout.LayoutParams(Math.max(2, (u(291) * frac).toInt()), Math.max(3, u(5)), Gravity.BOTTOM or Gravity.START))
            }
            card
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

    /** Botão redondo "Mostrar mais" no fim da fileira (estilo Globoplay). */
    private fun buildMoreCard(onMore: () -> Unit): View {
        val circle = TextView(this).apply {
            text = "→"
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            px(34)
            includeFontPadding = false
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(46, 255, 255, 255)) }
        }
        val label = TextView(this).apply {
            text = "Mostrar mais"
            setTextColor(Color.rgb(190, 196, 208))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            px(18)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            addView(circle, lp(u(70), u(70)))
            addView(label, lp(WRAP, WRAP).also { it.topMargin = u(10) })
            setOnClickListener { onMore() }
            setOnFocusChangeListener { v, f ->
                (circle.background as GradientDrawable).setColor(if (f) yellow else Color.argb(46, 255, 255, 255))
                circle.setTextColor(if (f) Color.BLACK else Color.WHITE)
                label.setTextColor(if (f) Color.WHITE else Color.rgb(190, 196, 208))
                val sc = if (f) 1.08f else 1f
                v.animate().scaleX(sc).scaleY(sc).setDuration(150).start()
            }
        }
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
        handler.removeCallbacks(tv24TickR)
        handler.postDelayed(tv24TickR, 60_000L)
        if (slides.size > 1) { handler.removeCallbacks(rotateR); handler.postDelayed(rotateR, 8_000L) }
        if (videosLoaded) {
            refreshTv24()
            // volta do player: aquece de novo o player escondido (alguns segundos depois, sem pesar)
            handler.postDelayed({ if (running) PlayerWarmup.start(this, recentAll.firstOrNull()?.id) }, 4000)
        }
        if (!videosLoaded) loadVideos()
        if (!topLoaded) loadTop()
    }

    override fun onPause() {
        super.onPause()
        running = false
        handler.removeCallbacks(liveCheck)
        handler.removeCallbacks(rotateR)
        handler.removeCallbacks(tv24TickR)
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
            liveVideo = lv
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
            liveVideo = null
            liveTitle.visibility = View.GONE
            if (shownLiveThumb != null) {
                shownLiveThumb = null
                liveImg.setImageResource(R.drawable.live_card)
            }
            hideLiveAlert()
        }
        lastLive = live
        if (curLiveOn != live || (live && slides.firstOrNull()?.id != liveVideoId)) {
            curLiveOn = live
            rebuildSlides()
            refreshTv24()
        }
        updateLiveButton()
    }

    // ---------- próximas lives ("Em breve"), lidas pela API
    private fun showUpcoming(list: List<Video>) {
        upcomingList = list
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
        liveRowWrap?.visibility = if (upcomingViews.isEmpty()) View.GONE else View.VISIBLE
        if (!portrait) refreshTv24() // destaque da TV pode virar "live agendada"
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
                PlayerWarmup.start(this, result?.firstOrNull()?.id)
                loadSponsor()
                rebuildSlides()
                refreshTv24()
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

    // ---------- painel de opções (segurar OK em "Continuar assistindo" e "Minha Lista")
    private var optPanel: View? = null
    private var optBox: ViewGroup? = null
    private var optFirst: View? = null
    private var optReturn: View? = null

    private fun closeOptions() {
        val p = optPanel ?: return
        optPanel = null; optBox = null; optFirst = null
        (p.parent as? ViewGroup)?.removeView(p)
        val r = optReturn; optReturn = null
        if (r != null && r.isAttachedToWindow) r.requestFocus()
    }

    private fun showOptions(id: String, title0: String, fromContinue: Boolean, anchor: View) {
        closeOptions()
        optReturn = anchor
        val host = findViewById<FrameLayout>(android.R.id.content) ?: return
        val known = DataFeed.find(id)
        val title = known?.title?.takeIf { it.isNotBlank() } ?: title0
        val w = Settings.watchList(60).firstOrNull { it.id == id }
        val resumeAt = if (Settings.resume) Settings.getResume(id) else 0

        val dim = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.argb(60, 0, 0, 0), Color.argb(150, 0, 0, 0)))
            isClickable = true
            setOnClickListener { closeOptions() }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setPadding(u(if (portrait) 36 else 150), u(40), u(if (portrait) 36 else 60), u(40))
        }
        // sem fundo cinza chapado: escurece aos poucos a partir da esquerda (estilo Globoplay)
        val scroll = ScrollView(this).apply {
            isFillViewport = true; addView(box)
            background = if (portrait) GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                    intArrayOf(Color.argb(250, 8, 11, 18), Color.argb(235, 8, 11, 18), Color.argb(200, 8, 11, 18)))
                else GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(Color.argb(0, 8, 11, 18), Color.argb(215, 8, 11, 18), Color.argb(245, 8, 11, 18), Color.argb(250, 8, 11, 18)))
        }

        // botão fechar (redondo)
        val close = TextView(this).apply {
            text = "✕"; gravity = Gravity.CENTER; px(26); setTextColor(Color.rgb(207, 213, 226))
            isFocusable = true; isClickable = true
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(40, 255, 255, 255)) }
            setOnClickListener { closeOptions() }
            setOnFocusChangeListener { _, f ->
                (background as GradientDrawable).setColor(if (f) yellow else Color.argb(40, 255, 255, 255))
                setTextColor(if (f) Color.BLACK else Color.rgb(207, 213, 226))
            }
        }
        box.addView(close, lp(u(64), u(64)).also { it.bottomMargin = u(34) })

        box.addView(TextView(this).apply {
            text = title; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; px(36)
            maxLines = 3; ellipsize = TextUtils.TruncateAt.END
        })
        val sub = TextView(this).apply { setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; px(22); visibility = View.GONE }
        box.addView(sub, lp(WRAP, WRAP).also { it.topMargin = u(4) })

        // barra do quanto já viu + "Restam X min"
        if (w != null && w.dur > 0) {
            val frac = (w.t.toFloat() / w.dur).coerceIn(0.02f, 1f)
            val track = FrameLayout(this).apply {
                background = GradientDrawable().apply { setColor(Color.argb(70, 255, 255, 255)); cornerRadius = u(4).toFloat() }
            }
            val fill = View(this).apply { background = GradientDrawable().apply { setColor(yellow); cornerRadius = u(4).toFloat() } }
            track.addView(fill, FrameLayout.LayoutParams(1, MATCH))
            track.post { fill.layoutParams = FrameLayout.LayoutParams(Math.max(u(8), (track.width * frac).toInt()), MATCH) }
            val left = Math.max(1, (w.dur - w.t + 59) / 60)
            val rowP = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(track, LinearLayout.LayoutParams(0, u(8), 1f))
                addView(TextView(this@MainActivity).apply {
                    text = if (left >= 60) "Restam ${left / 60}h${String.format("%02d", left % 60)}" else "Restam ${left}min"
                    setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; px(19)
                }, lp(WRAP, WRAP).also { it.leftMargin = u(16) })
            }
            box.addView(rowP, lp(MATCH, WRAP).also { it.topMargin = u(24) })
        }

        // informação: data e visualizações
        val info = ArrayList<String>()
        if (known != null) {
            val t = YouTubeFeed.parseIso(known.published)
            if (t > 0) info.add((if (known.wasLive) "Transmitido ao vivo em " else "Publicado em ") +
                java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale("pt", "BR")).format(java.util.Date(t)) + ".")
            if (known.durationSec > 0) info.add("Duração: " + (if (known.durationSec >= 3600) "${known.durationSec / 3600}h${String.format("%02d", (known.durationSec % 3600) / 60)}" else "${Math.max(1, known.durationSec / 60)} min") + ".")
            if (known.views > 0) info.add(formatViews(known.views) + ".")
        }
        if (info.isNotEmpty()) box.addView(TextView(this).apply {
            text = info.joinToString(" "); setTextColor(Color.rgb(214, 219, 230)); px(20)
            setLineSpacing(0f, 1.15f)
        }, lp(MATCH, WRAP).also { it.topMargin = u(22) })

        fun option(label: String, icon: Int?, glyph: String?, primary: Boolean, action: () -> Unit): View {
            val normalBg = if (primary) Color.rgb(226, 229, 236) else Color.TRANSPARENT
            val normalFg = if (primary) Color.rgb(40, 43, 58) else Color.WHITE
            val ic: View = if (icon != null) ImageView(this).apply { setImageResource(icon); setColorFilter(normalFg) }
                else TextView(this).apply { text = glyph ?: ""; px(24); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setTextColor(normalFg) }
            val tv = TextView(this).apply { text = label; px(23); typeface = Typeface.DEFAULT_BOLD; setTextColor(normalFg) }
            val bgD = GradientDrawable().apply { setColor(normalBg); cornerRadius = u(14).toFloat() }
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                isFocusable = true; isClickable = true; background = bgD
                setPadding(u(26), u(if (primary) 22 else 18), u(26), u(if (primary) 22 else 18))
                addView(ic, lp(u(30), u(30)))
                addView(tv, lp(WRAP, WRAP).also { it.leftMargin = u(22) })
                setOnClickListener { action() }
                setOnFocusChangeListener { _, f ->
                    bgD.setColor(if (f) yellow else normalBg)
                    val fg = if (f) Color.BLACK else normalFg
                    tv.setTextColor(fg)
                    if (ic is ImageView) ic.setColorFilter(fg) else (ic as TextView).setTextColor(fg)
                }
            }
        }
        val opts = ArrayList<View>()
        opts.add(option(if (resumeAt > 5) "Continuar assistindo" else "Assistir", R.drawable.ic_m_playfill, null, true) {
            closeOptions(); if (fromContinue) continueClicked = true; openPlayer(id, null)
        })
        if (resumeAt > 5) opts.add(option("Voltar ao início do vídeo", null, "«", false) {
            Settings.saveResume(id, 0); closeOptions(); if (fromContinue) continueClicked = true; openPlayer(id, null)
        })
        val epi = option("Episódios e informações", R.drawable.ic_m_info, null, false) { }
        epi.visibility = View.GONE
        opts.add(epi)
        if (fromContinue) {
            val inList = MyList.has(id)
            opts.add(option(if (inList) "Remover da Minha Lista" else "Adicionar à Minha Lista",
                if (inList) R.drawable.ic_m_close else R.drawable.ic_m_plus, null, false) {
                val on = MyList.toggle(id, title)
                Toast.makeText(this, if (on) "Adicionado à Minha Lista" else "Removido da Minha Lista", Toast.LENGTH_SHORT).show()
                closeOptions(); refreshMyList()
            })
            opts.add(option("Remover da fila", R.drawable.ic_m_close, null, false) {
                Settings.clearResume(id)
                optReturn = null; closeOptions(); refreshContinue()
                Toast.makeText(this, "Removido de Continuar assistindo", Toast.LENGTH_SHORT).show()
                (if (continueRow.childCount > 0) continueRow.getChildAt(0) else myListRow.getChildAt(0) ?: videosRow.getChildAt(0))?.requestFocus()
            })
        } else {
            opts.add(option("Remover da Minha Lista", R.drawable.ic_m_close, null, false) {
                MyList.toggle(id, title)
                optReturn = null; closeOptions(); refreshMyList()
                Toast.makeText(this, "Removido da Minha Lista", Toast.LENGTH_SHORT).show()
                (if (myListRow.childCount > 0) myListRow.getChildAt(0) else videosRow.getChildAt(0))?.requestFocus()
            })
        }
        opts.forEachIndexed { i, o -> box.addView(o, lp(MATCH, WRAP).also { it.topMargin = u(if (i == 0) 34 else 10) }) }

        // programa do vídeo (leva para os episódios)
        Thread {
            val pi = try { progIndexOf(id) } catch (e: Exception) { -1 }
            if (pi >= 0) runOnUiThread {
                if (optBox !== box) return@runOnUiThread
                val (n, pl) = Config.PLAYLISTS[pi]
                sub.text = n; sub.visibility = View.VISIBLE
                epi.setOnClickListener { optReturn = null; closeOptions(); openProgram(n, pl) }
                epi.visibility = View.VISIBLE
            }
        }.start()

        val width = if (portrait) MATCH else Math.min(u(760), (resources.displayMetrics.widthPixels * 0.5f).toInt())
        dim.addView(scroll, FrameLayout.LayoutParams(width, MATCH, Gravity.END))
        host.addView(dim, FrameLayout.LayoutParams(MATCH, MATCH))
        optPanel = dim; optBox = box; optFirst = opts[0]
        scroll.translationX = u(80).toFloat(); scroll.alpha = 0f
        scroll.animate().translationX(0f).alpha(1f).setDuration(180).start()
        opts[0].requestFocus()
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
