package br.com.w2tv.app

import android.content.Context
import android.content.SharedPreferences

/** "Minha lista": vídeos que o usuário salvou (segurando o OK no card). */
object Favs {
    private var sp: SharedPreferences? = null

    class Fav(val id: String, val title: String, val ts: Long)

    fun init(c: Context) {
        sp = c.applicationContext.getSharedPreferences("w2tv_favs", Context.MODE_PRIVATE)
    }

    fun isFav(id: String): Boolean = sp?.contains(id) ?: false

    /** Salva ou tira da lista. Devolve true se agora está salvo. */
    fun toggle(id: String, title: String): Boolean {
        val s = sp ?: return false
        return if (s.contains(id)) {
            s.edit().remove(id).apply()
            false
        } else {
            s.edit().putString(id, System.currentTimeMillis().toString() + "|" + title).apply()
            true
        }
    }

    fun list(): List<Fav> {
        val s = sp ?: return emptyList()
        val out = ArrayList<Fav>()
        for ((k, v) in s.all) {
            val p = (v as? String)?.split("|", limit = 2) ?: continue
            if (p.size < 2) continue
            val ts = p[0].toLongOrNull() ?: continue
            out.add(Fav(k, p[1], ts))
        }
        return out.sortedByDescending { it.ts }
    }
}
