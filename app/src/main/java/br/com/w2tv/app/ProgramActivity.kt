package br.com.w2tv.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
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
import android.widget.TextView

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/**
 * Tela de um programa (aberta ao clicar no banner em "Programas"):
 * capa grande com título, informações e botão Assistir; abaixo, a lista de vídeos.
 */
class ProgramActivity : Activity() {
    companion object {
        const val EXTRA_NAME = "name"
        const val EXTRA_PLAYLIST_ID = "playlist_id"
    }

    private val yellow = Color.rgb(255, 201, 40)
    private val bg = Color.rgb(8, 11, 18)
    private val muted = Color.rgb(176, 186, 202)
    private var s = 1f

    private lateinit var name: String
    private lateinit var playlistId: String

    private lateinit var cover: ImageView
    private lateinit var chips: LinearLayout
    private lateinit var cards: LinearLayout
    private lateinit var watchButton: View

    private fun u(v: Int): Int = Math.round(v * s)

    private fun TextView.px(v: Int) {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u(v).toFloat())
    }

    private fun lp(w: Int, h: Int) = LinearLayout.LayoutParams(w, h)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        s = (resources.displayMetrics.heightPixels / 941f).coerceAtLeast(0.5f)
        name = intent.getStringExtra(EXTRA_NAME) ?: "Programa"
        playlistId = intent.getStringExtra(EXTRA_PLAYLIST_ID) ?: ""
        hideSystemUi()
        setContentView(buildUi())
        watchButton.requestFocus()
        loadVideos()
    }

    // ---------- layout
    private fun buildUi(): View {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(0, 0, 0, u(30))
        }
        content.addView(buildHero(), lp(MATCH, u(700)))
        content.addView(buildTabHeader(), lp(MATCH, WRAP))
        content.addView(buildCardsRow(), lp(MATCH, WRAP))

        return ScrollView(this).apply {
            setBackgroundColor(bg)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = true
            addView(content)
        }
    }

    private fun buildHero(): View {
        // capa à direita
        cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.rgb(18, 22, 34))
        }
        // degradê: esquerda escura -> capa
        val sideFade = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(bg, bg, Color.argb(0, 8, 11, 18))
            )
        }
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
            }
        }

        // textos
        val title = TextView(this).apply {
            text = name
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(64)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        addChip("Programa", false)
        val desc = TextView(this).apply {
            text = Config.DESCRIPTIONS[name] ?: ""
            setTextColor(Color.WHITE)
            px(26)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.1f)
        }

        val playIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_play)
            setColorFilter(Color.BLACK)
        }
        val playLabel = TextView(this).apply {
            text = "Assistir"
            setTextColor(Color.BLACK)
            typeface = Typeface.DEFAULT_BOLD
            px(30)
        }
        watchButton = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            background = watchBg()
            addView(playIcon, lp(u(30), u(30)))
            val tl = lp(WRAP, WRAP)
            tl.leftMargin = u(14)
            addView(playLabel, tl)
            setOnClickListener {
                val i = Intent(this@ProgramActivity, PlayerActivity::class.java)
                i.putExtra(PlayerActivity.EXTRA_PLAYLIST_ID, playlistId)
                startActivity(i)
            }
            setOnFocusChangeListener { v, f ->
                val sc = if (f) 1.04f else 1f
                v.animate().scaleX(sc).scaleY(sc).setDuration(120).start()
            }
        }

        val texts = LinearLayout(this).apply {
            clipChildren = false
            orientation = LinearLayout.VERTICAL
            addView(title, lp(MATCH, WRAP))
            val cl = lp(WRAP, WRAP)
            cl.topMargin = u(22)
            addView(chips, cl)
            val dl = lp(MATCH, WRAP)
            dl.topMargin = u(26)
            addView(desc, dl)
            val bl = lp(MATCH, u(78))
            bl.topMargin = u(30)
            addView(watchButton, bl)
        }

        return FrameLayout(this).apply {
            clipChildren = false
            addView(cover, FrameLayout.LayoutParams(u(1250), MATCH, Gravity.END))
            addView(sideFade, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(bottomFade, FrameLayout.LayoutParams(MATCH, u(220), Gravity.BOTTOM))
            val bp = FrameLayout.LayoutParams(u(64), u(64), Gravity.TOP or Gravity.START)
            bp.leftMargin = u(34)
            bp.topMargin = u(30)
            addView(backIcon, bp)
            val tp = FrameLayout.LayoutParams(u(900), WRAP, Gravity.BOTTOM or Gravity.START)
            tp.leftMargin = u(48)
            tp.bottomMargin = u(60)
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
            orientation = LinearLayout.HORIZONTAL
            setPadding(u(52), u(14), u(52), u(14))
            clipChildren = false
            clipToPadding = false
        }
        showMessage("Carregando vídeos...")
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipChildren = false
            clipToPadding = false
            addView(cards, FrameLayout.LayoutParams(WRAP, WRAP))
        }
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

    // ---------- dados
    private fun loadVideos() {
        val cached = Catalog.playlist(playlistId)
        if (cached != null) {
            render(cached)
            return
        }
        Thread {
            val list: List<Video>? = try {
                YouTubeFeed.fetchPlaylistVideos(playlistId).also { Catalog.cachePlaylist(playlistId, it) }
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (list == null) showMessage("Sem conexão. Verifique a internet da TV.") else render(list)
            }
        }.start()
    }

    private fun render(list: List<Video>) {
        if (list.isEmpty()) {
            showMessage("Nenhum vídeo encontrado neste programa.")
            return
        }
        val sorted = list.sortedByDescending { it.published }
        addChip(if (sorted.size == 1) "1 vídeo" else "${sorted.size} vídeos", false)
        if (sorted[0].published.length >= 4) addChip(sorted[0].published.substring(0, 4), false)

        // capa = miniatura grande do vídeo mais recente
        val id = sorted[0].id
        Thumbs.loadUrl(
            "https://i.ytimg.com/vi/$id/maxresdefault.jpg",
            "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        ) { bmp -> cover.setImageBitmap(bmp) }

        cards.removeAllViews()
        for (v in sorted) {
            val l = lp(u(340), u(250))
            l.rightMargin = u(18)
            cards.addView(buildCard(v), l)
        }
    }

    private fun buildCard(v: Video): View {
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.rgb(25, 30, 42))
        }
        val title = TextView(this).apply {
            text = v.title
            setTextColor(Color.WHITE)
            px(22)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val date = TextView(this).apply {
            text = formatDate(v.published)
            setTextColor(muted)
            px(19)
        }
        val imgWrap = FrameLayout(this).apply {
            roundClip(this, u(12))
            addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isClickable = true
            foreground = focusRing(u(14))
            setPadding(u(6), u(6), u(6), u(6))
            addView(imgWrap, lp(MATCH, u(172)))
            val tl = lp(MATCH, WRAP)
            tl.topMargin = u(8)
            addView(title, tl)
            addView(date, lp(MATCH, WRAP))
            setOnClickListener {
                val i = Intent(this@ProgramActivity, PlayerActivity::class.java)
                i.putExtra(PlayerActivity.EXTRA_VIDEO_ID, v.id)
                startActivity(i)
            }
            setOnFocusChangeListener { view, f ->
                val sc = if (f) 1.05f else 1f
                view.animate().scaleX(sc).scaleY(sc).setDuration(120).start()
            }
        }
        Thumbs.load(v.id) { bmp -> img.setImageBitmap(bmp) }
        return card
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
