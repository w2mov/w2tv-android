package br.com.w2tv.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

/** Ícone do botão Minha Lista: "+" (adicionar) ou "✓" (já está na lista). */
class ListIconView(ctx: Context) : View(ctx) {
    var checked: Boolean = false
        set(v) {
            field = v
            invalidate()
        }
    /** 0..1: quanto do ✓ (ou do +) já foi desenhado — usado na animação de sucesso. */
    var draw: Float = 1f
        set(v) {
            field = v
            invalidate()
        }
    var color: Int = Color.WHITE
        set(v) {
            field = v
            invalidate()
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        p.color = color
        p.strokeWidth = Math.max(3f, w * 0.09f)
        val d = draw.coerceIn(0f, 1f)
        if (checked) {
            // ✓ desenhado em duas pernas (a curta primeiro, depois a longa)
            val a = (d / 0.35f).coerceIn(0f, 1f)
            val b = ((d - 0.35f) / 0.65f).coerceIn(0f, 1f)
            if (a > 0f) c.drawLine(w * 0.12f, h * 0.55f, w * (0.12f + 0.28f * a), h * (0.55f + 0.27f * a), p)
            if (b > 0f) c.drawLine(w * 0.40f, h * 0.82f, w * (0.40f + 0.50f * b), h * (0.82f - 0.60f * b), p)
        } else {
            val e = 0.38f * d
            c.drawLine(w * (0.5f - e), h * 0.5f, w * (0.5f + e), h * 0.5f, p)
            c.drawLine(w * 0.5f, h * (0.5f - e), w * 0.5f, h * (0.5f + e), p)
        }
    }
}
