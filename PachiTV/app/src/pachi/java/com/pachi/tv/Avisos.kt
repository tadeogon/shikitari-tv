package com.pachi.tv

import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

/**
 * Los avisos cortos de Ziota. Salen de la isla: la misma píldora negra, en el mismo lugar. Si había música, la isla le
 * presta el lugar y vuelve cuando el aviso se va.
 */
class Avisos(private val casa: MainActivity) : FrameLayout(casa) {

    private val dibujo: ImageView = casa.icono(R.drawable.i_info, 18)
    private val letra = casa.texto("", 14f, Letra.Tipo.MEDIO, renglones = 2)
    private val pildora = LinearLayout(casa).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(44)
        setPadding(dp(16), dp(10), dp(20), dp(10))
        background = pastilla(0xFF000000.toInt(), dp(22f)).apply { setStroke(dp(1), 0x1FFFFFFF) }
        addView(dibujo, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) })
        addView(letra)
        visibility = View.INVISIBLE
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val espera = Handler(Looper.getMainLooper())
    private var fijo: Pair<String, Int>? = null
    private val baja = Vaiven(0f, 0.36f, 0.84f) {
        pildora.alpha = it.coerceIn(0f, 1f)
        pildora.translationY = (1 - it) * -dp(30f)
        pildora.scaleX = mezclar(0.86f, 1f, it)
        pildora.scaleY = pildora.scaleX
        pildora.visibility = if (it <= 0.01f) View.INVISIBLE else View.VISIBLE
        casa.inicio.isla.prestarLugar(it.coerceIn(0f, 1f))
    }

    init {
        letra.maxWidth = dp(480)
        addView(pildora, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(26) })
    }

    /** Muestra un aviso un ratito. Uno nuevo reemplaza al anterior. */
    fun decir(texto: String, icono: Int = R.drawable.i_info) {
        poner(texto, icono)
        espera.removeCallbacksAndMessages(null)
        espera.postDelayed({ fijo?.let { poner(it.first, it.second) } ?: baja.ir(0f) }, 2200L + texto.length * 28L)
    }

    /** Un aviso que se queda hasta [soltar] (por ejemplo, mientras se mueve una app). */
    fun fijar(texto: String, icono: Int) {
        fijo = texto to icono
        espera.removeCallbacksAndMessages(null)
        poner(texto, icono)
    }

    fun soltar() {
        fijo = null
        espera.removeCallbacksAndMessages(null)
        baja.ir(0f)
    }

    private fun poner(texto: String, icono: Int) {
        letra.text = texto
        dibujo.setImageResource(icono)
        baja.ir(1f)
    }
}
