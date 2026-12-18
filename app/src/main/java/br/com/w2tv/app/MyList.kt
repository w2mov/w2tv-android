package br.com.w2tv.app

import android.content.Context
import android.content.SharedPreferences

/** "Minha Lista": programas que o usuário salvou pelo botão + na tela do programa. */
object MyList {
    private var sp: SharedPreferences? = null

    class Item(val id: String, val name: String, val ts: Long)

    fun init(c: Context) {
        sp = c.applicationContext.getSharedPreferences("w2tv_mylist", Context.MODE_PRIVATE)
    }

    fun has(id: String): Boolean = sp?.contains(id) ?: false

    /** Salva ou tira da lista. Devolve true se agora está salvo. */
    fun toggle(id: String, name: String): Boolean {
        val s = sp ?: return false
        return if (s.contains(id)) {
            s.edit().remove(id).apply()
            false
        } else {
            s.edit().putString(id, System.currentTimeMillis().toString() + "|" + name).apply()
            true
        }
    }

    /** Mais recente primeiro. */
    fun list(): List<Item> {
        val s = sp ?: return emptyList()
        val out = ArrayList<Item>()
        for ((k, v) in s.all) {
            val p = (v as? String)?.split("|", limit = 2) ?: continue
            if (p.size < 2) continue
            val ts = p[0].toLongOrNull() ?: continue
            out.add(Item(k, p[1], ts))
        }
        return out.sortedByDescending { it.ts }
    }
}
