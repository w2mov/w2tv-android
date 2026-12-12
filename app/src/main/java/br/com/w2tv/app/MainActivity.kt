package br.com.w2tv.app

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val yellow = Color.rgb(255, 212, 0)
    private val bg = Color.rgb(8, 11, 18)
    private val muted = Color.rgb(160, 168, 184)

    private lateinit var liveButton: Button
    private lateinit var statusText: TextView
    private lateinit var listStatus: TextView
    private lateinit var sections: LinearLayout

    private var latest: List<Video> = emptyList()
    private var programs: List<Pair<String, List<Video>>> = emptyList()
    private var autoOpened = false
    private var loadingCatalog = false
    private var running = false

    private val liveCheck = object : Runnable {
        override fun run() {
            checkLive()
            handler.postDelayed(this, Config.LIVE_CHECK_MS)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideSystemUi()
        setContentView(buildUi())
        liveButton.requestFocus()
        loadCatalog()
    }

    // ---------- layout: capa em cima; embaixo, Últimos vídeos e uma fileira por programa
    private fun buildUi(): View {
        // ---- capa
        val heroImage = ImageView(this).apply {
            setImageResource(R.drawable.hero_banner)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        val fade = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(0, 8, 11, 18), bg)
            )
        }
        liveButton = Button(this).apply {
            text = "ASSISTIR AO VIVO"
            textSize = 18f
            isFocusable = true
            isFocusableInTouchMode = true
            background = buttonBg()
            setTextColor(
                ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
                    intArrayOf(Color.BLACK, yellow)
                )
            )
            setOnClickListener { openPlayer(null) }
        }
        statusText = TextView(this).apply {
            text = "Verificando live..."
            textSize = 16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(muted)
            setShadowLayer(6f, 0f, 2f, Color.BLACK)
        }
        val heroActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(liveButton, LinearLayout.LayoutParams(dp(250), dp(52)))
            val lp = LinearLayout.LayoutParams(WRAP, WRAP)
            lp.leftMargin = dp(20)
            addView(statusText, lp)
        }
        val hero = FrameLayout(this).apply {
            addView(heroImage, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(fade, FrameLayout.LayoutParams(MATCH, dp(110), Gravity.BOTTOM))
            val lp = FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START)
            lp.leftMargin = dp(40)
            lp.bottomMargin = dp(14)
            addView(heroActions, lp)
        }

        // ---- fileiras
        listStatus = TextView(this).apply {
            text = "Carregando vídeos..."
            textSize = 14f
            setTextColor(muted)
            setPadding(dp(40), dp(10), 0, dp(4))
        }
        sections = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(hero, LinearLayout.LayoutParams(MATCH, dp(240)))
            addView(listStatus)
            addView(sections, LinearLayout.LayoutParams(MATCH, WRAP))
            setPadding(0, 0, 0, dp(24))
        }
        return ScrollView(this).apply {
            setBackgroundColor(bg)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = true
            addView(content)
        }
    }

    private fun buttonBg(): StateListDrawable {
        fun box(fill: Int, stroke: Int): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(fill)
            setStroke(dp(3), stroke)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), box(yellow, Color.WHITE))
            addState(intArrayOf(android.R.attr.state_pressed), box(yellow, Color.WHITE))
            addState(intArrayOf(), box(Color.rgb(20, 26, 38), yellow))
        }
    }

    private fun cardBg(): StateListDrawable {
        fun box(fill: Int, stroke: Int): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            setColor(fill)
            setStroke(dp(3), stroke)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), box(Color.argb(40, 255, 212, 0), yellow))
            addState(intArrayOf(), box(Color.TRANSPARENT, Color.TRANSPARENT))
        }
    }

    private fun buildCard(v: Video): View {
        val thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.rgb(25, 30, 42))
        }
        val title = TextView(this).apply {
            text = v.title
            textSize = 13f
            setTextColor(Color.WHITE)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(6), 0, 0)
        }
        val date = TextView(this).apply {
            text = formatDate(v.published)
            textSize = 11f
            setTextColor(muted)
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isClickable = true
            background = cardBg()
            setPadding(dp(6), dp(6), dp(6), dp(6))
            addView(thumb, LinearLayout.LayoutParams(dp(200), dp(112)))
            addView(title, LinearLayout.LayoutParams(dp(200), WRAP))
            addView(date, LinearLayout.LayoutParams(dp(200), WRAP))
            setOnClickListener { openPlayer(v.id) }
            setOnFocusChangeListener { view, hasFocus ->
                val s = if (hasFocus) 1.06f else 1f
                view.animate().scaleX(s).scaleY(s).setDuration(120).start()
            }
        }
        Thumbs.load(v.id) { bmp -> thumb.setImageBitmap(bmp) }
        return card
    }

    private fun addSection(title: String, items: List<Video>) {
        val header = TextView(this).apply {
            text = title
            textSize = 16f
            setTextColor(yellow)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(40), dp(14), 0, 0)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(34), dp(10), dp(34), dp(10))
            clipChildren = false
            clipToPadding = false
        }
        for (v in items) {
            val lp = LinearLayout.LayoutParams(WRAP, WRAP)
            lp.rightMargin = dp(14)
            row.addView(buildCard(v), lp)
        }
        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipChildren = false
            clipToPadding = false
            addView(row, FrameLayout.LayoutParams(WRAP, WRAP))
        }
        sections.addView(header)
        sections.addView(scroller, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    private fun renderSections() {
        sections.removeAllViews()
        if (latest.isNotEmpty()) addSection("ÚLTIMOS VÍDEOS", latest)
        for ((name, list) in programs) {
            if (list.isNotEmpty()) addSection(name.uppercase(), list)
        }
    }

    // ---------- ciclo de vida: checagem periódica da live
    override fun onResume() {
        super.onResume()
        running = true
        handler.removeCallbacks(liveCheck)
        handler.post(liveCheck)
        if (latest.isEmpty() && programs.isEmpty()) loadCatalog()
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
            val live: Boolean? = try {
                YouTubeFeed.isLiveNow()
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                if (!running || isFinishing) return@runOnUiThread
                applyLiveState(live)
            }
        }.start()
    }

    private fun applyLiveState(live: Boolean?) {
        if (live == true) {
            statusText.text = "● AO VIVO AGORA"
            statusText.setTextColor(Color.rgb(255, 70, 70))
            if (Config.AUTO_OPEN_LIVE && !autoOpened) {
                autoOpened = true
                openPlayer(null)
            }
        } else if (live == false) {
            statusText.text = "Sem live no momento"
            statusText.setTextColor(muted)
        } else {
            statusText.text = "Não foi possível verificar a live"
            statusText.setTextColor(muted)
        }
    }

    // ---------- catálogo: últimos vídeos + playlists (uma fileira por programa)
    private fun loadCatalog() {
        if (loadingCatalog) return
        loadingCatalog = true
        Thread {
            val latestResult: List<Video>? = try {
                YouTubeFeed.fetchChannelVideos()
            } catch (e: Exception) {
                null
            }
            val progs = ArrayList<Pair<String, List<Video>>>()
            for ((name, id) in Config.PLAYLISTS) {
                if (id.isBlank()) continue
                try {
                    progs.add(name to YouTubeFeed.fetchPlaylistVideos(id))
                } catch (e: Exception) {
                    // playlist indisponível: pula, sem derrubar o resto
                }
            }
            runOnUiThread {
                loadingCatalog = false
                if (isFinishing) return@runOnUiThread
                latest = latestResult ?: emptyList()
                programs = progs
                renderSections()
                if (sections.childCount == 0) {
                    listStatus.visibility = View.VISIBLE
                    listStatus.text = "Sem conexão ou nenhum vídeo encontrado. Verifique a internet da TV."
                } else {
                    listStatus.visibility = View.GONE
                }
            }
        }.start()
    }

    private fun openPlayer(videoId: String?) {
        val intent = Intent(this, PlayerActivity::class.java)
        if (videoId != null) intent.putExtra(PlayerActivity.EXTRA_VIDEO_ID, videoId)
        startActivity(intent)
    }

    private fun formatDate(iso: String): String {
        if (iso.length < 10) return ""
        val p = iso.substring(0, 10).split("-")
        return if (p.size == 3) "${p[2]}/${p[1]}/${p[0]}" else ""
    }
}
