package br.com.w2tv.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View

/**
 * Número grande do Top 10 (estilo streaming): só o contorno quando parado,
 * e vai se enchendo de amarelo quando o vídeo do lado está selecionado.
 */
class RankNumberView(ctx: Context, private val label: String, private val yellow: Int) : View(ctx) {
    private var fill = 0f
    private var anim: ValueAnimator? = null

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.RIGHT
    }
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.RIGHT
        color = yellow
    }

    fun setActive(on: Boolean) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(fill, if (on) 1f else 0f).apply {
            duration = 220
            addUpdateListener {
                fill = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private var gradH = -1f

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val size = h * 1.12f
        stroke.textSize = size
        solid.textSize = size
        stroke.strokeWidth = h * 0.03f
        if (gradH != h) {
            // preenchimento em degradê: amarelo vivo em cima, dourado embaixo
            solid.shader = LinearGradient(0f, h * 0.15f, 0f, h,
                intArrayOf(Color.rgb(255, 222, 89), yellow, Color.rgb(196, 140, 16)), null, Shader.TileMode.CLAMP)
            gradH = h
        }
        // contorno: branco apagado parado → amarelo quando selecionado
        val r = (200 + (Color.red(yellow) - 200) * fill).toInt()
        val g = (200 + (Color.green(yellow) - 200) * fill).toInt()
        val b = (210 + (Color.blue(yellow) - 210) * fill).toInt()
        stroke.color = Color.argb((110 + 145 * fill).toInt(), r, g, b)
        val x = width.toFloat() - h * 0.02f
        val y = h * 0.985f
        if (fill > 0f) {
            solid.alpha = (255 * fill).toInt()
            canvas.drawText(label, x, y, solid)
        }
        canvas.drawText(label, x, y, stroke)
    }
}
