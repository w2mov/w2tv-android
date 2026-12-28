package br.com.w2tv.app

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

private const val MATCH_S = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP_S = ViewGroup.LayoutParams.WRAP_CONTENT

/** Tela Configurações: cada linha liga/desliga ou troca de opção com o OK do controle. */
class SettingsActivity : Activity() {
    private val yellow = Color.rgb(255, 201, 40)
    private val bg = Color.rgb(8, 11, 18)
    private val muted = Color.rgb(176, 186, 202)
    private var s = 1f

    private var firstRow: View? = null
    private lateinit var testTv: TextView
    private var testResult = "Testar agora"
    private lateinit var updTv: TextView
    private var updText = "Verificar"

    private fun u(v: Int): Int = Math.round(v * s)

    private fun TextView.px(v: Int) {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u(v).toFloat())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        s = (Math.min(resources.displayMetrics.heightPixels, resources.displayMetrics.widthPixels) / 941f).coerceAtLeast(0.5f)
        hideSystemUi()
        setContentView(buildUi())
        firstRow?.requestFocus()
    }

    private fun rowBg(): StateListDrawable {
        fun box(fill: Int, stroke: Int, w: Int): GradientDrawable = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = u(12).toFloat()
            if (w > 0) setStroke(w, stroke)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), box(Color.rgb(28, 38, 58), yellow, u(3)))
            addState(intArrayOf(), box(Color.rgb(16, 21, 32), 0, 0))
        }
    }

    private fun section(parent: LinearLayout, text: String) {
        val t = TextView(this).apply {
            this.text = text.uppercase()
            setTextColor(yellow)
            typeface = Typeface.DEFAULT_BOLD
            px(24)
            setPadding(u(8), u(28), 0, u(10))
        }
        parent.addView(t, LinearLayout.LayoutParams(MATCH_S, WRAP_S))
    }

    /** Uma linha clicável. Devolve o texto do valor (à direita) para quem quiser atualizá-lo. */
    private fun row(
        parent: LinearLayout,
        title: String,
        desc: String,
        value: () -> String,
        onClick: () -> Unit
    ): TextView {
        val t = TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            px(28)
        }
        val d = TextView(this).apply {
            text = desc
            setTextColor(muted)
            px(20)
        }
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(t)
            if (desc.isNotEmpty()) addView(d)
        }
        val v = TextView(this).apply {
            text = value()
            setTextColor(yellow)
            typeface = Typeface.DEFAULT_BOLD
            px(26)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            maxWidth = u(640)
        }
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(28), u(16), u(28), u(16))
            background = rowBg()
            isFocusable = true
            isClickable = true
            addView(left, LinearLayout.LayoutParams(0, WRAP_S, 1f))
            addView(v, LinearLayout.LayoutParams(WRAP_S, WRAP_S))
            setOnClickListener {
                onClick()
                v.text = value()
            }
        }
        val p = LinearLayout.LayoutParams(MATCH_S, WRAP_S)
        p.bottomMargin = u(10)
        parent.addView(r, p)
        if (firstRow == null) firstRow = r
        return v
    }

    private fun toggle(
        parent: LinearLayout,
        title: String,
        desc: String,
        get: () -> Boolean,
        set: (Boolean) -> Unit
    ): TextView = row(parent, title, desc, { if (get()) "LIGADO" else "DESLIGADO" }, { set(!get()) })

    private fun choice(
        parent: LinearLayout,
        title: String,
        desc: String,
        options: List<Pair<String, String>>,
        get: () -> String,
        set: (String) -> Unit
    ): TextView = row(
        parent, title, desc,
        { options.firstOrNull { it.first == get() }?.second ?: options.first().second },
        {
            val i = options.indexOfFirst { it.first == get() }
            set(options[(i + 1) % options.size].first)
        }
    )

    private fun buildUi(): View {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(u(90), u(44), u(90), u(60))
        }
        val heading = TextView(this).apply {
            text = "Configurações"
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            px(48)
        }
        val hint = TextView(this).apply {
            text = "OK no controle liga, desliga ou troca a opção. Voltar sai."
            setTextColor(muted)
            px(22)
            setPadding(0, u(4), 0, 0)
        }
        content.addView(heading)
        content.addView(hint)

        section(content, "Busca e voz")
        choice(
            content, "App de voz da busca", "Qual app ouve você quando toca em Falar",
            listOf("tts" to "Reconhecimento e síntese de voz", "google" to "Google", "ask" to "Perguntar sempre"),
            { Settings.voiceApp }, { Settings.voiceApp = it }
        )

        section(content, "Ao vivo e alertas")
        toggle(content, "Entrar direto na live ao abrir o app", "Se já estiver ao vivo, abre a transmissão sozinho",
            { Settings.autoOpenLive }, { Settings.autoOpenLive = it })
        toggle(content, "Aviso quando a live começa", "Faixa no topo com o app aberto",
            { Settings.alertInApp }, { Settings.alertInApp = it })
        toggle(content, "Som do aviso", "Sininho quando o aviso aparece",
            { Settings.alertSound }, { Settings.alertSound = it })
        toggle(content, "Notificação em segundo plano", "Avisa mesmo com o app fechado (depende da TV)",
            { Settings.notifications }, { Settings.notifications = it; LiveAlert.applySetting(this) })
        choice(
            content, "Frequência da checagem", "De quanto em quanto tempo o app confere se está ao vivo",
            listOf("30000" to "30 segundos", "60000" to "1 minuto", "300000" to "5 minutos"),
            { Settings.liveCheckMs.toString() }, { Settings.liveCheckMs = it.toLong() }
        )

        section(content, "Abertura do app")
        toggle(content, "Animação de abertura", "A vinheta amarela quando o app abre",
            { Settings.introEnabled }, { Settings.introEnabled = it })
        toggle(content, "Som da abertura", "O efeito sonoro da vinheta",
            { Settings.introSound }, { Settings.introSound = it })

        section(content, "Vídeos e player")
        toggle(content, "Legendas ligadas por padrão", "Quando o vídeo tiver legenda. No player, a tecla de legendas do controle liga e desliga na hora",
            { Settings.captions }, { Settings.captions = it })
        choice(
            content, "Tamanho do pulo das setas", "Quanto o ← → pula no player (segurar acelera)",
            listOf("10" to "10 segundos", "20" to "20 segundos", "30" to "30 segundos"),
            { Settings.seekStep.toString() }, { Settings.seekStep = it.toInt() }
        )
        toggle(content, "Próximo vídeo automático", "Ao terminar um vídeo da fila, passa para o seguinte em 5 segundos",
            { Settings.autoNext }, { Settings.autoNext = it })
        toggle(content, "Continuar de onde parou", "Lembra o ponto de cada vídeo (não vale para lives)",
            { Settings.resume }, { Settings.resume = it })

        section(content, "Sistema")
        row(content, "Atualizar tudo agora", "Limpa as imagens e listas guardadas e recarrega vídeos e Top 10",
            { "OK" }, {
                Thumbs.clear()
                VideoCache.clear()
                Catalog.reset()
                getSharedPreferences("w2tv", MODE_PRIVATE).edit().remove("top_json").remove("top_time").apply()
                Settings.refreshRequested = true
                Toast.makeText(this, "Atualizando...", Toast.LENGTH_SHORT).show()
                finish()
            })
        testTv = row(content, "Status da conexão", "Testa a chave da API do YouTube e a internet",
            { testResult }, {
                testResult = "Testando..."
                Thread {
                    val msg = YouTubeFeed.testApi()
                    runOnUiThread {
                        testResult = msg
                        testTv.text = msg
                    }
                }.start()
            })

        // versão da Play Store não tem o atualizador (a loja atualiza sozinha)
        updTv = if (BuildConfig.UPDATER) row(content, "Atualização do app", "Procura versão nova no GitHub e instala por cima (OK verifica; OK de novo instala)",
            { updText }, { onUpdateClick() }) else TextView(this)
        row(content, "Relatório de erros", "Mostra os últimos erros do app. Tire uma foto e me mande para eu corrigir",
            { if (ErrorLog.count() == 0) "nenhum" else ErrorLog.count().toString() }, {
                startActivity(android.content.Intent(this, ErrorsActivity::class.java))
            })

        val ver = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (e: Exception) {
            "?"
        }
        val about = TextView(this).apply {
            text = "W2TV versão $ver  •  Canal W2Cast  •  Chave da API: " +
                (if (Config.YT_API_KEY.isNotBlank()) "presente" else "ausente")
            setTextColor(muted)
            px(20)
            setPadding(u(8), u(24), 0, 0)
        }
        content.addView(about)

        return ScrollView(this).apply {
            setBackgroundColor(bg)
            isVerticalScrollBarEnabled = false
            addView(content)
        }
    }

    private fun setUpd(text: String) {
        updText = text
        updTv.text = text
    }

    private fun onUpdateClick() {
        val cur = Updater.currentCode(this)
        val known = Updater.latest
        if (known != null && known.code > cur) {
            startInstall(known)
            return
        }
        setUpd("Procurando...")
        Thread {
            val r = try {
                Updater.check()
            } catch (e: Exception) {
                ErrorLog.log("Update", e)
                null
            }
            runOnUiThread {
                if (r == null) setUpd("Sem resposta do GitHub")
                else if (r.code > cur) setUpd("Nova " + r.name + ": OK instala")
                else setUpd("Você já está na última versão")
            }
        }.start()
    }

    private fun startInstall(info: Updater.Info) {
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            // o Android exige liberar "instalar apps desta fonte" para o W2TV
            Toast.makeText(this, "Ative “Permitir desta fonte” para o W2TV e volte aqui", Toast.LENGTH_LONG).show()
            try {
                val i = android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    android.net.Uri.parse("package:" + packageName)
                )
                startActivity(i)
            } catch (e: Exception) {
                setUpd("Libere “fontes desconhecidas” para o W2TV nas configurações da TV")
            }
            return
        }
        setUpd("Baixando...")
        Thread {
            Updater.install(applicationContext, info) { msg -> runOnUiThread { setUpd(msg) } }
        }.start()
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
