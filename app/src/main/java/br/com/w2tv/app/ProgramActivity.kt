package br.com.w2tv.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Rect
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/**
 * Tela de um programa (aberta ao clicar no banner em "Programas"): capa com título, informações e
 * botões; abaixo, a grade de vídeos. Ao passar o seletor por um vídeo, a capa mostra aquele vídeo.
 */
class ProgramActivity : Activity() {
    companion object {
        const val EXTRA_NAME = "name"
        const val EXTRA_PLAYLIST_ID = "playlist_id"
        private const val COLS_LAND = 4
        private const val PAGE = 12
        private const val GRID_H = 332 // altura da área da grade = exatamente UMA fileira de vídeos
        private val apiCache = java.util.concurrent.ConcurrentHashMap<String, List<Video>>()
    }

    private val yellow = Color.rgb(255, 201, 40)
    private val bg = Color.rgb(8, 11, 18)
    private val muted = Color.rgb(176, 186, 202)
    private var s = 1f

    private lateinit var name: String
    private lateinit var playlistId: String

    private lateinit var cover: ImageView
    private lateinit var scroll: ScrollView
    private lateinit var descTv: TextView
    private lateinit var chips: LinearLayout
    private lateinit var cards: LinearLayout
    private lateinit var watchButton: View
    private lateinit var watchLabel: TextView
    private lateinit var sortButton: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var all: List<Video> = emptyList() // mais recente primeiro
    private var ordered: List<Video> = emptyList() // na ordem mostrada na grade
    private var shown = PAGE
    private var sortDesc = true
    private var watchTarget: String? = null
    private var latestId = ""
    private var curHeroId = ""
    private var heroVideo: Video? = null
    private var lastOpened: String? = null
    private var firstResume = true
    private val heroR = Runnable { applyHero() }

    private fun u(v: Int): Int = Math.round(v * s)

    private fun TextView.px(v: Int) {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u(v).toFloat())
    }

    private fun lp(w: Int, h: Int) = LinearLayout.LayoutParams(w, h)

    private fun defaultDesc(): String = Config.DESCRIPTIONS[name] ?: ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PlayerWarmup.start(this, null)
        s = (Math.min(resources.displayMetrics.heightPixels, resources.displayMetrics.widthPixels) / 941f).coerceAtLeast(0.5f)
        name = intent.getStringExtra(EXTRA_NAME) ?: "Programa"
        playlistId = intent.getStringExtra(EXTRA_PLAYLIST_ID) ?: ""
        sortDesc = getSharedPreferences("w2tv", MODE_PRIVATE).getBoolean("prog_sort_desc", true)
        hideSystemUi()
        setContentView(buildUi())
        updateSortLabel()
        watchButton.requestFocus()
        loadVideos()
    }

    override fun onResume() {
        super.onResume()
        if (firstResume) {
            firstResume = false
            return
        }
        // voltou do player: atualiza "Continuar assistindo" e as barras de progresso
        if (all.isNotEmpty()) {
            updateWatchButton()
            rebuildGrid(lastOpened)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---------- layout
    /** Celular/tablet em pé: 2 colunas e a capa do programa em cima, com a grade rolando embaixo. */
    private val portrait get() = resources.displayMetrics.heightPixels > resources.displayMetrics.widthPixels
    private val cols get() = if (portrait) 2 else COLS_LAND

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }
        // topo FIXO (capa, título, botões) e só a grade de vídeos rola embaixo
        if (portrait) root.addView(buildHero(), LinearLayout.LayoutParams(MATCH, (resources.displayMetrics.heightPixels * 0.42f).toInt()))
        else root.addView(buildHero(), LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(buildTabHeader(), lp(MATCH, WRAP))
        scroll = object : ScrollView(this) {
            // quem rola a tela é a gente (scrollToRow): a linha focada sobe até o topo da grade
            override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int = 0
        }.apply {
            setBackgroundColor(bg)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            clipChildren = false
            addView(buildCardsRow())
        }
        if (portrait) root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        else root.addView(scroll, LinearLayout.LayoutParams(MATCH, u(GRID_H)))
        return root
    }

    /** Rola suavemente para a linha do card focado ficar logo abaixo do topo fixo. */
    private fun scrollToRow(card: View) {
        val row = card.parent as? View ?: return
        if (row.isLaidOut && row.height > 0) {
            scroll.smoothScrollTo(0, Math.max(0, row.top - u(18)))
        } else {
            handler.postDelayed({
                if (row.isLaidOut) scroll.smoothScrollTo(0, Math.max(0, row.top - u(18)))
            }, 120L)
        }
    }

    private fun buildHero(): View {
        // capa à direita
        cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.rgb(18, 22, 34))
        }
        // degradê só do lado do texto: esquerda escura -> capa
        val sideFade = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(bg, Color.argb(235, 8, 11, 18), Color.argb(170, 8, 11, 18), Color.argb(80, 8, 11, 18), Color.argb(20, 8, 11, 18), Color.argb(0, 8, 11, 18))
            )
        }
        val topFade = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(150, 8, 11, 18), Color.argb(0, 8, 11, 18))
        )
        val bottomFade = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(0, 8, 11, 18), bg)
            )
        }

        // voltar
        val backIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_back)
            setColorFilter(Color.WHITE)
            setPadding(u(10), u(10), u(10), u(10))
            isFocusable = true
            isClickable = true
            background = focusRing(u(26))
            setOnClickListener { finish() }
            setOnFocusChangeListener { v, f ->
                val sc = if (f) 1.12f else 1f
                v.animate().scaleX(sc).scaleY(sc).setDuration(120).start()
                if (f) heroTo(null)
            }
        }

        // textos (com sombra leve para ler bem sobre a capa)
        val title = TextView(this).apply {
            text = name
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(56)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(10f, 0f, 2f, Color.BLACK)
        }
        chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        addChip("Programa", false)
        descTv = TextView(this).apply {
            text = defaultDesc()
            setTextColor(Color.WHITE)
            px(24)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.1f)
            setShadowLayer(8f, 0f, 2f, Color.BLACK)
        }

        // botão principal (Assistir o mais recente / Continuar assistindo)
        val playIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_play)
            setColorFilter(Color.BLACK)
        }
        watchLabel = TextView(this).apply {
            text = "Assistir"
            setTextColor(Color.BLACK)
            typeface = Typeface.DEFAULT_BOLD
            px(28)
        }
        watchButton = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            background = watchBg()
            addView(playIcon, lp(u(28), u(28)))
            val tl = lp(WRAP, WRAP)
            tl.leftMargin = u(14)
            addView(watchLabel, tl)
            setOnClickListener {
                val t = watchTarget
                if (t == null) {
                    // lista ainda carregando: espera em vez de abrir a playlist sem vídeo definido
                    android.widget.Toast.makeText(this@ProgramActivity, "Carregando os vídeos, aguarde...", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    lastOpened = t
                    openVideo(t)
                }
            }
            setOnFocusChangeListener { v, f ->
                val sc = if (f) 1.04f else 1f
                v.animate().scaleX(sc).scaleY(sc).setDuration(120).start()
                if (f) heroTo(null)
            }
        }

        // botão de ordem (mais recentes / mais antigos)
        sortButton = TextView(this).apply {
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(24)
            gravity = Gravity.CENTER
            setPadding(u(26), 0, u(26), 0)
            isFocusable = true
            isClickable = true
            background = darkBtnBg()
            setOnClickListener {
                sortDesc = !sortDesc
                getSharedPreferences("w2tv", MODE_PRIVATE).edit().putBoolean("prog_sort_desc", sortDesc).apply()
                updateSortLabel()
                shown = PAGE
                rebuildGrid(null)
            }
            setOnFocusChangeListener { v, f ->
                (v as TextView).setTextColor(if (f) Color.BLACK else Color.WHITE)
                val sc = if (f) 1.04f else 1f
                v.animate().scaleX(sc).scaleY(sc).setDuration(120).start()
                if (f) heroTo(null)
            }
        }

        val buttons = LinearLayout(this).apply {
            clipChildren = false
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(watchButton, lp(u(430), u(66)))
            val sl = lp(WRAP, u(66))
            sl.leftMargin = u(18)
            addView(sortButton, sl)
        }

        val texts = LinearLayout(this).apply {
            clipChildren = false
            orientation = LinearLayout.VERTICAL
            addView(title, lp(MATCH, WRAP))
            val cl = lp(WRAP, WRAP)
            cl.topMargin = u(14)
            addView(chips, cl)
            val dl = lp(MATCH, WRAP)
            dl.topMargin = u(16)
            addView(descTv, dl)
            val bl = lp(WRAP, WRAP)
            bl.topMargin = u(22)
            addView(buttons, bl)
        }

        return FrameLayout(this).apply {
            clipChildren = false
            // capa como na referência: metade direita da tela, altura toda do topo,
            // com um degradê largo e suave na emenda com o texto
            val sw = resources.displayMetrics.widthPixels
            val imgW = if (portrait) sw else (sw * 0.56f).toInt()
            val coverBox = object : FrameLayout(this@ProgramActivity) {
                // degradês desenhados por cima da imagem, sempre do tamanho do quadro
                override fun dispatchDraw(canvas: android.graphics.Canvas) {
                    super.dispatchDraw(canvas)
                    val w = width
                    val h = height
                    val fw = (w * (if (portrait) 0.3f else 0.55f)).toInt()
                    sideFade.background.setBounds(0, 0, fw, h)
                    sideFade.background.draw(canvas)
                    val bh = if (portrait) (h * 0.7f).toInt() else u(120)
                    bottomFade.background.setBounds(0, h - bh, w, h)
                    bottomFade.background.draw(canvas)
                    val th = u(80)
                    topFade.setBounds(0, 0, w, th)
                    topFade.draw(canvas)
                }
            }
            coverBox.addView(cover, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(coverBox, FrameLayout.LayoutParams(imgW, MATCH, Gravity.END))
            val bp = FrameLayout.LayoutParams(u(64), u(64), Gravity.TOP or Gravity.START)
            bp.leftMargin = u(34)
            bp.topMargin = u(30)
            addView(backIcon, bp)
            val tp = FrameLayout.LayoutParams((resources.displayMetrics.widthPixels * (if (portrait) 0.92f else 0.58f)).toInt(), WRAP, Gravity.BOTTOM or Gravity.START)
            tp.leftMargin = u(48)
            tp.bottomMargin = u(30)
            addView(texts, tp)
        }
    }

    private fun addChip(text: String, highlight: Boolean) {
        val t = TextView(this).apply {
            this.text = text
            setTextColor(if (highlight) Color.BLACK else Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(22)
            setPadding(u(14), u(6), u(14), u(6))
            background = GradientDrawable().apply {
                cornerRadius = u(8).toFloat()
                setColor(if (highlight) yellow else Color.argb(150, 70, 76, 92))
            }
        }
        val l = lp(WRAP, WRAP)
        if (chips.childCount > 0) l.leftMargin = u(12)
        chips.addView(t, l)
    }

    private fun buildTabHeader(): View {
        val label = TextView(this).apply {
            text = "Vídeos"
            setTextColor(Color.WHITE)
            px(30)
        }
        val underline = View(this).apply { setBackgroundColor(Color.WHITE) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label)
            val ul = lp(MATCH, Math.max(2, u(3)))
            ul.topMargin = u(10)
            addView(underline, ul)
        }
        return LinearLayout(this).apply {
            setPadding(u(66), u(8), 0, u(10))
            addView(box)
        }
    }

    private fun buildCardsRow(): View {
        cards = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(52), u(18), u(52), u(40))
            clipChildren = false
            clipToPadding = false
        }
        showMessage("Carregando vídeos...")
        return cards
    }

    private fun showMessage(msg: String) {
        cards.removeAllViews()
        val t = TextView(this).apply {
            text = msg
            setTextColor(muted)
            px(24)
            setPadding(0, u(40), 0, u(40))
        }
        cards.addView(t)
    }

    // ---------- estilos
    private fun watchBg(): StateListDrawable {
        fun box(stroke: Int, w: Int): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = u(14).toFloat()
            setColor(Color.WHITE)
            if (w > 0) setStroke(w, stroke)
        }
        return StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_focused),
                ringBg(Color.WHITE, yellow, u(14), Math.max(3, u(4)), Math.max(2, u(3)))
            )
            addState(intArrayOf(), box(0, 0))
        }
    }

    private fun darkBtnBg(): StateListDrawable {
        fun box(fill: Int, stroke: Int, w: Int): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = u(14).toFloat()
            setColor(fill)
            if (w > 0) setStroke(w, stroke)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), box(yellow, yellow, 0))
            addState(intArrayOf(), box(Color.argb(200, 14, 18, 30), Color.argb(110, 255, 255, 255), Math.max(2, u(2))))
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

    private fun focusRing(radius: Int): StateListDrawable {
        val ring = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius.toFloat()
            setColor(Color.TRANSPARENT)
            setStroke(Math.max(3, u(4)), yellow)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), ring)
            addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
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

    private fun updateSortLabel() {
        sortButton.text = if (sortDesc) "Ordem: mais recentes" else "Ordem: mais antigos"
    }

    // ---------- capa que acompanha o seletor
    private fun heroTo(v: Video?) {
        if (v == null && ::scroll.isInitialized) scroll.smoothScrollTo(0, 0)
        heroVideo = v
        handler.removeCallbacks(heroR)
        handler.postDelayed(heroR, 160L)
    }

    private fun applyHero() {
        val v = heroVideo
        val id = if (v != null) v.id else latestId
        descTv.text = if (v != null) v.title else defaultDesc()
        if (id.isNotEmpty() && id != curHeroId) {
            curHeroId = id
            Thumbs.loadUrl(
                "https://i.ytimg.com/vi/$id/maxresdefault.jpg",
                "https://i.ytimg.com/vi/$id/hqdefault.jpg"
            ) { bmp -> if (curHeroId == id) cover.setImageBitmap(bmp) }
        }
    }

    // ---------- dados
    private fun loadVideos() {
        val fromApi = apiCache[playlistId]
        if (fromApi != null) {
            render(fromApi)
            return
        }
        val quick = Catalog.playlist(playlistId)
        val hasKey = Config.YT_API_KEY.isNotBlank()
        if (quick != null) render(quick) // mostra já o que o app conhece
        Thread {
            // lista pronta do site (todos os vídeos da playlist, sem gastar a cota)
            var list: List<Video> = try { DataFeed.playlist(playlistId) } catch (e: Exception) { emptyList() }
            if (list.isNotEmpty()) apiCache[playlistId] = list
            if (list.isEmpty() && hasKey) {
                try {
                    list = YouTubeFeed.fetchPlaylistApi(Config.YT_API_KEY, playlistId, 200)
                    if (list.isNotEmpty()) apiCache[playlistId] = list
                } catch (e: Exception) {
                    ErrorLog.log("API", e)
                }
            }
            var failed = false
            if (list.isEmpty() && quick == null) {
                try {
                    list = YouTubeFeed.fetchPlaylistVideos(playlistId)
                    Catalog.cachePlaylist(playlistId, list)
                } catch (e: Exception) {
                    ErrorLog.log("Rede", e)
                    failed = true
                }
            }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (failed) {
                    showMessage("Sem conexão. Verifique a internet da TV.")
                } else if (list.isNotEmpty() && list.size >= all.size) {
                    render(list)
                }
            }
        }.start()
    }

    private fun render(list: List<Video>) {
        if (list.isEmpty()) {
            showMessage("Nenhum vídeo encontrado neste programa.")
            return
        }
        // completa duração e estado com o que o catálogo da API já conhece
        val info = HashMap<String, Video>()
        for (c in Catalog.videos) info[c.id] = c
        all = list.map { v ->
            val c = info[v.id]
            if (c == null) v else v.copy(
                durationSec = if (v.durationSec == 0) c.durationSec else v.durationSec,
                status = if (v.status.isEmpty()) c.status else v.status
            )
        }.sortedByDescending { it.published }
        latestId = all[0].id

        chips.removeAllViews()
        addChip("Programa", false)
        addChip(if (all.size == 1) "1 vídeo" else "${all.size} vídeos", false)
        val last = all[0].published
        if (last.length >= 4) addChip(last.substring(0, 4), false)
        val lastDate = formatDate(last)
        if (lastDate.isNotEmpty()) addChip("Último: $lastDate", false)

        updateWatchButton()
        heroVideo = null
        applyHero()
        rebuildGrid(currentFocus?.tag as? String)
    }

    /** "Continuar assistindo" se já começou algum vídeo deste programa; senão, o mais recente. */
    private fun updateWatchButton() {
        val w = if (Settings.resume) Settings.watchList(100).firstOrNull { x -> all.any { it.id == x.id } } else null
        if (w != null) {
            watchTarget = w.id
            watchLabel.text = "Continuar assistindo"
        } else if (all.isNotEmpty()) {
            watchTarget = all[0].id
            watchLabel.text = "Assistir o mais recente"
        } else {
            watchTarget = null
            watchLabel.text = "Assistir"
        }
    }

    private fun findCard(id: String): View? {
        for (i in 0 until cards.childCount) {
            val row = cards.getChildAt(i) as? LinearLayout ?: continue
            for (j in 0 until row.childCount) {
                val c = row.getChildAt(j)
                if (c.tag == id) return c
            }
        }
        return null
    }

    /** Monta a grade (4 colunas, 12 por vez). `focusId` é o vídeo que deve ficar com o seletor. */
    private fun rebuildGrid(focusId: String?) {
        cards.removeAllViews()
        ordered = if (sortDesc) all else all.reversed()
        val watched = HashMap<String, Settings.Watch>()
        if (Settings.resume) for (w in Settings.watchList(100)) watched[w.id] = w
        val total = ordered.size
        val hasMore = total > shown
        // com mais vídeos pela frente, o último espaço da grade vira o card "Ver mais"
        val count = if (hasMore) shown - 1 else total
        val slots = if (hasMore) shown else total
        val gap = u(18)
        val cw = (resources.displayMetrics.widthPixels - 2 * u(52) - (cols - 1) * gap) / cols
        var row: LinearLayout? = null
        for (i in 0 until slots) {
            if (i % cols == 0) {
                val r = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    clipChildren = false
                }
                val rl = lp(MATCH, WRAP)
                rl.bottomMargin = u(14)
                cards.addView(r, rl)
                row = r
            }
            val l = lp(cw, WRAP)
            if (i % cols != cols - 1) l.rightMargin = gap
            if (i < count) {
                row?.addView(buildCard(ordered[i], cw, watched[ordered[i].id]), l)
            } else {
                row?.addView(buildMoreTile(cw) {
                    val firstNew = ordered.getOrNull(count)?.id
                    shown += PAGE
                    rebuildGrid(firstNew)
                }, l)
            }
        }
        if (focusId != null) findCard(focusId)?.requestFocus()
    }

    /** Card "Ver mais": mesmo tamanho da miniatura, fundo escuro, seta amarela. */
    private fun buildMoreTile(cw: Int, onMore: () -> Unit): View {
        val iw = cw - u(12)
        val ih = iw * 9 / 16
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
        val inner = FrameLayout(this).apply {
            roundClip(this, u(12))
            setBackgroundColor(Color.rgb(20, 26, 38))
            addView(box, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isClickable = true
            foreground = focusRing(u(14))
            setPadding(u(6), u(6), u(6), u(6))
            addView(inner, lp(MATCH, ih))
            setOnClickListener { onMore() }
            setOnFocusChangeListener { view, f ->
                val sc = if (f) 1.05f else 1f
                view.animate().scaleX(sc).scaleY(sc).setDuration(120).start()
                if (f) scrollToRow(view)
            }
        }
    }

    private fun badge(text: String, fill: Int, textColor: Int): TextView = TextView(this).apply {
        this.text = text
        setTextColor(textColor)
        typeface = Typeface.DEFAULT_BOLD
        px(17)
        setPadding(u(10), u(3), u(10), u(3))
        background = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = u(6).toFloat()
        }
    }

    private fun buildCard(v: Video, cw: Int, w: Settings.Watch?): View {
        val iw = cw - u(12)
        val ih = iw * 9 / 16
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.rgb(25, 30, 42))
        }
        val imgWrap = FrameLayout(this).apply {
            roundClip(this, u(12))
            addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        // etiquetas: AO VIVO / NOVO (canto de cima) e duração (canto de baixo)
        val pub = parsePub(v.published)
        val isNew = pub > 0L && System.currentTimeMillis() - pub < 7L * 86_400_000L
        val tag: TextView? = when {
            v.status == "live" -> badge("AO VIVO", Color.rgb(220, 40, 40), Color.WHITE)
            isNew -> badge("NOVO", yellow, Color.BLACK)
            else -> null
        }
        if (tag != null) {
            val tl = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.START)
            tl.setMargins(u(8), u(8), 0, 0)
            imgWrap.addView(tag, tl)
        }
        if (v.durationSec > 0) {
            val dur = badge(fmtDur(v.durationSec), Color.argb(190, 0, 0, 0), Color.WHITE)
            val dl = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END)
            dl.setMargins(0, 0, u(8), u(10))
            imgWrap.addView(dur, dl)
        }
        // barra amarela: quanto você já viu
        if (w != null && w.dur > 0) {
            val frac = (w.t.toFloat() / w.dur.toFloat()).coerceIn(0.03f, 1f)
            val bar = View(this).apply { setBackgroundColor(yellow) }
            imgWrap.addView(
                bar,
                FrameLayout.LayoutParams(Math.max(2, (iw * frac).toInt()), Math.max(3, u(5)), Gravity.BOTTOM or Gravity.START)
            )
        }

        // ícone de play que aparece no card selecionado (como no Globoplay)
        val playOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(70, 0, 0, 0))
            alpha = 0f
            addView(PlayTriangleView(this@ProgramActivity), FrameLayout.LayoutParams(u(62), u(70), Gravity.CENTER))
        }
        imgWrap.addView(playOverlay, FrameLayout.LayoutParams(MATCH, MATCH))

        val title = TextView(this).apply {
            text = v.title
            setTextColor(Color.WHITE)
            px(22)
            minLines = 2
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val meta = TextView(this).apply {
            text = metaLine(v)
            setTextColor(muted)
            px(19)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            this.tag = v.id
            isFocusable = true
            isClickable = true
            foreground = focusRing(u(14))
            setPadding(u(6), u(6), u(6), u(6))
            addView(imgWrap, lp(MATCH, ih))
            val tl = lp(MATCH, WRAP)
            tl.topMargin = u(8)
            addView(title, tl)
            addView(meta, lp(MATCH, WRAP))
            setOnClickListener {
                lastOpened = v.id
                openVideo(v.id)
            }
            setOnFocusChangeListener { view, f ->
                val sc = if (f) 1.05f else 1f
                view.animate().scaleX(sc).scaleY(sc).setDuration(120).start()
                playOverlay.animate().alpha(if (f) 1f else 0f).setDuration(150).start()
                if (f) {
                    heroTo(v)
                    scrollToRow(view)
                }
            }
        }
        Thumbs.load(v.id) { bmp -> img.setImageBitmap(bmp) }
        return card
    }

    /** Abre o vídeo; os seguintes da grade (na ordem mostrada) tocam em sequência. */
    private fun openVideo(id: String) {
        val i = Intent(this, PlayerActivity::class.java)
        i.putExtra(PlayerActivity.EXTRA_VIDEO_ID, id)
        val idx = ordered.indexOfFirst { it.id == id }
        if (idx >= 0) {
            val sub = ordered.subList(idx, Math.min(ordered.size, idx + 100))
            i.putExtra(PlayerActivity.EXTRA_QUEUE_IDS, sub.map { it.id }.toTypedArray())
            i.putExtra(PlayerActivity.EXTRA_QUEUE_TITLES, sub.map { it.title }.toTypedArray())
        }
        startActivity(i)
    }

    // ---------- textos
    private fun parsePub(iso: String): Long {
        if (iso.length < 10) return 0L
        return YouTubeFeed.parseIso(if (iso.length == 10) iso + "T00:00:00" else iso)
    }

    private fun metaLine(v: Video): String {
        val parts = ArrayList<String>()
        val ep = Regex("(?i)\\b(?:ep|epis[óo]dio)\\.?\\s*#?(\\d+)").find(v.title)?.groupValues?.get(1)
        if (ep != null) parts.add("Ep. $ep")
        val d = formatDate(v.published)
        if (d.isNotEmpty()) parts.add(d)
        val a = ago(parsePub(v.published))
        if (a.isNotEmpty()) parts.add(a)
        return parts.joinToString(" • ")
    }

    private fun ago(t: Long): String {
        if (t <= 0L) return ""
        val d = (System.currentTimeMillis() - t) / 86_400_000L
        return when {
            d < 1L -> "hoje"
            d == 1L -> "ontem"
            d < 30L -> "há $d dias"
            d < 365L -> if (d / 30L == 1L) "há 1 mês" else "há ${d / 30L} meses"
            else -> if (d / 365L == 1L) "há 1 ano" else "há ${d / 365L} anos"
        }
    }

    private fun fmtDur(sec: Int): String {
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val ss = sec % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, ss) else String.format("%d:%02d", m, ss)
    }

    private fun formatDate(iso: String): String {
        if (iso.length < 10) return ""
        val p = iso.substring(0, 10).split("-")
        return if (p.size == 3) "${p[2]}/${p[1]}/${p[0]}" else ""
    }

    private fun hideSystemUi() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }
}
