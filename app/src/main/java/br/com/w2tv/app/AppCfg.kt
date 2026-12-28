package br.com.w2tv.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Configurações que vêm do site (web/app-config.json, copiado para o data.json pelo GitHub):
 * patrocinador, tempo da abertura de cada programa e o canal W2TV 24h.
 * Assim dá para trocar o patrocinador ou a abertura sem atualizar o app.
 */
class AppCfg(
    val sponsorOn: Boolean = false,
    val sponsorLabel: String = "Oferecimento",
    val sponsorName: String = "",
    val sponsorImg: String = "",
    val introDefault: Int = 0,
    val intros: List<Pair<String, Int>> = emptyList(),
    val tv24On: Boolean = true,
    val tv24Name: String = "W2TV 24h",
    val tv24Max: Int = 60,
    val tv24LivesOnly: Boolean = true,
) {
    /** Segundos de abertura do vídeo (0 = sem botão "Pular abertura"). */
    fun introFor(title: String): Int {
        val t = title.uppercase(Locale.ROOT)
        for ((k, s) in intros) if (k.isNotEmpty() && t.contains(k.uppercase(Locale.ROOT))) return s
        return introDefault
    }

    companion object {
        fun parse(o: JSONObject?): AppCfg {
            if (o == null) return AppCfg()
            val sp = o.optJSONObject("sponsor")
            val it = o.optJSONObject("intro")
            val tv = o.optJSONObject("tv24")
            val list = ArrayList<Pair<String, Int>>()
            it?.optJSONObject("match")?.let { m ->
                val ks = m.keys()
                while (ks.hasNext()) { val k = ks.next(); list.add(Pair(k, m.optInt(k))) }
            }
            return AppCfg(
                sponsorOn = sp?.optBoolean("on", false) ?: false,
                sponsorLabel = sp?.optString("label", "Oferecimento") ?: "Oferecimento",
                sponsorName = sp?.optString("name", "") ?: "",
                sponsorImg = sp?.optString("img", "") ?: "",
                introDefault = it?.optInt("default", 0) ?: 0,
                intros = list,
                tv24On = tv?.optBoolean("on", true) ?: true,
                tv24Name = tv?.optString("name", "W2TV 24h") ?: "W2TV 24h",
                tv24Max = tv?.optInt("max", 60) ?: 60,
                tv24LivesOnly = tv?.optBoolean("lives", true) ?: true,
            )
        }
    }
}

/** Logo do patrocinador (PNG com transparência), guardada no aparelho. */
object SponsorImg {
    private var bmp: Bitmap? = null
    private var bmpUrl = ""
    private val main = Handler(Looper.getMainLooper())

    fun load(c: Context, url: String, onLoaded: (Bitmap) -> Unit) {
        if (url.isEmpty() || !url.startsWith("https://")) return
        val b = bmp
        if (b != null && bmpUrl == url) { onLoaded(b); return }
        val f = File(c.filesDir, "sponsor_" + Integer.toHexString(url.hashCode()) + ".png")
        Thread {
            var out: Bitmap? = null
            try { if (f.exists()) out = BitmapFactory.decodeFile(f.absolutePath) } catch (e: Exception) {}
            if (out == null) try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000; conn.readTimeout = 15_000
                val bytes = try { conn.inputStream.use { it.readBytes() } } finally { conn.disconnect() }
                out = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (out != null) try { f.writeBytes(bytes) } catch (e: Exception) {}
            } catch (e: Exception) {
                ErrorLog.log("Patrocinador", "Não baixou a logo: " + (e.message ?: e.javaClass.simpleName))
            }
            val r = out ?: return@Thread
            main.post { bmp = r; bmpUrl = url; onLoaded(r) }
        }.start()
    }
}

/**
 * Canal W2TV 24h: os últimos episódios em sequência, sem parar, como uma TV.
 * A grade é calculada pelo relógio (todo aparelho vê o mesmo vídeo no mesmo horário).
 */
object Tv24 {
    private const val EPOCH = 1767236400000L // 01/01/2026 00:00 (Brasília)

    class Now(
        val list: List<Video>,   // a partir do que está passando agora
        val offsetSec: Int,      // quanto do vídeo atual já passou
        val startsAt: List<Long>, // horário de início de cada item da lista
    ) {
        val current: Video get() = list[0]
        fun times(): List<String> {
            val fmt = SimpleDateFormat("HH:mm", Locale("pt", "BR"))
            return startsAt.mapIndexed { i, t -> if (i == 0) "Agora" else fmt.format(Date(t)) }
        }
        fun progress(): Float {
            val d = current.durationSec
            return if (d <= 0) 0f else (offsetSec.toFloat() / d).coerceIn(0f, 1f)
        }
        fun remainingMin(): Int = Math.max(1, (current.durationSec - offsetSec) / 60)
    }

    /** Bloqueante só se a lista ainda não foi baixada; chame em thread. */
    fun now(cfg: AppCfg, at: Long = System.currentTimeMillis()): Now? {
        val base = DataFeed.recent(400)
            .filter { it.status != "live" && it.status != "upcoming" && it.durationSec > Config.SHORTS_MAX_SEC }
        // só as lives que já passaram (se ainda não tiver pelo menos 2, usa todos os vídeos)
        val lives = base.filter { it.wasLive }
        val all = (if (cfg.tv24LivesOnly && lives.size >= 2) lives else base).take(Math.max(2, cfg.tv24Max))
        if (all.size < 2) return null
        // ordem fixa (do mais antigo para o mais novo) para a grade não "pular" quando chega vídeo novo no topo
        val loop = all.reversed()
        val total = loop.sumOf { it.durationSec.toLong() }
        if (total <= 0) return null
        var pos = ((at - EPOCH) / 1000L) % total
        if (pos < 0) pos += total
        var i = 0
        while (pos >= loop[i].durationSec) { pos -= loop[i].durationSec; i++ }
        val list = ArrayList<Video>()
        val starts = ArrayList<Long>()
        var t = at - pos * 1000L
        for (k in 0 until Math.min(loop.size, 100)) {
            val v = loop[(i + k) % loop.size]
            list.add(v); starts.add(t)
            t += v.durationSec * 1000L
        }
        return Now(list, pos.toInt(), starts)
    }
}
