package br.com.w2tv.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Atualização pelo próprio app: confere a versão no Releases do GitHub e instala por cima. */
object Updater {
    const val ENABLED = true

    class Info(val code: Int, val name: String, val url: String)

    @Volatile
    var latest: Info? = null

    @Volatile
    var checkedOnce = false

    fun currentCode(c: Context): Int = try {
        c.packageManager.getPackageInfo(c.packageName, 0).versionCode
    } catch (e: Exception) {
        0
    }

    /** Bloqueante (rede). Devolve a versão publicada, ou null se não deu para ler. */
    fun check(): Info? {
        val conn = URL("https://api.github.com/repos/" + Config.UPDATE_REPO + "/releases/tags/beta-latest")
            .openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "W2TV-App")
        try {
            if (conn.responseCode != 200) return null
            val raw = conn.inputStream.bufferedReader().use { it.readText() }
            val o = JSONObject(raw)
            val body = o.optString("body")
            val code = Regex("versionCode=(\\d+)").find(body)?.groupValues?.get(1)?.toIntOrNull() ?: return null
            val name = Regex("versionName=(\\S+)").find(body)?.groupValues?.get(1) ?: ("v" + code)
            val assets = o.optJSONArray("assets") ?: return null
            var url = ""
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name") == "W2TV-beta.apk") url = a.optString("browser_download_url")
            }
            if (url.isEmpty()) return null
            val info = Info(code, name, url)
            latest = info
            return info
        } finally {
            conn.disconnect()
        }
    }

    /** O Android exige liberar "instalar apps desta fonte" para o W2TV. */
    fun canInstall(c: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || c.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(c: Context) {
        c.startActivity(
            Intent(
                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:" + c.packageName)
            )
        )
    }

    /** Bloqueante: baixa o APK e entrega ao instalador do Android. `say` recebe o andamento. */
    fun install(c: Context, info: Info, say: (String) -> Unit) {
        var session: PackageInstaller.Session? = null
        try {
            val pi = c.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            val sid = pi.createSession(params)
            val sess = pi.openSession(sid)
            session = sess
            val conn = URL(info.url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            val total = conn.contentLength
            conn.inputStream.use { input ->
                val out = sess.openWrite("w2tv.apk", 0, if (total > 0) total.toLong() else -1L)
                val buf = ByteArray(65536)
                var done = 0L
                var lastPct = -1
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (total > 0) {
                        val pct = (done * 100 / total).toInt()
                        if (pct != lastPct && pct % 5 == 0) {
                            lastPct = pct
                            say("Baixando " + pct + "%")
                        }
                    }
                }
                sess.fsync(out)
                out.close()
            }
            conn.disconnect()
            val intent = Intent(c, InstallReceiver::class.java).setAction(InstallReceiver.ACTION)
            var flags = PendingIntent.FLAG_UPDATE_CURRENT
            if (Build.VERSION.SDK_INT >= 31) flags = flags or PendingIntent.FLAG_MUTABLE
            val pend = PendingIntent.getBroadcast(c, sid, intent, flags)
            say("Pronto. Confirme a instalação na tela")
            sess.commit(pend.intentSender)
            sess.close()
        } catch (e: Exception) {
            ErrorLog.log("Update", e)
            try {
                session?.abandon()
            } catch (x: Exception) {
            }
            say("Falhou: " + (e.message ?: e.javaClass.simpleName))
        }
    }
}

/** Recebe o resultado do instalador: abre a tela de confirmação ou anota o erro. */
class InstallReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION = "br.com.w2tv.app.INSTALL_RESULT"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    context.startActivity(confirm)
                } catch (e: Exception) {
                    ErrorLog.log("Update", e)
                }
            }
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            ErrorLog.log("Update", "Instalação não concluída (código " + status + "): " +
                (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""))
        }
    }
}
