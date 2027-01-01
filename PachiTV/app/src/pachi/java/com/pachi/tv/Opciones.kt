package com.pachi.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.view.KeyEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * Un menú corto. Si es de una app, se abre al lado de su ficha; si no, al centro. Una opción puede abrir otra lista en
 * el mismo lugar; Atrás vuelve a la anterior.
 */
class Opciones(
    casa: MainActivity,
    private val ancla: RectF?,
    titulo: String?,
    lista: List<Opcion>,
    explicacion: String? = null,
    ancho: Int = if (ancla != null) 280 else 340,
) : Capa(casa) {

    private class Hoja(val titulo: String?, val explicacion: String?, val lista: List<Opcion>, val elegida: Int)

    private val anteriores = ArrayList<Hoja>()
    private var actual = Hoja(titulo, explicacion, lista, 0)
    private val columna = Columna(casa)
    private val panel = View(casa).deUnaCapa().apply { background = pastilla(Fondo.actual.panel or 0xFF000000.toInt(), dp(18f)) }
    private val sombra = Sombra(casa, ancla)
    private val margen = dp(8)
    private val anchoPanel = dp(ancho)
    private var altoPanel = 0
    private var desdeX = 0f

    override val velo = if (ancla != null) null else 1f

    /** Oscurece todo menos la ficha: se ve de qué app es el menú. */
    private class Sombra(c: Context, private val hueco: RectF?) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xA6000000.toInt() }
        private val todo = RectF()
        private val esquina = dp(14.5f)
        override fun hasOverlappingRendering() = false
        override fun onDraw(c: Canvas) {
            todo.set(0f, 0f, width.toFloat(), height.toFloat())
            when {
                hueco == null -> c.drawRect(todo, p)
                // La placa de video sabe dibujar esto sola; un camino del tamaño de la pantalla lo tendría que armar el procesador.
                Build.VERSION.SDK_INT >= 29 -> c.drawDoubleRoundRect(todo, 0f, 0f, hueco, esquina, esquina, p)
                else -> c.drawPath(Path().apply {
                    fillType = Path.FillType.EVEN_ODD
                    addRect(todo, Path.Direction.CW)
                    addRoundRect(hueco, esquina, esquina, Path.Direction.CW)
                }, p)
            }
        }
    }

    init {
        addView(sombra, llenar())
        addView(panel)
        addView(columna)
        armar(yaMismo = true)
    }

    private fun armar(yaMismo: Boolean = false) {
        columna.vaciar()
        actual.titulo?.let {
            columna.sumar(context.texto(it, 16f, Letra.Tipo.TITULO).apply { setPadding(dp(14), dp(12), dp(14), 0) }, dp(44))
        }
        actual.explicacion?.let {
            val t = context.texto(it, 13.5f, color = Tono.SUAVE, renglones = 5).apply { setPadding(dp(14), 0, dp(14), 0) }
            t.measure(MeasureSpec.makeMeasureSpec(anchoPanel - margen * 2, MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED)
            columna.sumar(t, t.measuredHeight + dp(10))
        }
        for (o in actual.lista) columna.sumar(PiezaOpcion(context, o), dp(46))
        columna.elegir(actual.lista.indexOfFirst { it.marcada }.takeIf { it >= 0 } ?: actual.elegida.coerceIn(0, max(0, actual.lista.lastIndex)), yaMismo)
        altoPanel = min(columna.altoTotal + margen * 2, resources.displayMetrics.heightPixels - dp(56))
        requestLayout()
    }

    override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
        sombra.layout(0, 0, r, b)
        val x: Int
        val y: Int
        if (ancla != null) {
            // Al costado de la ficha, del lado que tenga lugar. En un renglón de Ajustes, encima, sobre su valor.
            val derecha = ancla.right + dp(18f) + anchoPanel <= r - dp(28)
            x = when {
                derecha -> ancla.right + dp(18f)
                ancla.width() > dp(400f) && ancla.left - dp(18f) - anchoPanel < dp(28) -> ancla.right - anchoPanel - dp(10f)
                else -> ancla.left - dp(18f) - anchoPanel
            }.toInt()
            y = (ancla.centerY() - altoPanel / 2f).toInt().coerceIn(dp(28), b - altoPanel - dp(28))
            desdeX = if (derecha) -1f else 1f
        } else {
            x = (r - anchoPanel) / 2
            y = (b - altoPanel) / 2
        }
        panel.layout(x, y, x + anchoPanel, y + altoPanel)
        columna.measure(MeasureSpec.makeMeasureSpec(anchoPanel - margen * 2, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(altoPanel - margen * 2, MeasureSpec.EXACTLY))
        columna.layout(x + margen, y + margen, x + anchoPanel - margen, y + altoPanel - margen)
    }

    override fun mover(p: Float) {
        val a = p.coerceIn(0f, 1f)
        sombra.alpha = a
        for (v in arrayOf(panel, columna)) {
            v.alpha = a
            v.translationX = (1 - p) * desdeX * dp(18f)
            v.translationY = if (ancla == null) (1 - p) * dp(18f) else 0f
        }
    }

    override fun tecla(codigo: Int): Boolean {
        val paso = when (codigo) {
            KeyEvent.KEYCODE_DPAD_UP -> -1
            KeyEvent.KEYCODE_DPAD_DOWN -> 1
            // Hacia donde está la ficha se vuelve a ella.
            KeyEvent.KEYCODE_DPAD_LEFT -> { if (ancla != null && desdeX < 0) if (!atras()) casa.sacar(this); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (ancla != null && desdeX > 0) if (!atras()) casa.sacar(this); return true }
            else -> return false
        }
        if (columna.mover(paso)) marcar() else casa.linea.topar(0f, paso * dp(200f))
        return true
    }

    override fun ok() {
        val o = (columna.pieza() as? PiezaOpcion)?.opcion ?: return
        if (!o.sigue && !o.queda) casa.sacar(this)
        o.hacer()
    }

    /** Muestra otra lista en el mismo panel. */
    fun seguir(titulo: String?, lista: List<Opcion>, explicacion: String? = null) {
        anteriores.add(Hoja(actual.titulo, actual.explicacion, actual.lista, columna.elegida))
        actual = Hoja(titulo, explicacion, lista, 0)
        armar()
        post { marcar() }
    }

    /** Cambia los datos de la lista que se está mostrando, sin mover lo elegido. */
    fun actualizar(lista: List<Opcion>) {
        if (anteriores.isNotEmpty()) return
        actual = Hoja(actual.titulo, actual.explicacion, lista, columna.elegida)
        armar(yaMismo = true)
        // Si llegaron renglones nuevos, el panel creció y lo elegido cambió de lugar.
        post { if (casa.arribaDeTodo(this)) marcar() }
    }

    override fun atras(): Boolean {
        val a = anteriores.removeLastOrNull() ?: return false
        actual = a
        armar()
        post { marcar() }
        return true
    }

    override fun marcar(saltar: Boolean) {
        val r = columna.lugarFinal() ?: return
        r.offset(columna.left.toFloat(), columna.top.toFloat())
        casa.linea.ir(r.left, r.top, r.right, r.bottom, dp(11f), aire = 0f, saltar = saltar)
    }
}
