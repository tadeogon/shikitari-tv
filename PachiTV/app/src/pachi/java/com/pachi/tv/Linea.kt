package com.pachi.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SweepGradient
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * La línea de luz que marca lo elegido. Hay una sola en toda la app, como en el logo: no se prende en un lado y se
 * apaga en otro, viaja. El borde que va adelante llega primero y el de atrás lo sigue, por eso se estira como un
 * líquido; y el brillo corre por el contorno según para dónde se mueve.
 *
 * Es barata a propósito (el Fire Stick tiene poca placa de video): un trazo y un resplandor ya dibujado, en una
 * vista que mide solo lo que ocupa.
 */
class Linea(contexto: Context) : View(contexto), Animado {

    private val izq = Resorte(0f)
    private val arr = Resorte(0f)
    private val der = Resorte(0f)
    private val aba = Resorte(0f)
    private val radio = Resorte(dp(17f), 0.3f, 1f)
    private val giro = Resorte(210f, 0.6f, 1f, 0.2f)
    private val fuerza = Resorte(0f, 0.28f, 1f, 0.004f)

    private val grosor = dp(2.5f)
    private val margen = dp(36f)
    private val trazo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = grosor
    }
    private val pinturaHalo = Paint(Paint.FILTER_BITMAP_FLAG)
    private var degrade = nuevoDegrade()
    private val matriz = Matrix()
    private val caja = RectF()
    private val origen = Rect()
    private val destino = RectF()

    val visible get() = fuerza.meta > 0f

    /** Al cambiar de fondo cambian los colores de la luz. */
    fun cambiarLuz() {
        degrade = nuevoDegrade()
        halos.clear()
        invalidate()
    }

    private fun nuevoDegrade() = SweepGradient(0f, 0f, Fondo.actual.luz, null).also { trazo.shader = it }

    /**
     * Va hasta ese rectángulo (en pixeles de la pantalla; es el borde de afuera de lo elegido).
     * [r] es el radio de sus esquinas y [aire] el espacio que queda entre lo elegido y la línea.
     */
    fun ir(l: Float, t: Float, rr: Float, b: Float, r: Float, aire: Float = dp(4f), saltar: Boolean = false) {
        val nl = l - aire - grosor / 2
        val nt = t - aire - grosor / 2
        val nr = rr + aire + grosor / 2
        val nb = b + aire + grosor / 2
        val dx = (nl + nr) / 2 - (izq.valor + der.valor) / 2
        val dy = (nt + nb) / 2 - (arr.valor + aba.valor) / 2
        if (fuerza.valor < 0.05f || saltar) {
            // Estaba apagada: se prende ahí mismo, cerrándose apenas sobre lo elegido.
            val abre = if (saltar) 0f else dp(9f)
            izq.poner(nl - abre); arr.poner(nt - abre); der.poner(nr + abre); aba.poner(nb + abre)
            radio.poner(r + aire + abre)
        } else {
            repartir(izq, der, dx)
            repartir(arr, aba, dy)
            giro.meta += when {
                abs(dx) > abs(dy) && dx > 1 -> 55f
                abs(dx) > abs(dy) && dx < -1 -> -55f
                dy > 1 -> 32f
                dy < -1 -> -32f
                else -> 0f
            }
        }
        izq.meta = nl; arr.meta = nt; der.meta = nr; aba.meta = nb
        radio.meta = r + aire
        fuerza.meta = 1f
        Motor.sumar(this)
    }

    /** El borde que va adelante es más rápido que el de atrás. */
    private fun repartir(menor: Resorte, mayor: Resorte, d: Float) {
        val adelante = 0.25f
        val atras = 0.36f
        if (abs(d) < 1f) {
            menor.respuesta = 0.3f; mayor.respuesta = 0.3f
        } else if (d > 0) {
            menor.respuesta = atras; mayor.respuesta = adelante
        } else {
            menor.respuesta = adelante; mayor.respuesta = atras
        }
        menor.freno = 0.86f; mayor.freno = 0.86f
    }

    fun ir(v: RectF, r: Float, saltar: Boolean = false) = ir(v.left, v.top, v.right, v.bottom, r, saltar = saltar)

    /** Sale desde [desde] (el logo) y viaja hasta donde le digan después. */
    fun nacer(desde: RectF) {
        izq.poner(desde.left); arr.poner(desde.top); der.poner(desde.right); aba.poner(desde.bottom)
        radio.poner(dp(8f))
        fuerza.poner(0.2f)
    }

    fun apagar(yaMismo: Boolean = false) {
        if (yaMismo) fuerza.poner(0f) else fuerza.meta = 0f
        Motor.sumar(this)
    }

    /** Se corre junto con lo que marca, sin animar aparte. */
    fun arrastrar(dx: Float, dy: Float) {
        for (r in arrayOf(izq, der)) { r.valor += dx; r.meta += dx }
        for (r in arrayOf(arr, aba)) { r.valor += dy; r.meta += dy }
        Motor.sumar(this)
    }

    /** Golpecito contra el borde: avisa que para ese lado no hay más. */
    fun topar(vx: Float, vy: Float) {
        for (r in arrayOf(izq, der)) r.velocidad += vx
        for (r in arrayOf(arr, aba)) r.velocidad += vy
        Motor.sumar(this)
    }

    override fun paso(dt: Float): Boolean {
        var sigue = false
        for (r in arrayOf(izq, arr, der, aba, radio, giro, fuerza)) if (r.avanzar(dt)) sigue = true
        acomodar()
        invalidate()
        return sigue
    }

    /** La vista mide solo la línea y su resplandor: así la tele redibuja ese pedacito y no toda la pantalla. */
    fun acomodar() {
        val l = (min(izq.valor, der.valor) - margen).toInt()
        val t = (min(arr.valor, aba.valor) - margen).toInt()
        val r = (max(izq.valor, der.valor) + margen).roundToInt() + 1
        val b = (max(arr.valor, aba.valor) + margen).roundToInt() + 1
        if (l != left || t != top || r != right || b != bottom) layout(l, t, r, b)
        visibility = if (fuerza.valor <= 0.01f) INVISIBLE else VISIBLE
    }

    override fun onDraw(c: Canvas) {
        val f = fuerza.valor.coerceIn(0f, 1f)
        if (f <= 0f) return
        caja.set(izq.valor - left, arr.valor - top, der.valor - left, aba.valor - top)
        val w = caja.width()
        val h = caja.height()
        if (w < 2 || h < 2) return
        val r = min(radio.valor, min(w, h) / 2)
        dibujarHalo(c, r, f)
        matriz.setRotate(giro.valor)
        // El degradado se achata igual que la caja: si no, en una tarjeta ancha los colores se amontonan en las puntas.
        matriz.postScale(1f, (h / w).coerceIn(0.35f, 2.8f))
        matriz.postTranslate(caja.centerX(), caja.centerY())
        degrade.setLocalMatrix(matriz)
        trazo.alpha = (f * 255).toInt()
        c.drawRoundRect(caja, r, r, trazo)
    }

    // ---------- Resplandor ----------

    /** Un resplandor por radio de esquina, dibujado una sola vez y en chiquito (es borroso: no se nota). */
    private class Halo(val dibujo: Bitmap, val esquina: Int)

    private val halos = HashMap<Int, Halo>()

    private fun dibujarHalo(c: Canvas, r: Float, f: Float) {
        val h = halos.getOrPut((radio.meta / dp(4f)).roundToInt()) { crearHalo(radio.meta) }
        val e = h.esquina
        val bw = h.dibujo.width
        val bh = h.dibujo.height
        // La esquina en pantalla: el margen de afuera más el radio; si lo elegido es chico, se achica.
        val ex = min(e * ESCALA.toFloat(), (caja.width() / 2 + margen))
        val ey = min(e * ESCALA.toFloat(), (caja.height() / 2 + margen))
        val x0 = caja.left - margen; val x1 = x0 + ex; val x3 = caja.right + margen; val x2 = x3 - ex
        val y0 = caja.top - margen; val y1 = y0 + ey; val y3 = caja.bottom + margen; val y2 = y3 - ey
        pinturaHalo.alpha = (f * 150).toInt()
        pedazo(c, h, 0, 0, e, e, x0, y0, x1, y1)
        pedazo(c, h, e, 0, bw - e, e, x1, y0, x2, y1)
        pedazo(c, h, bw - e, 0, bw, e, x2, y0, x3, y1)
        pedazo(c, h, 0, e, e, bh - e, x0, y1, x1, y2)
        pedazo(c, h, bw - e, e, bw, bh - e, x2, y1, x3, y2)
        pedazo(c, h, 0, bh - e, e, bh, x0, y2, x1, y3)
        pedazo(c, h, e, bh - e, bw - e, bh, x1, y2, x2, y3)
        pedazo(c, h, bw - e, bh - e, bw, bh, x2, y2, x3, y3)
    }

    private fun pedazo(c: Canvas, h: Halo, sl: Int, st: Int, sr: Int, sb: Int, l: Float, t: Float, r: Float, b: Float) {
        if (r <= l || b <= t) return
        origen.set(sl, st, sr, sb)
        destino.set(l, t, r, b)
        c.drawBitmap(h.dibujo, origen, destino, pinturaHalo)
    }

    private fun crearHalo(r: Float): Halo {
        val m = (margen / ESCALA).roundToInt()
        val rr = max(2f, r / ESCALA)
        val esquina = m + rr.roundToInt() + 2
        val w = esquina * 2 + 44
        val h = esquina * 2 + 18
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val lienzo = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 5f
            shader = SweepGradient(w / 2f, h / 2f, Fondo.actual.luz, null).apply {
                setLocalMatrix(Matrix().apply { setRotate(210f, w / 2f, h / 2f) })
            }
        }
        val marco = RectF(m.toFloat(), m.toFloat(), (w - m).toFloat(), (h - m).toFloat())
        lienzo.drawRoundRect(marco, rr, rr, p)
        Borroso.aplicar(b, 4, 3)
        // Solo afuera de la línea: adentro la ficha se ve limpia.
        lienzo.drawRoundRect(marco, rr, rr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
            color = Color.TRANSPARENT
        })
        return Halo(b, esquina)
    }

    private companion object {
        /** El resplandor se guarda a un cuarto del tamaño. */
        const val ESCALA = 4
    }
}

/** Difuminado por cajas, a mano: Android 11 (el Fire Stick) no tiene uno del sistema. */
object Borroso {
    fun aplicar(b: Bitmap, radio: Int, vueltas: Int) {
        val w = b.width
        val h = b.height
        var a = IntArray(w * h)
        var otro = IntArray(w * h)
        b.getPixels(a, 0, w, 0, 0, w, h)
        for (i in a.indices) a[i] = premultiplicar(a[i])
        repeat(vueltas) {
            pasada(a, otro, w, h, radio)
            pasada(otro, a, h, w, radio)
        }
        for (i in a.indices) a[i] = despremultiplicar(a[i])
        b.setPixels(a, 0, w, 0, 0, w, h)
        otro = a
    }

    /** Difumina cada fila de [de] y la escribe como columna en [en] (así la segunda pasada también va por filas). */
    private fun pasada(de: IntArray, en: IntArray, w: Int, h: Int, radio: Int) {
        val n = radio * 2 + 1
        for (y in 0 until h) {
            val fila = y * w
            var sa = 0; var sr = 0; var sg = 0; var sb = 0
            for (k in -radio..radio) {
                val p = de[fila + k.coerceIn(0, w - 1)]
                sa += p ushr 24; sr += (p shr 16) and 255; sg += (p shr 8) and 255; sb += p and 255
            }
            for (x in 0 until w) {
                en[x * h + y] = ((sa / n) shl 24) or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
                val sale = de[fila + (x - radio).coerceIn(0, w - 1)]
                val entra = de[fila + (x + radio + 1).coerceIn(0, w - 1)]
                sa += (entra ushr 24) - (sale ushr 24)
                sr += ((entra shr 16) and 255) - ((sale shr 16) and 255)
                sg += ((entra shr 8) and 255) - ((sale shr 8) and 255)
                sb += (entra and 255) - (sale and 255)
            }
        }
    }

    private fun premultiplicar(p: Int): Int {
        val a = p ushr 24
        if (a == 255) return p
        return (a shl 24) or ((((p shr 16) and 255) * a / 255) shl 16) or ((((p shr 8) and 255) * a / 255) shl 8) or ((p and 255) * a / 255)
    }

    private fun despremultiplicar(p: Int): Int {
        val a = p ushr 24
        if (a == 255 || a == 0) return p
        return (a shl 24) or (min(255, ((p shr 16) and 255) * 255 / a) shl 16) or (min(255, ((p shr 8) and 255) * 255 / a) shl 8) or min(255, (p and 255) * 255 / a)
    }
}
