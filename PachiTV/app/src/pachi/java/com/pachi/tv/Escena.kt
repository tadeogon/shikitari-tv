package com.pachi.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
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

/**
 * El fondo. En el Inicio se ve entero, con una sombra abajo para que se lean las fichas; al bajar a las otras filas
 * o abrir un panel, se funde con la misma imagen borrosa y oscura.
 *
 * Las dos versiones se preparan una sola vez, fuera del hilo de la pantalla: después es mostrar una imagen (o dos,
 * mientras se funden), que es lo más barato que hay. La borrosa se guarda chiquita.
 */
class Escena(contexto: Context) : View(contexto) {

    private var nitida: Bitmap? = null
    private var borrosa: Bitmap? = null
    private var deQuien: Fondo? = null
    /** El fondo anterior, mientras el nuevo aparece encima. */
    private var viejas: Pair<Bitmap?, Bitmap?>? = null
    private val pintura = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val destino = Rect()
    private val aparece = Vaiven(0f, 0.7f, 1f) {
        if (it >= 1f) viejas = null
        invalidate()
    }

    /** 0 = el fondo a la vista; 1 = borroso y oscuro. */
    private val velo = Vaiven(0f, 0.45f, 1f) { invalidate() }
    /** 0 = normal; 1 = casi negro (música, ajustes). */
    private val noche = Vaiven(0f, 0.45f, 1f) { invalidate() }

    fun velar(v: Float, yaMismo: Boolean = false) = if (yaMismo) velo.poner(v) else velo.ir(v)
    fun anochecer(v: Float) = noche.ir(v)

    /** Prepara el fondo elegido si hace falta. */
    fun preparar() {
        val f = Fondo.actual
        if (deQuien == f && nitida != null) return
        deQuien = f
        val w = resources.displayMetrics.widthPixels
        val h = resources.displayMetrics.heightPixels
        Thread({
            val (n, b) = try {
                armar(context, f, w, h)
            } catch (e: OutOfMemoryError) {
                null to null
            }
            Handler(Looper.getMainLooper()).post {
                if (deQuien != f) return@post
                viejas = if (nitida != null) nitida to borrosa else null
                nitida = n
                borrosa = b
                aparece.poner(0f)
                aparece.ir(1f)
            }
        }, "fondo").start()
    }

    /** La tele pidió memoria: se suelta y se vuelve a armar al volver. */
    fun soltar() {
        nitida = null
        borrosa = null
        viejas = null
        deQuien = null
    }

    override fun hasOverlappingRendering() = false

    /**
     * Es la única vista que pinta la pantalla entera, así que no puede quedar nada sin tapar. Pero tampoco de más: cada
     * pantalla entera que se pinta abajo de otra le cuesta a la tele lo mismo que una que se ve.
     */
    override fun onDraw(c: Canvas) {
        destino.set(0, 0, width, height)
        val a = aparece.valor.coerceIn(0f, 1f)
        val anterior = viejas
        if (anterior != null) pintar(c, anterior.first, anterior.second, 1f)
        else if (nitida == null || a < 1f) c.drawColor(Color.BLACK)
        pintar(c, nitida, borrosa, a)
        if (noche.valor > 0.005f) c.drawColor((noche.valor.coerceIn(0f, 1f) * 200).toInt() shl 24)
    }

    private fun pintar(c: Canvas, nitida: Bitmap?, borrosa: Bitmap?, a: Float) {
        val v = velo.valor.coerceIn(0f, 1f)
        val soloBorrosa = borrosa != null && v > 0.995f
        if (!soloBorrosa) nitida?.let {
            pintura.alpha = (a * 255).toInt()
            c.drawBitmap(it, null, destino, pintura)
        }
        if (v > 0.005f) borrosa?.let {
            pintura.alpha = ((if (soloBorrosa) a else a * v) * 255).toInt()
            c.drawBitmap(it, null, destino, pintura)
        }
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

        private fun armar(c: Context, f: Fondo, w: Int, h: Int): Pair<Bitmap, Bitmap> {
            val entera = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val lienzo = Canvas(entera)
            pintarImagen(c, f, lienzo, w, h)

            // La borrosa sale de la imagen limpia.
            val cw = w / 8
            val ch = h / 8
            val chica = Bitmap.createScaledBitmap(entera, cw, ch, true)
            Borroso.aplicar(chica, 7, 3)
            Canvas(chica).apply {
                drawColor(0x8C000000.toInt())
                drawRect(0f, 0f, cw.toFloat(), ch.toFloat(), Paint().apply {
                    shader = LinearGradient(0f, 0f, 0f, ch.toFloat(), intArrayOf(0x8C000000.toInt(), 0x33000000, 0x8C000000.toInt()), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
                })
            }

            sombrear(lienzo, w, h)

            // Sin transparencia, la placa de video las copia sin mezclarlas con lo de abajo.
            entera.setHasAlpha(false)
            chica.setHasAlpha(false)
            // Guardadas en la placa de video: no ocupan memoria dos veces.
            return enPlaca(entera) to enPlaca(chica)
        }

        fun enPlaca(b: Bitmap): Bitmap {
            if (Build.VERSION.SDK_INT < 26) return b
            val copia = try { b.copy(Bitmap.Config.HARDWARE, false) } catch (e: Exception) { null } ?: return b
            b.recycle()
            return copia
        }
    }
}
