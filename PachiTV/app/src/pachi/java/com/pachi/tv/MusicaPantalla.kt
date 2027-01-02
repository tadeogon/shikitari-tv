package com.pachi.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.Choreographer
import android.view.KeyEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Música en pantalla: si suena música y no se toca el control por 10 segundos, el tema ocupa toda la tele.
 * El avance del tema es la línea de Ziota, estirada de lado a lado. Con la tapa del disco, el fondo toma sus colores;
 * sin tapa (Spotify en el Fire Stick no la manda), el nombre del tema se escribe enorme sobre tu fondo.
 * Abajo pone o saca la letra ([Karaoke]) y arriba la ajusta: con letra, el tema se acomoda a la izquierda y la letra corre a la derecha.
 *
 * Si se lo prende, se mueve al ritmo ([Ritmo]): la tapa late con el bombo y la línea del avance se vuelve barras que suben y bajan.
 *
 * Para no marcar la tele, todo se corre un poco cada minuto.
 */
class MusicaPantalla(casa: MainActivity) : Capa(casa) {

    private val musica = casa.musica
    private val colores = Colores(casa)
    private val halo = Halo(casa)
    private val disco = Disco(casa)
    private val barras = Barras(casa)
    private val ritmo = Ritmo(casa)
    private val ajustes = casa.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    private val dibujo = Dibujo(casa)
    /** La letra va en su propia vista: es lo único que se vuelve a dibujar seguido. */
    private val letra = object : View(casa) {
        override fun onDraw(c: Canvas) = dibujo.dibujarLetra(c)
    }
    private val todo = android.widget.FrameLayout(casa).apply { addView(halo); addView(disco); addView(dibujo, llenar()); addView(barras); addView(letra, llenar()) }
    private val hora = Hora(casa, 22f, Letra.Tipo.TITULO).apply { alpha = 0.7f; deUnaCapa() }
    private var segundos = 0
    private val alCambiar: () -> Unit = { dibujo.leer() }

    private val tic = object : Runnable {
        override fun run() {
            hora.poner(Hora.ahora(casa))
            dibujo.repasar()
            if (++segundos % 60 == 0) {
                todo.animate().translationX(Random.nextInt(-dp(16), dp(16)).toFloat()).translationY(Random.nextInt(-dp(12), dp(12)).toFloat()).setDuration(4000).start()
            }
            postDelayed(this, 1000)
        }
    }

    /**
     * Un solo reloj para lo que se mueve: 30 veces por segundo el ritmo, 20 la letra, 10 los colores. Quieto o atrás de otra app, casi nada.
     * Va con los cuadros de la tele (uno de cada dos, de cada tres…): con un reloj suelto, unos duraban más que otros.
     */
    private val mover = object : Choreographer.FrameCallback {
        override fun doFrame(ahora: Long) {
            val vivo = MainActivity.adelante && musica.sonando && !Motor.quieto
            val conRitmo = conBarras
            if (vivo) { colores.mover(); if (dibujo.hayLetra) letra.invalidate() }
            if (conRitmo) bailar()
            // Medio cuadro menos, para caer siempre en el mismo.
            reloj.postFrameCallbackDelayed(this, (if (!vivo) 500L else if (conRitmo) 33L else if (dibujo.hayLetra) 50L else 100L) - 8)
        }
    }

    private val reloj = Choreographer.getInstance()
    private var ultimoPaso = 0L

    /** Un paso al ritmo. La tapa, el halo y los colores solo se agrandan o se aclaran; lo único que se dibuja son las barras. */
    private fun bailar() {
        val ahora = SystemClock.uptimeMillis()
        ritmo.avanzar(((ahora - ultimoPaso) / 1000f).coerceIn(0.01f, 0.1f))
        ultimoPaso = ahora
        val g = ritmo.golpe
        disco.latir(1 + 0.035f * g)
        halo.latir(g)
        colores.alpha = 0.78f + 0.22f * g
        barras.invalidate()
    }

    /** Las barras ocupan el lugar de la línea del avance. */
    private val conBarras get() = ritmo.andando && !ritmo.mudo

    private fun quieta() {
        ritmo.parar()
        disco.latir(1f)
        halo.latir(0f)
        colores.alpha = 1f
        barras.invalidate()
    }

    private val conRitmo get() = Ritmo.prendido(casa)

    private fun alternarRitmo() {
        if (conRitmo) {
            Ritmo.prender(casa, false)
            quieta()
        } else {
            Ritmo.prender(casa, true)
            if (!Ritmo.permitido(casa)) return casa.pedirRitmo()
            if (!ritmo.arrancar()) casa.avisos.decir("Esta tele no deja seguir el ritmo", R.drawable.i_aviso)
        }
        dibujo.refrescarPanel()
        dibujo.invalidate()
    }

    /** La persona contestó el cartel del permiso de audio. */
    fun contestaronPermiso() {
        if (Ritmo.permitido(casa) && !ritmo.arrancar()) casa.avisos.decir("Esta tele no deja seguir el ritmo", R.drawable.i_aviso)
        dibujo.refrescarPanel()
        dibujo.invalidate()
    }

    init {
        // Los números de la hora se pasan apenas de su lugar: que no los recorte.
        clipChildren = false
        todo.clipChildren = false
        disco.medir(dp(LADO), dp(LADO))
        halo.medir(dp(LADO) * 2, dp(LADO) * 2)
        barras.medir(resources.displayMetrics.widthPixels - dp(192), dp(ALTO_BARRAS))
        addView(colores)
        addView(todo, llenar())
        addView(hora)
        hora.poner(Hora.ahora(casa), false)
        dibujo.leer()
    }

    override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
        colores.layout(0, 0, r + dp(160), b + dp(108))
        todo.measure(MeasureSpec.makeMeasureSpec(r, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(b, MeasureSpec.EXACTLY))
        todo.layout(0, 0, r, b)
        hora.measure(0, 0)
        hora.layout(r - dp(Medida.MARGEN) - hora.measuredWidth, dp(32), r - dp(Medida.MARGEN), dp(32) + hora.measuredHeight)
    }

    override val entera = true

    override fun mover(p: Float) {
        alpha = p.coerceIn(0f, 1f)
        casa.inicio.alejar(p)
        abierta = p
        oscurecer()
    }

    private var abierta = 0f

    /** Con los colores de la tapa, el fondo de Ziota queda tapado: se apaga del todo y la tele pinta una pantalla entera menos. */
    private fun oscurecer() = casa.escena.anochecer(abierta * if (colores.imagen != null) 1f else 0.4f)

    override fun alAbrir() {
        dibujo.avisar()
        musica.alCambiar += alCambiar
        if (conRitmo) ritmo.arrancar()
        post(tic)
        reloj.postFrameCallback(mover)
    }

    override fun alCerrar() {
        musica.alCambiar -= alCambiar
        removeCallbacks(tic)
        reloj.removeFrameCallback(mover)
        quieta()
    }

    override fun marcar(saltar: Boolean) = casa.linea.apagar()

    override fun tecla(codigo: Int): Boolean {
        when (codigo) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { musica.anterior(); dibujo.pulsar(0) }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { musica.siguiente(); dibujo.pulsar(2) }
            KeyEvent.KEYCODE_DPAD_DOWN -> dibujo.alternarLetra()
            KeyEvent.KEYCODE_DPAD_UP -> dibujo.ajustar()
            else -> casa.sacar(this)
        }
        return true
    }

    override fun ok() { musica.alternar(); dibujo.pulsar(1) }
    override fun larga(): Boolean { dibujo.ajustar(); return true }
    override fun otra(codigo: Int): Boolean { casa.sacar(this); return true }

    /** Los colores de la tapa, que van y vienen despacito. Al moverse no se vuelve a dibujar: la tele solo la corre. */
    private inner class Colores(c: Context) : View(c) {
        private val pintura = Paint(Paint.FILTER_BITMAP_FLAG)
        var imagen: Bitmap? = null
            set(b) { field = b; invalidate() }
        fun mover() {
            val vuelta = SystemClock.uptimeMillis() % 48_000 / 48_000.0 * 2 * PI
            translationX = -dp(20f) - dp(60f) * (1 + sin(vuelta).toFloat())
            translationY = -dp(20f) - dp(34f) * (1 + sin(vuelta * 2).toFloat())
        }
        override fun onDraw(c: Canvas) { imagen?.let { c.drawBitmap(it, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), pintura) } }
    }

    /** Una vista de tamaño fijo que se lleva a su lugar sin volver a dibujarla. */
    private abstract inner class Movil(c: Context) : View(c) {
        private var ancho = 0
        private var alto = 0
        fun medir(w: Int, h: Int) { ancho = w; alto = h }
        private var puesto: List<Any?> = emptyList()
        /** El lugar se decide mientras [Dibujo] se dibuja: el cambio se hace recién después, porque en el medio la tele lo perdería. */
        protected fun acomodar(vararg lugar: Any?, hacer: () -> Unit) {
            val l = lugar.toList()
            if (l == puesto) return
            puesto = l
            post { if (puesto == l) { hacer(); invalidate() } }
        }
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(ancho, alto)
        override fun hasOverlappingRendering() = false
    }

    /** La tapa. */
    private inner class Disco(c: Context) : Movil(c) {
        private val pintura = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private var tapa: Bitmap? = null
        private var tamano = 1f
        private var latido = 1f
        fun poner(t: Bitmap?, x: Float, y: Float, lado: Float) = acomodar(t, x, y, lado) {
            tapa = t
            pintura.shader = null
            val total = dp(LADO).toFloat()
            tamano = lado / total
            translationX = x - (total - lado) / 2
            translationY = y - (total - lado) / 2
            latir(latido)
        }
        fun latir(f: Float) { latido = f; scaleX = tamano * f; scaleY = tamano * f }
        override fun onDraw(c: Canvas) {
            val t = tapa ?: return
            val w = width.toFloat()
            if (pintura.shader == null) pintura.shader = BitmapShader(t, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                val e = w / min(t.width, t.height)
                setLocalMatrix(Matrix().apply { setScale(e, e); postTranslate((w - t.width * e) / 2, (w - t.height * e) / 2) })
            }
            c.drawRoundRect(0f, 0f, w, w, dp(16f), dp(16f), pintura)
        }
    }

    /** La luz que sale de atrás de la tapa con cada golpe. */
    private inner class Halo(c: Context) : Movil(c) {
        private val pintura = Paint(Paint.FILTER_BITMAP_FLAG)
        /** Dibujada una sola vez, chiquita: estirada se ve igual y no hay que calcular la luz en cada cuadro. */
        private val dibujo by lazy {
            val r = 96f
            val luz = Fondo.actual.luz
            Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888).also {
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                p.shader = android.graphics.RadialGradient(r, r, r, intArrayOf(conAlfa(luz[1], 0.9f), conAlfa(luz[1], 0.55f), 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
                Canvas(it).drawCircle(r, r, r, p)
            }
        }
        private var tamano = 1f
        private var hay = false
        init { alpha = 0f }
        fun poner(cx: Float, cy: Float, lado: Float, si: Boolean) = acomodar(cx, cy, lado, si) {
            hay = si
            tamano = lado / dp(LADO)
            translationX = cx - dp(LADO)
            translationY = cy - dp(LADO)
        }
        fun latir(g: Float) {
            // Casi apagada no se ve, pero la tele igual la pintaría.
            alpha = if (hay && g > 0.03f) 0.6f * g else 0f
            scaleX = tamano * (0.9f + 0.1f * g)
            scaleY = scaleX
        }
        override fun onDraw(c: Canvas) {
            c.drawBitmap(dibujo, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), pintura)
        }
    }

    /** Las barras del sonido. Van en lugar de la línea del avance: las pintadas son lo que ya sonó. */
    private inner class Barras(c: Context) : Movil(c) {
        private val pintura = Paint(Paint.ANTI_ALIAS_FLAG)
        private var largo = 0f
        private var alto = 0f
        fun poner(x: Float, y: Float, largo: Float, alto: Float) = acomodar(x, y, largo, alto) {
            translationX = x
            translationY = y - dp(ALTO_BARRAS) / 2f
            this.largo = largo
            this.alto = alto
            val luz = Fondo.actual.luz
            pintura.shader = LinearGradient(0f, 0f, max(1f, largo), 0f, intArrayOf(luz[luz.size / 2], luz[luz.size / 3], luz[1], luz[0]), null, Shader.TileMode.CLAMP)
        }
        override fun onDraw(c: Canvas) {
            if (!conBarras || largo <= 0f) return
            val paso = largo / Ritmo.CUANTAS
            val ancho = paso * 0.5f
            val medio = height / 2f
            val va = musica.progreso()?.let { it.first / it.second.toFloat() * Ritmo.CUANTAS } ?: Ritmo.CUANTAS.toFloat()
            for (i in 0 until Ritmo.CUANTAS) {
                // En silencio queda un puntito: la fila nunca desaparece.
                val h = max(ancho, ritmo.barras[i] * alto) / 2
                val x = i * paso + (paso - ancho) / 2
                // La que está sonando se va prendiendo de a poco.
                pintura.alpha = mezclar(56f, 255f, (va - i).coerceIn(0f, 1f)).toInt()
                c.drawRoundRect(x, medio - h, x + ancho, medio + h, ancho / 2, ancho / 2, pintura)
            }
        }
    }

    private inner class Dibujo(c: Context) : View(c) {
        private var titulo = ""
        private var artista = ""
        private var tapa: Bitmap? = null
        private val letraTitulo = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(c, Letra.Tipo.TITULO); color = Tono.TEXTO }
        private val letraArtista = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(c, Letra.Tipo.TEXTO); color = Tono.SUAVE }
        private val letraTiempo = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(c, Letra.Tipo.MEDIO); color = Tono.TENUE; textSize = dp(14f) }
        private val letraCanto = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(c, Letra.Tipo.TITULO); color = Tono.TEXTO; textSize = dp(28f) }
        private val pincel = Paint(Paint.ANTI_ALIAS_FLAG)
        private val linea = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = dp(3f) }
        private val brillo = Paint(Paint.ANTI_ALIAS_FLAG)
        private val controles = arrayOf(R.drawable.i_anterior_lleno, R.drawable.i_pausa_lleno, R.drawable.i_siguiente_lleno, R.drawable.i_play_lleno).map { c.getDrawable(it)!!.mutate() }
        private val cambio = Vaiven(1f, 0.6f, 1f) { invalidate(); letra.invalidate() }
        private var pulsado = -1
        private val pulso = Vaiven(0f, 0.9f, 1f) { invalidate() }

        /** El nombre del tema ya armado, y para qué lugar: si cambia el lugar (llegó la tapa, apareció la letra), se arma de nuevo. */
        private var renglones: StaticLayout? = null
        private var armadoPara: List<Any?> = emptyList()

        // ---------- La letra ----------
        private var conLetra = ajustes.getBoolean(VER_LETRA, true)
        private var hallada: Karaoke.Letra? = null
        private var canto: List<Karaoke.Renglon> = emptyList()
        private var paso = 75f
        private var cantoArmado: List<StaticLayout> = emptyList()
        /** De qué tema es la letra que se pidió. */
        private var pedida: String? = null
        private var buscando = false
        private var sinRed = false
        private var pistaHasta = 0L
        private val corrido = Vaiven(0f, 0.7f, 1f, 0.3f) { letra.invalidate() }
        private var actual = -2
        val hayLetra get() = conLetra && canto.isNotEmpty() && musica.posicion() != null

        fun pulsar(i: Int) { pulsado = i; pulso.poner(1f); pulso.ir(0f) }

        fun repasar() {
            pedirLetra()
            invalidate()
            letra.invalidate()
        }

        /** Muestra por unos segundos qué hace el botón de abajo. */
        fun avisar() { pistaHasta = SystemClock.uptimeMillis() + 7000; invalidate() }

        fun alternarLetra() {
            conLetra = !conLetra
            ajustes.edit().putBoolean(VER_LETRA, conLetra).apply()
            if (conLetra && sinRed) pedida = null
            actual = -2
            cambio.poner(0f)
            cambio.ir(1f)
            pedirLetra()
            avisar()
        }

        private fun pedirLetra() {
            if (!conLetra || artista.isBlank() || musica.dormida) return
            val dura = musica.progreso()?.second ?: 0L
            val cual = "$titulo|$artista|${dura / 1000}"
            if (cual == pedida) return
            pedida = cual
            olvidarLetra()
            buscando = true
            sinRed = false
            Karaoke.buscar(casa, titulo, musica.artista, musica.disco, dura) { l ->
                if (pedida != cual) return@buscar
                buscando = false
                sinRed = l == null
                hallada = l
                armarCanto()
                if (canto.isNotEmpty()) { cambio.poner(0f); cambio.ir(1f) } else avisar()
                invalidate()
            }
        }

        private fun olvidarLetra() { hallada = null; canto = emptyList() }

        private fun armarCanto() {
            canto = hallada?.renglones ?: emptyList()
            cantoArmado = canto.map { parrafo(it.texto.ifEmpty { "· · ·" }, letraCanto, dp(ANCHO_LETRA), 1.1f) }
            paso = Karaoke.paso(canto)
            actual = -2
        }

        private var panel: Opciones? = null
        fun refrescarPanel() { panel?.let { if (casa.arribaDeTodo(it)) it.actualizar(opciones()) } }
        private fun hacer(que: (Karaoke.Letra) -> Unit) { hallada?.let(que); refrescarPanel() }

        /** El panel de esta pantalla: el ritmo y la letra de este tema. Se abre al costado, con la música andando. */
        fun ajustar() {
            val x = width - dp(64f) - dp(ANCHO_LETRA)
            val p = Opciones(casa, RectF(x - dp(16f), dp(76f), width - dp(40f), height - dp(40f)), "Ajustar esta pantalla", opciones(), if (hayLetra) "Lo que le cambies a la letra queda guardado para este tema." else null, ancho = 320)
            panel = p
            casa.poner(p)
        }

        private fun opciones(): List<Opcion> {
            val baile = Opcion("Moverse al ritmo", R.drawable.i_musica, if (!conRitmo) "No" else if (ritmo.mudo) "No llega sonido" else "Sí", queda = true) { alternarRitmo() }
            val l = hallada?.takeIf { hayLetra } ?: return listOf(baile)
            val s = String.format(java.util.Locale("es", "AR"), "%.1f s", abs(l.corrida) / 1000f)
            return listOfNotNull(
                baile,
                Opcion("Adelantar la letra", R.drawable.i_adelante, if (l.corrida > 0) "+$s" else null, queda = true) { hacer { it.correr(500) } },
                Opcion("Atrasar la letra", R.drawable.i_reloj, if (l.corrida < 0) "−$s" else null, queda = true) { hacer { it.correr(-500) } },
                if (l.versiones.size > 1) Opcion("Probar otra letra", R.drawable.i_reiniciar, "${l.cual + 1} de ${l.versiones.size}", queda = true) { hacer { it.otra(); armarCanto() } } else null,
                Opcion("Dejar la letra como vino", R.drawable.i_check, queda = true) { hacer { it.correr(0) } },
            )
        }

        private fun pista() = when {
            !conLetra -> "Abajo: poner la letra. Arriba: más opciones"
            canto.isNotEmpty() && musica.posicion() == null -> "La app no dice por dónde va el tema. Arriba: más opciones"
            canto.isNotEmpty() -> "Abajo: sacar la letra. Arriba: más opciones"
            buscando -> "Buscando la letra… Arriba: más opciones"
            sinRed -> "No pude buscar la letra. Arriba: más opciones"
            else -> "No encontré la letra de este tema. Arriba: más opciones"
        }

        fun leer() {
            val otro = musica.titulo != titulo || musica.artista != artista
            titulo = musica.titulo
            artista = listOfNotNull(musica.artista.takeIf { it.isNotBlank() }, musica.nombreDeLaApp()?.takeIf { musica.artista.isBlank() }).firstOrNull() ?: ""
            contentDescription = "Suena $titulo, $artista"
            if (musica.tapa !== tapa) {
                tapa = musica.tapa
                colores.imagen = tapa?.let { ambientar(it) }
                oscurecer()
            }
            if (otro) {
                pedida = null
                olvidarLetra()
                cambio.poner(0f)
                cambio.ir(1f)
            }
            pedirLetra()
            invalidate()
        }

        /** Los colores de la tapa, muy borrosos y oscuros, para llenar la pantalla. */
        private fun ambientar(b: Bitmap): Bitmap? = try {
            val chica = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888)
            val e = 64f / b.width
            Canvas(chica).drawBitmap(b, null, RectF(0f, (36 - b.height * e) / 2, 64f, (36 + b.height * e) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            Borroso.aplicar(chica, 9, 3)
            Canvas(chica).drawColor(0x9E000000.toInt())
            chica
        } catch (e: Throwable) {
            null
        }

        /** El nombre del tema, lo más grande que entre en [tope] renglones. Si ni chico entra, se corta con «…». */
        private fun armar(ancho: Int, tope: Int, tamanos: FloatArray): StaticLayout {
            for (t in tamanos) {
                letraTitulo.textSize = dp(t)
                val s = parrafo(titulo, letraTitulo, ancho, 1.04f)
                if (s.lineCount <= tope && (0 until s.lineCount).all { s.getLineWidth(it) <= ancho } && !cortaPalabras(s)) return s
            }
            var corto = titulo
            var s = parrafo(corto, letraTitulo, ancho, 1.04f)
            while (s.lineCount > tope && corto.length > 1) {
                corto = corto.substring(0, min(corto.length - 1, s.getLineEnd(tope - 1))).trimEnd()
                s = parrafo("$corto…", letraTitulo, ancho, 1.04f)
            }
            return s
        }

        private fun cortaPalabras(s: StaticLayout) = (0 until s.lineCount - 1).any { i ->
            val f = s.getLineEnd(i)
            f in 1 until titulo.length && !titulo[f - 1].isWhitespace() && titulo[f - 1] != '-'
        }

        private fun nombre(ancho: Float, tope: Int, tamanos: FloatArray): StaticLayout {
            val para = listOf(titulo, ancho, tope, tamanos[0])
            renglones?.let { if (armadoPara == para) return it }
            return armar(ancho.toInt(), tope, tamanos).also { renglones = it; armadoPara = para; tamanoArmado = letraTitulo.textSize }
        }
        private var tamanoArmado = 0f

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val ahora = SystemClock.uptimeMillis()
            val q = cambio.valor.coerceIn(0f, 1f)
            val conLetra = hayLetra
            if (conLetra) alCostado(c, h, q) else grande(c, w, h, q)

            // Al usar el control, muestra qué hizo.
            if (pulso.valor > 0.01f && pulsado >= 0) {
                val d = if (pulsado == 1 && musica.sonando) controles[3] else controles[pulsado]
                val v = pulso.valor
                val l = dp(20f) * (1 + (1 - v) * 0.25f)
                val x = if (conLetra) dp(64f) + dp(ANCHO_COSTADO) / 2 else w / 2
                d.setTint(conAlfa(Tono.TEXTO, min(1f, v * 1.6f)))
                d.setBounds((x - l).toInt(), (h - dp(58f) - l).toInt(), (x + l).toInt(), (h - dp(58f) + l).toInt())
                d.draw(c)
            } else if (ahora < pistaHasta) {
                letraTiempo.textAlign = Paint.Align.LEFT
                letraTiempo.alpha = (min(1f, (pistaHasta - ahora) / 600f) * 148).toInt()
                c.drawText(pista(), dp(if (conLetra) 64f else 96f), h - dp(30f), letraTiempo)
                letraTiempo.alpha = 148
            }
        }

        fun dibujarLetra(c: Canvas) { if (hayLetra) cantar(c, width.toFloat(), height.toFloat(), cambio.valor.coerceIn(0f, 1f)) }

        /** Sin letra: la tapa grande y el tema al lado; sin tapa, el nombre enorme. */
        private fun grande(c: Canvas, w: Float, h: Float, q: Float) {
            val der = w - dp(96f)
            var izq = dp(96f)
            val t = tapa
            if (t != null) {
                val lado = dp(LADO).toFloat()
                disco(t, izq, (h - lado) / 2 - dp(8f), lado)
                izq += lado + dp(48f)
            } else disco(null, 0f, 0f, 0f)
            letraArtista.textSize = dp(21f)
            val s = nombre(der - izq, if (t != null) 4 else 3, if (t != null) floatArrayOf(46f, 40f, 34f, 29f, 25f, 22f) else floatArrayOf(84f, 72f, 62f, 52f, 44f, 36f, 30f))
            val alto = s.height + dp(12f) + letraArtista.textSize + if (musica.progreso() != null) dp(64f) else dp(24f)
            datos(c, s, izq, der, (h - alto) / 2 - dp(if (t != null) 8f else 4f), q, dp(44f))
        }

        /** Con letra: todo el tema en una columna a la izquierda. */
        private fun alCostado(c: Canvas, h: Float, q: Float) {
            val izq = dp(64f)
            val der = izq + dp(ANCHO_COSTADO)
            val t = tapa
            letraArtista.textSize = dp(17f)
            val s = nombre(der - izq, 4, if (t != null) floatArrayOf(25f, 22f, 19f, 17f) else floatArrayOf(36f, 32f, 28f, 24f, 20f))
            val alto = s.height + dp(8f) + letraArtista.textSize + if (musica.progreso() != null) dp(56f) else dp(24f)
            val lado = if (t != null) dp(208f) else 0f
            var y = (h - alto - lado - if (t != null) dp(20f) else 0f) / 2
            disco(t, izq, y, lado)
            if (t != null) y += lado + dp(20f)
            datos(c, s, izq, der, y, q, dp(34f))
        }

        private fun disco(t: Bitmap?, x: Float, y: Float, lado: Float) {
            disco.poner(t, x, y, lado)
            halo.poner(x + lado / 2, y + lado / 2, lado, t != null)
        }

        /** Nombre, artista y avance, desde [arriba]. */
        private fun datos(c: Canvas, s: StaticLayout, izq: Float, der: Float, arriba: Float, q: Float, hueco: Float) {
            val p = musica.progreso()
            var y = arriba
            letraTitulo.textSize = tamanoArmado
            letraTitulo.alpha = (q * 255).toInt()
            c.save()
            c.translate(izq + (1 - q) * dp(26f), y)
            s.draw(c)
            c.restore()
            y += s.height + dp(10f) + letraArtista.textSize
            letraArtista.alpha = (q * 199).toInt()
            val a = TextUtils.ellipsize(artista, letraArtista, der - izq, TextUtils.TruncateAt.END)
            c.drawText(a, 0, a.length, izq + (1 - q) * dp(38f), y, letraArtista)

            // El avance: la línea de Ziota.
            if (p == null) barras.poner(izq, y + hueco, der - izq, dp(ALTO_BARRAS - 4).toFloat())
            if (p != null) {
                y += hueco
                barras.poner(izq, y, der - izq, dp(ALTO_BARRAS - 4).toFloat())
                if (!conBarras) {
                    val f = (p.first / p.second.toFloat()).coerceIn(0f, 1f)
                    pincel.shader = null
                    pincel.color = 0x2EFFFFFF
                    c.drawRoundRect(izq, y - dp(1f), der, y + dp(1f), dp(1f), dp(1f), pincel)
                    val x = izq + (der - izq) * f
                    val luz = Fondo.actual.luz
                    linea.shader = LinearGradient(izq, 0f, max(x, izq + 1), 0f, intArrayOf(luz[luz.size / 2], luz[luz.size / 3], luz[1], luz[0]), null, Shader.TileMode.CLAMP)
                    c.drawLine(izq, y, x, y, linea)
                    brillo.shader = android.graphics.RadialGradient(x, y, dp(20f), conAlfa(luz[1], 0.5f), 0x00000000, Shader.TileMode.CLAMP)
                    c.drawCircle(x, y, dp(20f), brillo)
                    pincel.color = Tono.TEXTO
                    c.drawCircle(x, y, dp(4.5f), pincel)
                }
                val bajo = dp(if (conBarras) 34f else 28f)
                letraTiempo.textAlign = Paint.Align.LEFT
                c.drawText(if (musica.sonando) minutos(p.first) else "En pausa", izq, y + bajo, letraTiempo)
                letraTiempo.textAlign = Paint.Align.RIGHT
                c.drawText(minutos(p.second), der, y + bajo, letraTiempo)
            } else if (!musica.sonando) {
                letraTiempo.textAlign = Paint.Align.LEFT
                c.drawText("En pausa", izq, y + dp(34f), letraTiempo)
            }
        }

        /** La letra: el renglón de ahora se va pintando mientras se canta. */
        private fun cantar(c: Canvas, w: Float, h: Float, q: Float) {
            val pos = (musica.posicion() ?: return) + ANTES + (hallada?.corrida ?: 0)
            val i = canto.indexOfLast { it.desde <= pos }
            val x = w - dp(64f) - dp(ANCHO_LETRA)
            val hueco = dp(20f)
            if (i != actual) {
                var arriba = 0f
                for (k in 0 until max(i, 0)) arriba += cantoArmado[k].height + hueco
                arriba += cantoArmado[max(i, 0)].height / 2f
                // De un renglón al otro se desliza; si se saltó a otra parte del tema, va directo.
                if (actual == -2 || abs(i - actual) > 3) corrido.poner(arriba) else corrido.ir(arriba)
                actual = i
            }
            val medio = h * 0.5f
            var y = medio - corrido.valor
            for (k in canto.indices) {
                val s = cantoArmado[k]
                val centro = y + s.height / 2f
                // Arriba y abajo se pierde de a poco: no pasa por encima de la hora.
                val lejos = abs(centro - medio) / (h * 0.40f)
                if (lejos < 1f) {
                    c.save()
                    c.translate(x + (1 - q) * dp(26f), y)
                    letraCanto.color = conAlfa(Tono.TEXTO, q * (if (k == i) 0.42f else 0.34f) * (1 - lejos * lejos))
                    s.draw(c)
                    if (k == i) {
                        letraCanto.color = conAlfa(Tono.TEXTO, q)
                        pintar(c, s, cuanto(k, pos))
                    }
                    c.restore()
                }
                y += s.height + hueco
            }
        }

        /** Qué parte del renglón ya se cantó. Se sabe cuándo empieza, no cada palabra: si después hay un silencio largo, se calcula por el largo. */
        private fun cuanto(k: Int, pos: Long): Float {
            val r = canto[k]
            val hasta = canto.getOrNull(k + 1)?.desde ?: (r.desde + 4000)
            val dura = min((hasta - r.desde) * 0.92f, 400f + r.texto.length * paso).coerceAtLeast(1f)
            return ((pos - r.desde) / dura).coerceIn(0f, 1f)
        }

        private fun pintar(c: Canvas, s: StaticLayout, f: Float) {
            var queda = (0 until s.lineCount).sumOf { s.getLineWidth(it).toDouble() }.toFloat() * f
            for (l in 0 until s.lineCount) {
                if (queda <= 0f) return
                val ancho = s.getLineWidth(l)
                c.save()
                c.clipRect(0f, s.getLineTop(l).toFloat(), if (queda >= ancho) s.width.toFloat() else queda, s.getLineBottom(l).toFloat())
                s.draw(c)
                c.restore()
                queda -= ancho
            }
        }

        private fun minutos(ms: Long) = "${ms / 60000}:${(ms / 1000 % 60).toString().padStart(2, '0')}"
    }

    companion object {
        const val PEDIDO_RITMO = 9
        private const val LADO = 296
        private const val ALTO_BARRAS = 32
        private const val VER_LETRA = "musica_letra"
        /** Se prende apenas antes de que se cante, para llegar a leerla. */
        private const val ANTES = 250L
        private const val ANCHO_COSTADO = 272f
        private const val ANCHO_LETRA = 500
    }
}
