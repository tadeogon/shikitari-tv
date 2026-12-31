package com.pachi.tv

import android.view.Choreographer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Todo lo que se mueve en Ziota va con resortes: se pueden redirigir en pleno movimiento sin saltos
 * (el control manda flechas mucho más rápido de lo que dura una animación común).
 *
 * Un solo reloj ([Motor]) los mueve a todos, una vez por cuadro, y se apaga cuando no queda nada moviéndose:
 * en reposo, Ziota no gasta nada. Las cuentas usan el tiempo real, así que si la tele pierde un cuadro
 * el movimiento no se hace más lento.
 */
interface Animado {
    /** Avanza [dt] segundos. Devuelve false cuando ya llegó. */
    fun paso(dt: Float): Boolean
}

object Motor {
    /** Con las animaciones apagadas (Ajustes), todo llega de una. */
    var quieto = false

    private val vivos = ArrayList<Animado>()
    private var pedido = false
    private var ultimo = 0L
    private val cuadro = Choreographer.FrameCallback { ahora -> avanzar(ahora) }

    fun sumar(a: Animado) {
        if (a !in vivos) vivos.add(a)
        if (!pedido) {
            pedido = true
            ultimo = 0L
            Choreographer.getInstance().postFrameCallback(cuadro)
        }
    }

    fun sacar(a: Animado) {
        vivos.remove(a)
    }

    private fun avanzar(ahora: Long) {
        val dt = if (ultimo == 0L) 1f / 60f else ((ahora - ultimo) / 1e9f).coerceIn(0.001f, 0.064f)
        ultimo = ahora
        // Copia: al avanzar, alguno puede sumar o sacar a otro.
        for (a in vivos.toTypedArray()) if (!a.paso(if (quieto) 10f else dt)) vivos.remove(a)
        if (vivos.isEmpty()) {
            pedido = false
        } else {
            Choreographer.getInstance().postFrameCallback(cuadro)
        }
    }
}

/**
 * Un resorte. [respuesta] es cuánto tarda, en segundos; [freno] 1 = llega sin pasarse, menos de 1 = rebota apenas.
 * [umbral] es la distancia a la que se da por llegado (medio pixel, o milésimas si es una transparencia).
 */
class Resorte(
    inicial: Float,
    var respuesta: Float = 0.34f,
    var freno: Float = 0.88f,
    private val umbral: Float = 0.4f,
) {
    var valor = inicial
    var meta = inicial
    var velocidad = 0f
    val llego get() = valor == meta && velocidad == 0f

    fun poner(v: Float) {
        valor = v
        meta = v
        velocidad = 0f
    }

    /** Avanza y devuelve true si sigue en movimiento. Es la solución exacta del resorte: nunca se descontrola. */
    fun avanzar(dt: Float): Boolean {
        if (llego) return false
        val w = (2 * PI / respuesta).toFloat()
        val x0 = valor - meta
        if (freno < 0.999f) {
            val wd = w * sqrt(1 - freno * freno)
            val e = exp(-freno * w * dt)
            val c = cos(wd * dt)
            val s = sin(wd * dt)
            val b = (velocidad + freno * w * x0) / wd
            valor = meta + e * (x0 * c + b * s)
            velocidad = e * ((b * wd - freno * w * x0) * c - (x0 * wd + freno * w * b) * s)
        } else {
            val e = exp(-w * dt)
            val b = velocidad + w * x0
            valor = meta + (x0 + b * dt) * e
            velocidad = (b - w * (x0 + b * dt)) * e
        }
        if (abs(valor - meta) < umbral && abs(velocidad) < umbral * 12) {
            valor = meta
            velocidad = 0f
            return false
        }
        return true
    }
}

/** Un valor suelto con resorte que avisa cada vez que cambia. */
class Vaiven(
    inicial: Float,
    respuesta: Float = 0.34f,
    freno: Float = 0.92f,
    umbral: Float = 0.002f,
    private val alCambiar: (Float) -> Unit,
) : Animado {
    private val r = Resorte(inicial, respuesta, freno, umbral)
    private var alLlegar: (() -> Unit)? = null
    val valor get() = r.valor
    val meta get() = r.meta

    fun ir(a: Float, fin: (() -> Unit)? = null) {
        alLlegar = fin
        r.meta = a
        if (r.llego) {
            alCambiar(a)
            terminar()
        } else {
            Motor.sumar(this)
        }
    }

    fun poner(v: Float) {
        alLlegar = null
        r.poner(v)
        Motor.sacar(this)
        alCambiar(v)
    }

    override fun paso(dt: Float): Boolean {
        val sigue = r.avanzar(dt)
        alCambiar(r.valor)
        if (!sigue) terminar()
        return !r.llego
    }

    private fun terminar() {
        val fin = alLlegar
        alLlegar = null
        fin?.invoke()
    }
}
