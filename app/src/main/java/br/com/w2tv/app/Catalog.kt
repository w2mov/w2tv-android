package br.com.w2tv.app

/** Todos os vídeos que o app consegue ver (últimos do canal + playlists), usado na busca. */
object Catalog {
    @Volatile
    var videos: List<Video> = emptyList()
        private set

    /** true quando o catálogo veio completo pela API (todos os vídeos do canal). */
    @Volatile
    var complete: Boolean = false
        private set

    private val byPlaylist = java.util.concurrent.ConcurrentHashMap<String, List<Video>>()

    /** "Atualizar tudo agora": esquece o que foi carregado. */
    fun reset() {
        videos = emptyList()
        complete = false
        byPlaylist.clear()
    }

    fun playlist(id: String): List<Video>? = byPlaylist[id]

    fun cachePlaylist(id: String, list: List<Video>) {
        byPlaylist[id] = list
    }

    /** Bloqueante: chame em thread. Falhas em um feed não derrubam os outros. */
    fun load(): List<Video> {
        val map = LinkedHashMap<String, Video>()
        try {
            for (v in YouTubeFeed.fetchChannelVideos()) map[v.id] = v
        } catch (e: Exception) {
            // segue com o que der
        }
        // API oficial: todos os vídeos do canal (a busca acha qualquer vídeo, não só os recentes)
        var apiOk = false
        // lista pronta do site: todos os vídeos do canal e as playlists dos programas
        try {
            val all = DataFeed.all()
            for (v in all) map[v.id] = v
            for ((_, id) in Config.PLAYLISTS) {
                if (id.isBlank()) continue
                val pl = DataFeed.playlist(id)
                if (pl.isNotEmpty()) byPlaylist[id] = pl
            }
            apiOk = all.isNotEmpty()
        } catch (e: Exception) {
            // segue com os feeds
        }
        if (!apiOk && Config.YT_API_KEY.isNotBlank()) {
            try {
                val all = YouTubeFeed.fetchAllUploadsApi(Config.YT_API_KEY)
                for (v in all) {
                    if (!map.containsKey(v.id)) map[v.id] = v
                }
                apiOk = all.isNotEmpty()
            } catch (e: Exception) {
                // sem API: segue só com os feeds
            }
        }
        for ((_, id) in Config.PLAYLISTS) {
            if (id.isBlank()) continue
            try {
                val list = YouTubeFeed.fetchPlaylistVideos(id)
                byPlaylist[id] = list
                for (v in list) {
                    if (!map.containsKey(v.id)) map[v.id] = v
                }
            } catch (e: Exception) {
                // playlist indisponível: pula
            }
        }
        val list = map.values.sortedByDescending { it.published }
        if (list.isNotEmpty()) videos = list
        complete = apiOk
        return list
    }
}
