package br.com.w2tv.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/** Lembrete de live agendada: avisa uns 10 minutos antes do início. */
object Reminders {
    private const val CHANNEL = "w2tv_remind"
    private const val LEAD_MS = 10 * 60 * 1000L

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("w2tv_remind", Context.MODE_PRIVATE)

    private fun pending(c: Context, id: String, title: String): PendingIntent {
        val i = Intent(c, ReminderReceiver::class.java).putExtra("id", id).putExtra("title", title)
        return PendingIntent.getBroadcast(
            c.applicationContext, id.hashCode(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun isSet(c: Context, id: String): Boolean = prefs(c).contains(id)

    /** Liga ou desliga o lembrete. Devolve a mensagem para mostrar ao usuário. */
    fun toggle(c: Context, v: Video): String {
        val am = c.applicationContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (isSet(c, v.id)) {
            try {
                am.cancel(pending(c, v.id, v.title))
            } catch (e: Exception) {
            }
            prefs(c).edit().remove(v.id).remove("t_" + v.id).apply()
            return "Lembrete removido"
        }
        val start = YouTubeFeed.parseIso(v.startTime)
        val now = System.currentTimeMillis()
        if (start == 0L) return "Esta live ainda não tem horário"
        if (start <= now) return "Esta live já começou"
        val trigger = Math.max(start - LEAD_MS, now + 5_000L)
        return try {
            am.set(AlarmManager.RTC_WAKEUP, trigger, pending(c, v.id, v.title))
            prefs(c).edit().putLong(v.id, trigger).putString("t_" + v.id, v.title).apply()
            "Lembrete ligado: avisamos uns 10 min antes"
        } catch (e: Exception) {
            ErrorLog.log("Lembrete", e)
            "Não deu para agendar o lembrete"
        }
    }

    /** Reagenda os lembretes guardados (depois que a TV liga). */
    fun restore(c: Context) {
        val am = c.applicationContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val now = System.currentTimeMillis()
        for ((id, value) in prefs(c).all) {
            if (id.startsWith("t_") || value !is Long) continue
            val title = prefs(c).getString("t_$id", "") ?: ""
            when {
                value > now -> am.set(AlarmManager.RTC_WAKEUP, value, pending(c, id, title))
                now - value < 30 * 60_000L -> fire(c, id, title) // perdeu o horário há pouco: avisa já
                else -> prefs(c).edit().remove(id).remove("t_$id").apply()
            }
        }
    }

    fun fire(c: Context, id: String, title: String) {
        prefs(c).edit().remove(id).remove("t_$id").apply()
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL, "Lembretes de live", NotificationManager.IMPORTANCE_HIGH)
            ch.description = "Avisa pouco antes de uma live agendada começar"
            nm.createNotificationChannel(ch)
        }
        val open = Intent(c, PlayerActivity::class.java)
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        open.putExtra(PlayerActivity.EXTRA_VIDEO_ID, id)
        val pi = PendingIntent.getActivity(
            c, id.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CHANNEL) else Notification.Builder(c)
        b.setSmallIcon(R.drawable.ic_live)
        b.setContentTitle("Live da W2TV começa em breve")
        b.setContentText(if (title.isNotBlank()) title else "Toque para abrir")
        b.setContentIntent(pi)
        b.setAutoCancel(true)
        if (Build.VERSION.SDK_INT < 26) {
            b.setPriority(Notification.PRIORITY_HIGH)
            b.setDefaults(Notification.DEFAULT_ALL)
        }
        nm.notify(id.hashCode(), b.build())
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        val title = intent.getStringExtra("title") ?: ""
        try {
            Reminders.fire(context, id, title)
        } catch (e: Exception) {
            ErrorLog.log("Lembrete", e)
        }
    }
}

/** Ao ligar a TV: reagenda os lembretes de live (o Android apaga os alarmes ao desligar). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != "android.intent.action.QUICKBOOT_POWERON") return
        try { Reminders.restore(c) } catch (e: Exception) {}
        try { LiveAlert.schedule(c) } catch (e: Exception) {}
    }
}
