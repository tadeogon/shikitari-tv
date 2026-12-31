package com.pachi.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Algo que se puede elegir con el control. No dibuja su propio borde: de marcar lo elegido se ocupa la [Linea],
 * que es una sola para toda la pantalla. Acá solo se prende y se apaga por dentro.
 */
abstract class Pieza(contexto: Context) : View(contexto) {
    abstract val clave: String
    open val radio: Float = dp(Medida.RADIO.toFloat())

    /** 0 = en reposo, 1 = elegida. */
    protected var prendida = 0f
        private set
    private val luz = Vaiven(0f, 0.24f, 1f) { prendida = it.coerceIn(0f, 1f); invalidate() }

    init {
        isFocusable = true
        if (Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
    }

    open fun elegir(si: Boolean) {
        luz.ir(if (si) 1f else 0f)
        // El foco de Android acompaña, para que el lector de pantalla de la tele diga dónde estás.
        if (si && !isFocused) requestFocus()
    }

    /** Vuelve al reposo sin animar (al reusarla en otro lado). */
    fun apagarYa() = luz.poner(0f)

    override fun hasOverlappingRendering() = false
}

/**
 * Una app. Todas las fichas son del mismo material oscuro y solo cambia el logo; el color de cada marca aparece
 * recién cuando la elegís.
 */
class Ficha(contexto: Context, val app: App, override val clave: String) : Pieza(contexto) {

    private var cara: Cara? = null
    private val base = Paint(Paint.ANTI_ALIAS_FLAG)
    private val marca = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val pintura = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val letra = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Letra.de(contexto, Letra.Tipo.MEDIO)
        textSize = dp(12.5f)
        textAlign = Paint.Align.CENTER
    }
    private val caja = RectF()
    private val lugar = RectF()
    /** La letra a tamaño normal, para medir si el nombre entra. */
    private val medida = TextPaint(letra)
    private var nombre: CharSequence = app.nombre
    private var renglon = 0f
    private var asoma = 1f
    private val aparecer = Vaiven(1f, 0.3f, 1f) { asoma = it; invalidate() }

    init {
        contentDescription = app.nombre
        val ya = Caras.lista(app.pkg)
        if (ya != null) {
            cara = ya
        } else {
            asoma = 0f
            aparecer.poner(0f)
            Caras.pedir(contexto, app) {
                cara = it
                medir()
                aparecer.ir(1f)
            }
        }
    }

    val colores: Cara? get() = cara

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = medir()

    private fun medir() {
        if (width == 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        caja.set(0f, 0f, w, h)
        val c = cara ?: return
        marca.shader = LinearGradient(0f, 0f, w * 0.62f, h * 1.15f, c.luz, c.sombra, Shader.TileMode.CLAMP)
        val b = c.dibujo
        if (c.conNombre) {
            // Un nombre largo se achica un poco antes de cortarse.
            val entra = (w - dp(14f)) / max(1f, medida.measureText(app.nombre))
            letra.textSize = medida.textSize * entra.coerceIn(0.84f, 1f)
            val lado = h * 0.43f
            val arriba = (h - (lado + dp(6f) + medida.textSize)) / 2 + dp(1f)
            val (aw, ah) = b?.let { Caras.enCuadro(it, lado) } ?: (0f to 0f)
            lugar.set((w - aw) / 2, arriba + (lado - ah) / 2, (w + aw) / 2, arriba + (lado + ah) / 2)
            renglon = if (b == null) (h + letra.textSize * 0.7f) / 2 else arriba + lado + dp(6f) + medida.textSize * 0.82f
            nombre = TextUtils.ellipsize(app.nombre, letra, w - dp(12f), TextUtils.TruncateAt.END)
        } else if (b != null) {
            val (lw, lh) = Caras.medida(b, w * 0.62f, h * 0.48f, w * h * 0.155f)
            val x = ((w - lw) / 2).roundToInt().toFloat()
            val y = ((h - lh) / 2).roundToInt().toFloat()
            lugar.set(x, y, x + lw, y + lh)
        }
        invalidate()
    }

    /** Dónde está el logo adentro de la ficha (para que el despegue salga de ahí). */
    fun lugarDelLogo() = RectF(lugar)

    override fun onDraw(c: Canvas) {
        val r = radio
        if (prendida < 1f) {
            base.color = Fondo.actual.ficha
            c.drawRoundRect(caja, r, r, base)
        }
        val cara = cara ?: return
        if (prendida > 0f) {
            marca.alpha = (prendida * 255).toInt()
            c.drawRoundRect(caja, r, r, marca)
        }
        val fuerza = mezclar(0.9f, 1f, prendida) * asoma
        cara.dibujo?.let {
            pintura.alpha = (fuerza * 255).toInt()
            c.drawBitmap(it, null, lugar, pintura)
        }
        if (cara.conNombre) {
            letra.color = conAlfa(Tono.TEXTO, mezclar(0.78f, 1f, prendida) * asoma)
            c.drawText(nombre, 0, nombre.length, width / 2f, renglon, letra)
        }
    }
}
