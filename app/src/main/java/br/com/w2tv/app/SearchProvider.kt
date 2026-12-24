package br.com.w2tv.app

import android.app.SearchManager
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.BaseColumns
import java.text.Normalizer

/** Sugestões para a busca do sistema / por voz da TV: procura nos títulos dos vídeos da W2TV. */
class SearchProvider : ContentProvider() {
    override fun onCreate() = true

    private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase()

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val cols = arrayOf(
            BaseColumns._ID,
            SearchManager.SUGGEST_COLUMN_TEXT_1,
            SearchManager.SUGGEST_COLUMN_TEXT_2,
            SearchManager.SUGGEST_COLUMN_RESULT_CARD_IMAGE,
            SearchManager.SUGGEST_COLUMN_INTENT_DATA,
            SearchManager.SUGGEST_COLUMN_PRODUCTION_YEAR,
            SearchManager.SUGGEST_COLUMN_DURATION,
        )
        val c = MatrixCursor(cols)
        val q = norm((selectionArgs?.firstOrNull() ?: uri.lastPathSegment ?: "").trim())
        if (q.length < 2 || q == "search_suggest_query") return c
        val list = try { DataFeed.all() } catch (e: Exception) { emptyList() }
        var n = 0L
        for (v in list) {
            if (!norm(v.title).contains(q)) continue
            val year = v.published.take(4).toIntOrNull() ?: 0
            c.addRow(arrayOf<Any?>(
                n, v.title, "W2TV",
                "https://i.ytimg.com/vi/${v.id}/hqdefault.jpg",
                "w2tv://video/${v.id}",
                year, v.durationSec * 1000L,
            ))
            if (++n >= 20) break
        }
        return c
    }

    override fun getType(uri: Uri): String? = SearchManager.SUGGEST_MIME_TYPE
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
