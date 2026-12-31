package com.pachi.tv

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.View
import kotlin.math.atan2

/**
 * La presentación, una sola vez por encendido de la tele: la luz dibuja el logo de un trazo, el logo se va a su rincón
 * y esa misma luz baja a marcar la primera app. Dura un segundo y cualquier botón la saltea.
 */
class Arranque(private val casa: MainActivity, private val alTerminar: () -> Unit) : View(casa), Animado {

    private val camino = Path()
    private val pedazo = Path()
    private val medidor = PathMeasure()
    private val luz = trazo()
    private val mancha = Mancha(165f)
    private val blanco = trazo().apply { color = Tono.TEXTO }
    private val punta = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pos = FloatArray(2)
    private var t = 0f
    private var salio = false

    private fun trazo() = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 34f
    }

    init {
        camino.addPath(Logo.trazo())
        medidor.setPath(camino, false)
        luz.shader = SweepGradient(Logo.ANCHO / 2, Logo.ALTO / 2, Fondo.actual.luz, null)
        punta.shader = RadialGradient(0f, 0f, 150f, intArrayOf(0xFFFFFFFF.toInt(), conAlfa(Fondo.actual.acento, 0.55f), 0), floatArrayOf(0f, 0.22f, 1f), Shader.TileMode.CLAMP)
        casa.inicio.presentar(0f)
        Motor.sumar(this)
    }

    /** Dónde está el logo, con [p] de 0 (grande, al medio) a 1 (en su rincón). */
    private fun lugar(p: Float): RectF {
        val fin = casa.inicio.lugarDelLogo()
        val w = mezclar(dp(150f), fin.width(), p)
        val h = w * Logo.ALTO / Logo.ANCHO
        val cx = mezclar(width / 2f, fin.centerX(), p)
        // Va por arriba: primero sube y después se corre.
        val cy = mezclar(height / 2f - dp(10f), fin.centerY(), 1 - (1 - p) * (1 - p))
        return RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
    }

    private fun suave(x: Float) = x * x * (3 - 2 * x)

    override fun paso(dt: Float): Boolean {
        t += dt.coerceAtMost(0.05f)
        val entra = tramo(t, VIAJE, FIN)
        casa.inicio.presentar(entra)
        if (!salio && t >= VIAJE + 0.06f) {
            // La luz deja el logo y baja a la primera app.
            salio = true
            casa.linea.nacer(lugar(suave(entra)))
            casa.inicio.marcar()
        }
        invalidate()
        if (t >= FIN) { terminar(); return false }
        return true
    }

    /** La termina de una (con cualquier botón). */
    fun terminar() {
        Motor.sacar(this)
        if (parent == null) return
        casa.inicio.presentar(1f)
        casa.inicio.marcar()
        alTerminar()
    }

    override fun onDraw(c: Canvas) {
        val v = suave(tramo(t, VIAJE, FIN))
        c.drawColor(conAlfa(Color.BLACK, 1 - tramo(t, VIAJE - 0.05f, VIAJE + 0.38f)))
        val r = lugar(v)
        val e = r.width() / Logo.ANCHO
        c.save()
        c.translate(r.left, r.top)
        c.scale(e, e)
        val a = suave(tramo(t, 0.05f, DIBUJO))
        val largo = medidor.length
        if (a < 1f) {
            pedazo.rewind()
            medidor.getSegment(0f, largo * a, pedazo, true)
            resplandor(c, largo * a, 1f)
            c.drawPath(pedazo, luz)
        } else {
            // Al irse a su rincón pierde los colores: ahí queda blanco y quieto.
            if (v < 1f) resplandor(c, largo, 1 - v)
            luz.alpha = (255 * (1 - v)).toInt()
            blanco.alpha = (230 * v).toInt()
            c.drawPath(camino, luz)
            c.drawPath(camino, blanco)
        }
        if (a > 0f && t < DIBUJO + 0.12f) {
            medidor.getPosTan(largo * a, pos, null)
            punta.alpha = (255 * (1 - tramo(t, DIBUJO, DIBUJO + 0.12f))).toInt()
            c.translate(pos[0], pos[1])
            c.drawCircle(0f, 0f, 150f, punta)
        }
        c.restore()
    }

    /** La luz alrededor de lo que ya se dibujó, con el color que tiene el trazo en cada lugar. */
    private fun resplandor(c: Canvas, hasta: Float, fuerza: Float) {
        val colores = Fondo.actual.luz
        var d = hasta
        while (d >= 0f) {
            medidor.getPosTan(d, pos, null)
            val giro = (atan2(pos[1] - Logo.ALTO / 2, pos[0] - Logo.ANCHO / 2) / 6.2832f + 1f) % 1f * (colores.size - 1)
            val i = giro.toInt().coerceAtMost(colores.size - 2)
            mancha.poner(c, pos[0], pos[1], mezclar(colores[i], colores[i + 1], giro - i), 0.13f * fuerza)
            d -= 60f
        }
    }

    private companion object {
        const val DIBUJO = 0.72f
        const val VIAJE = 0.8f
        const val FIN = 1.42f
    }
}
