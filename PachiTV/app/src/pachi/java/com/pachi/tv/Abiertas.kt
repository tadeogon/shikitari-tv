package com.pachi.tv

import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Qué apps quedaron abiertas y cuáles se pueden cerrar. */
object Cerrador {
    /** Apps que trabajan de fondo y no hay que cerrar nunca: ni se muestran. */
    val NUNCA_MOSTRAR = setOf("ar.wolpuente")
    /** "cerradas2": la lista de la 1.47 anotaba también apps que en realidad no se habían cerrado. */
    private const val CERRADAS = "cerradas2"
    const val PROTEGIDAS = "protegidas"
    /** En Fire TV vienen con el sistema, pero son apps comunes. */
    private val COMUNES = setOf("com.amazon.firebat", "com.amazon.cloud9", "com.netflix.ninja", "com.google.android.youtube.tv")
    private const val MAXIMO = 8

    /**
     * Fire TV: el pedido común de Android (killBackgroundProcesses) se rechaza siempre, y Amazon no deja que una app
     * use el ADB de la propia tele. Android 14 o más (Chromecast) tampoco deja: contesta "Invalid packageName" y no
     * cierra nada. Solo se puede cerrar desde los ajustes de la tele (o desde el celular).
     */
    val SOLO_DESDE_AJUSTES = Sistema.esFireTv || Build.VERSION.SDK_INT >= 34

    class Abierta(val pkg: String, val cuando: Long)

    /** "Forzar detención" deja esta marca en la app hasta que se la vuelve a abrir. */
    private fun detenida(c: Context, pkg: String) = try {
        c.packageManager.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_STOPPED != 0
    } catch (e: Exception) { true }

    /** Nunca las que trabajan de fondo, ni pantallas de inicio, ni partes del sistema. */
    fun sePuedeCerrar(c: Context, pkg: String): Boolean {
        if (pkg in NUNCA_MOSTRAR || pkg == c.packageName) return false
        if (!SOLO_DESDE_AJUSTES || pkg in COMUNES) return true
        return try { c.packageManager.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM == 0 } catch (e: Exception) { false }
    }

    private fun cerradas(c: Context): Map<String, Long> = (Apps.prefs(c).getStringSet(CERRADAS, null) ?: emptySet())
        .associate { it.substringBefore('=') to (it.substringAfter('=').toLongOrNull() ?: 0L) }

    private fun guardarCerradas(c: Context, m: Map<String, Long>) =
        Apps.prefs(c).edit().putStringSet(CERRADAS, m.map { "${it.key}=${it.value}" }.toSet()).apply()

    /** Se volvió a abrir desde Ziota: puede aparecer de nuevo. */
    fun seAbrio(c: Context, pkg: String) {
        val antes = cerradas(c)
        if (pkg in antes) guardarCerradas(c, antes - pkg)
    }

    /** Se anota cuándo se cerró: si no, al volver a entrar la lista la mostraba otra vez como abierta. */
    fun cerrar(c: Context, pkgs: List<String>) {
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        for (p in pkgs) am.killBackgroundProcesses(p)
        guardarCerradas(c, cerradas(c) + pkgs.map { it to System.currentTimeMillis() })
    }

    fun protegidas(c: Context): Set<String> = Apps.prefs(c).getStringSet(PROTEGIDAS, emptySet())!!

    fun proteger(c: Context, pkg: String, si: Boolean) =
        Apps.prefs(c).edit().putStringSet(PROTEGIDAS, if (si) protegidas(c) + pkg else protegidas(c) - pkg).apply()

    /**
     * Con el permiso de uso (`appops set com.pachi.tv GET_USAGE_STATS allow`, una vez por ADB) son las usadas en las
     * últimas 6 horas; sin él, las que se abrieron desde Ziota.
     */
    fun buscar(c: Context): List<Abierta> {
        fun mostrable(pkg: String) = pkg != c.packageName && sePuedeCerrar(c, pkg) && Apps.intentDe(c, pkg) != null
        // Las que cerraste no vuelven a aparecer hasta que las uses de nuevo.
        val cerradas = cerradas(c)
        fun abierta(pkg: String, cuando: Long) = if (SOLO_DESDE_AJUSTES) !detenida(c, pkg) else cerradas[pkg].let { it == null || cuando > it }
        try {
            val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val ahora = System.currentTimeMillis()
            val desde = ahora - 6 * DateUtils.HOUR_IN_MILLIS
            val usadas = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, desde, ahora)
                .filter { it.lastTimeUsed > desde && it.totalTimeInForeground > 0 }
                .groupBy { it.packageName }.map { (pkg, s) -> Abierta(pkg, s.maxOf { it.lastTimeUsed }) }
                .filter { mostrable(it.pkg) && abierta(it.pkg, it.cuando) }
                .sortedByDescending { it.cuando }
            if (usadas.isNotEmpty()) return usadas.take(MAXIMO)
        } catch (e: Exception) {
        }
        return Apps.leerLista(c, Apps.RECIENTES).filter { mostrable(it) && abierta(it, 0L) }.take(MAXIMO).map { Abierta(it, 0L) }
    }
}

/**
 * Apps abiertas, como en el celular: tarjetas grandes que pasan de costado, la última que usaste primero.
 * OK la abre, arriba la cierra, abajo la protege. Donde la tele no deja que una app cierre a otra, arriba lleva a la
 * pantalla de la tele donde se cierra.
 */
class Abiertas(casa: MainActivity) : Capa(casa), Animado {

    private val titulo = casa.texto("Apps abiertas", 26f, Letra.Tipo.TITULO)
    private val nombre = casa.texto("", 20f, Letra.Tipo.TITULO)
    private val detalle = casa.texto("", 14.5f, color = Tono.SUAVE)
    private val memoria = casa.texto("", 14f, color = Tono.SUAVE)
    private val barra = Barra(casa)
    private val pistas = LinearLayout(casa).apply { orientation = LinearLayout.HORIZONTAL }
    private val lista = Cerrador.buscar(casa).toMutableList()
    private val cartas = ArrayList<Pieza>()
    private val equis = ArrayList<Resorte>()
    private var elegida = 0

    init {
        for (v in listOf(titulo, nombre, detalle, memoria, barra, pistas)) addView(v)
        for (a in lista) sumar(Carta(a))
        sumar(Cierre())
        apuntar()
        equis.forEach { it.poner(it.meta) }
        cartas[0].elegir(true)
        escribir()
        medirMemoria()
    }

    private fun sumar(p: Pieza) {
        cartas.add(p)
        equis.add(Resorte(0f, 0.36f, 0.9f))
        addView(p)
    }

    /** Una app abierta. */
    private inner class Carta(val a: Cerrador.Abierta) : Pieza(casa) {
        override val clave = a.pkg
        override val radio = dp(22f)
        val app = Apps.buscar(a.pkg) ?: App(a.pkg, nombreDe(a.pkg), false, -1, 0, "")
        var cara: Cara? = null
        private val base = Paint(Paint.ANTI_ALIAS_FLAG)
        private val marca = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        private val dibujo = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val candado = casa.getDrawable(R.drawable.i_candado_lleno)!!.mutate()

        init {
            contentDescription = app.nombre
            Caras.pedir(casa, app) { cara = it; preparar(); invalidate() }
        }

        private fun preparar() {
            val c = cara ?: return
            if (width > 0) marca.shader = LinearGradient(0f, 0f, width * 0.62f, height * 1.15f, c.luz, c.sombra, Shader.TileMode.CLAMP)
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = preparar()

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            base.color = Fondo.actual.ficha or 0xFF000000.toInt()
            c.drawRoundRect(0f, 0f, w, h, radio, radio, base)
            val cara = cara
            if (cara != null) {
                marca.alpha = (prendida * 255).toInt()
                c.drawRoundRect(0f, 0f, w, h, radio, radio, marca)
                cara.dibujo?.let {
                    val (lw, lh) = if (cara.conNombre) Caras.enCuadro(it, dp(84f)) else Caras.medida(it, w * 0.56f, h * 0.44f, w * h * 0.13f)
                    dibujo.alpha = (mezclar(0.8f, 1f, prendida) * 255).toInt()
                    c.drawBitmap(it, null, RectF((w - lw) / 2, (h - lh) / 2, (w + lw) / 2, (h + lh) / 2), dibujo)
                }
            }
            if (protegida(a.pkg)) {
                val l = dp(18)
                candado.setTint(Tono.TEXTO)
                candado.setBounds(width - dp(18) - l, dp(16), width - dp(18), dp(16) + l)
                candado.draw(c)
            }
        }
    }

    /** Al final de la fila: cerrar todas (o ir a la lista de la tele, donde no se puede). */
    private inner class Cierre : Pieza(casa) {
        override val clave = "todas"
        override val radio = dp(22f)
        private val base = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dibujo = casa.getDrawable(if (Cerrador.SOLO_DESDE_AJUSTES) R.drawable.i_apps else R.drawable.i_limpiar)!!.mutate()
        private val letra = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.MEDIO); textSize = dp(15f); textAlign = Paint.Align.CENTER }
        val texto = if (Cerrador.SOLO_DESDE_AJUSTES) "Todas las apps" else "Cerrar todas"
        init { contentDescription = texto }
        override fun onDraw(c: Canvas) {
            base.color = mezclar(Fondo.actual.ficha, mezclar(Fondo.actual.ficha, 0xFFFFFFFF.toInt(), 0.14f), prendida) or 0xFF000000.toInt()
            c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radio, radio, base)
            val l = dp(32)
            val f = mezclar(0.72f, 1f, prendida)
            dibujo.setTint(conAlfa(Tono.TEXTO, f))
            dibujo.setBounds((width - l) / 2, height / 2 - dp(32), (width + l) / 2, height / 2)
            dibujo.draw(c)
            letra.color = conAlfa(Tono.TEXTO, f)
            c.drawText(texto, width / 2f, height / 2f + dp(30f), letra)
        }
    }

    /** Barra finita de memoria usada. */
    private class Barra(c: Context) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val lleno = Vaiven(0f, 0.6f, 1f) { invalidate() }
        fun poner(f: Float) = lleno.ir(f)
        override fun onDraw(c: Canvas) {
            val r = height / 2f
            p.color = 0x2EFFFFFF
            c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, p)
            p.color = Fondo.actual.acento
            c.drawRoundRect(0f, 0f, (width * lleno.valor).coerceAtLeast(height.toFloat()), height.toFloat(), r, r, p)
        }
    }

    private fun nombreDe(pkg: String) = try { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() } catch (e: Exception) { pkg }

    private fun protegida(pkg: String) = (!Cerrador.SOLO_DESDE_AJUSTES && pkg in Cerrador.protegidas(context)) || pkg == casa.musica.app

    // ---------- Lugar de cada cosa ----------

    private fun ancho(i: Int) = dp(if (cartas[i] is Cierre) 180 else ANCHO)

    /** La elegida va al centro; las demás quedan a los costados, más chicas. */
    private fun apuntar() {
        val medio = resources.displayMetrics.widthPixels / 2f
        var x = medio
        for (i in elegida until cartas.size) {
            if (i > elegida) x += ancho(i - 1) * escala(i - 1) / 2 + dp(HUECO) + ancho(i) * escala(i) / 2
            equis[i].meta = x
        }
        x = medio
        for (i in elegida - 1 downTo 0) {
            x -= ancho(i + 1) * escala(i + 1) / 2 + dp(HUECO) + ancho(i) * escala(i) / 2
            equis[i].meta = x
        }
        Motor.sumar(this)
    }

    private fun escala(i: Int) = if (i == elegida) 1f else 0.8f

    override fun paso(dt: Float): Boolean {
        var sigue = false
        for (r in equis) if (r.avanzar(dt)) sigue = true
        acomodar()
        return sigue
    }

    private fun acomodar() {
        val medio = resources.displayMetrics.widthPixels / 2f
        for (i in cartas.indices) {
            val v = cartas[i]
            v.translationX = equis[i].valor - ancho(i) / 2f
            val lejos = tramo(abs(equis[i].valor - medio), 0f, dp(280f))
            val e = mezclar(1f, 0.8f, lejos)
            v.scaleX = e
            v.scaleY = e
            v.alpha = mezclar(1f, 0.72f, lejos)
        }
    }

    override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val m = dp(Medida.MARGEN)
        fun poner(v: View, x: Int, y: Int, aw: Int = 0) {
            v.measure(if (aw > 0) MeasureSpec.makeMeasureSpec(aw, MeasureSpec.AT_MOST) else MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
            v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
        }
        poner(titulo, m, dp(40))
        memoria.measure(0, 0)
        poner(memoria, r - m - memoria.measuredWidth, dp(40))
        barra.layout(r - m - dp(168), dp(66), r - m, dp(70))
        for (i in cartas.indices) cartas[i].layout(0, dp(ARRIBA), ancho(i), dp(ARRIBA + ALTO))
        nombre.measure(0, 0)
        poner(nombre, (r - nombre.measuredWidth) / 2, dp(ARRIBA + ALTO + 26))
        detalle.measure(0, 0)
        poner(detalle, (r - detalle.measuredWidth) / 2, dp(ARRIBA + ALTO + 56))
        pistas.measure(0, 0)
        poner(pistas, (r - pistas.measuredWidth) / 2, b - dp(56))
        acomodar()
    }

    override val entera = true

    override fun mover(p: Float) {
        val a = p.coerceIn(0f, 1f)
        alpha = a
        translationY = (1 - p) * dp(40f)
        casa.inicio.alejar(p)
    }

    private fun escribir() {
        val p = cartas[elegida]
        val pistasNuevas = ArrayList<Pair<Int, String>>()
        if (p is Carta) {
            nombre.text = p.app.nombre
            detalle.text = when {
                p.a.pkg == casa.musica.app -> if (Cerrador.SOLO_DESDE_AJUSTES) "Está con música: si la cerrás, se corta" else "Está con música, no se cierra"
                protegida(p.a.pkg) -> "Protegida, no se cierra"
                p.a.cuando == 0L -> if (elegida == 0) "La última que usaste" else ""
                System.currentTimeMillis() - p.a.cuando < DateUtils.MINUTE_IN_MILLIS -> "Recién usada"
                else -> "Usada " + DateUtils.getRelativeTimeSpanString(p.a.cuando, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString().lowercase(Locale.getDefault())
            }
            if (Cerrador.SOLO_DESDE_AJUSTES) pistasNuevas += R.drawable.i_arriba to "Cerrar desde los ajustes"
            else {
                if (!protegida(p.a.pkg)) pistasNuevas += R.drawable.i_arriba to "Cerrar"
                if (p.a.pkg != casa.musica.app) pistasNuevas += R.drawable.i_abajo to if (p.a.pkg in Cerrador.protegidas(context)) "Dejar de proteger" else "Proteger"
            }
        } else {
            nombre.text = if (lista.isEmpty()) "No quedó nada abierto" else (p as Cierre).texto
            detalle.text = when {
                lista.isEmpty() -> "Las apps que uses van a aparecer acá"
                Cerrador.SOLO_DESDE_AJUSTES -> "Abre la lista de la tele"
                else -> "Quedan la de la música y las protegidas"
            }
        }
        pistas.removeAllViews()
        for ((i, t) in pistasNuevas) {
            pistas.addView(context.icono(i, 16, Tono.TENUE).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(7) })
            pistas.addView(context.texto(t, 13.5f, color = Tono.TENUE), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = if (i == pistasNuevas.last().first) 0 else dp(26) })
        }
        requestLayout()
    }

    private fun medirMemoria(liberado: Long? = null) {
        val m = Sistema.memoria(context)
        val usada = m.totalMem - m.availMem
        memoria.text = if (liberado != null) "Se liberaron ${liberado / (1024 * 1024)} MB" else "${Sistema.gigas(usada)} de ${Sistema.gigas(m.totalMem)} GB en uso"
        barra.poner(usada / m.totalMem.toFloat())
        requestLayout()
    }

    // ---------- Control ----------

    override fun marcar(saltar: Boolean) {
        val medio = resources.displayMetrics.widthPixels / 2f
        val w = ancho(elegida) / 2f
        casa.linea.ir(medio - w, dp(ARRIBA.toFloat()), medio + w, dp((ARRIBA + ALTO).toFloat()), dp(22f), saltar = saltar)
    }

    override fun tecla(codigo: Int): Boolean {
        when (codigo) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (elegida > 0) elegir(elegida - 1) else casa.linea.topar(-dp(200f), 0f)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (elegida < cartas.lastIndex) elegir(elegida + 1) else casa.linea.topar(dp(200f), 0f)
            KeyEvent.KEYCODE_DPAD_UP -> cerrarEsta()
            KeyEvent.KEYCODE_DPAD_DOWN -> protegerEsta()
        }
        return true
    }

    private fun elegir(i: Int) {
        cartas[elegida].elegir(false)
        elegida = i
        cartas[i].elegir(true)
        apuntar()
        escribir()
        marcar()
    }

    override fun ok() {
        when (val p = cartas[elegida]) {
            is Carta -> {
                val medio = resources.displayMetrics.widthPixels / 2f
                val caja = RectF(medio - dp(ANCHO / 2f), dp(ARRIBA.toFloat()), medio + dp(ANCHO / 2f), dp((ARRIBA + ALTO).toFloat()))
                casa.abrirApp(p.app, caja, p.cara, p.radio)
            }
            is Cierre -> if (Cerrador.SOLO_DESDE_AJUSTES) casa.irYVolver { casa.sistema.todasLasApps() } else cerrarTodas()
        }
    }

    private fun cerrarEsta() {
        val p = cartas[elegida] as? Carta ?: return casa.linea.topar(0f, -dp(200f))
        if (Cerrador.SOLO_DESDE_AJUSTES) {
            casa.irYVolver { casa.sistema.informacion(p.a.pkg) }
            return
        }
        if (protegida(p.a.pkg)) return casa.linea.topar(0f, -dp(260f))
        Cerrador.cerrar(context, listOf(p.a.pkg))
        sacar(listOf(p))
        postDelayed({ medirMemoria() }, 800)
    }

    private fun cerrarTodas() {
        val antes = Sistema.memoria(context).availMem
        val van = cartas.filterIsInstance<Carta>().filterNot { protegida(it.a.pkg) || it.a.pkg == casa.musica.ultimaApp }
        if (van.isEmpty()) return casa.linea.topar(0f, -dp(200f))
        Cerrador.cerrar(context, van.map { it.a.pkg })
        sacar(van)
        postDelayed({ medirMemoria((Sistema.memoria(context).availMem - antes).coerceAtLeast(0)) }, 1500)
    }

    /** Las tarjetas cerradas salen volando para arriba y las otras ocupan el lugar. */
    private fun sacar(van: List<Carta>) {
        for ((n, p) in van.withIndex()) {
            lista.remove(p.a)
            val i = cartas.indexOf(p)
            cartas.removeAt(i)
            equis.removeAt(i)
            if (i < elegida) elegida--
            p.animate().translationY(-dp(300f)).alpha(0f).setDuration(if (Motor.quieto) 0 else 280).setStartDelay(n * 40L)
                .setInterpolator(android.view.animation.AccelerateInterpolator(1.4f)).withEndAction { removeView(p) }.start()
        }
        elegida = elegida.coerceIn(0, cartas.lastIndex)
        cartas[elegida].elegir(true)
        apuntar()
        escribir()
        marcar()
    }

    private fun protegerEsta() {
        val p = cartas[elegida] as? Carta
        if (p == null || Cerrador.SOLO_DESDE_AJUSTES || p.a.pkg == casa.musica.app) return casa.linea.topar(0f, dp(200f))
        Cerrador.proteger(context, p.a.pkg, p.a.pkg !in Cerrador.protegidas(context))
        p.invalidate()
        escribir()
    }

    private companion object {
        const val ANCHO = 380
        const val ALTO = 214
        const val ARRIBA = 136
        const val HUECO = 30
    }
}
