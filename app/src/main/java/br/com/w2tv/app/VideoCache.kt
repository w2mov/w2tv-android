package br.com.w2tv.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Guarda a última lista de vídeos no aparelho, para a capa abrir na hora enquanto a internet atualiza. */
object VideoCache {
    private var sp: SharedPreferences? = null

    fun init(c: Context) {
        sp = c.applicationContext.getSharedPreferences("w2tv_cache", Context.MODE_PRIVATE)
    }

    fun save(name: String, list: List<Video>) {
        try {
            val arr = JSONArray()
            for (v in list.take(120)) {
                arr.put(
                    JSONObject().put("id", v.id).put("t", v.title).put("p", v.published).put("v", v.views)
                        .put("vt", v.viewsText).put("d", v.durationSec).put("s", v.status).put("st", v.startTime)
                )
            }
            sp?.edit()?.putString(name, arr.toString())?.apply()
        } catch (e: Exception) {
            // sem cache, sem problema
        }
    }

    fun load(name: String): List<Video> {
        return try {
            val raw = sp?.getString(name, null) ?: return emptyList()
            val arr = JSONArray(raw)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Video(
                    o.getString("id"), o.getString("t"), o.optString("p"), o.optLong("v"),
                    o.optString("vt"), o.optInt("d"), o.optString("s"), o.optString("st")
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun clear() {
        sp?.edit()?.clear()?.apply()
    }
}
