package br.com.w2tv.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View

/** Primeira tela do app: toca a animação de abertura e segue para a tela inicial. */
class SplashActivity : Activity() {
    private var intro: IntroView? = null
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideSystemUi()
        if (!Settings.introEnabled) {
            goMain()
            return
        }
        val view = IntroView(this) { goMain() }
        intro = view
        setContentView(view)
        view.start()
    }

    private fun goMain() {
        if (done) return
        done = true
        startActivity(Intent(this, MainActivity::class.java))
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    // Qualquer tecla do controle pula a animação.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val v = intro
        if (v != null) v.skip() else goMain()
        return true
    }

    // Se o usuário sair do app durante a animação, encerra sem abrir a tela inicial por baixo.
    override fun onStop() {
        super.onStop()
        if (!done) {
            done = true
            finish()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    private fun hideSystemUi() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
    }
}
