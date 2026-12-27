package br.com.w2tv.app

import android.app.Activity
import android.app.SearchManager
import android.content.Intent
import android.os.Bundle

/**
 * Porta de entrada pública do app (não mostra nada): abre o que veio de fora.
 *  - links do site: https://w2tv.com.br/#/v/ID  e  https://w2tv.com.br/#/programa/N
 *  - fileira e "Continuar assistindo" da tela inicial da TV: w2tv://video/ID
 *  - busca por voz / busca do sistema
 */
class LinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
        finish()
    }

    private fun handle(i: Intent?) {
        val main = Intent(this, MainActivity::class.java)
        if (i == null) { startActivity(main); return }

        // busca do sistema (digitada ou falada)
        if (i.action == Intent.ACTION_SEARCH) {
            val q = i.getStringExtra(SearchManager.QUERY) ?: ""
            startActivities(arrayOf(main, Intent(this, SearchActivity::class.java).putExtra("query", q)))
            return
        }

        val uri = i.data
        var videoId: String? = null
        var program = -1
        if (uri != null) {
            if (uri.scheme == "w2tv" && uri.host == "video") {
                // só aceita um ID de vídeo do YouTube de verdade (11 letras/números)
                videoId = uri.lastPathSegment?.takeIf { Regex("^[A-Za-z0-9_-]{11}$").matches(it) }
            } else {
                // site: o caminho vem depois do # (fragment)
                val frag = uri.fragment ?: ""
                Regex("^/v/([A-Za-z0-9_-]{11})").find(frag)?.let { videoId = it.groupValues[1] }
                Regex("^/programa/(\\d+)").find(frag)?.let { program = it.groupValues[1].toInt() }
            }
        }
        val vid = videoId
        when {
            vid != null && vid.isNotEmpty() -> {
                val p = Intent(this, PlayerActivity::class.java)
                p.putExtra(PlayerActivity.EXTRA_VIDEO_ID, vid)
                val t = i.getStringExtra("title") ?: DataFeed.find(vid)?.title ?: ""
                if (t.isNotEmpty()) {
                    p.putExtra(PlayerActivity.EXTRA_QUEUE_IDS, arrayOf(vid))
                    p.putExtra(PlayerActivity.EXTRA_QUEUE_TITLES, arrayOf(t))
                }
                startActivities(arrayOf(main, p))
            }
            program >= 0 && program < Config.PLAYLISTS.size -> {
                val (name, id) = Config.PLAYLISTS[program]
                val p = Intent(this, ProgramActivity::class.java)
                    .putExtra(ProgramActivity.EXTRA_NAME, name)
                    .putExtra(ProgramActivity.EXTRA_PLAYLIST_ID, id)
                startActivities(arrayOf(main, p))
            }
            else -> startActivity(main)
        }
    }
}
