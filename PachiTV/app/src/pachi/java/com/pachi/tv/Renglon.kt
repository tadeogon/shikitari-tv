package com.pachi.tv

import android.content.Context
import android.graphics.RectF
import android.view.ViewGroup
import android.widget.TextView
import kotlin.math.abs

/**
 * Una fila de fichas. Al elegir una, crece y las vecinas le hacen lugar: las filas que entran justas en la pantalla
 * achican apenas sus huecos y mantienen los dos márgenes; la de favoritas, que puede ser más larga, se corre.
 *
 * Las fichas se mueven sin volver a medirse ni a dibujarse: solo cambia dónde las apoya la placa de video.
 */
class Renglon(
    contexto: Context,
    val seccion: String,
    val titulo: String?,
    private val ancho: Int,
    val alto: Int,
    val crece: Float,
    /** true = una sola fila que se corre de costado; false = [COLUMNAS] por fila, sin correrse. */
    private val corre: Boolean = false,
) : ViewGroup(contexto), Animado {

    val piezas = ArrayList<Pieza>()
    var elegida = -1
        private set

    /** Donde empiezan las fichas en el lienzo del Inicio. */
    var arriba = 0f

    /** Qué renglón es dentro de su sección (0 = el del título). */
    var numero = 0

    private val margen = dp(Medida.MARGEN)
    private val hueco = dp(Medida.HUECO)
    private val equis = ArrayList<Resorte>()
    private val tamanos = ArrayList<Resorte>()
    private var corrida = 0f
    private val cartel: TextView? = titulo?.let {
        contexto.texto(it, 14f, Letra.Tipo.MEDIO, Tono.TENUE).also { t -> addView(t) }
    }

    /** Espacio de arriba para el título. */
    val altoTitulo = if (titulo == null) 0 else dp(30)

    init {
        clipChildren = false
        clipToPadding = false
        isFocusable = false
    }

    override fun hasOverlappingRendering() = false

    /** El título se apaga antes de llegar a la hora, aunque las fichas todavía se vean. */
    fun atenuarTitulo(a: Float) { cartel?.alpha = a }

    private var despejada = 0f

    /**
     * Se abre el menú de la izquierda ([menu] de 0 a 1) y la fila se corrió [cuanto]: lo que queda abajo de sus palabras se
     * apaga, sin pintar una sombra encima.
     */
    fun despejar(menu: Float, cuanto: Float) {
        if (menu == despejada) return
        despejada = menu
        for (i in piezas.indices) piezas[i].alpha = mezclar(1f, tramo(equis[i].meta + cuanto, dp(230f), dp(540f)), menu)
    }

    /** Pone las fichas. Las que ya estaban viajan a su lugar nuevo; las que se fueron desaparecen. */
    fun poner(nuevas: List<Pieza>, animar: Boolean) {
        val antes = piezas.toList()
        val x0 = HashMap<Pieza, Resorte>()
        val s0 = HashMap<Pieza, Resorte>()
        antes.forEachIndexed { i, p -> x0[p] = equis[i]; s0[p] = tamanos[i] }
        antes.filter { it !in nuevas }.forEach { removeView(it) }
        piezas.clear(); equis.clear(); tamanos.clear()
        for (p in nuevas) {
            if (p.parent !== this) {
                (p.parent as? ViewGroup)?.removeView(p)
                p.apagarYa()
                addView(p, 0)
            }
            piezas.add(p)
            equis.add(x0[p] ?: Resorte(NUEVA, RESPUESTA, FRENO))
            tamanos.add(s0[p] ?: Resorte(1f, RESPUESTA, FRENO, 0.0008f))
        }
        if (elegida >= piezas.size) elegida = piezas.size - 1
        apuntar()
        for (i in piezas.indices) if (!animar || equis[i].valor == NUEVA) {
            equis[i].poner(equis[i].meta)
            tamanos[i].poner(tamanos[i].meta)
        }
        aplicar()
        if (animar) Motor.sumar(this)
    }

    fun elegir(i: Int) {
        if (i == elegida) return
        piezas.getOrNull(elegida)?.elegir(false)
        elegida = i
        piezas.getOrNull(i)?.elegir(true)
        apuntar()
        Motor.sumar(this)
    }

    /** Calcula adónde va cada ficha. */
    private fun apuntar() {
        val s = if (elegida >= 0) crece else 1f
        val extra = ancho * (s - 1)
        if (corre) {
            val paso = (ancho + hueco).toFloat()
            if (elegida >= 0) {
                val izq = margen + elegida * paso
                val der = izq + ancho + extra
                val tope = resources.displayMetrics.widthPixels - margen
                if (der - corrida > tope) corrida = der - tope
                if (izq - corrida < margen) corrida = izq - margen
                // La penúltima deja ver que atrás todavía hay otra.
                if (elegida in 1 until piezas.lastIndex && der - corrida > tope - hueco) corrida = der - tope + hueco
            }
            for (j in piezas.indices) equis[j].meta = margen + j * paso + (if (elegida in 0 until j) extra else 0f) - corrida
        } else {
            val h = hueco - extra / (COLUMNAS - 1)
            for (j in piezas.indices) equis[j].meta = margen + j * (ancho + h) + (if (elegida in 0 until j) extra else 0f)
        }
        for (j in piezas.indices) tamanos[j].meta = if (j == elegida) s else 1f
    }

    override fun paso(dt: Float): Boolean {
        var sigue = false
        for (i in piezas.indices) {
            if (equis[i].avanzar(dt)) sigue = true
            if (tamanos[i].avanzar(dt)) sigue = true
        }
        aplicar()
        return sigue
    }

    private fun aplicar() {
        for (i in piezas.indices) {
            val p = piezas[i]
            p.translationX = equis[i].valor
            p.scaleX = tamanos[i].valor
            p.scaleY = tamanos[i].valor
        }
    }

    /** Dónde va a quedar la ficha [i] cuando termine de moverse, contando desde el borde de esta fila. */
    fun lugarFinal(i: Int): RectF {
        val s = tamanos[i].meta
        val x = equis[i].meta
        val cy = altoTitulo + alto / 2f
        return RectF(x, cy - alto * s / 2, x + ancho * s, cy + alto * s / 2)
    }

    fun radioFinal(i: Int) = piezas[i].radio * tamanos[i].meta

    fun centro(i: Int) = lugarFinal(i).centerX()

    /** La ficha que queda más cerca de esa altura de la pantalla (para subir y bajar sin saltar de columna). */
    fun masCerca(x: Float): Int = piezas.indices.minByOrNull { j ->
        abs(margen + j * (ancho + hueco) + ancho / 2f - (if (corre) corrida else 0f) - x)
    } ?: -1

    /** Golpecito contra el borde. */
    fun topar(v: Float) {
        equis.getOrNull(elegida)?.let { it.velocidad += v; Motor.sumar(this) }
    }

    /** Se hunde apenas mientras se aprieta OK. */
    fun apretar(si: Boolean) {
        val t = tamanos.getOrNull(elegida) ?: return
        // La recomendación ocupa todo el ancho: con el mismo porcentaje se movería demasiado.
        t.meta = if (!si) crece else if (crece > 1f) crece * 0.965f else 0.99f
        Motor.sumar(this)
    }

    override fun onMeasure(w: Int, h: Int) {
        val aw = MeasureSpec.getSize(w)
        cartel?.measure(MeasureSpec.makeMeasureSpec(aw - margen * 2, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
        for (p in piezas) p.measure(MeasureSpec.makeMeasureSpec(ancho, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(alto, MeasureSpec.EXACTLY))
        setMeasuredDimension(aw, altoTitulo + alto)
    }

    override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
        cartel?.layout(margen, 0, margen + cartel.measuredWidth, cartel.measuredHeight)
        for (p in piezas) {
            p.pivotX = if (crece > 1f) 0f else ancho / 2f
            p.pivotY = alto / 2f
            p.layout(0, altoTitulo, ancho, altoTitulo + alto)
        }
    }

    companion object {
        const val COLUMNAS = 6
        private const val RESPUESTA = 0.3f
        private const val FRENO = 0.86f
        private const val NUEVA = -99999f
    }
}
