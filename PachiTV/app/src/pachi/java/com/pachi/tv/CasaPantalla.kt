package com.pachi.tv

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * «Mi casa»: el aire arriba, con su temperatura; después los aparatos de Smart Life y los botones del BroadLink, cada cosa en
 * su ficha. OK usa lo elegido; mantener OK abre sus opciones, y desde ahí se cambia de lugar con las flechas.
 */
class CasaPantalla(casa: MainActivity, private val desdeElCentro: Boolean) : Capa(casa) {

    private val titulo = casa.texto("Mi casa", 26f, Letra.Tipo.TITULO)
    private val ayuda = casa.texto("Mantené OK para ver más opciones", 14f, color = Tono.TENUE)
    private val columna = Columna(casa).apply { aire = dp(30) }
    private val compartir = Compartir.de(casa)
    private var mirando = true
    /** Lo que se está cambiando de lugar. */
    private var moviendo: String? = null

    init {
        addView(titulo)
        addView(ayuda)
        addView(columna)
        armar()
    }

    override val entera = true

    override fun alAbrir() {
        abierta = this
        Thread({
            MiCasa.mirar(casa) { casa.runOnUiThread { releer() } }
            mirando = false
            casa.runOnUiThread { releer() }
        }, "casa-mirar").start()
        // Trae lo que se haya agregado, borrado o cambiado en la otra tele, y le pasa lo de esta.
        compartir.alCambiar = { casa.runOnUiThread { armar() } }
        compartir.saludar()
        reconocerSola()
    }

    /** Con botones enseñados y sin saber todavía qué aire es, lo busca una vez por cada tanda de botones. */
    private fun reconocerSola() {
        if (Aire.grados(casa).isNotEmpty() || MiCasa.botones(casa).isEmpty()) return
        val p = casa.getSharedPreferences("micasa", android.content.Context.MODE_PRIVATE)
        val r = MiCasa.resumenBotones(casa)
        if (p.getString("aire_probado", null) == r) return
        p.edit().putString("aire_probado", r).apply()
        MiCasaMenus(casa, null).reconocer(callado = true)
    }

    override fun alCerrar() {
        soltar()
        cambioPendiente?.let { removeCallbacks(it); it.run() }
        compartir.alCambiar = null
        if (abierta === this) abierta = null
    }

    // ---------- Lo que hay ----------

    /** Vuelve a poner todo, sin perder lo elegido. */
    fun armar() {
        val antes = columna.pieza()?.clave
        val puesto = columna.elegida
        columna.vaciar()
        columna.sumar(FichaAire(), dp(ALTO_AIRE))
        val aparatos = MiCasa.enOrden(casa, MiCasa.lista(casa)) { "a:${it.id}" }
        seccion("Aparatos", aparatos.map { FichaAparato(it) }.ifEmpty {
            listOf(FichaAccion("Conectar Smart Life", R.drawable.i_casa, "Luces y enchufes") { menus().pedirCodigo() })
        })
        val botones = MiCasa.enOrden(casa, MiCasa.botones(casa)) { "b:${it.nombre}" }
        seccion("Botones del BroadLink", botones.map { FichaBoton(it) } + FichaAccion("Agregar un botón", R.drawable.i_control, null) { menus().agregar() })
        columna.hueco(dp(ESPACIO))
        renglon(listOf(FichaAccion("Configurar", R.drawable.i_ajustes, null) { menus().configurar() }))
        columna.hueco(dp(8))
        val i = columna.piezas.indexOfFirst { it.clave == antes }.takeIf { it >= 0 } ?: puesto.coerceIn(0, columna.piezas.lastIndex)
        columna.elegir(i, yaMismo = true)
        requestLayout()
        if (isAttachedToWindow) post { if (casa.arribaDeTodo(this)) marcar() }
    }

    private fun seccion(nombre: String, fichas: List<Pieza>) {
        columna.sumar(casa.texto(nombre, 14f, Letra.Tipo.MEDIO, Tono.TENUE), dp(20), antes = dp(20))
        columna.hueco(dp(10) - dp(ESPACIO))
        for (f in fichas.chunked(COLUMNAS)) renglon(f)
    }

    /** Un renglón a medio llenar deja el lugar vacío: todas las fichas miden lo mismo. */
    private fun renglon(fichas: List<Pieza>) =
        columna.sumarJuntas(fichas + List(COLUMNAS - fichas.size) { View(casa) }, dp(ALTO), dp(ESPACIO), antes = dp(ESPACIO))

    private fun releer() = columna.piezas.forEach { it.invalidate() }

    private fun menus() = MiCasaMenus(casa, lugarElegido())

    /** Cada ficha: ícono en un círculo (lleno de color si está prendido), nombre y un dato. */
    private abstract inner class Base(override val clave: String, icono: Int) : Pieza(casa) {
        override val radio = dp(18f)
        private val dibujo = casa.getDrawable(icono)!!.mutate()
        protected val pincel = Paint(Paint.ANTI_ALIAS_FLAG)
        private val fuerte = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.MEDIO); textSize = dp(15f); color = Tono.TEXTO }
        private val chica = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.TEXTO); textSize = dp(13f); color = conAlfa(Tono.TEXTO, 0.62f) }
        private val caja = RectF()
        private val crece = Vaiven(1f, 0.3f, 0.86f) { scaleX = it; scaleY = it }

        abstract val nombre: String
        abstract fun detalle(): String?
        open fun prendido() = false
        /** Cuánto lugar dejar a la derecha de los textos. */
        protected open val derecha = 14f
        abstract fun ok()
        open fun larga() {}

        override fun elegir(si: Boolean) { super.elegir(si); crece.ir(if (si) 1.02f else 1f) }

        protected open fun fondo(c: Canvas) {}

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val alzada = moviendo == clave
            caja.set(0f, 0f, w, h)
            pincel.color = mezclar(Fondo.actual.ficha, mezclar(Fondo.actual.ficha, 0xFFFFFFFF.toInt(), if (alzada) 0.24f else 0.12f), prendida)
            c.drawRoundRect(caja, radio, radio, pincel)
            fondo(c)
            val si = prendido()
            val r = dp(20f)
            val x = dp(16f) + r
            pincel.color = if (si) Fondo.actual.acento else 0x1FFFFFFF
            c.drawCircle(x, h / 2, r, pincel)
            val l = dp(10.5f)
            dibujo.setTint(if (si) 0xFF0B0B0F.toInt() else Tono.TEXTO)
            dibujo.setBounds((x - l).roundToInt(), (h / 2 - l).roundToInt(), (x + l).roundToInt(), (h / 2 + l).roundToInt())
            dibujo.draw(c)
            val tx = x + r + dp(13f)
            val ancho = max(1f, w - tx - dp(derecha))
            val d = detalle()
            contentDescription = listOfNotNull(nombre, d).joinToString(", ")
            val a = TextUtils.ellipsize(nombre, fuerte, ancho, TextUtils.TruncateAt.END)
            if (d == null) c.drawText(a, 0, a.length, tx, h / 2 + fuerte.textSize * 0.357f, fuerte) else {
                c.drawText(a, 0, a.length, tx, h / 2 - dp(4f), fuerte)
                val b = TextUtils.ellipsize(d, chica, ancho, TextUtils.TruncateAt.END)
                c.drawText(b, 0, b.length, tx, h / 2 + dp(15f), chica)
            }
        }
    }

    private inner class FichaAparato(val a: Aparato) : Base("a:${a.id}", if (a.esFoco) R.drawable.i_foco else R.drawable.i_enchufe) {
        override val nombre get() = a.nombre
        override fun prendido() = MiCasa.prendido(a) == true
        override fun detalle() = MiCasa.prendido(a).let { si -> if (si != null) (if (si) "Prendido" else "Apagado") else if (mirando && MiCasa.estado(a) == null) "Mirando…" else "Sin conexión" }
        override fun ok() {
            val si = MiCasa.prendido(a)
            when {
                si == null -> casa.avisos.decir(if (mirando && MiCasa.estado(a) == null) "Todavía estoy mirando cómo está" else "${a.nombre} no contesta. Fijate si tiene corriente y Wi-Fi.", R.drawable.i_info)
                a.esFoco -> menus().foco(a)
                a.deCuidado -> menus().confirmar(a, !si)
                else -> menus().ordenar(a, mapOf(a.llave to !si), a.nombre + if (si) ", apagado" else ", prendido")
            }
        }
        override fun larga() = casa.poner(Opciones(casa, lugarElegido(), a.nombre, listOf(Opcion("Cambiar de lugar", R.drawable.i_mover) { agarrar(clave) })))
    }

    private inner class FichaBoton(val b: BotonIr) : Base("b:${b.nombre}", R.drawable.i_control) {
        override val nombre get() = b.nombre
        override fun detalle(): String? = null
        override fun ok() { menus().apretar(b) }
        override fun larga() = menus().delBoton(b) { agarrar(clave) }
    }

    private inner class FichaAccion(override val nombre: String, icono: Int, private val dato: String?, val hacer: () -> Unit) : Base("x:$nombre", icono) {
        override fun detalle() = dato
        override fun ok() = hacer()
    }

    // ---------- El aire ----------

    private var cambioPendiente: Runnable? = null

    /** La ficha entera es la barra de temperatura, como la del volumen en el Centro de Control. */
    private inner class FichaAire : Base("aire", R.drawable.i_nieve) {
        private val grados = Aire.grados(casa)
        var n = Aire.puesto(casa)
        private val nivel = Vaiven(parte(), 0.26f, 1f) { invalidate() }
        private val recorte = Path()
        private val numero = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.TITULO); textSize = dp(34f); textAlign = Paint.Align.RIGHT; color = Tono.TEXTO }

        private fun parte() = n?.let { (it - grados.first() + 1f) / (grados.last() - grados.first() + 1f) } ?: 0f
        override val nombre get() = "Aire"
        override val derecha = 110f
        override fun prendido() = Aire.prendido(casa)
        override fun detalle() = when {
            n == null -> "Todavía no sé cuál es. OK para configurarlo."
            isFocused -> if (prendido()) "Izquierda y derecha cambian la temperatura. OK lo apaga." else "OK lo prende en frío, a $n°."
            else -> if (prendido()) "Prendido en frío" else "Apagado"
        }

        /** true si se ocupó de la flecha. */
        fun cambiar(paso: Int): Boolean {
            val i = grados.indexOf(n ?: return false) + paso
            if (i !in grados.indices) return false
            n = grados[i]
            nivel.ir(parte())
            invalidate()
            // Se manda al soltar las flechas: pasar de 24 a 20 es una sola orden.
            cambioPendiente?.let { this@CasaPantalla.removeCallbacks(it) }
            cambioPendiente = Runnable { cambioPendiente = null; menus().pedirAire(grados[i]) }.also { this@CasaPantalla.postDelayed(it, 600) }
            return true
        }

        override fun ok() {
            val g = n ?: return menus().delAire()
            cambioPendiente?.let { this@CasaPantalla.removeCallbacks(it) }
            cambioPendiente = null
            if (prendido() && Aire.sabeApagar(casa)) menus().apagarAire() else menus().pedirAire(g)
        }
        override fun larga() = menus().delAire()

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            recorte.reset()
            val b = dp(4f)
            recorte.addRoundRect(b, b, w - b, h - b, radio - b, radio - b, Path.Direction.CW)
        }

        override fun fondo(c: Canvas) {
            val g = n ?: return
            c.save()
            c.clipPath(recorte)
            val si = prendido()
            pincel.color = if (si) mezclar(conAlfa(Fondo.actual.acento, 0.28f), conAlfa(Fondo.actual.acento, 0.5f), prendida) else 0x1AFFFFFF
            c.drawRect(0f, 0f, mezclar(dp(4f), width - dp(4f), nivel.valor.coerceIn(0f, 1f)), height.toFloat(), pincel)
            c.restore()
            numero.alpha = if (si) 255 else 150
            c.drawText("$g°", width - dp(22f), height / 2f + numero.textSize * 0.357f, numero)
        }
    }

    // ---------- Cambiar de lugar ----------

    private fun agarrar(clave: String) {
        moviendo = clave
        casa.avisos.fijar("Movelo con las flechas. OK lo deja ahí.", R.drawable.i_mover)
        releer()
    }

    private fun soltar() {
        if (moviendo == null) return
        moviendo = null
        casa.avisos.soltar()
        releer()
    }

    private fun mover(codigo: Int) {
        val yo = moviendo ?: return
        val paso = when (codigo) { KeyEvent.KEYCODE_DPAD_LEFT -> -1; KeyEvent.KEYCODE_DPAD_RIGHT -> 1; KeyEvent.KEYCODE_DPAD_UP -> -COLUMNAS; else -> COLUMNAS }
        // Cada cosa se mueve entre las de su sección.
        val l = columna.piezas.map { it.clave }.filter { it.take(2) == yo.take(2) }.toMutableList()
        val de = l.indexOf(yo)
        val a = de + paso
        if (de < 0 || a !in l.indices) return casa.linea.topar(if (kotlin.math.abs(paso) == 1) paso * dp(200f) else 0f, if (kotlin.math.abs(paso) == 1) 0f else paso / COLUMNAS * dp(200f))
        l.add(a, l.removeAt(de))
        val resto = columna.piezas.map { it.clave }.filter { (it.startsWith("a:") || it.startsWith("b:")) && it !in l }
        MiCasa.guardarOrden(casa, l + resto)
        armar()
    }

    // ---------- Control ----------

    private fun lugarElegido(): RectF? = columna.lugarFinal()?.apply { offset(columna.left.toFloat(), columna.top.toFloat()) }

    override fun tecla(codigo: Int): Boolean {
        if (moviendo != null) { mover(codigo); return true }
        when (codigo) {
            KeyEvent.KEYCODE_DPAD_UP -> if (!columna.mover(-1)) { casa.linea.topar(0f, -dp(200f)); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (!columna.mover(1)) { casa.linea.topar(0f, dp(200f)); return true }
            else -> {
                val lado = if (codigo == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                val p = columna.pieza()
                if (if (p is FichaAire) { if (!p.cambiar(lado)) casa.linea.topar(lado * dp(200f), 0f); true } else false) return true
                if (!columna.costado(lado)) { casa.linea.topar(lado * dp(200f), 0f); return true }
            }
        }
        marcar()
        return true
    }

    override fun ok() { if (moviendo != null) soltar() else (columna.pieza() as? Base)?.ok() }
    override fun larga(): Boolean { if (moviendo == null) (columna.pieza() as? Base)?.larga(); return true }
    override fun otra(codigo: Int) = larga()

    override fun atras(): Boolean {
        if (moviendo != null) { soltar(); return true }
        if (!desdeElCentro) return false
        casa.abrirCentro()
        casa.sacar(this)
        return true
    }

    override fun marcar(saltar: Boolean) {
        val r = lugarElegido() ?: return
        casa.linea.ir(r.left, r.top, r.right, r.bottom, dp(18f), saltar = saltar)
    }

    override fun mover(p: Float) {
        alpha = p.coerceIn(0f, 1f)
        translationX = (1 - p) * dp(40f)
        casa.inicio.alejar(p)
    }

    override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val m = dp(Medida.MARGEN)
        for (v in arrayOf(titulo, ayuda)) v.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        titulo.layout(m, dp(40), m + titulo.measuredWidth, dp(40) + titulo.measuredHeight)
        val abajo = titulo.top + titulo.baseline
        ayuda.layout(r - m - ayuda.measuredWidth, abajo - ayuda.baseline, r - m, abajo - ayuda.baseline + ayuda.measuredHeight)
        val alto = b - dp(ARRIBA) - dp(28)
        columna.measure(MeasureSpec.makeMeasureSpec(r - 2 * m, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(alto, MeasureSpec.EXACTLY))
        columna.layout(m, dp(ARRIBA), r - m, dp(ARRIBA) + alto)
    }

    companion object {
        private const val ARRIBA = 100
        private const val ALTO = 72
        private const val ALTO_AIRE = 88
        private const val ESPACIO = 12
        private const val COLUMNAS = 3
        /** La que se está viendo, para que los menús le avisen cuando algo cambia. */
        @android.annotation.SuppressLint("StaticFieldLeak") // Se suelta al cerrarla.
        var abierta: CasaPantalla? = null
            private set
    }
}

/** Aprende las temperaturas del aire, una por una. Atrás la corta y guarda lo que ya aprendió. */
class PantallaAprender(casa: MainActivity, private val listo: () -> Unit) : Capa(casa) {
    @Volatile private var sigue = true
    private val numero = casa.texto("", 92f, Letra.Tipo.RELOJ)
    private val que = casa.texto("Buscando el BroadLink…", 20f, Letra.Tipo.MEDIO, renglones = 2).apply { gravity = android.view.Gravity.CENTER }
    private val ayuda = casa.texto("Apuntá al BroadLink y esperá a que cambie el número antes de apretar de nuevo.\nAtrás termina y guarda lo aprendido.", 15f, color = Tono.SUAVE, renglones = 3).apply { gravity = android.view.Gravity.CENTER }

    init {
        addView(android.widget.LinearLayout(casa).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            addView(numero)
            addView(que)
            addView(ayuda.apply { setPadding(0, dp(16), 0, 0) })
        }, LayoutParams(dp(620), LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER))
    }

    override val entera = false
    override fun mover(p: Float) { alpha = p.coerceIn(0f, 1f); casa.inicio.alejar(p) }

    override fun alAbrir() {
        setBackgroundColor(0xF2000000.toInt())
        Thread({
            val r = LinkedHashMap<String, ByteArray>()
            var falla: String? = null
            try {
                val e = MiCasa.emisor()
                when {
                    e == null -> falla = "No encuentro el BroadLink. Fijate si está enchufado y en el mismo Wi-Fi."
                    e.bloqueado -> falla = "En la app de BroadLink, apagá «Bloquear dispositivo»."
                    else -> {
                        var anterior: ByteArray? = null
                        for (n in DESDE..HASTA) {
                            val b = esperar(e, "$n°", "Apretá subir una vez, hasta $n°", anterior) ?: break
                            r["$n"] = b
                            anterior = b
                        }
                        if (r.size == HASTA - DESDE + 1) esperar(e, "Apagar", "Ahora apretá el botón que lo apaga", anterior)?.let { r["apagar"] = it }
                    }
                }
            } catch (x: Exception) {
                if (r.isEmpty()) falla = "El BroadLink dejó de contestar. Probá de nuevo."
            }
            if (r.size >= 2) Aire.guardar(casa, r)
            casa.runOnUiThread {
                casa.avisos.decir(falla ?: if (r.size >= 2) "Listo, aprendí ${r.size - if ("apagar" in r) 1 else 0} temperaturas" else "No me llegó ninguna temperatura. Probá más cerca del BroadLink.", if (r.size >= 2) R.drawable.i_check else R.drawable.i_aviso)
                if (sigue) casa.sacar(this)
                listo()
            }
        }, "casa-aprender").start()
    }

    /** Un código distinto del anterior. null: lo cortaron o pasó un minuto sin nada. */
    private fun esperar(e: BroadLink.Emisor, grande: String, texto: String, anterior: ByteArray?): ByteArray? {
        casa.runOnUiThread { numero.text = grande; que.text = texto }
        val fin = System.currentTimeMillis() + 60_000
        while (sigue && System.currentTimeMillis() < fin) {
            val b = BroadLink.aprender(e, fin - System.currentTimeMillis()) { sigue } ?: return null
            if (anterior == null || !Aire.iguales(anterior, b)) return b
            casa.runOnUiThread { que.text = "Ese es el mismo de antes. $texto" }
        }
        return null
    }

    override fun alCerrar() { sigue = false }
    override fun tecla(codigo: Int) = codigo != KeyEvent.KEYCODE_BACK
    override fun ok() {}
    override fun marcar(saltar: Boolean) = casa.linea.apagar()

    companion object { const val DESDE = 18; const val HASTA = 28 }
}
