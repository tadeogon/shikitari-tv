package com.pachi.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * El Inicio: un solo lienzo que se recorre hacia abajo. Arriba, el fondo entero con la hora y las favoritas; más abajo,
 * las recientes, la recomendación del día y todas las apps por categoría. Al bajar, la hora grande viaja a la esquina y
 * el fondo se desenfoca.
 */
class Inicio(private val casa: MainActivity) : FrameLayout(casa), Animado {

    // ---------- Lo que se ve ----------

    private val lienzo = Lienzo(casa)
    private val renglones get() = lienzo.renglones
    private val hora = Hora(casa, 96f, Letra.Tipo.RELOJ)
    private val horita = Hora(casa, 22f, Letra.Tipo.TITULO)
    private val fecha = casa.texto("", 16f, color = 0xDBFFFFFF.toInt())
    private val clima = casa.texto("", 16f, color = 0xDBFFFFFF.toInt())
    private val iconoClima: ImageView = casa.icono(R.drawable.i_sol, 20, 0xE6FFFFFF.toInt())
    val logo = Logo(casa, 36f).apply { alpha = 0.9f }
    val isla = Isla(casa, casa.musica)

    // ---------- Dónde estamos ----------

    private var fila = 0
    private var enIsla = false
    private var ultimaDelDock = 0
    private val baja = Resorte(0f, 0.36f, 1f)

    /** La ficha que se está moviendo de lugar, si hay alguna. */
    /** Con la primera fila elegida, la que sigue apenas asoma: sale de lo oscuro en vez de quedar cortada por el borde. */
    private val pie = View(casa).deUnaCapa().apply {
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0, 0xE6000000.toInt()))
    }

    var moviendo = false
        private set

    init {
        clipChildren = false
        addView(lienzo, llenar())
        addView(pie)
        for (v in listOf(hora, horita, fecha, iconoClima, clima, logo, isla)) addView(v)
        horita.alpha = 0f
        iconoClima.visibility = INVISIBLE
        actualizarHora(false)
    }

    override fun hasOverlappingRendering() = false

    override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val m = dp(Medida.MARGEN)
        lienzo.layout(0, 0, w, b - t)
        pie.layout(0, b - t - dp(ASOMA), w, b - t)
        // La línea de base de la hora cae siempre en el mismo lugar; el 2 y el 1 tienen aire a la izquierda.
        poner(hora, m - dp(3), dp(BASE_HORA) - hora.measuredHeight)
        poner(horita, m, dp(30))
        poner(fecha, m + dp(1), dp(336))
        poner(clima, w - m - clima.measuredWidth, dp(336))
        poner(iconoClima, w - m - clima.measuredWidth - dp(28), dp(335))
        poner(logo, w - m - logo.measuredWidth, dp(30))
        poner(isla, (w - isla.measuredWidth) / 2, dp(26))
    }

    private fun poner(v: View, x: Int, y: Int) = v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)

    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(w, h)
        logo.measure(MeasureSpec.makeMeasureSpec(dp(34), MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED)
        iconoClima.measure(MeasureSpec.makeMeasureSpec(dp(20), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(20), MeasureSpec.EXACTLY))
        for (v in listOf(hora, horita, fecha, clima, isla)) v.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
    }

    fun actualizarHora(animar: Boolean = true) {
        val h = Hora.ahora(context)
        hora.poner(h, animar && !Motor.quieto)
        horita.poner(h, false)
        fecha.text = Hora.fecha()
    }

    fun ponerClima(d: Clima.Dato) {
        clima.text = if (d.ciudad.isBlank()) "${d.grados}°" else "${d.grados}° en ${d.ciudad}"
        clima.contentDescription = "${d.grados} grados. ${d.estado}. Máxima ${d.maxima}, mínima ${d.minima}."
        iconoClima.setImageResource(d.icono)
        iconoClima.visibility = VISIBLE
    }

    // ---------- Armar las filas ----------

    private val fichas = HashMap<String, Pieza>()

    private fun ficha(seccion: String, a: App): Pieza {
        val clave = "$seccion|${a.pkg}"
        val ya = fichas[clave] as? Ficha
        if (ya != null && ya.app.version == a.version && ya.app.nombre == a.nombre) return ya
        return Ficha(context, a, clave).also { fichas[clave] = it }
    }

    /**
     * Rearma las filas con lo que hay ahora. Lo que ya estaba se reusa y viaja a su lugar nuevo.
     * [completo] = false deja las categorías para después: al abrir, primero se ve lo de arriba.
     */
    fun armar(completo: Boolean = true, animar: Boolean = false) {
        val clave = piezaElegida()?.clave
        val antes = renglones.toList()
        val nuevos = ArrayList<Renglon>()

        fun renglon(seccion: String, n: Int, titulo: String?, grande: Boolean = false): Renglon {
            val r = antes.find { it.seccion == seccion && it.numero == n && it.titulo == titulo }
                ?: if (grande) Renglon(context, seccion, titulo, dp(Medida.DOCK_ANCHO), dp(Medida.DOCK_ALTO), CRECE_DOCK, corre = true)
                else Renglon(context, seccion, titulo, dp(Medida.FICHA_ANCHO), dp(Medida.FICHA_ALTO), CRECE)
            r.numero = n
            nuevos.add(r)
            return r
        }

        fun grilla(seccion: String, titulo: String, l: List<App>) = l.chunked(Renglon.COLUMNAS).forEachIndexed { n, parte ->
            renglon(seccion, n, if (n == 0) titulo else null).poner(parte.map { ficha(seccion, it) }, animar)
        }

        val favoritas = Apps.favoritas(context)
        val dock = renglon(Apps.FAVORITAS, 0, null, grande = true)
        dock.poner(if (favoritas.isEmpty()) listOf(fichas.getOrPut("sin_favoritas") { SinFavoritas(context) }) else favoritas.map { ficha(Apps.FAVORITAS, it) }, animar)

        val recientes = Apps.recientes(context).take(Renglon.COLUMNAS)
        if (recientes.isNotEmpty()) grilla(Apps.RECIENTES, "Recientes", recientes)
        if (completo) {
            if (Recomendacion.activa(context)) Recomendacion.guardada(context)?.let { s ->
                val r = antes.find { it.seccion == PARA_HOY } ?: Renglon(context, PARA_HOY, "Para hoy", resources.displayMetrics.widthPixels - dp(Medida.MARGEN) * 2, dp(196), 1f)
                nuevos.add(r)
                r.poner(listOf(fichas.getOrPut("reco|${s.titulo}") { ParaHoy(casa, s) }), animar)
            }
            for (cat in Categoria.values()) grilla(cat.name, cat.titulo, Apps.de(context, cat))
            val ocultas = Apps.ocultas(context)
            grilla(OCULTAS, "Ocultas", Apps.lista.filter { it.pkg in ocultas })
        }

        antes.filter { it !in nuevos }.forEach { lienzo.sacar(it) }
        lienzo.ordenar(nuevos)

        // Sigue elegida la misma app; si ya no está ahí, la de al lado.
        if (clave != null) {
            val f = renglones.indexOfFirst { r -> r.piezas.any { it.clave == clave } }
            if (f >= 0) elegir(f, renglones[f].piezas.indexOfFirst { it.clave == clave })
            else elegir(fila.coerceIn(0, renglones.lastIndex), renglones[fila.coerceIn(0, renglones.lastIndex)].elegida.coerceAtLeast(0))
        }
        pintarDesplazamiento()
    }

    /** Suelta todo lo que ocupa memoria (la tele la necesita para la app que está adelante). */
    fun vaciar() {
        fichas.clear()
        renglones.toList().forEach { lienzo.sacar(it) }
    }

    val vacio get() = renglones.isEmpty()

    // ---------- Elegir ----------

    fun piezaElegida(): Pieza? = if (enIsla) isla else renglones.getOrNull(fila)?.let { it.piezas.getOrNull(it.elegida) }

    fun appElegida(): App? = (piezaElegida() as? Ficha)?.app

    /** La serie del día, si está elegida. */
    fun recomendadaElegida(): ParaHoy? = piezaElegida() as? ParaHoy

    /** En qué fila está lo elegido: favoritas, recientes o el nombre de la categoría. */
    fun seccionElegida(): String = renglones.getOrNull(fila)?.seccion ?: ""

    /** Vuelve arriba de todo, a la primera favorita. */
    fun volverArriba(alPrincipio: Boolean = true, yaMismo: Boolean = false) {
        soltarFicha()
        if (renglones.isEmpty()) return
        guia = -1f
        elegir(0, if (alPrincipio) 0 else ultimaDelDock)
        if (yaMismo) {
            baja.poner(baja.meta)
            pintarDesplazamiento()
        }
        marcar(saltar = yaMismo)
    }

    /** Va a la primera app de una sección (desde el menú). */
    fun irA(seccion: String): Boolean {
        val f = renglones.indexOfFirst { it.seccion == seccion }
        if (f < 0) return false
        guia = -1f
        elegir(f, 0)
        marcar()
        return true
    }

    /**
     * A qué altura de la pantalla venías: al pasar por una fila corta o por la recomendación (que ocupa todo el ancho)
     * se sigue en la misma columna. -1 = la de lo elegido.
     */
    private var guia = -1f

    private fun elegir(f: Int, i: Int) {
        val r = renglones.getOrNull(f) ?: return
        if (enIsla) {
            enIsla = false
            isla.elegir(false)
        }
        if (f != fila) renglones.getOrNull(fila)?.elegir(-1)
        fila = f
        r.elegir(i.coerceIn(0, r.piezas.lastIndex))
        if (f == 0) ultimaDelDock = r.elegida
        apuntarDesplazamiento()
    }

    private fun apuntarDesplazamiento() {
        val r = renglones.getOrNull(fila) ?: return
        val fondo = max(0f, lienzo.alto + dp(Medida.MARGEN) - alturaPantalla())
        // El segundo renglón de una categoría ya se ve entero: se elige sin correr nada. Del tercero en adelante, sí corre.
        val lugar = dp(PINZA) + if (r.numero > 0) r.alto + dp(Medida.HUECO) else 0
        baja.meta = if (fila == 0) 0f else (r.arriba - lugar).coerceIn(0f, fondo)
        isla.achicar(fila > 0)
        // Con algo abierto encima, el fondo lo decide lo que está encima (al volver de otra app esto pasa por acá igual).
        if (casa.arribaDeTodo(this)) casa.escena.velar(if (fila == 0) 0f else 1f)
        Motor.sumar(this)
    }

    private fun alturaPantalla() = if (height > 0) height else resources.displayMetrics.heightPixels

    /** Se cerró lo que había encima. */
    fun alVolver() {
        apuntarDesplazamiento()
        marcar()
    }

    /** Manda la línea a lo elegido, salvo que haya algo abierto encima: ahí la línea es de eso. */
    fun marcar(saltar: Boolean = false) {
        if (!casa.arribaDeTodo(this)) return
        if (enIsla) {
            casa.linea.ir(isla.lugarFinal(), isla.radio, saltar)
            return
        }
        val r = renglones.getOrNull(fila) ?: return casa.linea.apagar()
        if (r.elegida < 0) return casa.linea.apagar()
        val caja = r.lugarFinal(r.elegida)
        caja.offset(0f, r.arriba - r.altoTitulo - baja.meta)
        casa.linea.ir(caja, r.radioFinal(r.elegida), saltar)
    }

    /** El lugar en pantalla de lo elegido (para el despegue y los menús que salen de ahí). */
    fun lugarElegido(): RectF {
        if (enIsla) return isla.lugarFinal()
        val r = renglones.getOrNull(fila) ?: return RectF()
        return r.lugarFinal(max(0, r.elegida)).apply { offset(0f, r.arriba - r.altoTitulo - baja.meta) }
    }

    // ---------- Control remoto ----------

    fun tecla(codigo: Int): Boolean {
        if (moviendo) return moverFicha(codigo)
        if (enIsla) return teclaEnIsla(codigo)
        val r = renglones.getOrNull(fila) ?: return false
        when (codigo) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (r.elegida > 0) { guia = -1f; elegir(fila, r.elegida - 1) } else { casa.abrirMenu(); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (r.elegida < r.piezas.lastIndex) { guia = -1f; elegir(fila, r.elegida + 1) } else { topar(1f, 0f); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (fila < renglones.lastIndex) pasarA(fila + 1) else { topar(0f, 1f); return true }
            KeyEvent.KEYCODE_DPAD_UP -> when {
                fila > 0 -> pasarA(fila - 1)
                isla.visible -> entrarEnIsla()
                else -> { casa.abrirCentro(); return true }
            }
            else -> return false
        }
        marcar()
        return true
    }

    private fun pasarA(f: Int) {
        if (guia < 0) guia = renglones[fila].let { it.centro(it.elegida) }
        elegir(f, renglones[f].masCerca(guia))
    }

    val enLaMusica get() = enIsla

    private fun entrarEnIsla() {
        renglones.getOrNull(fila)?.elegir(-1)
        enIsla = true
        isla.elegir(true)
    }

    private fun teclaEnIsla(codigo: Int): Boolean {
        when (codigo) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { casa.musica.anterior(); isla.marcar(0) }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { casa.musica.siguiente(); isla.marcar(2) }
            KeyEvent.KEYCODE_DPAD_UP -> casa.abrirCentro()
            KeyEvent.KEYCODE_DPAD_DOWN -> { elegir(0, ultimaDelDock); marcar() }
            else -> return false
        }
        return true
    }

    /** La música cambió: la isla se actualiza y, si se fue mientras estaba elegida, la selección baja a las apps. */
    fun musicaCambio() {
        isla.refrescar()
        if (enIsla) {
            if (!isla.visible) elegir(0, ultimaDelDock)
            if (casa.arribaDeTodo(this)) marcar()
        }
    }

    fun ok() {
        if (moviendo) return soltarFicha()
        when (val p = piezaElegida()) {
            isla -> { casa.musica.alternar(); isla.marcar(1) }
            is Ficha -> casa.abrirApp(p.app, lugarElegido(), p.colores, p.radio)
            is ParaHoy -> casa.abrirRecomendada(p)
            is SinFavoritas -> if (renglones.size > 1) {
                elegir(1, 0)
                marcar()
                casa.avisos.decir("Mantené OK sobre una app y elegí «Agregar a favoritas»", R.drawable.i_estrella)
            }
            else -> {}
        }
    }

    fun apretar(si: Boolean) {
        if (!enIsla && !moviendo) renglones.getOrNull(fila)?.apretar(si)
    }

    /** Atrás: desde abajo vuelve a las favoritas; ya arriba, abre el menú. */
    fun atras() {
        when {
            moviendo -> soltarFicha()
            fila > 0 || enIsla -> volverArriba(alPrincipio = false)
            else -> casa.abrirMenu()
        }
    }

    private fun topar(x: Float, y: Float) {
        val v = dp(230f)
        casa.linea.topar(x * v, y * v)
        renglones.getOrNull(fila)?.topar(x * v)
    }

    // ---------- Cuando hay algo encima ----------

    private var corrido = 0f
    private var subida = 0f

    /** El menú está abierto: las filas se corren a la derecha y se apagan, y la hora le deja el lugar. */
    fun correrse(p: Float) {
        corrido = p
        pintarDesplazamiento()
    }

    /** El Centro de Control está abierto: las filas se van y la hora sube a encabezarlo. */
    fun subirHora(p: Float) {
        subida = p
        pintarDesplazamiento()
    }

    /** Al prender la tele: la hora aparece y las filas suben a su lugar mientras el logo viaja a su rincón. */
    fun presentar(p: Float) {
        entrada = p
        logo.visibility = if (p >= 1f) VISIBLE else INVISIBLE
        pintarDesplazamiento()
    }
    private var entrada = 1f

    fun lugarDelLogo() = RectF(logo.left.toFloat(), logo.top.toFloat(), logo.right.toFloat(), logo.bottom.toFloat())

    /** Cambió el fondo: las fichas toman su tono. */
    fun repintar() {
        for (r in renglones) for (p in r.piezas) p.invalidate()
    }

    /** Hay una pantalla entera encima: el Inicio se aleja. */
    fun alejar(p: Float) {
        alpha = 1 - p.coerceIn(0f, 1f)
        visibility = if (alpha <= 0.004f) INVISIBLE else VISIBLE
        scaleX = mezclar(1f, 0.955f, p)
        scaleY = scaleX
    }

    // ---------- Mover una ficha de lugar ----------

    fun empezarAMover() {
        if (appElegida() == null) return
        moviendo = true
        casa.avisos.fijar("Movela con las flechas. OK la deja ahí.", R.drawable.i_mover)
    }

    private fun soltarFicha() {
        if (!moviendo) return
        moviendo = false
        casa.avisos.soltar()
    }

    private fun moverFicha(codigo: Int): Boolean {
        val a = appElegida() ?: return true
        val seccion = seccionElegida()
        val paso = when (codigo) {
            KeyEvent.KEYCODE_DPAD_LEFT -> -1
            KeyEvent.KEYCODE_DPAD_RIGHT -> 1
            KeyEvent.KEYCODE_DPAD_UP -> if (seccion == Apps.FAVORITAS) 0 else -Renglon.COLUMNAS
            KeyEvent.KEYCODE_DPAD_DOWN -> if (seccion == Apps.FAVORITAS) 0 else Renglon.COLUMNAS
            else -> return true
        }
        val lista = (if (seccion == Apps.FAVORITAS) Apps.favoritas(context) else Apps.de(context, Categoria.valueOf(seccion))).map { it.pkg }.toMutableList()
        val i = lista.indexOf(a.pkg)
        val j = (i + paso).coerceIn(0, lista.lastIndex)
        if (i < 0 || paso == 0 || i == j) {
            topar(Integer.signum(paso).toFloat(), 0f)
            return true
        }
        lista.removeAt(i)
        lista.add(j, a.pkg)
        Apps.guardarLista(context, seccion, lista)
        armar(animar = true)
        marcar()
        return true
    }

    // ---------- Movimiento ----------

    override fun paso(dt: Float): Boolean {
        val sigue = baja.avanzar(dt)
        pintarDesplazamiento()
        return sigue
    }

    /** Acomoda todo según cuánto se bajó. Solo mueve y transparenta: no se vuelve a dibujar nada. */
    private fun pintarDesplazamiento() {
        val y = baja.valor
        val menu = corrido.coerceIn(0f, 1f)
        val centro = subida.coerceIn(0f, 1f)
        lienzo.translationX = corrido * dp(LUGAR_DEL_MENU)
        // Frena al llegar: 1 - (1 - x)³.
        val llega = 1 - entrada
        lienzo.translationY = subida * dp(70f) - y + dp(64f) * llega * llega * llega
        lienzo.alpha = mezclar(1f, 0.3f, menu) * (1 - tramo(centro, 0f, 0.7f)) * tramo(entrada, 0.1f, 0.6f)
        lienzo.visibility = if (lienzo.alpha <= 0.004f) INVISIBLE else VISIBLE
        isla.apagar(max(menu, tramo(centro, 0f, 0.5f)))
        logo.alpha = 0.9f * (1 - tramo(centro, 0f, 0.6f))
        pie.alpha = 1 - tramo(y, 0f, dp(40f))
        val alto = alturaPantalla()
        for (r in renglones) {
            // Las filas que suben se apagan antes de llegar a la hora y a la isla (la recomendación es alta: cuenta su borde).
            val a = tramo(r.arriba + min(r.alto / 2f, dp(40f)) - y, dp(92f), dp(126f))
            r.alpha = a
            r.atenuarTitulo(tramo(r.arriba - r.altoTitulo - y, dp(70f), dp(100f)) * (1 - menu))
            r.despejar(menu, dp(LUGAR_DEL_MENU))
            r.visibility = if (a <= 0.01f || r.arriba - r.altoTitulo - y > alto) INVISIBLE else VISIBLE
        }
        // La hora grande viaja a la esquina y ahí la releva la chica, que hace el último tramo encima de ella.
        val p = tramo(y, 0f, dp(220f))
        val e = mezclar(1f, 22f / 96f, p)
        val capa = if (p > 0f && p < 1f || centro > 0f && centro < 1f) LAYER_TYPE_HARDWARE else LAYER_TYPE_NONE
        if (hora.layerType != capa) hora.setLayerType(capa, null)
        // Con el Centro de Control abierto, esté donde esté, va grande arriba de todo.
        val e2 = mezclar(e, 1f, subida)
        val x = mezclar(mezclar(hora.left.toFloat(), horita.left - dp(0.6f), p), hora.left.toFloat(), subida)
        val arriba = mezclar(mezclar(hora.top.toFloat(), horita.top.toFloat(), p), dp(BASE_CENTRO) - hora.height.toFloat(), subida)
        ubicar(hora, x, arriba, e2)
        ubicar(horita, x + dp(0.6f) * e2 * 96f / 22f, arriba, e2 * 96f / 22f)
        val cruce = tramo(p, 0.72f, 0.98f) * (1 - tramo(centro, 0.1f, 0.6f))
        val visible = (1 - tramo(menu, 0f, 0.7f)) * tramo(entrada, 0f, 0.55f)
        hora.alpha = (1 - cruce) * visible
        horita.alpha = cruce * visible
        val chico = (1 - tramo(p, 0f, 0.4f)) * visible
        fecha.alpha = mezclar(chico, 1f, centro)
        fecha.translationY = mezclar(-p * dp(60f), dp(FECHA_CENTRO) - fecha.top, subida)
        for (v in arrayOf(clima, iconoClima)) {
            v.alpha = chico * (1 - centro)
            v.translationY = -p * dp(60f)
        }
    }

    private fun ubicar(v: View, x: Float, y: Float, e: Float) {
        v.pivotX = 0f
        v.pivotY = 0f
        v.scaleX = e
        v.scaleY = e
        v.translationX = x - v.left
        v.translationY = y - v.top
    }

    companion object {
        const val OCULTAS = "ocultas"
        const val PARA_HOY = "para_hoy"
        private const val CRECE_DOCK = 1.21f
        private const val LUGAR_DEL_MENU = 150f
        private const val CRECE = 1.12f
        /** Dónde queda la fila elegida al bajar. */
        private const val PINZA = 182
        /** Cuánto de abajo de todo se oscurece. */
        private const val ASOMA = 36
        /** Línea de base de la hora grande. */
        private const val BASE_HORA = 315
        /** Lo mismo, y la fecha, con el Centro de Control abierto. */
        private const val BASE_CENTRO = 126
        private const val FECHA_CENTRO = 146f
    }

    /** Todas las filas, una abajo de la otra. Se desplaza entero. */
    private class Lienzo(c: Context) : ViewGroup(c) {
        val renglones = ArrayList<Renglon>()
        var alto = 0f
            private set

        init { clipChildren = false }

        override fun hasOverlappingRendering() = false

        fun sacar(r: Renglon) {
            renglones.remove(r)
            removeView(r)
        }

        fun ordenar(l: List<Renglon>) {
            renglones.clear()
            renglones.addAll(l)
            var y = dp(384f)
            for ((i, r) in l.withIndex()) {
                if (r.parent !== this) addView(r)
                if (i > 0) {
                    val anterior = l[i - 1]
                    y = anterior.arriba + anterior.alto + if (r.titulo == null) dp(Medida.HUECO).toFloat() else dp(if (i == 1) 60f else 66f)
                }
                r.arriba = y
            }
            alto = l.lastOrNull()?.let { it.arriba + it.alto } ?: 0f
            requestLayout()
        }

        override fun onMeasure(w: Int, h: Int) {
            for (r in renglones) r.measure(w, h)
            setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
        }

        override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
            for (f in renglones) {
                val y = (f.arriba - f.altoTitulo).roundToInt()
                f.layout(0, y, r - l, y + f.measuredHeight)
            }
        }
    }

    /** Cuando no hay ninguna favorita: un lugar vacío que explica cómo llenarlo. */
    private class SinFavoritas(c: Context) : Pieza(c) {
        override val clave = "sin_favoritas"
        private val dibujo = c.getDrawable(R.drawable.i_estrella)!!.mutate()
        private val fondo = Paint(Paint.ANTI_ALIAS_FLAG)
        private val letra = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Letra.de(c, Letra.Tipo.MEDIO)
            textSize = dp(12.5f)
            textAlign = Paint.Align.CENTER
        }

        init { contentDescription = "Elegir favoritas" }

        override fun onDraw(c: Canvas) {
            fondo.color = Fondo.actual.ficha
            c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radio, radio, fondo)
            val f = mezclar(0.7f, 1f, prendida)
            val l = dp(24)
            val x = (width - l) / 2
            dibujo.setTint(conAlfa(Tono.TEXTO, f))
            dibujo.setBounds(x, dp(19), x + l, dp(19) + l)
            dibujo.draw(c)
            letra.color = conAlfa(Tono.TEXTO, f)
            c.drawText("Elegir favoritas", width / 2f, dp(62f), letra)
        }
    }
}
