package com.pachi.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.format.DateFormat
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** La hora, con los números anchos y los dos puntos levantados al centro. Al cambiar el minuto, el número gira. */
class Hora(contexto: Context, tamano: Float, tipo: Letra.Tipo) : View(contexto) {

    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Letra.de(contexto, tipo)
        textSize = dp(tamano)
        color = Tono.TEXTO
        letterSpacing = if (tamano > 40) -0.03f else 0f
    }
    private var antes = ""
    private var ahora = ""
    private var xAntes = FloatArray(0)
    private var xAhora = FloatArray(0)
    private val giro = Vaiven(1f, 0.55f, 1f) { invalidate() }

    /** Alto de los números: la base del texto queda justo abajo de la vista. */
    val altoNumeros = pincel.textSize * ALTO_MAYUSCULA

    fun poner(hora: String, animar: Boolean = true) {
        if (hora == ahora) return
        antes = ahora
        xAntes = xAhora
        ahora = hora
        xAhora = lugares(hora)
        contentDescription = "Son las $hora"
        if (animar && antes.isNotEmpty() && isAttachedToWindow) {
            giro.poner(0f)
            giro.ir(1f)
        } else {
            giro.poner(1f)
        }
        requestLayout()
    }

    /** Dónde empieza cada número, y al final el ancho total. */
    private fun lugares(s: String): FloatArray {
        val x = FloatArray(s.length + 1)
        var a = 0f
        for (i in s.indices) {
            x[i] = a
            a += pincel.measureText(s, i, i + 1) + if (s[i] == ':' || s.getOrNull(i + 1) == ':') pincel.textSize * 0.02f else 0f
        }
        x[s.length] = a
        return x
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(((xAhora.lastOrNull() ?: 0f) + 2).toInt(), (altoNumeros + 2).toInt())
    }

    override fun onDraw(c: Canvas) {
        val q = giro.valor
        val base = altoNumeros
        val salto = pincel.textSize * 0.26f
        for (i in ahora.indices) {
            val y = base - if (ahora[i] == ':') pincel.textSize * 0.095f else 0f
            val igual = antes.length == ahora.length && antes[i] == ahora[i]
            if (igual || q >= 1f) {
                pincel.alpha = 255
                val x = if (q < 1f && xAntes.size == xAhora.size) mezclar(xAntes[i], xAhora[i], q) else xAhora[i]
                c.drawText(ahora, i, i + 1, x, y, pincel)
            } else {
                if (i < antes.length && antes.length == ahora.length) {
                    pincel.alpha = ((1 - q * 1.6f).coerceIn(0f, 1f) * 255).toInt()
                    c.drawText(antes, i, i + 1, xAntes[i], y - salto * q, pincel)
                }
                pincel.alpha = (tramo(q, 0.25f, 1f) * 255).toInt()
                c.drawText(ahora, i, i + 1, xAhora[i], y + salto * (1 - q), pincel)
            }
        }
        pincel.alpha = 255
    }

    override fun hasOverlappingRendering() = false

    companion object {
        /** Alto de las mayúsculas y los números de la letra Ancha, contra su tamaño. */
        const val ALTO_MAYUSCULA = 0.714f
        private val ES = Locale("es", "AR")

        fun ahora(c: Context): String =
            SimpleDateFormat(if (DateFormat.is24HourFormat(c)) "H:mm" else "h:mm", ES).format(Date())

        fun fecha(): String = SimpleDateFormat("EEEE d 'de' MMMM", ES).format(Date())
    }
}
