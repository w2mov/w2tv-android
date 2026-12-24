package br.com.w2tv.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaPlayer
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * Animação de abertura desenhada em Canvas (sem vídeo, sem dependências):
 * bolinhas amarelas, logo que "salta", gotas, onda amarela que invade a tela e
 * um círculo escuro que abre revelando o logo. Termina em logo centralizado no fundo escuro.
 */
class IntroView(context: Context, private val onFinished: () -> Unit) : View(context) {
    companion object {
        const val DURATION = 3.9f
        private const val PARTICLES = 30
        private const val DRIPS = 10
    }

    private val yellow = Color.rgb(255, 201, 40)
    private val bgColor = Color.rgb(8, 11, 18)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val logo: Bitmap = BitmapFactory.decodeResource(resources, R.drawable.intro_logo)

    private var t = 0f
    private var player: MediaPlayer? = null
    private var finished = false

    private val animator = ValueAnimator.ofFloat(0f, DURATION).apply {
        duration = (DURATION * 1000).toLong()
        interpolator = LinearInterpolator()
        addUpdateListener {
            t = it.animatedValue as Float
            invalidate()
        }
        addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                finish()
            }
        })
    }

    fun start() {
        if (Settings.introSound) {
            try {
                player = MediaPlayer.create(context, R.raw.intro_sound)?.apply { start() }
            } catch (e: Exception) {
                player = null // sem som, a animação segue normalmente
            }
        }
        animator.start()
    }

    private fun stopSound() {
        try {
            player?.stop()
        } catch (e: Exception) {
        }
        player?.release()
        player = null
    }

    override fun onDetachedFromWindow() {
        stopSound()
        super.onDetachedFromWindow()
    }

    /** Pula para o fim (tecla pressionada). */
    fun skip() {
        finish()
    }

    private fun finish() {
        if (finished) return
        finished = true
        stopSound()
        animator.cancel()
        onFinished()
    }

    // ---------- utilidades
    private fun clamp01(x: Float): Float = if (x < 0f) 0f else if (x > 1f) 1f else x
    private fun lerp(a: Float, b: Float, k: Float): Float = a + (b - a) * k
    private fun easeOutCubic(x: Float): Float = 1f - (1f - x) * (1f - x) * (1f - x)
    private fun easeInCubic(x: Float): Float = x * x * x
    private fun easeInOutCubic(x: Float): Float {
        return if (x < 0.5f) 4f * x * x * x else {
            val m = -2f * x + 2f
            1f - m * m * m / 2f
        }
    }
    private fun easeOutBack(x: Float): Float {
        val c1 = 1.70158f
        val c3 = c1 + 1f
        val m = x - 1f
        return 1f + c3 * m * m * m + c1 * m * m
    }

    // números "aleatórios" determinísticos: a animação é sempre igual
    private fun rnd(i: Int, k: Int): Float {
        val x = Math.sin((i + 1) * 12.9898 + k * 78.233) * 43758.5453
        return (x - Math.floor(x)).toFloat()
    }

    private fun drawLogo(canvas: Canvas, cx: Float, cy: Float, h: Float, scale: Float, alpha: Float) {
        if (scale <= 0.001f || alpha <= 0f) return
        val lw = 0.52f * Math.min(h, width * 9f / 16f) * scale // em pé: cabe na largura
        val lh = lw * logo.height / logo.width
        logoPaint.alpha = (255f * clamp01(alpha)).toInt()
        rect.set(cx - lw / 2f, cy - lh / 2f, cx + lw / 2f, cy + lh / 2f)
        canvas.drawBitmap(logo, null, rect, logoPaint)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        canvas.drawColor(bgColor)
        paint.style = Paint.Style.FILL
        paint.color = yellow

        // --- bolinhas
        if (t <= 2.4f) {
            for (i in 0 until PARTICLES) {
                val ts = 0.20f + 0.70f * rnd(i, 0)
                if (t < ts) continue
                val ang = (2.0 * Math.PI * rnd(i, 1)).toFloat()
                val dist = (0.10f + 0.55f * rnd(i, 2)) * h
                val r0 = (0.004f + 0.013f * rnd(i, 3)) * h
                val grow = easeOutBack(clamp01((t - ts) / 0.25f))
                val mv = easeOutCubic(clamp01((t - ts) / 1.2f))
                val x = cx + Math.cos(ang.toDouble()).toFloat() * dist * 1.7f * mv
                val y = cy + Math.sin(ang.toDouble()).toFloat() * dist * mv +
                        Math.sin((t * 1.6f + i).toDouble()).toFloat() * 0.006f * h
                val die = 1f - clamp01((t - 2.0f) / 0.3f)
                val r = r0 * grow * die
                if (r > 0.3f) canvas.drawCircle(x, y, r, paint)
            }
        }

        // --- logo que "salta"
        val u = clamp01((t - 0.55f) / 0.5f)
        drawLogo(canvas, cx, cy, h, easeOutBack(u), clamp01(u * 3f))

        // --- gotas amarelas caindo
        paint.color = yellow
        for (i in 0 until DRIPS) {
            val x = w * (0.06f + 0.88f * rnd(i, 5))
            val wd = (0.006f + 0.012f * rnd(i, 6)) * h
            val ln = (0.10f + 0.25f * rnd(i, 7)) * h
            val ts = 1.35f + 0.45f * rnd(i, 8)
            val dur = 0.55f + 0.25f * rnd(i, 9)
            val p = (t - ts) / dur
            if (p <= 0f || p >= 1f) continue
            val head = -ln * 0.2f + easeInCubic(p) * (h + ln * 1.2f)
            rect.set(x - wd / 2f, head - ln, x + wd / 2f, head)
            canvas.drawRoundRect(rect, wd / 2f, wd / 2f, paint)
        }

        // --- coluna que sobe e vira onda amarela
        if (t >= 1.75f) {
            if (t >= 2.58f) {
                canvas.drawColor(yellow)
            } else {
                val rise = easeOutCubic(clamp01((t - 1.75f) / 0.35f))
                val b = lerp(0.10f * h, 0.95f * h, rise)
                val widen = easeInOutCubic(clamp01((t - 2.10f) / 0.45f))
                val a = lerp(0.045f * h + 0.015f * h * rise, 0.75f * w, widen)
                rect.set(cx - a, cy - b, cx + a, cy + b)
                canvas.drawOval(rect, paint)
            }
        }

        // --- círculo escuro que abre
        if (t > 2.50f) {
            val p = easeInOutCubic(clamp01((t - 2.50f) / 0.85f))
            val maxR = Math.hypot(w.toDouble(), h.toDouble()).toFloat() / 2f * 1.03f
            val r = lerp(0.015f * h, maxR, p)
            paint.color = bgColor
            canvas.drawCircle(cx, cy, r, paint)
        }

        // --- logo final
        val u2 = clamp01((t - 2.95f) / 0.4f)
        if (u2 > 0f) {
            drawLogo(canvas, cx, cy, h, 0.8f + 0.2f * easeOutBack(u2), easeOutCubic(u2))
        }
    }
}
