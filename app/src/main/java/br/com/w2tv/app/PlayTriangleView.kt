package br.com.w2tv.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Triângulo de play branco, arredondado, com sombra leve (estilo Globoplay). */
class PlayTriangleView(ctx: Context) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
        pathEffect = android.graphics.CornerPathEffect(8f)
        setShadowLayer(10f, 0f, 2f, Color.argb(140, 0, 0, 0))
    }
    private val path = Path()

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null) // necessário para a sombra
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = h * 0.12f
        path.reset()
        path.moveTo(w * 0.24f, pad)
        path.lineTo(w * 0.92f, h / 2f)
        path.lineTo(w * 0.24f, h - pad)
        path.close()
        canvas.drawPath(path, paint)
    }
}
