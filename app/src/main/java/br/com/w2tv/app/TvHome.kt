package br.com.w2tv.app

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.tv.TvContract
import android.net.Uri
import android.os.Build

/**
 * Integração com a tela inicial do Android TV / Google TV (Android 8+):
 *  - fileira "W2TV" na tela inicial, com a live e os últimos vídeos;
 *  - "Continuar assistindo" (Watch Next) com os vídeos que a pessoa parou no meio.
 * Tudo é opcional: se a TV não tiver esse recurso, nada acontece.
 */
object TvHome {
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("w2tv_tvhome", Context.MODE_PRIVATE)
    private fun ok() = Build.VERSION.SDK_INT >= 26

    /** Intent que abre um vídeo (passa pela LinkActivity, que é pública). */
    fun videoIntent(c: Context, id: String, title: String): Intent =
        Intent(c, LinkActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse("w2tv://video/$id"))
            .putExtra("title", title)

    private fun channelId(c: Context): Long {
        val saved = prefs(c).getLong("channel", -1L)
        if (saved > 0) {
            // confere se o canal ainda existe
            try {
                c.contentResolver.query(TvContract.buildChannelUri(saved), arrayOf(TvContract.Channels._ID), null, null, null)?.use {
                    if (it.moveToFirst()) return saved
                }
            } catch (e: Exception) {
            }
        }
        val v = ContentValues()
        v.put(TvContract.Channels.COLUMN_TYPE, TvContract.Channels.TYPE_PREVIEW)
        v.put(TvContract.Channels.COLUMN_DISPLAY_NAME, "W2TV")
        v.put(TvContract.Channels.COLUMN_DESCRIPTION, "Lives e últimos vídeos da W2TV")
        v.put(TvContract.Channels.COLUMN_APP_LINK_INTENT_URI,
            Intent(c, SplashActivity::class.java).toUri(Intent.URI_INTENT_SCHEME))
        v.put(TvContract.Channels.COLUMN_INTERNAL_PROVIDER_ID, "w2tv_main")
        val uri = c.contentResolver.insert(TvContract.Channels.CONTENT_URI, v) ?: return -1L
        val id = ContentUris.parseId(uri)
        // logo do canal
        try {
            val bmp = BitmapFactory.decodeResource(c.resources, R.drawable.ic_launcher)
            c.contentResolver.openOutputStream(TvContract.buildChannelLogoUri(id))?.use {
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        } catch (e: Exception) {
        }
        try {
            TvContract.requestChannelBrowsable(c, id)
        } catch (e: Exception) {
        }
        prefs(c).edit().putLong("channel", id).apply()
        return id
    }

    /** Atualiza a fileira da tela inicial (chame em thread). */
    fun syncChannel(c: Context, live: Video?, recent: List<Video>) {
        if (!ok() || recent.isEmpty()) return
        try {
            val ch = channelId(c)
            if (ch <= 0) return
            val cr = c.contentResolver
            // apaga os programas antigos do canal, um por um (a TV não deixa apagar "em lote" com filtro)
            val old = ArrayList<Long>()
            try {
                cr.query(TvContract.buildPreviewProgramsUriForChannel(ch), arrayOf(TvContract.PreviewPrograms._ID), null, null, null)?.use {
                    while (it.moveToNext()) old.add(it.getLong(0))
                }
            } catch (e: Exception) {
            }
            for (pid in old) {
                try { cr.delete(TvContract.buildPreviewProgramUri(pid), null, null) } catch (e: Exception) {}
            }
            val items = ArrayList<Video>()
            if (live != null && live.id.isNotEmpty()) items.add(live)
            items.addAll(recent.filter { it.id != live?.id }.take(14))
            var weight = items.size
            for (v in items) {
                val isLive = v.status == "live" || v === live
                val pv = ContentValues()
                pv.put(TvContract.PreviewPrograms.COLUMN_CHANNEL_ID, ch)
                pv.put(TvContract.PreviewPrograms.COLUMN_TYPE, TvContract.PreviewPrograms.TYPE_CLIP)
                pv.put(TvContract.PreviewPrograms.COLUMN_TITLE, if (isLive) "AO VIVO • " + v.title.ifBlank { "W2TV" } else v.title)
                pv.put(TvContract.PreviewPrograms.COLUMN_POSTER_ART_URI, "https://i.ytimg.com/vi/${v.id}/hqdefault.jpg")
                pv.put(TvContract.PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, TvContract.PreviewPrograms.ASPECT_RATIO_16_9)
                pv.put(TvContract.PreviewPrograms.COLUMN_INTENT_URI, videoIntent(c, v.id, v.title).toUri(Intent.URI_INTENT_SCHEME))
                pv.put(TvContract.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID, v.id)
                pv.put(TvContract.PreviewPrograms.COLUMN_WEIGHT, weight--)
                if (isLive) pv.put(TvContract.PreviewPrograms.COLUMN_LIVE, 1)
                if (v.durationSec > 0 && !isLive) pv.put(TvContract.PreviewPrograms.COLUMN_DURATION_MILLIS, v.durationSec * 1000L)
                cr.insert(TvContract.PreviewPrograms.CONTENT_URI, pv)
            }
        } catch (e: Exception) {
            ErrorLog.log("TelaInicial", e)
        }
    }

    /** "Continuar assistindo" da TV: atualiza (ou tira, se terminou) o vídeo. Chame em thread. */
    fun updateWatchNext(c: Context, id: String, title: String, posSec: Double, durSec: Double) {
        if (!ok() || id.isEmpty()) return
        try {
            val cr = c.contentResolver
            val key = "wn_$id"
            val old = prefs(c).getLong(key, -1L)
            val finished = durSec > 0 && posSec > durSec - 30
            if (finished || posSec < 15 || durSec <= 0) {
                if (old > 0) {
                    cr.delete(TvContract.buildWatchNextProgramUri(old), null, null)
                    prefs(c).edit().remove(key).apply()
                }
                return
            }
            val v = ContentValues()
            v.put(TvContract.WatchNextPrograms.COLUMN_TYPE, TvContract.WatchNextPrograms.TYPE_CLIP)
            v.put(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
            v.put(TvContract.WatchNextPrograms.COLUMN_TITLE, title.ifBlank { "W2TV" })
            v.put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI, "https://i.ytimg.com/vi/$id/hqdefault.jpg")
            v.put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, TvContract.WatchNextPrograms.ASPECT_RATIO_16_9)
            v.put(TvContract.WatchNextPrograms.COLUMN_INTENT_URI, videoIntent(c, id, title).toUri(Intent.URI_INTENT_SCHEME))
            v.put(TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, id)
            v.put(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, System.currentTimeMillis())
            v.put(TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, (posSec * 1000).toLong())
            v.put(TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS, (durSec * 1000).toLong())
            var updated = 0
            if (old > 0) updated = try { cr.update(TvContract.buildWatchNextProgramUri(old), v, null, null) } catch (e: Exception) { 0 }
            if (updated <= 0) {
                val uri = cr.insert(TvContract.WatchNextPrograms.CONTENT_URI, v)
                if (uri != null) prefs(c).edit().putLong(key, ContentUris.parseId(uri)).apply()
            }
        } catch (e: Exception) {
            ErrorLog.log("TelaInicial", e)
        }
    }
}
