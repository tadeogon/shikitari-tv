package com.pachi.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Una opción de una lista: ícono, texto y, si hace falta, un dato a la derecha. */
class Opcion(
    val texto: String,
    val icono: Int = 0,
    val detalle: String? = null,
    /** Borra o apaga algo: va en rojo. */
    val peligro: Boolean = false,
    /** Lleva el tilde de «es la que está puesta». */
    val marcada: Boolean = false,
    /** Abre otra lista en el mismo lugar, sin cerrar el panel. */
    val sigue: Boolean = false,
    /** Hace lo suyo sin cerrar el panel. */
    val queda: Boolean = false,
    val hacer: () -> Unit,
)

/** El renglón de una [Opcion]. */
class PiezaOpcion(contexto: Context, val opcion: Opcion) : Pieza(contexto) {
    override val clave = opcion.texto
    override val radio = dp(11f)

    private val fondo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letra = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(contexto, Letra.Tipo.MEDIO); textSize = dp(15.5f) }
    private val chica = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(contexto, Letra.Tipo.TEXTO); textSize = dp(13.5f); textAlign = Paint.Align.RIGHT }
    private val dibujo: Drawable? = if (opcion.icono != 0) contexto.getDrawable(opcion.icono)!!.mutate() else null
    private val punta: Drawable? = when {
        opcion.marcada -> contexto.getDrawable(R.drawable.i_check)!!.mutate()
        opcion.sigue -> contexto.getDrawable(R.drawable.i_adelante)!!.mutate()
        else -> null
    }
    private val caja = RectF()

    init { contentDescription = listOfNotNull(opcion.texto, opcion.detalle, "elegida".takeIf { opcion.marcada }).joinToString(", ") }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (prendida > 0f) {
            fondo.color = conAlfa(Tono.TEXTO, 0.1f * prendida)
            caja.set(0f, 0f, w, h)
            c.drawRoundRect(caja, radio, radio, fondo)
        }
        val tono = if (opcion.peligro) Tono.PELIGRO else Tono.TEXTO
        val fuerza = mezclar(0.82f, 1f, prendida)
        var x = dp(14f)
        dibujo?.let {
            val l = dp(20)
            it.setTint(conAlfa(tono, fuerza))
            it.setBounds(x.roundToInt(), ((h - l) / 2).roundToInt(), x.roundToInt() + l, ((h - l) / 2).roundToInt() + l)
            it.draw(c)
            x += l + dp(13f)
        }
        var der = w - dp(14f)
        punta?.let {
            val l = dp(16)
            it.setTint(conAlfa(tono, if (opcion.marcada) 1f else 0.5f))
            it.setBounds((der - l).roundToInt(), ((h - l) / 2).roundToInt(), der.roundToInt(), ((h - l) / 2).roundToInt() + l)
            it.draw(c)
            der -= l + dp(8f)
        }
        val base = h / 2 + letra.textSize * 0.357f
        opcion.detalle?.let {
            chica.color = conAlfa(Tono.TEXTO, 0.58f)
            c.drawText(it, der, base, chica)
            der -= chica.measureText(it) + dp(10f)
        }
        letra.color = conAlfa(tono, fuerza)
        val t = TextUtils.ellipsize(opcion.texto, letra, max(1f, der - x), TextUtils.TruncateAt.END)
        c.drawText(t, 0, t.length, x, base, letra)
    }
}

/**
 * Cosas una abajo de la otra; con las flechas se va de una elegible a la siguiente. Si no entran, se desplaza sola.
 * Un renglón puede tener varias, una al lado de la otra. La usan todos los menús y los Ajustes.
 */
class Columna(contexto: Context) : ViewGroup(contexto), Animado {

    /** [ancho] 0 = todo el ancho; [de] = entre cuántas se reparte el renglón. */
    private class Lugar(val vista: View, val alto: Int, val arriba: Int, val ancho: Int, val renglon: Int, val puesto: Int, val de: Int, val hueco: Int, val margen: Int)

    private val lugares = ArrayList<Lugar>()
    private var y = 0
    private var renglones = 0
    val piezas: List<Pieza> get() = lugares.mapNotNull { it.vista as? Pieza }
    var elegida = -1
        private set
    private val baja = Resorte(0f, 0.32f, 1f)
    /** Avisa cuál quedó elegida. */
    var alElegir: ((Pieza) -> Unit)? = null
    /** Aire arriba y abajo en el que las cosas que salen se van apagando. */
    var aire = 0

    init {
        clipChildren = false
        clipToPadding = false
    }

    override fun hasOverlappingRendering() = false

    fun sumar(v: View, alto: Int, antes: Int = 0, ancho: Int = 0) {
        y += antes
        lugares.add(Lugar(v, alto, y, ancho, renglones++, 0, 1, 0, 0))
        y += alto
        addView(v)
    }

    /** Varias en el mismo renglón, del mismo ancho; [margen] a cada costado. */
    fun sumarJuntas(vs: List<View>, alto: Int, hueco: Int, margen: Int = 0, antes: Int = 0) {
        y += antes
        vs.forEachIndexed { i, v -> lugares.add(Lugar(v, alto, y, 0, renglones, i, vs.size, hueco, margen)); addView(v) }
        renglones++
        y += alto
    }

    fun hueco(alto: Int) { y += alto }

    fun vaciar() {
        lugares.clear()
        removeAllViews()
        y = 0
        renglones = 0
        elegida = -1
        baja.poner(0f)
    }

    val altoTotal get() = y

    fun elegir(i: Int, yaMismo: Boolean = false) {
        val l = piezas
        if (i !in l.indices) {
            l.getOrNull(elegida)?.elegir(false)
            elegida = -1
            return
        }
        if (i != elegida) {
            l.getOrNull(elegida)?.elegir(false)
            elegida = i
            l[i].elegir(true)
            alElegir?.invoke(l[i])
        }
        apuntar(yaMismo)
    }

    private fun lugarElegido(): Lugar? = pieza()?.let { p -> lugares.first { it.vista === p } }

    private fun apuntar(yaMismo: Boolean) {
        val l = lugarElegido() ?: return
        val sobra = max(0, y - altoVisible())
        val centro = l.arriba + l.alto / 2f - altoVisible() / 2f
        baja.meta = centro.coerceIn(0f, sobra.toFloat())
        if (yaMismo) baja.poner(baja.meta)
        Motor.sumar(this)
    }

    private fun altoVisible() = if (height > 0) height else y

    /** Sube o baja un renglón. false = no había más para ese lado. */
    fun mover(paso: Int): Boolean {
        val yo = lugarElegido() ?: return false
        val centro = (yo.puesto + 0.5f) / yo.de
        var r = yo.renglon + paso
        while (r in 0 until renglones) {
            val otros = lugares.filter { it.renglon == r && it.vista is Pieza }
            if (otros.isNotEmpty()) {
                val otro = otros.minByOrNull { kotlin.math.abs((it.puesto + 0.5f) / it.de - centro) }!!
                elegir(piezas.indexOf(otro.vista))
                return true
            }
            r += paso
        }
        return false
    }

    /** Va a la de al lado, en el mismo renglón. */
    fun costado(paso: Int): Boolean {
        val yo = lugarElegido() ?: return false
        val otro = lugares.find { it.renglon == yo.renglon && it.puesto == yo.puesto + paso && it.vista is Pieza } ?: return false
        elegir(piezas.indexOf(otro.vista))
        return true
    }

    fun pieza(): Pieza? = piezas.getOrNull(elegida)

    private fun anchoDe(l: Lugar, total: Int) = if (l.ancho > 0) l.ancho else (total - l.margen * 2 - l.hueco * (l.de - 1)) / l.de
    private fun izquierdaDe(l: Lugar, total: Int) = l.margen + l.puesto * (anchoDe(l, total) + l.hueco)

    /** Dónde queda la elegida, contando desde el borde de esta columna. */
    fun lugarFinal(): RectF? {
        val l = lugarElegido() ?: return null
        val x = izquierdaDe(l, width)
        return RectF(x.toFloat(), l.arriba - baja.meta, (x + anchoDe(l, width)).toFloat(), l.arriba + l.alto - baja.meta)
    }

    override fun paso(dt: Float): Boolean {
        val sigue = baja.avanzar(dt)
        correr()
        return sigue
    }

    private fun correr() {
        for (l in lugares) {
            l.vista.translationY = -baja.valor
            if (aire > 0) {
                val arriba = l.arriba - baja.valor
                val abajo = height - (arriba + l.alto)
                l.vista.alpha = min(tramo(arriba, -aire.toFloat(), 0f), tramo(abajo, -aire.toFloat(), 0f))
            }
        }
    }

    override fun onMeasure(w: Int, h: Int) {
        val aw = MeasureSpec.getSize(w)
        for (l in lugares) l.vista.measure(MeasureSpec.makeMeasureSpec(anchoDe(l, aw), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(l.alto, MeasureSpec.EXACTLY))
        val tope = if (MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED) y else min(y, MeasureSpec.getSize(h))
        setMeasuredDimension(aw, if (MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) MeasureSpec.getSize(h) else tope)
    }

    override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (x in lugares) {
            val izq = izquierdaDe(x, r - l)
            x.vista.layout(izq, x.arriba, izq + anchoDe(x, r - l), x.arriba + x.alto)
        }
        if (elegida >= 0) apuntar(yaMismo = baja.llego)
        correr()
    }
}
