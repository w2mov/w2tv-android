package br.com.w2tv.app

/** Todos os vídeos que o app consegue ver (últimos do canal + playlists), usado na busca. */
object Catalog {
    @Volatile
    var videos: List<Video> = emptyList()
        private set

    /** Bloqueante: chame em thread. Falhas em um feed não derrubam os outros. */
    fun load(): List<Video> {
        val map = LinkedHashMap<String, Video>()
        try {
            for (v in YouTubeFeed.fetchChannelVideos()) map[v.id] = v
        } catch (e: Exception) {
            // segue com o que der
        }
        for ((_, id) in Config.PLAYLISTS) {
            if (id.isBlank()) continue
            try {
                for (v in YouTubeFeed.fetchPlaylistVideos(id)) {
                    if (!map.containsKey(v.id)) map[v.id] = v
                }
            } catch (e: Exception) {
                // playlist indisponível: pula
            }
        }
        val list = map.values.sortedByDescending { it.published }
        if (list.isNotEmpty()) videos = list
        return list
    }
}
