package com.pachi.tv

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.SweepGradient
import android.os.Bundle
import android.os.SystemClock
import android.service.dreams.DreamService
import android.view.KeyEvent
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * El protector: el logo TF, que es un solo trazo, cruza la pantalla como el de los DVD y una luz recorre su línea sin
 * parar. En cada rebote cambia de color; si pega justo en una esquina, festeja con papelitos.
 */
class LogoRebotando(contexto: Context) : View(contexto) {

    private class Papelito(var x: Float, var y: Float, var vx: Float, var vy: Float, val color: Int, val lado: Float, var giro: Float, val vg: Float)

    private val tenue = trazo()
    private val vivo = trazo()
    private val halo = trazo()
    private val papel = Paint()
    private val papelitos = ArrayList<Papelito>()
    private val camino = Path()
    private val pedazo = Path()
    private val medidor = PathMeasure()
    private val matriz = Matrix()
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

    private fun trazo() = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w == 0 || h == 0) return
        ancho = w / 5.5f
        alto = ancho * Logo.ALTO / Logo.ANCHO
        val e = ancho / Logo.ANCHO
        camino.reset()
        camino.addPath(Logo.trazo(), Matrix().apply { setScale(e, e) })
        medidor.setPath(camino, false)
        tenue.strokeWidth = 30 * e
        vivo.strokeWidth = 34 * e
        halo.strokeWidth = 110 * e
        x = Random.nextFloat() * (w - ancho)
        y = Random.nextFloat() * (h - alto)
        vx = (if (Random.nextBoolean()) 1 else -1) * w / 13f
        vy = (if (Random.nextBoolean()) 1 else -1) * w / 13f * 0.72f
        ultimo = SystemClock.uptimeMillis()
        colorear()
    }

    /** La luz lleva los colores vecinos al tono de ahora. */
    private fun colorear() {
        fun c(corrido: Float, s: Float) = Color.HSVToColor(floatArrayOf((tono + corrido + 360f) % 360f, s, 1f))
        val colores = intArrayOf(c(0f, 0.55f), c(40f, 0.6f), c(80f, 0.55f), c(-40f, 0.6f), c(0f, 0.55f))
        vivo.shader = SweepGradient(ancho / 2, alto / 2, colores, null)
        halo.shader = SweepGradient(ancho / 2, alto / 2, colores, null)
        halo.alpha = 26
        tenue.color = c(0f, 0.35f)
        tenue.alpha = 92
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
        c.drawPath(camino, tenue)
        // Un tramo encendido que corre por la línea; al llegar a la punta entra por la otra.
        val largo = medidor.length
        val desde = luz * largo
        val hasta = desde + largo * 0.34f
        encender(c, desde, min(hasta, largo))
        if (hasta > largo) encender(c, 0f, hasta - largo)
        c.restore()
        postInvalidateOnAnimation()
    }

    private fun encender(c: Canvas, desde: Float, hasta: Float) {
        pedazo.rewind()
        medidor.getSegment(desde, hasta, pedazo, true)
        c.drawPath(pedazo, halo)
        c.drawPath(pedazo, vivo)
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
    }
}

/** Para verlo desde el Centro de Control: cualquier botón lo cierra. */
class ProtectorActivity : Activity() {
    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        setContentView(LogoRebotando(this))
    }

    override fun onKeyDown(codigo: Int, e: KeyEvent): Boolean {
        finish()
        return true
    }
}
