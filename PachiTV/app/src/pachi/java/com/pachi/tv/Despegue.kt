package com.pachi.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.View

/**
 * Al abrir una app, su ficha crece hasta ocupar la pantalla con el color de la marca: es lo que se ve mientras la app
 * carga, en vez de una pantalla negra. La app se pide en el mismo instante; esto no la demora.
 */
class Despegue(contexto: Context) : View(contexto) {

    private val desde = RectF()
    private val caja = RectF()
    private val lugar = RectF()
    private var radio = 0f
    private var cara: Cara? = null
    private val fondo = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val dibujo = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val espera = Handler(Looper.getMainLooper())
    private val crece = Vaiven(0f, 0.42f, 1f, 0.001f) { invalidate() }

    val volando get() = cara != null

    init { visibility = GONE }

    fun salir(c: Cara, donde: RectF, r: Float) {
        cara = c
        desde.set(donde)
        radio = r
        visibility = VISIBLE
        crece.poner(0f)
        crece.ir(1f)
        espera.removeCallbacksAndMessages(null)
        // Si la app no llegó a abrirse, la ficha vuelve a su lugar.
        espera.postDelayed({ aterrizar() }, 4500)
    }

    /** La app no abrió: se deshace. */
    fun aterrizar() {
        espera.removeCallbacksAndMessages(null)
        if (cara != null) crece.ir(0f) { soltar() }
    }

    fun soltar() {
        espera.removeCallbacksAndMessages(null)
        cara = null
        visibility = GONE
        crece.poner(0f)
    }

    override fun onDraw(c: Canvas) {
        val cara = cara ?: return
        val p = crece.valor.coerceIn(0f, 1f)
        caja.set(mezclar(desde.left, 0f, p), mezclar(desde.top, 0f, p), mezclar(desde.right, width.toFloat(), p), mezclar(desde.bottom, height.toFloat(), p))
        fondo.shader = LinearGradient(caja.left, caja.top, caja.left + caja.width() * 0.62f, caja.top + caja.height() * 1.15f, cara.luz, cara.sombra, Shader.TileMode.CLAMP)
        val r = radio * (1 - p)
        c.drawRoundRect(caja, r, r, fondo)
        val b = cara.dibujo ?: return
        val chico = if (cara.conNombre) enCuadro(b, desde.height() * 0.43f) else medida(b, desde.width(), desde.height())
        val grande = if (cara.conNombre) enCuadro(b, dp(112f)) else medida(b, dp(440f), dp(250f))
        val w = mezclar(chico.width(), grande.width(), p)
        val h = mezclar(chico.height(), grande.height(), p)
        // En la ficha el dibujo va un poco más arriba del medio, para dejarle lugar al nombre: sale desde ahí.
        val y = caja.centerY() - if (cara.conNombre) desde.height() * 0.105f * (1 - p) else 0f
        lugar.set(caja.centerX() - w / 2, y - h / 2, caja.centerX() + w / 2, y + h / 2)
        c.drawBitmap(b, null, lugar, dibujo)
    }

    private fun enCuadro(b: android.graphics.Bitmap, lado: Float) = Caras.enCuadro(b, lado).let { (w, h) -> RectF(0f, 0f, w, h) }

    private fun medida(b: android.graphics.Bitmap, w: Float, h: Float): RectF {
        val (lw, lh) = Caras.medida(b, w * 0.62f, h * 0.48f, w * h * 0.155f)
        return RectF(0f, 0f, lw, lh)
    }

    override fun hasOverlappingRendering() = false
}
