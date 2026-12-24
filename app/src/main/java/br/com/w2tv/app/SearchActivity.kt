package br.com.w2tv.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.text.Normalizer

/** Busca por título entre os vídeos que o app já carregou, com digitação ou voz. */
class SearchActivity : Activity() {
    companion object {
        private const val REQ_VOICE = 42
        private const val MAX_RESULTS = 40
    }

    private val yellow = Color.rgb(255, 201, 40)
    private val bg = Color.rgb(8, 11, 18)
    private val muted = Color.rgb(176, 186, 202)
    private var s = 1f

    private lateinit var input: EditText
    private lateinit var info: TextView
    private lateinit var adapter: ResultsAdapter
    private val results = ArrayList<Video>()
    private lateinit var historyScroll: HorizontalScrollView
    private lateinit var historyRow: LinearLayout
    private var loading = false

    private class Row(val root: LinearLayout, val thumb: ImageView, val title: TextView, val date: TextView)

    private fun u(v: Int): Int = Math.round(v * s)

    private fun TextView.px(v: Int) {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u(v).toFloat())
    }

    private fun lp(w: Int, h: Int) = LinearLayout.LayoutParams(w, h)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        s = (Math.min(resources.displayMetrics.heightPixels, resources.displayMetrics.widthPixels) / 941f).coerceAtLeast(0.5f)
        hideSystemUi()
        setContentView(buildUi())
        input.requestFocus()
        ensureCatalog()
        runSearch("")
        refreshHistory()
        // veio da busca por voz / busca do sistema da TV
        val q = intent.getStringExtra("query")
        if (!q.isNullOrBlank()) {
            input.setText(q)
            input.setSelection(input.text.length)
            saveHistory(q)
        }
    }

    private fun buildUi(): View {
        val heading = TextView(this).apply {
            text = "Buscar"
            setTextColor(yellow)
            typeface = Typeface.DEFAULT_BOLD
            px(44)
        }
        val helpText = TextView(this).apply {
            text = "Digite (OK no campo abre o teclado) ou use o botão Falar. A busca é pelo título dos vídeos."
            setTextColor(muted)
            px(22)
            setPadding(0, u(4), 0, u(18))
        }

        input = EditText(this).apply {
            hint = "O que você quer assistir?"
            setHintTextColor(muted)
            setTextColor(Color.WHITE)
            px(32)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(u(26), 0, u(26), 0)
            background = fieldBg()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: Editable?) {
                    runSearch(e?.toString() ?: "")
                    refreshHistory()
                }
            })
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                    // fecha o teclado e leva o foco para os resultados
                    saveHistory(text.toString())
                    val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                    imm.hideSoftInputFromWindow(windowToken, 0)
                    true
                } else {
                    false
                }
            }
        }

        val micIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_mic)
            setColorFilter(yellow)
        }
        val micLabel = TextView(this).apply {
            text = "Falar"
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(30)
        }
        val mic = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            background = micBg()
            setPadding(u(28), 0, u(32), 0)
            addView(micIcon, lp(u(36), u(36)))
            val tl = lp(WRAP, WRAP)
            tl.leftMargin = u(12)
            addView(micLabel, tl)
            setOnClickListener { startVoice() }
            setOnFocusChangeListener { _, focused ->
                micLabel.setTextColor(if (focused) Color.BLACK else Color.WHITE)
                micIcon.setColorFilter(if (focused) Color.BLACK else yellow)
            }
        }

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(input, lp(0, u(68)).also { it.weight = 1f })
            val ml = lp(WRAP, u(68))
            ml.leftMargin = u(20)
            addView(mic, ml)
        }

        historyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            setPadding(u(4), u(14), u(4), u(4))
        }
        historyScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            visibility = View.GONE
            addView(historyRow)
        }

        info = TextView(this).apply {
            setTextColor(muted)
            px(24)
            setPadding(u(4), u(18), 0, u(8))
        }

        adapter = ResultsAdapter()
        val list = ListView(this).apply {
            this.adapter = this@SearchActivity.adapter
            divider = null
            isVerticalScrollBarEnabled = false
            isFocusable = true
            selector = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = u(12).toFloat()
                setColor(Color.argb(40, 255, 201, 40))
                setStroke(Math.max(3, u(4)), yellow)
            }
            setDrawSelectorOnTop(true)
            setOnItemClickListener { _, _, position, _ -> openVideo(results[position].id) }
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(u(70), u(40), u(70), u(24))
            addView(heading)
            addView(helpText)
            addView(inputRow, lp(MATCH, WRAP))
            addView(historyScroll, lp(MATCH, WRAP))
            addView(info)
            addView(list, lp(MATCH, 0).also { it.weight = 1f })
        }
    }

    private fun fieldBg(): StateListDrawable {
        fun box(stroke: Int): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = u(14).toFloat()
            setColor(Color.rgb(20, 26, 38))
            setStroke(Math.max(2, u(3)), stroke)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), box(yellow))
            addState(intArrayOf(), box(Color.rgb(60, 70, 92)))
        }
    }

    private fun micBg(): StateListDrawable {
        fun box(fill: Int): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = u(14).toFloat()
            setColor(fill)
            setStroke(Math.max(2, u(3)), yellow)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), box(yellow))
            addState(intArrayOf(android.R.attr.state_pressed), box(yellow))
            addState(intArrayOf(), box(Color.rgb(20, 26, 38)))
        }
    }

    // ---------- dados
    private fun ensureCatalog() {
        val hasKey = Config.YT_API_KEY.isNotBlank()
        if ((Catalog.videos.isNotEmpty() && (!hasKey || Catalog.complete)) || loading) return
        loading = true
        Thread {
            try {
                Catalog.load()
            } catch (e: Exception) {
                // sem rede: a mensagem abaixo explica
            }
            runOnUiThread {
                loading = false
                if (isFinishing) return@runOnUiThread
                runSearch(input.text.toString())
            }
        }.start()
    }

    private fun normalize(t: String): String {
        val n = Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD)
        return n.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    private fun runSearch(query: String) {
        results.clear()
        val all = Catalog.videos
        val tokens = normalize(query.trim()).split(" ").filter { it.isNotBlank() }
        if (all.isEmpty()) {
            info.text = if (loading) "Carregando vídeos..." else "Sem vídeos carregados. Verifique a internet da TV."
        } else if (tokens.isEmpty()) {
            info.text = "Buscando entre ${all.size} vídeos do canal e dos programas"
        } else {
            for (v in all) {
                val title = normalize(v.title)
                if (tokens.all { title.contains(it) }) results.add(v)
                if (results.size >= MAX_RESULTS) break
            }
            info.text = if (results.isEmpty()) {
                "Nenhum vídeo encontrado para “${query.trim()}”"
            } else {
                "${results.size} resultado(s)"
            }
        }
        adapter.notifyDataSetChanged()
    }

    // ---------- voz
    /** Escolhe o app de voz conforme a opção da tela Configurações (null = o Android pergunta). */
    private fun pickVoicePackage(found: List<String>): String? {
        if (found.size <= 1) return null // só um app: o Android nem pergunta
        val tts = "com.google.android.tts"
        val google = listOf("com.google.android.katniss", "com.google.android.googlequicksearchbox")
        val order = when (Settings.voiceApp) {
            "ask" -> return null
            "google" -> google + tts
            else -> listOf(tts) + google
        }
        return order.firstOrNull { it in found } ?: found.first()
    }

    private fun startVoice() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Diga o que quer assistir")
        // A TV costuma ter 2 apps de voz do Google e o Android pergunta qual usar toda vez.
        // Escolhemos um aqui (o primeiro da lista de preferência que existir na TV) e a pergunta some.
        try {
            val found = packageManager.queryIntentActivities(i, 0).map { it.activityInfo.packageName }.distinct()
            val pick = pickVoicePackage(found)
            if (pick != null) i.setPackage(pick)
        } catch (e: Exception) {
            // sem a lista, deixa o Android perguntar
        }
        try {
            startActivityForResult(i, REQ_VOICE)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Busca por voz indisponível nesta TV. Use o teclado.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VOICE && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                input.setText(spoken)
                input.setSelection(input.text.length)
                saveHistory(spoken)
            }
        }
    }

    // ---------- buscas recentes
    private fun history(): List<String> {
        val raw = getSharedPreferences("w2tv_search", MODE_PRIVATE).getString("h", "") ?: ""
        return raw.split("\n").filter { it.isNotBlank() }
    }

    private fun saveHistory(q: String) {
        val t = q.trim()
        if (t.length < 2) return
        val l = ArrayList<String>(history())
        l.removeAll { it.equals(t, true) }
        l.add(0, t)
        while (l.size > 8) l.removeAt(l.size - 1)
        getSharedPreferences("w2tv_search", MODE_PRIVATE).edit().putString("h", l.joinToString("\n")).apply()
        refreshHistory()
    }

    private fun chip(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        setTextColor(Color.WHITE)
        px(22)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        maxWidth = u(420)
        setPadding(u(22), u(10), u(22), u(10))
        isFocusable = true
        isClickable = true
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                setColor(yellow)
                cornerRadius = u(22).toFloat()
            })
            addState(intArrayOf(), GradientDrawable().apply {
                setColor(Color.rgb(28, 36, 52))
                cornerRadius = u(22).toFloat()
            })
        }
        setOnFocusChangeListener { v, f -> (v as TextView).setTextColor(if (f) Color.BLACK else Color.WHITE) }
        setOnClickListener { onClick() }
    }

    private fun refreshHistory() {
        val h = history()
        val show = h.isNotEmpty() && input.text.isNullOrEmpty()
        historyScroll.visibility = if (show) View.VISIBLE else View.GONE
        historyRow.removeAllViews()
        if (!show) return
        val lbl = TextView(this).apply {
            text = "Recentes:"
            setTextColor(muted)
            px(22)
        }
        historyRow.addView(lbl)
        for (q in h) {
            val c = chip(q) {
                input.setText(q)
                input.setSelection(input.text.length)
            }
            val lp = LinearLayout.LayoutParams(WRAP, WRAP)
            lp.leftMargin = u(12)
            historyRow.addView(c, lp)
        }
        val clear = chip("Limpar") {
            getSharedPreferences("w2tv_search", MODE_PRIVATE).edit().remove("h").apply()
            refreshHistory()
            input.requestFocus()
        }
        val cl = LinearLayout.LayoutParams(WRAP, WRAP)
        cl.leftMargin = u(24)
        historyRow.addView(clear, cl)
    }

    private fun openVideo(id: String) {
        saveHistory(input.text.toString())
        val intent = Intent(this, PlayerActivity::class.java)
        intent.putExtra(PlayerActivity.EXTRA_VIDEO_ID, id)
        startActivity(intent)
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

    // ---------- lista de resultados
    private fun buildRow(): Row {
        val thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.rgb(25, 30, 42))
        }
        val title = TextView(this).apply {
            setTextColor(Color.WHITE)
            px(26)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val date = TextView(this).apply {
            setTextColor(muted)
            px(20)
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title)
            addView(date)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(12), u(8), u(12), u(8))
            addView(thumb, lp(u(200), u(112)))
            val tl = lp(0, WRAP)
            tl.weight = 1f
            tl.leftMargin = u(22)
            addView(texts, tl)
        }
        val row = Row(root, thumb, title, date)
        root.tag = row
        return row
    }

    private fun formatDate(iso: String): String {
        if (iso.length < 10) return ""
        val p = iso.substring(0, 10).split("-")
        return if (p.size == 3) "${p[2]}/${p[1]}/${p[0]}" else ""
    }

    private inner class ResultsAdapter : BaseAdapter() {
        override fun getCount(): Int = results.size
        override fun getItem(position: Int): Any = results[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = (convertView?.tag as? Row) ?: buildRow()
            val v = results[position]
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

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
