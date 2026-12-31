package com.pachi.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.view.View
import java.nio.ByteBuffer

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

        /** Las esquinas del trazo, de punta a punta (x, y), en su medida original (897 × 783). */
        val PUNTOS = floatArrayOf(
            238f, 396f, 238f, 131f, 85f, 131f, 24f, 26f, 873f, 26f, 448f, 759f, 448f, 547f, 569f, 340f, 448f, 340f,
            448f, 236f, 630f, 236f, 690f, 131f, 343f, 131f, 343f, 578f,
        )

        fun trazo() = Path().apply {
            moveTo(PUNTOS[0], PUNTOS[1])
            for (i in 2 until PUNTOS.size step 2) lineTo(PUNTOS[i], PUNTOS[i + 1])
        }
    }
}

/**
 * Una mancha de luz ya difuminada. Varias seguidas sobre el trazo del logo hacen un resplandor suave, sin bordes, y para
 * la tele es barato: es siempre la misma imagen chiquita.
 */
class Mancha(private val radio: Float) {
    private val dibujo = Bitmap.createBitmap(LADO, LADO, Bitmap.Config.ALPHA_8).also { b ->
        val puntos = ByteArray(LADO * LADO)
        for (i in puntos.indices) {
            val x = (i % LADO + 0.5f) / LADO * 2 - 1
            val y = (i / LADO + 0.5f) / LADO * 2 - 1
            val f = (1 - (x * x + y * y)).coerceAtLeast(0f)
            puntos[i] = (f * f * f * 255).toInt().toByte()
        }
        b.copyPixelsFromBuffer(ByteBuffer.wrap(puntos))
    }
    private val lugar = RectF()
    private val pincel = Paint(Paint.FILTER_BITMAP_FLAG)

    fun poner(c: Canvas, x: Float, y: Float, color: Int, fuerza: Float) {
        pincel.color = conAlfa(color, fuerza)
        lugar.set(x - radio, y - radio, x + radio, y + radio)
        c.drawBitmap(dibujo, null, lugar, pincel)
    }

    private companion object { const val LADO = 64 }
}
