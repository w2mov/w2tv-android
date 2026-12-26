package br.com.w2tv.app

import android.content.Context

/**
 * Versão da Play Store: sem atualizador interno (a loja proíbe; quem atualiza é o próprio Google Play).
 * A versão que se atualiza pelo GitHub fica em src/debug.
 */
object Updater {
    const val ENABLED = false

    class Info(val code: Int, val name: String)

    val latest: Info? = null

    @Volatile
    var checkedOnce = false

    fun currentCode(c: Context): Int = 0

    fun check(): Info? = null

    fun canInstall(c: Context): Boolean = false

    fun openInstallPermission(c: Context) {}

    fun install(c: Context, info: Info, say: (String) -> Unit) {}
}
