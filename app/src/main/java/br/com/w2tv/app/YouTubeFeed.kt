package br.com.w2tv.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

data class Video(
    val id: String,
    val title: String,
    val published: String,
    val views: Long = 0L,
    val viewsText: String = "",
    val durationSec: Int = 0,
    val status: String = "", // "live", "upcoming" ou "none" (só com a API)
    val startTime: String = "", // início agendado da live (ISO), só com a API
    val viewers: Long = 0L, // pessoas assistindo agora, só com a API
    val wasLive: Boolean = false // foi uma live (transmitida ao vivo)
)

/** Estado da transmissão: se está ao vivo (com os dados da live) e as próximas lives agendadas. */
data class LiveInfo(val live: Boolean, val liveVideo: Video?, val upcoming: List<Video>)

object YouTubeFeed {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 11; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"

    private const val UA_DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"

    private fun open(url: String, ua: String = UA): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", ua)
        conn.setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9")
        return conn
    }

    /** Últimos vídeos do canal (feed RSS público, sem chave de API). */
    fun fetchChannelVideos(): List<Video> =
        fetchFeed("https://www.youtube.com/feeds/videos.xml?channel_id=${Config.CHANNEL_ID}")

    /** Vídeos de uma playlist (feed RSS público). */
    fun fetchPlaylistVideos(playlistId: String): List<Video> =
        fetchFeed("https://www.youtube.com/feeds/videos.xml?playlist_id=${URLEncoder.encode(playlistId, "UTF-8")}")

    private fun fetchFeed(url: String): List<Video> {
        val conn = open(url)
        return try {
            conn.inputStream.use { stream ->
                val parser = Xml.newPullParser()
                // Sem namespaces: as tags chegam como "yt:videoId".
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                parser.setInput(stream, "UTF-8")
                val out = ArrayList<Video>()
                var inEntry = false
                var id = ""
                var title = ""
                var published = ""
                var views = 0L
                var ev = parser.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG) {
                        val name = parser.name
                        if (name == "entry") {
                            inEntry = true
                            id = ""
                            title = ""
                            published = ""
                            views = 0L
                        } else if (inEntry && name == "yt:videoId") {
                            id = parser.nextText()
                        } else if (inEntry && name == "title") {
                            title = parser.nextText()
                        } else if (inEntry && name == "published") {
                            published = parser.nextText()
                        } else if (inEntry && name == "media:statistics") {
                            views = parser.getAttributeValue(null, "views")?.toLongOrNull() ?: 0L
                        }
                    } else if (ev == XmlPullParser.END_TAG && parser.name == "entry") {
                        if (id.isNotEmpty()) out.add(Video(id, title, published, views))
                        inEntry = false
                    }
                    ev = parser.next()
                }
                out
            }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Detecta live no ar lendo a página /live do canal.
     * Método sem API key; o YouTube pode mudar o HTML, então o botão
     * "ASSISTIR AO VIVO" continua funcionando mesmo se a detecção falhar.
     */
    fun isLiveNow(): Boolean = scrapeLive().first

    /**
     * Lê a página /live do canal e diz se há live no ar (e o ID do vídeo).
     * Tenta como computador (com aceite de cookies) e depois como celular, e aceita
     * os vários jeitos que o YouTube marca uma live na página.
     */
    /** Título da live achado na última leitura da página /live. */
    @Volatile var lastLiveTitle: String = ""

    fun scrapeLive(): Pair<Boolean, String?> {
        var lastErr: Exception? = null
        for (ua in listOf(UA_DESKTOP, UA)) {
            try {
                val conn = open("https://www.youtube.com/channel/${Config.CHANNEL_ID}/live", ua)
                conn.setRequestProperty("Cookie", "CONSENT=YES+1; SOCS=CAI")
                val html = try { conn.inputStream.bufferedReader().use { it.readText() } } finally { conn.disconnect() }
                android.util.Log.w("W2TV-Live", "ua=${if (ua == UA) "tv" else "pc"} code=${conn.responseCode} len=${html.length} canon=" +
                    (Regex("rel=\"canonical\" href=\"([^\"]{0,80})").find(html)?.groupValues?.get(1)) +
                    " vd=" + html.contains("\"videoDetails\"") + " isLive=" + html.contains("\"isLive\":true") +
                    " liveNow=" + html.contains("\"isLiveNow\":true") + " consent=" + html.contains("consent.youtube.com") +
                    " title=" + Regex("<title>([^<]{0,80})").find(html)?.groupValues?.get(1))
                // Só vale se a página /live virou a página do vídeo (endereço canônico /watch?v=...)
                // E se esse vídeo é do próprio canal e está ao vivo. Antes, pegava o primeiro vídeo
                // que aparecesse no HTML — às vezes uma recomendação de outro canal (ex.: ESPN).
                // Os dados do player ("videoDetails") dizem qual vídeo a página /live está mostrando,
                // de que canal ele é e se está ao vivo. Só vale se for do próprio canal e ao vivo.
                // Leitura direta (sem expressão regular, que travava em páginas grandes no aparelho)
                val key = "\"videoDetails\":{\"videoId\":\""
                var at = html.indexOf(key)
                var found: String? = null
                while (at >= 0 && found == null) {
                    val s = at + key.length
                    val vid = if (s + 11 <= html.length) html.substring(s, s + 11) else ""
                    val win = html.substring(s, minOf(html.length, s + 4000))
                    val ours = win.contains("\"channelId\":\"" + Config.CHANNEL_ID + "\"")
                    val live = win.contains("\"isLive\":true") || win.contains("\"isLiveContent\":true") && html.contains("\"isLiveNow\":true")
                    android.util.Log.w("W2TV-Live", "videoDetails id=$vid nosso=$ours aoVivo=$live")
                    if (vid.matches(Regex("[A-Za-z0-9_-]{11}")) && ours && live) {
                        found = vid
                        val tk = "\"title\":\""
                        val ti = win.indexOf(tk)
                        if (ti >= 0) {
                            val te = win.indexOf("\",\"", ti + tk.length)
                            if (te > ti) lastLiveTitle = win.substring(ti + tk.length, te).replace("\\u0026", "&").replace("\\\"", "\"")
                        }
                    }
                    at = html.indexOf(key, at + 1)
                }
                // outro formato: procura cada "isLive":true e olha ao redor (vídeo e canal)
                if (found == null) {
                    var li = html.indexOf("\"isLive\":true")
                    while (li >= 0 && found == null) {
                        val from = maxOf(0, li - 3000)
                        val win = html.substring(from, minOf(html.length, li + 3000))
                        val vk = win.lastIndexOf("\"videoId\":\"", li - from)
                        val vid = if (vk >= 0 && vk + 23 <= win.length) win.substring(vk + 11, vk + 22) else ""
                        val ours = win.contains(Config.CHANNEL_ID)
                        android.util.Log.w("W2TV-Live", "isLive em $li id=$vid nosso=$ours")
                        if (ours && vid.matches(Regex("[A-Za-z0-9_-]{11}"))) found = vid
                        li = html.indexOf("\"isLive\":true", li + 1)
                    }
                }
                // formato da página sem os dados do player (o que o aparelho recebe):
                // vídeo atual + dono do vídeo + contador "assistindo agora"
                if (found == null) {
                    fun win(k: String, n: Int): String { val i = html.indexOf(k); return if (i < 0) "" else html.substring(i, minOf(html.length, i + n)) }
                    val cw = win("\"currentVideoEndpoint\"", 1500)
                    val vk = cw.indexOf("\"videoId\":\"")
                    val vid = if (vk >= 0 && vk + 22 <= cw.length) cw.substring(vk + 11, vk + 22) else ""
                    val ours = win("\"videoOwnerRenderer\":{", 3000).contains(Config.CHANNEL_ID)
                    val live = win("\"videoViewCountRenderer\":{", 800).contains("\"isLive\":true")
                    android.util.Log.w("W2TV-Live", "pagina id=$vid nosso=$ours aoVivo=$live")
                    if (ours && live && vid.matches(Regex("[A-Za-z0-9_-]{11}"))) {
                        found = vid
                        val ov = win("\"playerOverlayVideoDetailsRenderer\":{\"title\":{\"simpleText\":\"", 400)
                        if (ov.isNotEmpty()) {
                            val s = ov.indexOf("simpleText\":\"") + 13
                            val e = ov.indexOf("\"}", s)
                            if (e > s) lastLiveTitle = ov.substring(s, e).replace("\\u0026", "&").replace("\\\"", "\"")
                        }
                    }
                }
                if (found == null) {
                    val vi = html.indexOf("\"videoDetails\"")
                    if (vi >= 0) android.util.Log.w("W2TV-Live", "trecho: " + html.substring(vi, minOf(html.length, vi + 300)))
                    continue
                }
                return Pair(true, found)
            } catch (e: Exception) {
                lastErr = e
            }
        }
        // plano B: o player incorporado "ao vivo do canal" aponta para o vídeo da live (página bem menor)
        try {
            val id = scrapeEmbedLive()
            if (id != null) return Pair(true, id)
        } catch (e: Exception) { lastErr = e }
        if (lastErr != null) ErrorLog.log("Live", "Não leu a página da live: " + (lastErr.message ?: lastErr.javaClass.simpleName))
        return Pair(false, null)
    }

    /**
     * Lê https://www.youtube.com/embed/live_stream?channel=... e pega o vídeo para onde ele aponta.
     * Só aceita se o vídeo for do canal (confere pelo oEmbed) e não for um vídeo antigo ou agendado
     * que já está no data.json.
     */
    private fun scrapeEmbedLive(): String? {
        val conn = open("https://www.youtube.com/embed/live_stream?channel=${Config.CHANNEL_ID}", UA_DESKTOP)
        conn.setRequestProperty("Cookie", "CONSENT=YES+1; SOCS=CAI")
        val html = try { conn.inputStream.bufferedReader().use { it.readText() } } finally { conn.disconnect() }
        val id = (Regex("watch\\?v(?:=|\\\\u003d)([A-Za-z0-9_-]{11})").find(html)
            ?: Regex("\"video_id\":\"([A-Za-z0-9_-]{11})\"").find(html))?.groupValues?.get(1)
        android.util.Log.w("W2TV-Live", "embed len=${html.length} id=$id")
        if (id == null || id == "live_stream") return null
        val known = try { DataFeed.find(id) } catch (e: Exception) { null }
        if (known != null && known.status != "live") return null // vídeo antigo ou live agendada
        val oc = open("https://www.youtube.com/oembed?format=json&url=https://www.youtube.com/watch?v=$id", UA_DESKTOP)
        val oj = try { oc.inputStream.bufferedReader().use { it.readText() } } finally { oc.disconnect() }
        val author = Regex("\"author_url\":\"([^\"]+)\"").find(oj)?.groupValues?.get(1) ?: ""
        android.util.Log.w("W2TV-Live", "oembed author=$author")
        val ours = author.contains(Config.CHANNEL_ID) || (Config.CHANNEL_HANDLE.isNotBlank() && author.contains(Config.CHANNEL_HANDLE, ignoreCase = true))
        return if (ours) id else null
    }

    /**
     * Vídeos mais vistos do canal: lê a aba "Vídeos > Mais populares" da página do canal
     * (sem API key). Se o YouTube mudar o HTML e nada for encontrado, devolve lista vazia.
     */
    fun fetchTopVideos(max: Int = 10): List<Video> {
        val conn = open("https://www.youtube.com/channel/${Config.CHANNEL_ID}/videos?view=0&sort=p&flow=grid", UA_DESKTOP)
        conn.setRequestProperty("Cookie", "CONSENT=YES+1; SOCS=CAI")
        val html = try {
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
        val out = LinkedHashMap<String, Video>()
        // formato clássico: "videoRenderer":{"videoId":"..." ... "title":{"runs":[{"text":"..."}]
        val classic = Regex("\"videoRenderer\":\\{\"videoId\":\"([A-Za-z0-9_-]{11})\"").findAll(html).toList()
        for ((i, m) in classic.withIndex()) {
            val end = if (i + 1 < classic.size) classic[i + 1].range.first else minOf(html.length, m.range.last + 6000)
            val seg = html.substring(m.range.last, end)
            val title = Regex("\"title\":\\{\"runs\":\\[\\{\"text\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(seg)?.groupValues?.get(1)
            val vt = Regex("\"viewCountText\":\\{\"simpleText\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(seg)?.groupValues?.get(1)
            val id = m.groupValues[1]
            if (title != null && !out.containsKey(id)) out[id] = Video(id, unescape(title), "", 0L, unescape(vt ?: ""))
            if (out.size >= max) break
        }
        // formato novo: "contentId":"..." ... "title":{"content":"..."}
        if (out.size < 3) {
            val modern = Regex("\"contentId\":\"([A-Za-z0-9_-]{11})\"").findAll(html).toList()
            for ((i, m) in modern.withIndex()) {
                val end = if (i + 1 < modern.size) modern[i + 1].range.first else minOf(html.length, m.range.last + 6000)
                val seg = html.substring(m.range.last, end)
                val title = Regex("\"title\":\\{\"content\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(seg)?.groupValues?.get(1)
                val vt = Regex("\"content\":\"([^\"]*(?:visualiza|views)[^\"]*)\"").find(seg)?.groupValues?.get(1)
                val id = m.groupValues[1]
                if (title != null && !out.containsKey(id)) out[id] = Video(id, unescape(title), "", 0L, unescape(vt ?: ""))
                if (out.size >= max) break
            }
        }
        return out.values.take(max)
    }

    private fun getJson(url: String): org.json.JSONObject {
        val conn = open(url)
        conn.connectTimeout = 12000
        conn.readTimeout = 12000
        return try {
            if (conn.responseCode != 200) throw java.io.IOException("HTTP " + conn.responseCode)
            org.json.JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    /** Duração ISO-8601 (PT1H2M3S) em segundos. */
    private fun durationSeconds(iso: String): Int {
        val m = Regex("PT(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?").matchEntire(iso) ?: return 0
        val h = m.groupValues[1].toIntOrNull() ?: 0
        val mi = m.groupValues[2].toIntOrNull() ?: 0
        val se = m.groupValues[3].toIntOrNull() ?: 0
        return h * 3600 + mi * 60 + se
    }

    /**
     * Top vídeos pela YouTube Data API v3: lê a lista de uploads do canal, busca as
     * visualizações de cada vídeo e ordena. Ignora Shorts (até 60 s) e lives agendadas.
     * Custo: poucas unidades da cota diária (1 por página de 50 vídeos).
     */
    fun fetchTopVideosApi(apiKey: String, max: Int = 10): List<Video> {
        val key = URLEncoder.encode(apiKey, "UTF-8")
        val uploads = "UU" + Config.CHANNEL_ID.removePrefix("UC")
        val ids = ArrayList<String>()
        var page: String? = null
        var guard = 0
        do {
            var url = "https://www.googleapis.com/youtube/v3/playlistItems?part=contentDetails&maxResults=50" +
                "&playlistId=$uploads&key=$key"
            if (page != null) url += "&pageToken=" + URLEncoder.encode(page, "UTF-8")
            val j = getJson(url)
            val items = j.optJSONArray("items")
            if (items != null) {
                for (i in 0 until items.length()) {
                    val id = items.getJSONObject(i).optJSONObject("contentDetails")?.optString("videoId") ?: ""
                    if (id.isNotEmpty()) ids.add(id)
                }
            }
            page = if (j.has("nextPageToken")) j.optString("nextPageToken") else null
            guard++
        } while (page != null && guard < 20)

        val out = ArrayList<Video>()
        var i = 0
        while (i < ids.size) {
            val chunk = ids.subList(i, minOf(i + 50, ids.size)).joinToString(",")
            val j = getJson(
                "https://www.googleapis.com/youtube/v3/videos?part=snippet,statistics,contentDetails&id=$chunk&key=$key"
            )
            val items = j.optJSONArray("items")
            if (items != null) {
                for (k in 0 until items.length()) {
                    val o = items.getJSONObject(k)
                    val sn = o.optJSONObject("snippet") ?: continue
                    val live = sn.optString("liveBroadcastContent", "none")
                    if (live == "upcoming") continue
                    if (live == "none" && durationSeconds(o.optJSONObject("contentDetails")?.optString("duration") ?: "") <= Config.SHORTS_MAX_SEC) continue
                    val views = o.optJSONObject("statistics")?.optString("viewCount")?.toLongOrNull() ?: 0L
                    out.add(Video(o.optString("id"), sn.optString("title"), sn.optString("publishedAt"), views))
                }
            }
            i += 50
        }
        return out.sortedByDescending { it.views }.take(max)
    }

    /**
     * Todos os vídeos enviados ao canal (título e data), pela API. Usado na busca.
     * Custo: 1 unidade da cota por página de 50 vídeos.
     */
    fun fetchAllUploadsApi(apiKey: String): List<Video> {
        val key = URLEncoder.encode(apiKey, "UTF-8")
        val uploads = "UU" + Config.CHANNEL_ID.removePrefix("UC")
        val out = ArrayList<Video>()
        var page: String? = null
        var guard = 0
        do {
            var url = "https://www.googleapis.com/youtube/v3/playlistItems?part=snippet&maxResults=50" +
                "&playlistId=$uploads&key=$key"
            if (page != null) url += "&pageToken=" + URLEncoder.encode(page, "UTF-8")
            val j = getJson(url)
            val items = j.optJSONArray("items")
            if (items != null) {
                for (i in 0 until items.length()) {
                    val sn = items.getJSONObject(i).optJSONObject("snippet") ?: continue
                    val id = sn.optJSONObject("resourceId")?.optString("videoId") ?: ""
                    val title = sn.optString("title")
                    if (id.isEmpty() || title == "Private video" || title == "Deleted video") continue
                    out.add(Video(id, title, sn.optString("publishedAt")))
                }
            }
            page = if (j.has("nextPageToken")) j.optString("nextPageToken") else null
            guard++
        } while (page != null && guard < 40)
        return out
    }

    /** Teste da tela Configurações: responde em texto se a chave da API e a internet estão ok. */
    fun testApi(): String {
        val k = Config.YT_API_KEY
        if (k.isBlank()) return "Sem chave no app (usando o plano B)"
        return try {
            val uploads = "UU" + Config.CHANNEL_ID.removePrefix("UC")
            getJson(
                "https://www.googleapis.com/youtube/v3/playlistItems?part=id&maxResults=1&playlistId=$uploads&key=" +
                    URLEncoder.encode(k, "UTF-8")
            )
            "✓ API funcionando"
        } catch (e: java.io.IOException) {
            val m = e.message ?: ""
            when {
                m.contains("403") -> "Chave recusada ou cota do dia esgotada (403)"
                m.contains("400") -> "Chave inválida (400)"
                m.startsWith("HTTP") -> "Erro do YouTube ($m)"
                else -> "Sem conexão com a internet"
            }
        } catch (e: Exception) {
            "Erro: " + e.javaClass.simpleName
        }
    }

    private fun unescape(raw: String): String = try {
        org.json.JSONObject("{\"t\":\"" + raw + "\"}").getString("t")
    } catch (e: Exception) {
        raw
    }

    fun parseIso(s: String): Long = try {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
        f.timeZone = java.util.TimeZone.getTimeZone("UTC")
        f.parse(s.take(19))?.time ?: 0L
    } catch (e: Exception) {
        0L
    }

    /** Detalhes (duração, visualizações, estado da live) de uma lista de vídeos. `key` já codificada. */
    private fun fetchVideoDetails(key: String, ids: List<String>): List<Video> {
        val out = ArrayList<Video>()
        var i = 0
        while (i < ids.size) {
            val chunk = ids.subList(i, minOf(i + 50, ids.size)).joinToString(",")
            val j = getJson(
                "https://www.googleapis.com/youtube/v3/videos?part=snippet,statistics,contentDetails,liveStreamingDetails&id=$chunk&key=$key"
            )
            val items = j.optJSONArray("items")
            if (items != null) {
                for (k in 0 until items.length()) {
                    val o = items.getJSONObject(k)
                    val sn = o.optJSONObject("snippet") ?: continue
                    val ls = o.optJSONObject("liveStreamingDetails")
                    val status = sn.optString("liveBroadcastContent", "none")
                    val start = ls?.optString("scheduledStartTime") ?: ""
                    val viewers = ls?.optString("concurrentViewers")?.toLongOrNull() ?: 0L
                    val views = o.optJSONObject("statistics")?.optString("viewCount")?.toLongOrNull() ?: 0L
                    val dur = durationSeconds(o.optJSONObject("contentDetails")?.optString("duration") ?: "")
                    out.add(Video(o.optString("id"), sn.optString("title"), sn.optString("publishedAt"), views, "", dur, status, start, viewers))
                }
            }
            i += 50
        }
        return out
    }

    /** Uploads mais recentes do canal (até 50) com todos os detalhes. Custo: 2 unidades da cota. */
    fun fetchRecentUploadsApi(apiKey: String, n: Int): List<Video> {
        val key = URLEncoder.encode(apiKey, "UTF-8")
        val uploads = "UU" + Config.CHANNEL_ID.removePrefix("UC")
        val ids = ArrayList<String>()
        var page: String? = null
        var guard = 0
        do {
            var url = "https://www.googleapis.com/youtube/v3/playlistItems?part=contentDetails&maxResults=50" +
                "&playlistId=$uploads&key=$key"
            if (page != null) url += "&pageToken=" + URLEncoder.encode(page, "UTF-8")
            val j = getJson(url)
            val items = j.optJSONArray("items")
            if (items != null) {
                for (i in 0 until items.length()) {
                    val id = items.getJSONObject(i).optJSONObject("contentDetails")?.optString("videoId") ?: ""
                    if (id.isNotEmpty()) ids.add(id)
                }
            }
            page = if (j.has("nextPageToken")) j.optString("nextPageToken") else null
            guard++
        } while (page != null && ids.size < n && guard < 10)
        return fetchVideoDetails(key, ids.take(n))
    }

    /** Vídeos de uma playlist pela API (sem o limite de 15 do feed RSS), já com duração e estado. */
    fun fetchPlaylistApi(apiKey: String, playlistId: String, max: Int): List<Video> {
        val key = URLEncoder.encode(apiKey, "UTF-8")
        val ids = ArrayList<String>()
        var page: String? = null
        var guard = 0
        do {
            var url = "https://www.googleapis.com/youtube/v3/playlistItems?part=contentDetails&maxResults=50" +
                "&playlistId=" + URLEncoder.encode(playlistId, "UTF-8") + "&key=" + key
            if (page != null) url += "&pageToken=" + URLEncoder.encode(page, "UTF-8")
            val j = getJson(url)
            val items = j.optJSONArray("items")
            if (items != null) {
                for (i in 0 until items.length()) {
                    val id = items.getJSONObject(i).optJSONObject("contentDetails")?.optString("videoId") ?: ""
                    if (id.isNotEmpty() && !ids.contains(id)) ids.add(id)
                }
            }
            page = if (j.has("nextPageToken")) j.optString("nextPageToken") else null
            guard++
        } while (page != null && ids.size < max && guard < 10)
        return fetchVideoDetails(key, ids.take(max))
    }

    /**
     * Estado da transmissão. Pela API (oficial): live no ar, quantas pessoas assistem e as próximas
     * lives agendadas. Se a API falhar ou estiver sem chave, usa a leitura da página /live.
     */
    fun liveStatus(): LiveInfo {
        var upcoming: List<Video> = try { DataFeed.upcoming() } catch (e: Exception) { emptyList() }
        // live: checagem direta na página /live do canal (na hora e sem gastar a cota)
        if (Config.YT_API_KEY.isBlank()) {
            val (scraped, sid) = try { scrapeLive() } catch (e: Exception) { Pair(false, null) }
            // se a página não confirmar, vale o que o data.json (montado pelo GitHub) diz
            val dl = if (scraped) null else try { DataFeed.liveNow() } catch (e: Exception) { null }
            val live = scraped || dl != null
            val id = sid ?: dl?.id
            val v = id?.let { DataFeed.find(it)?.copy(status = "live") ?: Video(it, if (sid == it) lastLiveTitle else "", "", status = "live") }
            return LiveInfo(live, v, upcoming)
        }
        if (Config.YT_API_KEY.isNotBlank()) {
            try {
                val recent = fetchRecentUploadsApi(Config.YT_API_KEY, 25)
                val now = System.currentTimeMillis()
                upcoming = recent
                    .filter { it.status == "upcoming" && parseIso(it.startTime) >= now - 3 * 3_600_000L }
                    .sortedBy { parseIso(it.startTime) }
                val liveV = recent.firstOrNull { it.status == "live" }
                if (liveV != null) return LiveInfo(true, liveV, upcoming)
            } catch (e: Exception) {
                // API indisponível: cai na leitura da página
            }
        }
        val live = isLiveNow()
        val id = if (live) liveVideoIdScrape() else null
        return LiveInfo(live, id?.let { Video(it, "", "") }, upcoming)
    }

    /** ID do vídeo da live em andamento (ou null se não houver live / não achar). */
    fun liveVideoId(): String? {
        try {
            val info = liveStatus()
            val id = info.liveVideo?.id
            if (info.live && id != null) return id
        } catch (e: Exception) {
            // tenta a leitura direta abaixo
        }
        return liveVideoIdScrape()
    }

    private fun liveVideoIdScrape(): String? = scrapeLive().second ?: DataFeed.liveNow()?.id
}

object Thumbs {
    // memória das imagens medida em bytes (1/8 do que o app pode usar), não em quantidade:
    // em TVs mais simples evita o app fechar por falta de memória
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    /** Decodifica no tamanho certo: no máx. 1280 px de largura e com cores em 16 bits (metade da memória). */
    private fun decode(bytes: ByteArray?, path: String?): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        if (bytes != null) BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o) else BitmapFactory.decodeFile(path, o)
        if (o.outWidth <= 0) return null
        var sample = 1
        while (o.outWidth / (sample * 2) >= 1280) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
        }
        return if (bytes != null) BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) else BitmapFactory.decodeFile(path, opts)
    }
    private var dir: File? = null

    /** Pasta de miniaturas guardadas no aparelho (sobrevive ao fechar o app). */
    fun init(c: Context) {
        try {
            val d = File(c.applicationContext.cacheDir, "thumbs")
            d.mkdirs()
            dir = d
            val files = d.listFiles()
            if (files != null && files.size > 300) {
                files.sortedBy { it.lastModified() }.take(files.size - 200).forEach { it.delete() }
            }
        } catch (e: Exception) {
            dir = null
        }
    }

    fun clear() {
        cache.evictAll()
        try {
            dir?.listFiles()?.forEach { it.delete() }
        } catch (e: Exception) {
        }
    }

    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    private fun fileFor(url: String): File? {
        val d = dir ?: return null
        return File(d, Integer.toHexString(url.hashCode()) + "_" + url.length)
    }

    private fun fetch(url: String): Bitmap? {
        val f = fileFor(url)
        try {
            if (f != null && f.exists() && f.length() > 0) {
                val b = decode(null, f.path)
                if (b != null) return b
                f.delete()
            }
        } catch (e: Exception) {
        }
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            try {
                if (conn.responseCode != 200) {
                    null
                } else {
                    val bytes = conn.inputStream.use { it.readBytes() }
                    if (f != null) {
                        try {
                            f.writeBytes(bytes)
                        } catch (e: Exception) {
                        }
                    }
                    decode(bytes, null)
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Imagem por endereço, com endereço alternativo se o primeiro não existir (ex.: capa HD). */
    fun loadUrl(url: String, fallbackUrl: String?, onLoaded: (Bitmap) -> Unit) {
        val cached = cache.get(url)
        if (cached != null) {
            onLoaded(cached)
            return
        }
        pool.execute {
            val bmp = fetch(url) ?: (if (fallbackUrl != null) fetch(fallbackUrl) else null)
            if (bmp != null) {
                cache.put(url, bmp)
                main.post { onLoaded(bmp) }
            }
        }
    }

    fun load(videoId: String, onLoaded: (Bitmap) -> Unit) {
        val cached = cache.get(videoId)
        if (cached != null) {
            onLoaded(cached)
            return
        }
        pool.execute {
            val bmp = fetch("https://i.ytimg.com/vi/$videoId/mqdefault.jpg")
            if (bmp != null) {
                cache.put(videoId, bmp)
                main.post { onLoaded(bmp) }
            }
        }
    }
}
