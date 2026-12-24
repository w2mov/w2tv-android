package br.com.w2tv.app

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Relatório de erros: mostra os últimos erros guardados. Seta rola, OK limpa, Voltar sai. */
class ErrorsActivity : Activity() {
    private val yellow = Color.rgb(255, 201, 40)
    private val bg = Color.rgb(8, 11, 18)
    private val muted = Color.rgb(176, 186, 202)
    private var s = 1f
    private lateinit var scroll: ScrollView
    private lateinit var body: TextView

    private fun u(v: Int): Int = Math.round(v * s)

    private fun TextView.px(v: Int) {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, u(v).toFloat())
    }

    private fun report(): String {
        val ver = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (e: Exception) {
            "?"
        }
        val head = "W2TV " + ver + "  •  Android " + Build.VERSION.RELEASE + "  •  " + Build.MODEL +
            "  •  API: " + (if (Config.YT_API_KEY.isNotBlank()) "chave presente" else "sem chave") +
            "  •  Qualidade: " + Settings.quality
        val all = ErrorLog.all()
        return head + "\n\n" + (if (all.isEmpty()) "Nenhum erro guardado. Tudo certo por aqui." else all)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        s = (Math.min(resources.displayMetrics.heightPixels, resources.displayMetrics.widthPixels) / 941f).coerceAtLeast(0.5f)
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
        val title = TextView(this).apply {
            text = "Relatório de erros"
            setTextColor(yellow)
            typeface = Typeface.DEFAULT_BOLD
            px(34)
        }
        val hint = TextView(this).apply {
            text = "↑ ↓ rola  •  OK limpa a lista  •  Voltar sai   (tire uma foto desta tela e me mande)"
            setTextColor(muted)
            px(20)
            setPadding(0, u(6), 0, u(18))
        }
        body = TextView(this).apply {
            text = report()
            setTextColor(Color.WHITE)
            px(22)
            setLineSpacing(0f, 1.1f)
        }
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(u(64), u(40), u(64), u(30))
            addView(title)
            addView(hint)
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(col)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                scroll.smoothScrollBy(0, u(320))
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                scroll.smoothScrollBy(0, -u(320))
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                ErrorLog.clear()
                body.text = report()
                scroll.scrollTo(0, 0)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}
