package com.pachi.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * El fondo. En el Inicio se ve entero, con una sombra abajo para que se lean las fichas; al bajar a las otras filas
 * o abrir un panel, se desenfoca y se oscurece, como una cámara que cambia de foco.
 *
 * Todo se prepara una sola vez, fuera del hilo de la pantalla: la imagen nítida y unos pasos cada vez más
 * borrosos, guardados chiquitos. Así, mientras todo se mueve, cada cuadro muestra una sola imagen. Antes se fundía la
 * nítida con la borrosa: eran dos pantallas enteras por cuadro, y a la placa de video del Chromecast no le alcanzaba.
 */
class Escena(contexto: Context) : View(contexto) {

    /** [pasos] va de casi nítida a borrosa y oscura, cada uno para su altura del [velo]; [luz] es el brillo medio de cada imagen, empezando por la nítida. */
    private class Imagen(val nitida: Bitmap, val pasos: List<Bitmap>, val alturas: FloatArray, val luz: FloatArray)

    private var imagen: Imagen? = null
    private var deQuien: Fondo? = null
    /** El fondo anterior, mientras el nuevo aparece encima. */
    private var vieja: Imagen? = null
    private val pintura = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val destino = Rect()
    private val aparece = Vaiven(0f, 0.7f, 1f) {
        if (it >= 1f) vieja = null
        invalidate()
    }

    /** 0 = el fondo a la vista; 1 = borroso y oscuro. */
    private val velo = Vaiven(0f, 0.45f, 1f) { invalidate() }
    /** 0 = normal; 1 = negro del todo, y ahí la imagen ni se pinta (música con tapa, que trae su propio fondo). */
    private val noche = Vaiven(0f, 0.45f, 1f) { invalidate() }

    fun velar(v: Float, yaMismo: Boolean = false) = if (yaMismo) velo.poner(v) else velo.ir(v)
    fun anochecer(v: Float) = noche.ir(v)

    /** Prepara el fondo elegido si hace falta. */
    fun preparar() {
        val f = Fondo.actual
        if (deQuien == f && imagen != null) return
        deQuien = f
        val w = resources.displayMetrics.widthPixels
        val h = resources.displayMetrics.heightPixels
        Thread({
            try {
                armar(context, f, w, h) { nueva ->
                    Handler(Looper.getMainLooper()).post {
                        if (deQuien != f) return@post
                        // Primero llega la nítida con su borrosa, y un instante después la misma con los pasos del medio.
                        val esLaMisma = imagen?.nitida === nueva.nitida
                        if (!esLaMisma) vieja = imagen
                        imagen = nueva
                        if (!esLaMisma) { aparece.poner(0f); aparece.ir(1f) }
                    }
                }
            } catch (e: OutOfMemoryError) {
                // Sin fondo: queda negro, que es el color de la casa.
            }
        }, "fondo").start()
    }

    /** La tele pidió memoria: se suelta y se vuelve a armar al volver. */
    fun soltar() {
        imagen = null
        vieja = null
        deQuien = null
    }

    override fun hasOverlappingRendering() = false

    /**
     * Es la única vista que pinta la pantalla entera, así que no puede quedar nada sin tapar. Pero tampoco de más: cada
     * pantalla entera que se pinta abajo de otra le cuesta a la tele lo mismo que una que se ve.
     */
    override fun onDraw(c: Canvas) {
        if (noche.valor > 0.99f) return c.drawColor(Color.BLACK)
        destino.set(0, 0, width, height)
        val a = aparece.valor.coerceIn(0f, 1f)
        val anterior = vieja
        if (anterior != null) pintar(c, anterior, 1f)
        else if (imagen == null || a < 1f) c.drawColor(Color.BLACK)
        imagen?.let { pintar(c, it, a) }
    }

    private fun pintar(c: Canvas, i: Imagen, a: Float) {
        val v = velo.valor.coerceIn(0f, 1f)
        val n = i.pasos.size
        val k = i.alturas.count { v >= it - 0.002f }
        val desde = if (k == 0) 0f else i.alturas[k - 1]
        val resto = if (k == n) 0f else (v - desde) / (i.alturas[k] - desde)
        if (k == n) pintar(c, i.pasos[n - 1], a, 1f)
        else if (k == 0 || v >= DESPACIO) {
            // Al empezar y al terminar el movimiento es lento y un escalón se vería: ahí sí se funde una con la que sigue.
            pintar(c, if (k == 0) i.nitida else i.pasos[k - 1], a, 1f)
            if (resto > 0.02f) pintar(c, i.pasos[k], a * resto, 1f)
        } else {
            // En el medio pasa rápido: una sola imagen, con la luz bajando de a poco hacia la siguiente.
            pintar(c, i.pasos[k - 1], a, mezclar(1f, i.luz[k + 1] / i.luz[k], resto))
        }
    }

    private fun pintar(c: Canvas, b: Bitmap, a: Float, luz: Float) {
        val m = (luz * (1 - noche.valor.coerceIn(0f, 1f) * 0.784f) * 255).roundToInt().coerceIn(0, 255)
        pintura.alpha = (a * 255).toInt()
        pintura.colorFilter = if (m == 255) null else LightingColorFilter(Color.rgb(m, m, m), 0)
        c.drawBitmap(b, null, destino, pintura)
    }

    companion object {
        /** El fondo recortado a la pantalla, sin sombras: para la muestra de Ajustes. */
        fun miniatura(c: Context, f: Fondo, w: Int, h: Int, conSombra: Boolean = false): Bitmap {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val lienzo = Canvas(b)
            pintarImagen(c, f, lienzo, w, h)
            if (conSombra) sombrear(lienzo, w, h)
            return b
        }

        /** Sombras del Inicio: abajo para las fichas, a la izquierda para la hora y apenas arriba para la isla. */
        private fun sombrear(lienzo: Canvas, w: Int, h: Int) {
            val p = Paint(Paint.DITHER_FLAG)
            val fw = w.toFloat()
            val fh = h.toFloat()
            p.shader = LinearGradient(0f, 0f, 0f, fh,
                intArrayOf(0x4D000000, 0x00000000, 0x00000000, 0x80000000.toInt(), 0xE6000000.toInt(), 0xFF000000.toInt()),
                floatArrayOf(0f, 0.2f, 0.4f, 0.64f, 0.84f, 1f), Shader.TileMode.CLAMP)
            lienzo.drawRect(0f, 0f, fw, fh, p)
            p.shader = LinearGradient(0f, 0f, fw * 0.55f, 0f, 0x8C000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
            lienzo.drawRect(0f, 0f, fw * 0.55f, fh, p)
        }

        private fun pintarImagen(c: Context, f: Fondo, lienzo: Canvas, w: Int, h: Int) {
            val medidas = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(c.resources, f.imagen, medidas)
            var muestra = 1
            while (medidas.outWidth / (muestra * 2) >= w) muestra *= 2
            val foto = BitmapFactory.decodeResource(c.resources, f.imagen, BitmapFactory.Options().apply {
                inSampleSize = muestra
                inScaled = false
            }) ?: return
            val escala = max(w / foto.width.toFloat(), h / foto.height.toFloat())
            val aw = foto.width * escala
            val ah = foto.height * escala
            val caja = RectF((w - aw) / 2, (h - ah) / 2, (w + aw) / 2, (h + ah) / 2)
            lienzo.drawBitmap(foto, null, caja, Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG))
            foto.recycle()
        }

        /** Cada paso: a qué parte del tamaño se guarda, y con cuánto y cuántas veces se difumina. Después del último viene la borrosa. */
        private val PASOS = arrayOf(
            intArrayOf(4, 0, 0), intArrayOf(4, 1, 1), intArrayOf(4, 2, 2), intArrayOf(8, 2, 1), intArrayOf(8, 2, 3), intArrayOf(8, 3, 3), intArrayOf(8, 4, 3),
        )
        private val ALTURAS = floatArrayOf(0.08f, 0.17f, 0.27f, 0.38f, 0.49f, 0.6f, 0.75f, 1f)
        /** Desde acá el velo va frenando. */
        private const val DESPACIO = 0.6f

        private fun armar(c: Context, f: Fondo, w: Int, h: Int, lista: (Imagen) -> Unit) {
            val entera = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val lienzo = Canvas(entera)
            pintarImagen(c, f, lienzo, w, h)

            // La borrosa sale de la imagen limpia.
            val cw = w / 8
            val ch = h / 8
            val borrosa = Bitmap.createScaledBitmap(entera, cw, ch, true)
            Borroso.aplicar(borrosa, 7, 3)
            Canvas(borrosa).apply {
                drawColor(0x8C000000.toInt())
                drawRect(0f, 0f, cw.toFloat(), ch.toFloat(), Paint().apply {
                    shader = LinearGradient(0f, 0f, 0f, ch.toFloat(), intArrayOf(0x8C000000.toInt(), 0x33000000, 0x8C000000.toInt()), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
                })
            }

            sombrear(lienzo, w, h)

            val media = Bitmap.createScaledBitmap(entera, w / 2, h / 2, true)
            val cuarto = Bitmap.createScaledBitmap(media, w / 4, h / 4, true)
            val octavo = Bitmap.createScaledBitmap(cuarto, cw, ch, true)
            media.recycle()

            // Guardadas en la placa de video no ocupan memoria dos veces, y sin transparencia no se mezclan con lo de abajo.
            entera.setHasAlpha(false)
            borrosa.setHasAlpha(false)
            val nitida = enPlaca(entera)
            val ultima = enPlaca(borrosa.copy(Bitmap.Config.ARGB_8888, false))
            lista(Imagen(nitida, listOf(ultima), floatArrayOf(1f), floatArrayOf(1f, 1f)))

            // Los pasos salen de la imagen con su sombra, y cada uno tiene un poco más de la borrosa.
            val mezcla = Paint(Paint.FILTER_BITMAP_FLAG)
            val pasos = PASOS.mapIndexed { i, (parte, radio, vueltas) ->
                val b = (if (parte == 4) cuarto else octavo).copy(Bitmap.Config.ARGB_8888, true)
                if (radio > 0) Borroso.aplicar(b, radio, vueltas)
                mezcla.alpha = (255 * ALTURAS[i]).roundToInt()
                Canvas(b).drawBitmap(borrosa, null, Rect(0, 0, b.width, b.height), mezcla)
                b.apply { setHasAlpha(false) }
            }
            val luz = floatArrayOf(brillo(cuarto)) + pasos.map { brillo(it) } + brillo(borrosa)
            lista(Imagen(nitida, pasos.map { enPlaca(it) } + ultima, ALTURAS, luz))
            for (b in arrayOf(cuarto, octavo, borrosa)) b.recycle()
        }

        /** El brillo medio, salteando puntos. Nunca 0, para poder dividir. */
        private fun brillo(b: Bitmap): Float {
            var suma = 0L
            var n = 0
            for (y in 0 until b.height step 6) for (x in 0 until b.width step 6) {
                val p = b.getPixel(x, y)
                suma += Color.red(p) * 3 + Color.green(p) * 6 + Color.blue(p)
                n++
            }
            return suma / 10f / n + 0.5f
        }

        fun enPlaca(b: Bitmap): Bitmap {
            if (Build.VERSION.SDK_INT < 26) return b
            val copia = try { b.copy(Bitmap.Config.HARDWARE, false) } catch (e: Exception) { null } ?: return b
            b.recycle()
            return copia
        }
    }
}
