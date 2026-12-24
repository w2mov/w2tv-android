package br.com.w2tv.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build

/** Notificação "W2TV está ao vivo", checada em segundo plano a cada ~15 min. */
object LiveAlert {
    private const val JOB_ID = 4201
    private const val NOTIF_ID = 4202
    private const val CHANNEL = "w2tv_live"
    private const val PREFS = "w2tv_live_alert"
    private const val KEY_NOTIFIED = "notified"
    private const val KEY_ASKED = "asked_permission"

    /** Alarme a cada ~5 min: o aviso de live chega bem mais rápido que o job de 15 min do Android. */
    private fun alarmIntent(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c.applicationContext, 4203, Intent(c, LiveAlarmReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun scheduleAlarm(c: Context) {
        try {
            val am = c.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
            am.setInexactRepeating(
                android.app.AlarmManager.ELAPSED_REALTIME, android.os.SystemClock.elapsedRealtime() + Config.LIVE_ALARM_MS,
                Config.LIVE_ALARM_MS, alarmIntent(c)
            )
        } catch (e: Exception) {
        }
    }

    /** Agenda a checagem periódica (uma vez; sobrevive a reinício da TV). */
    fun schedule(context: Context) {
        if (!Settings.notifications) return
        scheduleAlarm(context)
        try {
            val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            if (js.allPendingJobs.any { it.id == JOB_ID }) return
            val info = JobInfo.Builder(JOB_ID, ComponentName(context, LiveJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(Config.LIVE_JOB_INTERVAL_MS)
                .setPersisted(true)
                .build()
            js.schedule(info)
        } catch (e: Exception) {
            // sem notificação em segundo plano; o alerta dentro do app continua
        }
    }

    /** Liga ou desliga a checagem em segundo plano conforme a opção da tela Configurações. */
    fun applySetting(context: Context) {
        if (Settings.notifications) {
            schedule(context)
        } else {
            try {
                (context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler).cancel(JOB_ID)
            } catch (e: Exception) {
                // nada a cancelar
            }
            try {
                (context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager).cancel(alarmIntent(context))
            } catch (e: Exception) {
            }
        }
    }

    /** O app mostrou a live ao usuário: evita notificar a mesma transmissão. */
    fun markNotified(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_NOTIFIED, true).apply()
    }

    /** Só pede a permissão de notificação uma vez. */
    fun shouldAskPermission(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_ASKED, false)) return false
        prefs.edit().putBoolean(KEY_ASKED, true).apply()
        return true
    }

    /** Bloqueante: chamado pelo job em thread de fundo. */
    fun check(context: Context) {
        if (!Settings.notifications) return
        val info = try {
            YouTubeFeed.liveStatus()
        } catch (e: Exception) {
            return // sem rede agora: tenta de novo na próxima
        }
        val live = info.live
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (live) {
            if (!prefs.getBoolean(KEY_NOTIFIED, false)) {
                notifyLive(context, info.liveVideo)
                prefs.edit().putBoolean(KEY_NOTIFIED, true).apply()
            }
        } else {
            prefs.edit().putBoolean(KEY_NOTIFIED, false).apply()
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIF_ID)
        }
    }

    private fun notifyLive(context: Context, video: Video?) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL, "Transmissões ao vivo", NotificationManager.IMPORTANCE_HIGH)
            ch.description = "Avisa quando a W2TV entra ao vivo"
            nm.createNotificationChannel(ch)
        }
        val open = Intent(context, PlayerActivity::class.java)
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (video != null) open.putExtra(PlayerActivity.EXTRA_VIDEO_ID, video.id)
        val pi = PendingIntent.getActivity(
            context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL) else Notification.Builder(context)
        b.setSmallIcon(R.drawable.ic_live)
        b.setContentTitle("W2TV está ao vivo!")
        b.setContentText(if (video != null && video.title.isNotBlank()) video.title else "Toque para assistir agora")
        b.setContentIntent(pi)
        b.setAutoCancel(true)
        if (Build.VERSION.SDK_INT < 26) {
            b.setPriority(Notification.PRIORITY_HIGH)
            b.setDefaults(Notification.DEFAULT_ALL)
        }
        nm.notify(NOTIF_ID, b.build())
    }
}

class LiveJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            try {
                LiveAlert.check(applicationContext)
            } catch (e: Exception) {
                // ignora; tenta na próxima rodada
            }
            jobFinished(params, false)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = false
}

/** Disparado pelo alarme de ~5 min: confere se a W2TV entrou ao vivo. */
class LiveAlarmReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val pr = goAsync()
        Thread {
            try { LiveAlert.check(c.applicationContext) } catch (e: Exception) {}
            pr.finish()
        }.start()
    }
}
