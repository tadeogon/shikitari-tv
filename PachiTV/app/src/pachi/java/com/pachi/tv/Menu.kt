package com.pachi.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.text.TextPaint
import android.view.KeyEvent
import android.view.View
import kotlin.math.roundToInt

/**
 * El menú: las secciones en letra grande, a la izquierda, sin caja. El Inicio se corre para hacerle lugar.
 * Elegir una sección baja hasta ella; no hay páginas distintas.
 */
class Menu(casa: MainActivity, secciones: List<Pair<String, String>>, actual: String, acciones: List<Opcion>) : Capa(casa) {

    /** Una palabra del menú; la línea la rodea a su medida. */
    private inner class Palabra(val texto: String, val grande: Boolean, val icono: Int, val hacer: () -> Unit) : Pieza(casa) {
        override val clave = texto
        private val letra = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Letra.de(casa, if (grande) Letra.Tipo.TITULO else Letra.Tipo.MEDIO)
            textSize = dp(if (grande) 23f else 15.5f)
        }
        private val dibujo = if (icono != 0) casa.getDrawable(icono)!!.mutate() else null
        private val desde = dp(14f) + if (dibujo != null) dp(31f) else 0f
        val ancho = (desde + letra.measureText(texto) + dp(16f)).roundToInt()
        override val radio get() = height / 2f

        init { contentDescription = texto }

        override fun onDraw(c: Canvas) {
            val f = mezclar(0.66f, 1f, prendida)
            dibujo?.let {
                val l = dp(20)
                it.setTint(conAlfa(Tono.TEXTO, f))
                val y = (height - l) / 2
                it.setBounds(dp(14), y, dp(14) + l, y + l)
                it.draw(c)
            }
            letra.color = conAlfa(Tono.TEXTO, f)
            c.drawText(texto, desde, height / 2f + letra.textSize * 0.357f, letra)
        }
    }

    private val columna = Columna(casa)
    private val sombra = object : View(casa) {
        private val p = Paint(Paint.DITHER_FLAG)
        override fun hasOverlappingRendering() = false
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            p.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, intArrayOf(0xF2000000.toInt(), 0xE0000000.toInt(), 0x00000000), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        }
        override fun onDraw(c: Canvas) = c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
    }
    private val inicial: Int

    init {
        addView(sombra)
        addView(columna)
        val palabras = secciones.map { (clave, titulo) -> Palabra(titulo, true, 0) { casa.sacar(this); if (clave.isEmpty()) casa.inicio.volverArriba() else casa.inicio.irA(clave) } }
        for (p in palabras) columna.sumar(p, dp(44), ancho = p.ancho)
        columna.hueco(dp(22))
        for (o in acciones) {
            val p = Palabra(o.texto, false, o.icono) { if (!o.sigue) casa.sacar(this); o.hacer() }
            columna.sumar(p, dp(40), ancho = p.ancho)
        }
        inicial = secciones.indexOfFirst { it.first == actual }.coerceAtLeast(0)
        columna.elegir(inicial, yaMismo = true)
    }

        override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
        sombra.layout(0, 0, dp(620), b)
        val alto = columna.altoTotal.coerceAtMost(b - dp(64))
        columna.measure(MeasureSpec.makeMeasureSpec(dp(340), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(alto, MeasureSpec.EXACTLY))
        val y = (b - alto) / 2
        columna.layout(dp(Medida.MARGEN) - dp(14), y, dp(Medida.MARGEN) - dp(14) + dp(340), y + alto)
    }

    override fun mover(p: Float) {
        val a = p.coerceIn(0f, 1f)
        sombra.alpha = a
        columna.alpha = a
        columna.translationX = (1 - p) * -dp(40f)
        casa.inicio.correrse(p)
    }

    override fun tecla(codigo: Int): Boolean {
        when (codigo) {
            KeyEvent.KEYCODE_DPAD_UP -> if (columna.mover(-1)) marcar() else casa.linea.topar(0f, -dp(200f))
            KeyEvent.KEYCODE_DPAD_DOWN -> if (columna.mover(1)) marcar() else casa.linea.topar(0f, dp(200f))
            KeyEvent.KEYCODE_DPAD_RIGHT -> casa.sacar(this)
            KeyEvent.KEYCODE_DPAD_LEFT -> casa.linea.topar(-dp(200f), 0f)
            else -> return false
        }
        return true
    }

    override fun ok() { (columna.pieza() as? Palabra)?.hacer?.invoke() }

    override fun marcar(saltar: Boolean) {
        val r = columna.lugarFinal() ?: return
        r.offset(columna.left.toFloat(), columna.top.toFloat())
        casa.linea.ir(r.left, r.top, r.right, r.bottom, r.height() / 2, aire = 0f, saltar = saltar)
    }
}
