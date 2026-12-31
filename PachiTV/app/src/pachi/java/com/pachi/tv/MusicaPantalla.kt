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
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Música en pantalla: si suena música y no se toca el control por 10 segundos, el tema ocupa toda la tele.
 * El avance del tema es la línea de Ziota, estirada de lado a lado. Con la tapa del disco, el fondo toma sus colores;
 * sin tapa (Spotify en el Fire Stick no la manda), el nombre del tema se escribe enorme sobre tu fondo.
 *
 * Para no marcar la tele, todo se corre un poco cada minuto.
 */
class MusicaPantalla(casa: MainActivity) : Capa(casa) {

    private val musica = casa.musica
    private val dibujo = Dibujo(casa)
    private val hora = Hora(casa, 22f, Letra.Tipo.TITULO).apply { alpha = 0.7f }
    private var segundos = 0
    private val alCambiar: () -> Unit = { dibujo.leer() }

    private val tic = object : Runnable {
        override fun run() {
            hora.poner(Hora.ahora(casa))
            dibujo.invalidate()
            if (++segundos % 60 == 0) {
                dibujo.animate().translationX(Random.nextInt(-dp(16), dp(16)).toFloat()).translationY(Random.nextInt(-dp(12), dp(12)).toFloat()).setDuration(4000).start()
            }
            postDelayed(this, 1000)
        }
    }

    init {
        addView(dibujo, llenar())
        addView(hora)
        hora.poner(Hora.ahora(casa), false)
        dibujo.leer()
    }

    override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
        dibujo.layout(0, 0, r, b)
        hora.measure(0, 0)
        hora.layout(r - dp(Medida.MARGEN) - hora.measuredWidth, dp(32), r - dp(Medida.MARGEN), dp(32) + hora.measuredHeight)
    }

    override val entera = true

    override fun mover(p: Float) {
        alpha = p.coerceIn(0f, 1f)
        casa.inicio.alejar(p)
        casa.escena.anochecer(p * 0.4f)
    }

    override fun alAbrir() {
        musica.alCambiar += alCambiar
        post(tic)
    }

    override fun alCerrar() {
        musica.alCambiar -= alCambiar
        removeCallbacks(tic)
    }

    override fun marcar(saltar: Boolean) = casa.linea.apagar()

    override fun tecla(codigo: Int): Boolean {
        when (codigo) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { musica.anterior(); dibujo.pulsar(0) }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { musica.siguiente(); dibujo.pulsar(2) }
            else -> casa.sacar(this)
        }
        return true
    }

    override fun ok() { musica.alternar(); dibujo.pulsar(1) }
    override fun otra(codigo: Int): Boolean { casa.sacar(this); return true }

    private inner class Dibujo(c: Context) : View(c) {
        private var titulo = ""
        private var artista = ""
        private var tapa: Bitmap? = null
        private var ambiente: Bitmap? = null
        private val letraTitulo = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(c, Letra.Tipo.TITULO); color = Tono.TEXTO }
        private val letraArtista = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(c, Letra.Tipo.TEXTO); color = Tono.SUAVE; textSize = dp(21f) }
        private val letraTiempo = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(c, Letra.Tipo.MEDIO); color = Tono.TENUE; textSize = dp(14f) }
        private val pincel = Paint(Paint.ANTI_ALIAS_FLAG)
        private val pinturaTapa = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val linea = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = dp(3f) }
        private val brillo = Paint(Paint.ANTI_ALIAS_FLAG)
        private val controles = arrayOf(R.drawable.i_anterior_lleno, R.drawable.i_pausa_lleno, R.drawable.i_siguiente_lleno, R.drawable.i_play_lleno).map { c.getDrawable(it)!!.mutate() }
        private var renglones: StaticLayout? = null
        private val cambio = Vaiven(1f, 0.6f, 1f) { invalidate() }
        private var pulsado = -1
        private val pulso = Vaiven(0f, 0.9f, 1f) { invalidate() }

        fun pulsar(i: Int) { pulsado = i; pulso.poner(1f); pulso.ir(0f) }

        fun leer() {
            val otro = musica.titulo != titulo || musica.artista != artista
            titulo = musica.titulo
            artista = listOfNotNull(musica.artista.takeIf { it.isNotBlank() }, musica.nombreDeLaApp()?.takeIf { musica.artista.isBlank() }).firstOrNull() ?: ""
            contentDescription = "Suena $titulo, $artista"
            if (musica.tapa !== tapa) {
                tapa = musica.tapa
                ambiente = tapa?.let { ambientar(it) }
            }
            if (otro) {
                renglones = null
                cambio.poner(0f)
                cambio.ir(1f)
            }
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

        /** El nombre del tema, lo más grande que entre en dos renglones. */
        private fun armar(ancho: Int, tamanos: FloatArray): StaticLayout {
            for (t in tamanos) {
                letraTitulo.textSize = dp(t)
                val s = StaticLayout(titulo, letraTitulo, ancho, Layout.Alignment.ALIGN_NORMAL, 1.04f, 0f, false)
                if (s.lineCount <= 2 && (0 until s.lineCount).all { s.getLineWidth(it) <= ancho } && !cortaPalabras(s)) return s
            }
            letraTitulo.textSize = dp(tamanos.last())
            @Suppress("DEPRECATION")
            return StaticLayout(titulo, 0, titulo.length, letraTitulo, ancho, Layout.Alignment.ALIGN_NORMAL, 1.04f, 0f, false, TextUtils.TruncateAt.END, ancho).let { s ->
                if (s.lineCount <= 2) s else StaticLayout(titulo.substring(0, s.getLineEnd(1)).trimEnd().dropLast(1) + "…", letraTitulo, ancho, Layout.Alignment.ALIGN_NORMAL, 1.04f, 0f, false)
            }
        }

        private fun cortaPalabras(s: StaticLayout) = (0 until s.lineCount - 1).any { i ->
            val f = s.getLineEnd(i)
            f in 1 until titulo.length && !titulo[f - 1].isWhitespace() && titulo[f - 1] != '-'
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            ambiente?.let {
                pinturaTapa.shader = null
                pinturaTapa.alpha = 255
                c.drawBitmap(it, null, RectF(-dp(20f), -dp(20f), w + dp(20f), h + dp(20f)), pinturaTapa)
            }
            val q = cambio.valor.coerceIn(0f, 1f)
            val t = tapa
            val izq: Float
            val der = w - dp(96f)
            if (t != null) {
                val lado = dp(296f)
                val x = dp(96f)
                val y = (h - lado) / 2 - dp(8f)
                val e = lado / min(t.width, t.height)
                pinturaTapa.shader = BitmapShader(t, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(Matrix().apply { setScale(e, e); postTranslate(x + (lado - t.width * e) / 2, y + (lado - t.height * e) / 2) })
                }
                c.drawRoundRect(x, y, x + lado, y + lado, dp(16f), dp(16f), pinturaTapa)
                izq = x + lado + dp(48f)
            } else {
                izq = dp(96f)
            }
            val s = renglones ?: armar((der - izq).toInt(), if (t != null) floatArrayOf(46f, 40f, 34f, 29f) else floatArrayOf(84f, 72f, 62f, 52f, 44f, 36f)).also { renglones = it }
            val p = musica.progreso()
            val alto = s.height + dp(12f) + letraArtista.textSize + if (p != null) dp(64f) else dp(24f)
            var y = (h - alto) / 2 - dp(if (t != null) 8f else 4f)
            letraTitulo.alpha = (q * 255).toInt()
            c.save()
            c.translate(izq + (1 - q) * dp(26f), y)
            s.draw(c)
            c.restore()
            y += s.height + dp(12f) + letraArtista.textSize
            letraArtista.alpha = (q * 199).toInt()
            val a = TextUtils.ellipsize(artista, letraArtista, der - izq, TextUtils.TruncateAt.END)
            c.drawText(a, 0, a.length, izq + (1 - q) * dp(38f), y, letraArtista)

            // El avance: la línea de Ziota.
            if (p != null) {
                y += dp(44f)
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
                letraTiempo.textAlign = Paint.Align.LEFT
                c.drawText(if (musica.sonando) minutos(p.first) else "En pausa", izq, y + dp(28f), letraTiempo)
                letraTiempo.textAlign = Paint.Align.RIGHT
                c.drawText(minutos(p.second), der, y + dp(28f), letraTiempo)
            } else if (!musica.sonando) {
                letraTiempo.textAlign = Paint.Align.LEFT
                c.drawText("En pausa", izq, y + dp(34f), letraTiempo)
            }

            // Al usar el control, muestra qué hizo.
            if (pulso.valor > 0.01f && pulsado >= 0) {
                val d = if (pulsado == 1 && musica.sonando) controles[3] else controles[pulsado]
                val v = pulso.valor
                val l = dp(20f) * (1 + (1 - v) * 0.25f)
                d.setTint(conAlfa(Tono.TEXTO, min(1f, v * 1.6f)))
                d.setBounds((w / 2 - l).toInt(), (h - dp(58f) - l).toInt(), (w / 2 + l).toInt(), (h - dp(58f) + l).toInt())
                d.draw(c)
            }
        }

        private fun minutos(ms: Long) = "${ms / 60000}:${(ms / 1000 % 60).toString().padStart(2, '0')}"
    }
}
