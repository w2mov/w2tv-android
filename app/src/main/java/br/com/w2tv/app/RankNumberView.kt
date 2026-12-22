package br.com.w2tv.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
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

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val size = h * 1.05f
        stroke.textSize = size
        solid.textSize = size
        stroke.strokeWidth = h * 0.025f
        // contorno: cinza-dourado apagado → amarelo quando selecionado
        val a = (150 + 105 * fill).toInt()
        stroke.color = Color.argb(a, Color.red(yellow), Color.green(yellow), Color.blue(yellow))
        val x = width.toFloat()
        val y = h * 0.95f
        if (fill > 0f) {
            solid.alpha = (255 * fill).toInt()
            canvas.drawText(label, x, y, solid)
        }
        canvas.drawText(label, x, y, stroke)
    }
}
