package com.pachi.tv

import android.view.View
import android.widget.FrameLayout

/**
 * Un panel o una pantalla que se apoya sobre el Inicio (menú, Centro de Control, Ajustes…). Se apilan: el control
 * siempre le habla a la de arriba, y Atrás cierra esa y vuelve a la anterior.
 */
abstract class Capa(val casa: MainActivity) : FrameLayout(casa) {

    /** 0 = afuera, 1 = en su lugar. */
    private val entrada = Vaiven(0f, 0.36f, 0.94f) { mover(it) }

    /** Cuánto se oscurece y desenfoca el fondo mientras está abierta; null = queda como estaba. */
    open val velo: Float? = 1f

    /** true = ocupa toda la pantalla: al abrirla, se cierra lo que hubiera debajo. */
    open val entera = false

    /** Cómo entra y sale: recibe de 0 a 1. */
    protected open fun mover(p: Float) { alpha = p.coerceIn(0f, 1f) }

    /** Una flecha. Devuelve true si la usó. */
    abstract fun tecla(codigo: Int): Boolean
    abstract fun ok()
    open fun larga(): Boolean = false
    open fun apretar(si: Boolean) {}

    /** Atrás. Devuelve true si se resolvió acá adentro (por ejemplo, volver a la lista). */
    open fun atras(): Boolean = false

    /** Manda la línea a lo que está elegido. */
    abstract fun marcar(saltar: Boolean = false)

    /** Botones que no son flechas ni OK. */
    open fun otra(codigo: Int): Boolean = false

    open fun alAbrir() {}
    open fun alCerrar() {}

    fun abrir() {
        entrada.poner(0f)
        entrada.ir(1f)
        alAbrir()
    }

    fun cerrar(fin: () -> Unit) {
        alCerrar()
        entrada.ir(0f, fin)
    }

    /** La saca de una, sin animar. */
    fun terminar() = entrada.poner(0f)

    override fun hasOverlappingRendering() = false

    /** Dónde está una vista adentro de la pantalla, sin contar animaciones de entrada. */
    protected fun lugarDe(v: View): android.graphics.RectF {
        var x = 0f
        var y = 0f
        var a: View? = v
        while (a != null && a !== this) {
            x += a.left - ((a.parent as? View)?.scrollX ?: 0)
            y += a.top - ((a.parent as? View)?.scrollY ?: 0)
            a = a.parent as? View
        }
        return android.graphics.RectF(x, y, x + v.width, y + v.height)
    }
}
