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
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val videos = ArrayList<Video>()
    private val yellow = Color.rgb(255, 212, 0)

    private lateinit var liveButton: Button
    private lateinit var statusText: TextView
    private lateinit var listStatus: TextView
    private lateinit var adapter: VideoAdapter

    private var autoOpened = false
    private var loadingVideos = false
    private var running = false

    private class Row(val root: LinearLayout, val thumb: ImageView, val title: TextView, val date: TextView)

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
        loadVideos()
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.rgb(8, 11, 18))
            setPadding(dp(40), dp(28), dp(40), dp(28))
        }

        // ---- coluna esquerda
        val logo = TextView(this).apply {
            text = "W2TV"
            textSize = 56f
            setTextColor(yellow)
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD)
        }
        val subtitle = TextView(this).apply {
            text = "INFORMAÇÃO • ENTRETENIMENTO • AO VIVO"
            textSize = 13f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(28))
        }
        liveButton = Button(this).apply {
            text = "ASSISTIR AO VIVO"
            textSize = 20f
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
            textSize = 15f
            setTextColor(Color.rgb(160, 168, 184))
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        }
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(logo)
            addView(subtitle)
            addView(liveButton, LinearLayout.LayoutParams(dp(280), dp(60)))
            addView(statusText)
        }

        // ---- coluna direita
        val header = TextView(this).apply {
            text = "ÚLTIMOS VÍDEOS"
            textSize = 16f
            setTextColor(yellow)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(10), 0, 0, dp(8))
        }
        listStatus = TextView(this).apply {
            text = "Carregando vídeos..."
            textSize = 15f
            setTextColor(Color.rgb(160, 168, 184))
            setPadding(dp(10), 0, 0, dp(8))
        }
        adapter = VideoAdapter()
        val listView = ListView(this).apply {
            this.adapter = this@MainActivity.adapter
            divider = null
            isVerticalScrollBarEnabled = false
            isFocusable = true
            selector = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(Color.argb(40, 255, 212, 0))
                setStroke(dp(3), yellow)
            }
            setDrawSelectorOnTop(true)
            setOnItemClickListener { _, _, position, _ -> openPlayer(videos[position].id) }
        }
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(header)
            addView(listStatus)
            addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        root.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        root.addView(right, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.5f))
        return root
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

    // ---------- ciclo de vida: checagem periódica da live
    override fun onResume() {
        super.onResume()
        running = true
        handler.removeCallbacks(liveCheck)
        handler.post(liveCheck)
        if (videos.isEmpty()) loadVideos()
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
            statusText.setTextColor(Color.rgb(160, 168, 184))
        } else {
            statusText.text = "Não foi possível verificar a live"
            statusText.setTextColor(Color.rgb(160, 168, 184))
        }
    }

    // ---------- vídeos
    private fun loadVideos() {
        if (loadingVideos) return
        loadingVideos = true
        Thread {
            val result: List<Video>? = try {
                YouTubeFeed.fetchVideos()
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                loadingVideos = false
                if (isFinishing) return@runOnUiThread
                if (result == null) {
                    listStatus.text = "Sem conexão. Verifique a internet da TV."
                } else {
                    videos.clear()
                    videos.addAll(result)
                    adapter.notifyDataSetChanged()
                    listStatus.visibility = if (videos.isEmpty()) View.VISIBLE else View.GONE
                    if (videos.isEmpty()) listStatus.text = "Nenhum vídeo encontrado."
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

    private fun buildRow(): Row {
        val thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.rgb(25, 30, 42))
        }
        val title = TextView(this).apply {
            textSize = 17f
            setTextColor(Color.WHITE)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val date = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(160, 168, 184))
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title)
            addView(date)
        }
        val rowRoot = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            addView(thumb, LinearLayout.LayoutParams(dp(160), dp(90)))
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            lp.leftMargin = dp(16)
            addView(texts, lp)
        }
        val row = Row(rowRoot, thumb, title, date)
        rowRoot.tag = row
        return row
    }

    private inner class VideoAdapter : BaseAdapter() {
        override fun getCount(): Int = videos.size
        override fun getItem(position: Int): Any = videos[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = (convertView?.tag as? Row) ?: buildRow()
            val v = videos[position]
            row.title.text = v.title
            row.date.text = formatDate(v.published)
            row.thumb.tag = v.id
            row.thumb.setImageDrawable(null)
            Thumbs.load(v.id) { bmp ->
                if (row.thumb.tag == v.id) row.thumb.setImageBitmap(bmp)
            }
            return row.root
        }
    }
}
