package br.com.w2tv.app

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.webkit.WebView

/** Inicia as configurações assim que o app abre (antes de qualquer tela ou serviço). */
class W2App : Application() {
    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        // Acorda o motor do WebView durante a abertura do app, para o player abrir mais rápido depois.
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                WebView(applicationContext).destroy()
            } catch (e: Throwable) {
            }
        }, 800)
    }
}

/** Opções que o usuário muda na tela Configurações. Os padrões vêm do Config.kt. */
object Settings {
    private var sp: SharedPreferences? = null
    private var rp: SharedPreferences? = null

    /** A tela Configurações pediu "Atualizar tudo agora": a tela inicial recarrega ao voltar. */
    @Volatile
    var refreshRequested = false

    fun init(c: Context) {
        val app = c.applicationContext
        sp = app.getSharedPreferences("w2tv_settings", Context.MODE_PRIVATE)
        rp = app.getSharedPreferences("w2tv_resume", Context.MODE_PRIVATE)
    }

    private fun bool(key: String, def: Boolean): Boolean = sp?.getBoolean(key, def) ?: def
    private fun putBool(key: String, v: Boolean) {
        sp?.edit()?.putBoolean(key, v)?.apply()
    }

    var autoOpenLive: Boolean
        get() = bool("auto_open_live", Config.AUTO_OPEN_LIVE)
        set(v) = putBool("auto_open_live", v)

    var alertInApp: Boolean
        get() = bool("alert_in_app", Config.LIVE_ALERT_IN_APP)
        set(v) = putBool("alert_in_app", v)

    var alertSound: Boolean
        get() = bool("alert_sound", Config.LIVE_ALERT_SOUND)
        set(v) = putBool("alert_sound", v)

    var notifications: Boolean
        get() = bool("notifications", Config.LIVE_NOTIFICATIONS)
        set(v) = putBool("notifications", v)

    var introEnabled: Boolean
        get() = bool("intro_enabled", Config.INTRO_ENABLED)
        set(v) = putBool("intro_enabled", v)

    var introSound: Boolean
        get() = bool("intro_sound", Config.INTRO_SOUND)
        set(v) = putBool("intro_sound", v)

    var captions: Boolean
        get() = bool("captions", false)
        set(v) = putBool("captions", v)

    var resume: Boolean
        get() = bool("resume", true)
        set(v) = putBool("resume", v)

    /** Tamanho do pulo das setas no player (segundos): 10, 20 ou 30. */
    var seekStep: Int
        get() = sp?.getInt("seek_step", 10) ?: 10
        set(v) {
            sp?.edit()?.putInt("seek_step", v)?.apply()
        }

    /** Qualidade do vídeo: auto, hd1080, hd720, large (480p), medium (360p). */
    var quality: String
        get() = sp?.getString("quality", "auto") ?: "auto"
        set(v) {
            sp?.edit()?.putString("quality", v)?.apply()
        }

    /** Passa sozinho para o próximo vídeo da fila (Últimos Vídeos, Top 10). */
    var autoNext: Boolean
        get() = bool("auto_next", true)
        set(v) = putBool("auto_next", v)

    /** Mostra a dica das teclas do player só nas 3 primeiras vezes. */
    fun shouldShowPlayerHint(): Boolean {
        val n = sp?.getInt("player_hint", 0) ?: 3
        if (n >= 3) return false
        sp?.edit()?.putInt("player_hint", n + 1)?.apply()
        return true
    }

    /** "tts" = Reconhecimento e síntese de voz, "google" = app Google, "ask" = o Android pergunta. */
    var voiceApp: String
        get() = sp?.getString("voice_app", "tts") ?: "tts"
        set(v) {
            sp?.edit()?.putString("voice_app", v)?.apply()
        }

    var liveCheckMs: Long
        get() = sp?.getLong("live_check_ms", Config.LIVE_CHECK_MS) ?: Config.LIVE_CHECK_MS
        set(v) {
            sp?.edit()?.putLong("live_check_ms", v)?.apply()
        }

    // ---- continuar de onde parou (segundos salvos por vídeo)
    fun getResume(videoId: String): Int = rp?.getInt(videoId, 0) ?: 0

    fun saveResume(videoId: String, sec: Int) {
        rp?.edit()?.putInt(videoId, sec)?.apply()
    }

    fun clearResume(videoId: String) {
        rp?.edit()?.remove(videoId)?.apply()
    }
}
