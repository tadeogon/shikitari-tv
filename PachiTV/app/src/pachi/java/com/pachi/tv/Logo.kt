package com.pachi.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.view.View

/** El logo TF. Es un solo trazo, y así se dibuja: de punta a punta, sin levantar el lápiz. */
class Logo(contexto: Context, private val grosor: Float = 32f) : View(contexto) {

    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Tono.TEXTO
    }
    private val camino = Path()
    private val pedazo = Path()
    private val medidor = PathMeasure()

    /** Cuánto del trazo está dibujado, de 0 a 1. */
    var avance = 1f
        set(v) { field = v; invalidate() }

    var color: Int
        get() = pincel.color
        set(v) { pincel.color = v; invalidate() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val e = w / ANCHO
        camino.reset()
        camino.addPath(trazo(), Matrix().apply { setScale(e, e) })
        medidor.setPath(camino, false)
        pincel.strokeWidth = grosor * e
    }

    override fun onMeasure(w: Int, h: Int) {
        val aw = MeasureSpec.getSize(w)
        setMeasuredDimension(aw, (aw * ALTO / ANCHO).toInt())
    }

    override fun onDraw(c: Canvas) {
        if (avance <= 0f) return
        if (avance >= 1f) {
            c.drawPath(camino, pincel)
            return
        }
        pedazo.rewind()
        medidor.getSegment(0f, medidor.length * avance, pedazo, true)
        c.drawPath(pedazo, pincel)
    }

    override fun hasOverlappingRendering() = false

    companion object {
        const val ANCHO = 897f
        const val ALTO = 783f

        /** El trazo del logo, en su medida original (897 × 783). */
        fun trazo() = Path().apply {
            moveTo(238f, 396f); lineTo(238f, 131f); lineTo(85f, 131f); lineTo(24f, 26f); lineTo(873f, 26f)
            lineTo(448f, 759f); lineTo(448f, 547f); lineTo(569f, 340f); lineTo(448f, 340f); lineTo(448f, 236f)
            lineTo(630f, 236f); lineTo(690f, 131f); lineTo(343f, 131f); lineTo(343f, 578f)
        }
    }
}
