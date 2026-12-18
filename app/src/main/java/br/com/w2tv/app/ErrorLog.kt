package br.com.w2tv.app

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Guarda os últimos erros do app (rede, API, player, travamentos) para a tela "Relatório de erros". */
object ErrorLog {
    private var sp: SharedPreferences? = null
    private const val MAX = 40

    fun init(c: Context) {
        sp = c.applicationContext.getSharedPreferences("w2tv_errors", Context.MODE_PRIVATE)
    }

    @Synchronized
    private fun add(tag: String, msg: String, sync: Boolean) {
        try {
            val s = sp ?: return
            val now = SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(Date())
            val line = now + " [" + tag + "] " + msg.replace('\n', ' ').take(300)
            val old = s.getString("log", "") ?: ""
            val lines = ArrayList<String>()
            if (old.isNotEmpty()) lines.addAll(old.split("\n"))
            lines.add(line)
            while (lines.size > MAX) lines.removeAt(0)
            val ed = s.edit().putString("log", lines.joinToString("\n"))
            if (sync) ed.commit() else ed.apply()
        } catch (e: Throwable) {
            // o registro nunca pode derrubar o app
        }
    }

    fun log(tag: String, msg: String) = add(tag, msg, false)

    fun log(tag: String, e: Throwable) = add(tag, e.javaClass.simpleName + ": " + (e.message ?: ""), false)

    /** Travamento do app: grava na hora, antes do processo fechar. */
    fun crash(e: Throwable) {
        val where = e.stackTrace.take(6).joinToString(" | ") { it.className.substringAfterLast('.') + "." + it.methodName + ":" + it.lineNumber }
        add("TRAVOU", e.javaClass.simpleName + ": " + (e.message ?: "") + " @ " + where, true)
    }

    fun count(): Int {
        val old = sp?.getString("log", "") ?: ""
        return if (old.isEmpty()) 0 else old.split("\n").size
    }

    /** Mais recente primeiro. */
    fun all(): String {
        val old = sp?.getString("log", "") ?: ""
        if (old.isEmpty()) return ""
        return old.split("\n").reversed().joinToString("\n\n")
    }

    fun clear() {
        sp?.edit()?.remove("log")?.apply()
    }
}
