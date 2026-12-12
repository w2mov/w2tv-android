package br.com.w2tv.beta

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

private data class VideoItem(val id: String, val title: String, val date: String, val playlistCategory: String? = null) {
    val watchUrl: String get() = "https://www.youtube.com/watch?v=$id"
    val thumbnail: String get() = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
}

class MainActivity : Activity() {
    private val handle = "@w2cast"
    // IDs das playlists informados pelo responsável pelo canal.
    // O app combina os feeds das playlists com a classificação automática pelo título.
    private val playlists = linkedMapOf(
        "W2CAST" to "PLX_YZKICimhZsQBe8NkSSe9U_kAvvVZTs",
        "Panorama 360" to "PLRr0bTsi6Tcs",
        "W2 Investigação" to "PLfarF31yqk9E",
        "Entrevistas" to "PLX_YZKICimhatqa4HZ05o1CkqtsZ3i74g"
    )
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var root: FrameLayout
    private lateinit var content: LinearLayout
    private lateinit var status: TextView
    private var webView: WebView? = null
    private var videos: List<VideoItem> = emptyList()
    private val yellow = Color.rgb(255, 199, 24)
    private val navy = Color.rgb(7, 12, 25)
    private val white = Color.WHITE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showHome()
        refreshCatalog()
    }

    private fun showHome() {
        webView?.let { root.removeView(it); it.destroy() }; webView = null
        root = FrameLayout(this).apply { setBackgroundColor(navy) }
        val scroll = ScrollView(this).apply { isFillViewport = true; overScrollMode = View.OVER_SCROLL_NEVER }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(52, 24, 52, 44)
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val logo = ImageView(this).apply { setImageResource(R.drawable.w2tv_logo); adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER }
        header.addView(logo, LinearLayout.LayoutParams(170, 76))
        val spacer = Space(this); header.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))
        val refresh = makeButton("↻  ATUALIZAR") { refreshCatalog() }
        header.addView(refresh)
        content.addView(header)

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(28, 22, 28, 24)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFFFD43B.toInt(), 0xFFB97800.toInt(), navy)).apply { cornerRadius = 22f }
        }
        val heroTitle = TextView(this).apply { text = "SUA TV. SUA INFORMAÇÃO."; textSize = 30f; setTextColor(Color.BLACK); setTypeface(null, Typeface.BOLD) }
        hero.addView(heroTitle)
        val heroSub = TextView(this).apply { text = "Notícias, entrevistas e programas da W2TV"; textSize = 18f; setTextColor(Color.BLACK); setPadding(0, 6, 0, 16) }
        hero.addView(heroSub)
        hero.addView(makeButton("▶  ASSISTIR AO VIVO") { openUrl("https://www.youtube.com/@w2cast/live") })
        val heroParams = LinearLayout.LayoutParams(-1, 170); heroParams.topMargin = 18; content.addView(hero, heroParams)

        status = TextView(this).apply { text = "Carregando vídeos do canal…"; textSize = 15f; setTextColor(0xFFB9C3D5.toInt()); setPadding(2, 18, 2, 8) }
        content.addView(status)
        addVideoRow("Programas", "Conteúdos organizados por playlist e título", emptyList())
        addVideoRow("Últimos Vídeos", "As publicações mais recentes do canal", emptyList())
        scroll.addView(content)
        root.addView(scroll)
        setContentView(root)
        refresh.requestFocus()
    }

    private fun refreshCatalog() {
        if (!::status.isInitialized) return
        status.text = "Atualizando catálogo do YouTube…"
        executor.execute {
            try {
                val channelId = resolveChannelId(handle)
                val latest = fetchFeed("https://www.youtube.com/feeds/videos.xml?channel_id=$channelId", null)
                val playlistItems = mutableListOf<VideoItem>()
                playlists.forEach { (category, playlistId) ->
                    if (playlistId.isNotBlank()) playlistItems += fetchFeed("https://www.youtube.com/feeds/videos.xml?playlist_id=${URLEncoder.encode(playlistId, "UTF-8")}", category)
                }
                val merged = (playlistItems + latest.map { it.copy(playlistCategory = classify(it.title)) })
                    .distinctBy { it.id }
                runOnUiThread {
                    videos = merged
                    status.text = "${latest.size} vídeos recentes encontrados • catálogo atualizado"
                    rebuildRows(latest)
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Não foi possível atualizar agora. Verifique a internet e tente novamente. (${e.message ?: "erro de conexão"})" }
            }
        }
    }

    private fun rebuildRows(latest: List<VideoItem>) {
        // Mantém exatamente três áreas na tela: Ao Vivo (destaque), Programas e Últimos Vídeos.
        while (content.childCount > 3) content.removeViewAt(3)
        val programItems = videos.filter { it.playlistCategory != null || classify(it.title) != null }.distinctBy { it.id }
        addVideoRow("Programas", "W2CAST • Panorama 360 • W2 Investigação • Entrevistas", programItems)
        addVideoRow("Últimos Vídeos", "As publicações mais recentes do canal", latest)
    }

    private fun classify(raw: String): String? {
        val t = raw.lowercase()
        return when {
            listOf("w2cast", "w2 cast", "podcast").any { it in t } -> "W2CAST"
            listOf("panorama 360", "panorama360").any { it in t } -> "Panorama 360"
            listOf("w2 investigação", "w2 investigacao", "w2 investiga", "investigação", "investigacao").any { it in t } -> "W2 Investigação"
            listOf("entrevista", "entrevistas").any { it in t } -> "Entrevistas"
            else -> null
        }
    }

    private fun resolveChannelId(channelHandle: String): String {
        val html = httpGet("https://www.youtube.com/$channelHandle")
        val patterns = listOf("\"externalId\"\\s*:\\s*\"(UC[\\w-]{20,})\"", "channelId\" content=\"(UC[\\w-]{20,})")
        for (pattern in patterns) Regex(pattern).find(html)?.groupValues?.getOrNull(1)?.let { return it }
        throw IllegalStateException("Não foi possível identificar o canal $channelHandle")
    }

    private fun fetchFeed(feedUrl: String, category: String?): List<VideoItem> {
        val xml = httpGet(feedUrl)
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(xml.reader())
        val result = mutableListOf<VideoItem>()
        var event = parser.eventType
        var inEntry = false
        var id = ""; var title = ""; var date = ""
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == "entry") { inEntry = true; id = ""; title = ""; date = "" }
                    else if (inEntry) when (parser.name) {
                        "videoId" -> id = parser.nextText()
                        "title" -> title = parser.nextText()
                        "published" -> date = parser.nextText().take(10)
                    }
                }
                XmlPullParser.END_TAG -> if (parser.name == "entry") {
                    if (id.isNotBlank()) result += VideoItem(id, title, date, category)
                    inEntry = false
                }
            }
            event = parser.next()
        }
        return result
    }

    private fun httpGet(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 12000; connection.readTimeout = 15000
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android  TV) AppleWebKit/537.36 Chrome/120 Safari/537.36")
        return try { connection.inputStream.bufferedReader().use { it.readText() } } finally { connection.disconnect() }
    }

    private fun addVideoRow(title: String, subtitle: String, items: List<VideoItem>) {
        val heading = TextView(this).apply {
            text = "$title  ›\n$subtitle"; textSize = 21f; setTextColor(white); setTypeface(null, Typeface.BOLD); setPadding(0, 22, 0, 10)
        }
        content.addView(heading)
        if (items.isEmpty()) {
            val empty = TextView(this).apply { text = if (title == "Programas") "Os programas serão identificados pelas playlists cadastradas e por palavras-chave nos títulos." else "Novos conteúdos aparecerão aqui automaticamente."; textSize = 15f; setTextColor(0xFF9BA8BC.toInt()); setPadding(0, 6, 0, 10) }
            content.addView(empty); return
        }
        val horizontal = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        items.take(15).forEach { item ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(8, 8, 8, 8); isFocusable = true; isFocusableInTouchMode = true
                background = focusBackground(false)
                setOnFocusChangeListener { v, focused -> v.background = focusBackground(focused) }
                setOnClickListener { openUrl(item.watchUrl) }
            }
            val thumb = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFF18243A.toInt()) }
            card.addView(thumb, LinearLayout.LayoutParams(250, 142))
            loadThumbnail(thumb, item.thumbnail)
            val name = TextView(this).apply { text = ((item.playlistCategory ?: classify(item.title))?.let { "$it  •  " } ?: "") + item.title; textSize = 15f; setTextColor(white); maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(2, 8, 2, 2) }
            card.addView(name, LinearLayout.LayoutParams(250, 48))
            val date = TextView(this).apply { text = item.date; textSize = 12f; setTextColor(0xFFB4BED0.toInt()); setPadding(2, 2, 2, 2) }
            card.addView(date)
            val lp = LinearLayout.LayoutParams(270, -2); lp.rightMargin = 12; row.addView(card, lp)
        }
        horizontal.addView(row); content.addView(horizontal)
    }

    private fun loadThumbnail(view: ImageView, address: String) {
        executor.execute {
            try {
                val bytes = URL(address).openStream().use { it.readBytes() }
                val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                runOnUiThread { view.setImageBitmap(bitmap) }
            } catch (_: Exception) { }
        }
    }

    private fun focusBackground(focused: Boolean) = GradientDrawable().apply {
        setColor(if (focused) 0xFF26334B.toInt() else 0xFF111A2B.toInt())
        cornerRadius = 12f
        setStroke(if (focused) 4 else 1, if (focused) yellow else 0xFF34415A.toInt())
    }

    private fun makeButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label; textSize = 17f; isFocusable = true; isFocusableInTouchMode = true
        setTextColor(Color.BLACK); setBackgroundColor(yellow); setOnClickListener { action() }
    }

    private fun openUrl(address: String) {
        val web = WebView(this)
        web.settings.javaScriptEnabled = true; web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = true; web.settings.cacheMode = WebSettings.LOAD_DEFAULT
        web.webChromeClient = WebChromeClient(); web.webViewClient = WebViewClient()
        web.setBackgroundColor(navy); root.removeAllViews(); root.addView(web, FrameLayout.LayoutParams(-1, -1)); webView = web
        web.loadUrl(address)
    }

    @Deprecated("Deprecated in Android API")
    override fun onBackPressed() { if (webView != null) showHome() else super.onBackPressed() }

    override fun onDestroy() { webView?.destroy(); executor.shutdownNow(); super.onDestroy() }
}
