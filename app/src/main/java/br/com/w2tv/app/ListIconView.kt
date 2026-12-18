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
        if (checked) {
            c.drawLine(w * 0.12f, h * 0.55f, w * 0.40f, h * 0.82f, p)
            c.drawLine(w * 0.40f, h * 0.82f, w * 0.90f, h * 0.22f, p)
        } else {
            c.drawLine(w * 0.12f, h * 0.5f, w * 0.88f, h * 0.5f, p)
            c.drawLine(w * 0.5f, h * 0.12f, w * 0.5f, h * 0.88f, p)
        }
    }
}
