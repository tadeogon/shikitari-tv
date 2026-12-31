package com.pachi.tv

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PathMeasure
import android.os.Bundle
import android.os.SystemClock
import android.service.dreams.DreamService
import android.view.KeyEvent
import android.view.View
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * El protector: el logo TF, que es un solo trazo, cruza la pantalla como el de los DVD y una luz recorre su línea sin
 * parar. En cada rebote cambia de color; si pega justo en una esquina, festeja con papelitos.
 */
class LogoRebotando(contexto: Context) : View(contexto) {

    private class Papelito(var x: Float, var y: Float, var vx: Float, var vy: Float, val color: Int, val lado: Float, var giro: Float, val vg: Float)

    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    /** Para los pedacitos: puntas rectas, que al ir uno contra otro no dejan bultitos. */
    private val recto = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = GROSOR }
    private val papel = Paint()
    private val papelitos = ArrayList<Papelito>()
    private val camino = Logo.trazo()
    private val medidor = PathMeasure(camino, false)
    private val largo = medidor.length
    private val mancha = Mancha(150f)
    private val pos = FloatArray(2)
    /** El trazo cortado en pedacitos (x, y, a qué distancia de la punta y si es una esquina): cada uno con su color. */
    private val pedacitos = cortar()
    /** Los colores de la luz, de la punta de la cola (igual al trazo apagado) a la cabeza. */
    private val cola = IntArray(48)
    private var escala = 1f
    private var ancho = 0f
    private var alto = 0f
    private var x = 0f
    private var y = 0f
    private var vx = 0f
    private var vy = 0f
    private var ultimo = 0L
    private var luz = 0f
    private var tono = 200f
    private var tonoMeta = 200f

    init { setBackgroundColor(Color.BLACK) }

    /** Las esquinas del logo quedan siempre en un corte, así la luz dobla justo por donde dobla el trazo. */
    private fun cortar(): FloatArray {
        val lados = Logo.PUNTOS
        val salida = ArrayList<Float>()
        var recorrido = 0f
        for (i in 0 until lados.size / 2 - 1) {
            val (x0, y0) = lados[i * 2] to lados[i * 2 + 1]
            val (x1, y1) = lados[i * 2 + 2] to lados[i * 2 + 3]
            val lado = hypot(x1 - x0, y1 - y0)
            val n = ceil(lado / 26f).toInt()
            for (k in 0 until n) {
                salida += x0 + (x1 - x0) * k / n
                salida += y0 + (y1 - y0) * k / n
                salida += recorrido + lado * k / n
                salida += if (k == 0) 1f else 0f
            }
            recorrido += lado
        }
        salida += lados[lados.size - 2]; salida += lados.last(); salida += recorrido; salida += 1f
        return salida.toFloatArray()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w == 0 || h == 0) return
        ancho = w / 5.5f
        alto = ancho * Logo.ALTO / Logo.ANCHO
        escala = ancho / Logo.ANCHO
        x = Random.nextFloat() * (w - ancho)
        y = Random.nextFloat() * (h - alto)
        vx = (if (Random.nextBoolean()) 1 else -1) * w / 13f
        vy = (if (Random.nextBoolean()) 1 else -1) * w / 13f * 0.72f
        ultimo = SystemClock.uptimeMillis()
        colorear()
    }

    /** La luz va de un color vecino, en la cola, al tono de ahora, casi blanco en la cabeza. */
    private fun colorear() {
        fun c(corrido: Float, s: Float) = Color.HSVToColor(floatArrayOf((tono + corrido + 720f) % 360f, s, 1f))
        val apagado = mezclar(Color.BLACK, c(0f, 0.4f), 0.26f)
        for (i in cola.indices) {
            val t = i / (cola.size - 1f)
            cola[i] = mezclar(apagado, c(80f * (t - 0.75f), 0.68f - 0.4f * t * t * t), t * t * (3 - 2 * t))
        }
    }

    override fun onDraw(c: Canvas) {
        val ahora = SystemClock.uptimeMillis()
        val dt = ((ahora - ultimo) / 1000f).coerceAtMost(0.1f)
        ultimo = ahora
        x += vx * dt
        y += vy * dt
        val maxX = width - ancho
        val maxY = height - alto
        val rebotaX = x <= 0f || x >= maxX
        val rebotaY = y <= 0f || y >= maxY
        if (rebotaX) { x = x.coerceIn(0f, maxX); vx = -vx }
        if (rebotaY) { y = y.coerceIn(0f, maxY); vy = -vy }
        if (rebotaX || rebotaY) tonoMeta = tono + 70f + Random.nextFloat() * 90f
        if (rebotaX && rebotaY) festejar()
        if (tono != tonoMeta) {
            tono += (tonoMeta - tono) * min(1f, dt * 3.2f)
            if (kotlin.math.abs(tonoMeta - tono) < 0.6f) { tono = tonoMeta % 360f; tonoMeta = tono }
            colorear()
        }
        luz = (luz + dt * 0.26f) % 1f

        dibujarPapelitos(c, dt)
        c.save()
        c.translate(x, y)
        c.scale(escala, escala)
        pincel.color = cola[0]
        pincel.strokeWidth = 30f
        c.drawPath(camino, pincel)
        // Un tramo encendido que corre por la línea; al llegar a la punta entra por la otra.
        val cabeza = luz * largo
        encender(c, cabeza)
        if (cabeza < COLA * largo) encender(c, cabeza + largo)
        c.restore()
        postInvalidateOnAnimation()
    }

    /** La cola de luz que termina en [cabeza]. */
    private fun encender(c: Canvas, cabeza: Float) {
        val medida = COLA * largo
        val desde = cabeza - medida
        var d = cabeza
        while (d > desde) {
            if (d in 0f..largo) {
                val t = 1 - (cabeza - d) / medida
                medidor.getPosTan(d, pos, null)
                mancha.poner(c, pos[0], pos[1], cola[(t * (cola.size - 1)).toInt()], 0.17f * t * t)
            }
            d -= 44f
        }
        pincel.strokeWidth = GROSOR
        for (i in 0 until pedacitos.size - 4 step 4) {
            val s0 = pedacitos[i + 2]
            val s1 = pedacitos[i + 6]
            if (s1 <= desde || s0 >= cabeza) continue
            // La cabeza avanza de a poquito, no de a pedacitos. Cada uno pisa apenas al que sigue.
            val f = if (s1 > cabeza) (cabeza - s0) / (s1 - s0) else 1f + 1.5f / (s1 - s0)
            val x0 = pedacitos[i]
            val y0 = pedacitos[i + 1]
            val color = cola[(((s0 + s1) / 2 - desde) / medida * (cola.size - 1)).toInt().coerceIn(0, cola.size - 1)]
            if (pedacitos[i + 3] == 1f && s0 > desde) { pincel.color = color; c.drawPoint(x0, y0, pincel) }
            recto.color = color
            c.drawLine(x0, y0, x0 + (pedacitos[i + 4] - x0) * f, y0 + (pedacitos[i + 5] - y0) * f, recto)
        }
        if (cabeza <= largo) {
            medidor.getPosTan(cabeza, pos, null)
            pincel.color = cola.last()
            c.drawPoint(pos[0], pos[1], pincel)
        }
    }

    private fun festejar() {
        repeat(140) {
            val angulo = Random.nextFloat() * 6.283f
            val fuerza = width * (0.08f + Random.nextFloat() * 0.5f)
            papelitos += Papelito(x + ancho / 2, y + alto / 2, cos(angulo) * fuerza, sin(angulo) * fuerza, COLORES[it % COLORES.size],
                width / 220f + Random.nextFloat() * width / 220f, Random.nextFloat() * 360, Random.nextFloat() * 720 - 360)
        }
    }

    private fun dibujarPapelitos(c: Canvas, dt: Float) {
        val i = papelitos.iterator()
        while (i.hasNext()) {
            val p = i.next()
            p.vy += height * 0.8f * dt
            p.vx *= 1 - dt * 0.8f
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.giro += p.vg * dt
            if (p.y > height + 20) { i.remove(); continue }
            papel.color = p.color
            c.save()
            c.rotate(p.giro, p.x, p.y)
            c.drawRect(p.x - p.lado, p.y - p.lado * 0.45f, p.x + p.lado, p.y + p.lado * 0.45f, papel)
            c.restore()
        }
    }

    private companion object {
        /** Cuánto del trazo ocupa la cola. */
        const val COLA = 0.46f
        const val GROSOR = 32f
        val COLORES = intArrayOf(0xFFFFFFFF.toInt(), 0xFF9DEFFF.toInt(), 0xFF5F7DFF.toInt(), 0xFFB56BFF.toInt(), 0xFFFF5FAE.toInt(), 0xFFFF9B52.toInt(), 0xFFFFE58A.toInt())
    }
}

/** Protector de pantalla de la tele. */
class ProtectorService : DreamService() {
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isFullscreen = true
        isInteractive = false
        setContentView(LogoRebotando(this))
        window.setBackgroundDrawable(null) // el negro lo pinta la vista: uno solo, que esto queda horas prendido
    }
}

/** Para verlo desde el Centro de Control: cualquier botón lo cierra. */
class ProtectorActivity : Activity() {
    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        setContentView(LogoRebotando(this))
        window.setBackgroundDrawable(null) // el negro lo pinta la vista: uno solo, que esto queda horas prendido
    }

    override fun onKeyDown(codigo: Int, e: KeyEvent): Boolean {
        finish()
        return true
    }
}
