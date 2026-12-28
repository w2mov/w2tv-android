package br.com.w2tv.app

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Lista do canal pronta, montada pelo GitHub a cada 20 min e publicada em w2tv.com.br/data.json
 * (a mesma que o site usa). O app não precisa mais chamar a API do YouTube nem levar a chave dentro.
 * Fica guardada no aparelho: abre na hora e funciona mesmo se a internet falhar.
 */
object DataFeed {
    private const val URL_DATA = "https://w2tv.com.br/data.json"
    private const val MAX_AGE_MS = 10 * 60_000L

    class Data(
        val videos: List<Video>,          // vídeos do canal
        val extra: Set<String>,           // vídeos de playlist que não são do canal
        val byId: Map<String, Video>,
        val programs: Map<String, List<String>>,
        val t: Long,
        val cfg: AppCfg = AppCfg(),
    )

    @Volatile private var data: Data? = null
    @Volatile private var fetchedAt = 0L
    private var file: File? = null

    fun init(c: Context) {
        file = File(c.filesDir, "data.json")
    }

    /** Bloqueante (chame em thread). Usa a cópia em memória por 10 min; senão baixa; se falhar, usa a do aparelho. */
    @Synchronized
    fun get(force: Boolean = false): Data? {
        val now = System.currentTimeMillis()
        val d = data
        if (!force && d != null && now - fetchedAt < MAX_AGE_MS) return d
        try {
            val conn = URL(URL_DATA + "?t=" + now / 60_000L).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Cache-Control", "no-cache")
            val txt = try { conn.inputStream.bufferedReader().use { it.readText() } } finally { conn.disconnect() }
            val parsed = parse(txt)
            data = parsed
            fetchedAt = now
            try { file?.writeText(txt) } catch (e: Exception) {}
            return parsed
        } catch (e: Exception) {
            ErrorLog.log("Lista", "Não baixou a lista do site: " + (e.message ?: e.javaClass.simpleName))
        }
        if (d != null) return d
        return try {
            file?.takeIf { it.exists() }?.readText()?.let { parse(it) }?.also { data = it }
        } catch (e: Exception) { null }
    }

    private fun parse(txt: String): Data {
        val j = JSONObject(txt)
        val arr = j.getJSONArray("videos")
        val videos = ArrayList<Video>()
        val extra = HashSet<String>()
        val byId = HashMap<String, Video>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val v = Video(
                id = o.getString("id"),
                title = o.optString("title"),
                published = o.optString("pub"),
                views = o.optLong("views"),
                durationSec = o.optInt("dur"),
                status = o.optString("live", "none"),
                startTime = o.optString("start"),
            )
            byId[v.id] = v
            if (o.optInt("x") == 1) extra.add(v.id) else videos.add(v)
        }
        val programs = HashMap<String, List<String>>()
        val p = j.optJSONObject("programs")
        if (p != null) {
            val keys = p.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val a = p.optJSONArray(k) ?: continue
                programs[k] = (0 until a.length()).map { a.getString(it) }
            }
        }
        return Data(videos, extra, byId, programs, j.optLong("t"), AppCfg.parse(j.optJSONObject("cfg")))
    }

    private fun playable(v: Video) =
        v.status != "upcoming" && (v.status == "live" || v.durationSec == 0 || v.durationSec > Config.SHORTS_MAX_SEC)

    /** Últimos vídeos (sem shorts, sem lives agendadas), do mais novo para o mais antigo. */
    fun recent(n: Int): List<Video> =
        (get()?.videos ?: emptyList()).filter { it.status == "none" && playable(it) }
            .sortedByDescending { YouTubeFeed.parseIso(it.published) }.take(n)

    /** Mais vistos do canal. */
    fun top(n: Int): List<Video> =
        (get()?.videos ?: emptyList()).filter { it.status == "none" && playable(it) }
            .sortedByDescending { it.views }.take(n)

    /** Todos os vídeos (para a busca). */
    fun all(): List<Video> = get()?.videos?.filter { playable(it) } ?: emptyList()

    /** Vídeos de uma playlist de programa, na ordem da playlist. */
    fun playlist(id: String): List<Video> {
        val d = get() ?: return emptyList()
        val ids = d.programs[id] ?: return emptyList()
        return ids.mapNotNull { d.byId[it] }.filter { playable(it) }
    }

    /** Lives agendadas (das próximas 3 h para a frente). */
    fun upcoming(): List<Video> {
        val now = System.currentTimeMillis()
        return (get()?.videos ?: emptyList())
            .filter { it.status == "upcoming" && YouTubeFeed.parseIso(it.startTime) >= now - 3 * 3_600_000L }
            .sortedBy { YouTubeFeed.parseIso(it.startTime) }
    }

    fun find(id: String): Video? = data?.byId?.get(id)

    /** Configurações do site (patrocinador, aberturas, canal 24h). Não bloqueia: usa o que já foi baixado. */
    fun cfg(): AppCfg = data?.cfg ?: AppCfg()

    /** Live marcada como "no ar" no data.json, se a lista for recente (até 45 min). */
    fun liveNow(): Video? {
        val d = get() ?: return null
        val t = if (d.t in 1 until 100_000_000_000L) d.t * 1000 else d.t
        if (t > 0 && System.currentTimeMillis() - t > 45 * 60_000L) return null
        return d.videos.firstOrNull { it.status == "live" && !d.extra.contains(it.id) }
    }
}
