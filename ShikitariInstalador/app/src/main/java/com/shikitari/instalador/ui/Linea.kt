package com.shikitari.instalador.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min

/*
 * La línea de luz. El logo TF es un solo trazo continuo, y ese trazo hace de todo en la app: corre por el borde de lo
 * que está trabajando, marca la pestaña elegida y se dibuja a medida que avanza una tarea.
 */

/** Mientras [activa], una luz da vueltas por el borde: es la forma de decir «esperá» en toda la app. */
fun Modifier.lineaCorriendo(activa: Boolean, radio: Dp, color: Color = Color.White, grosor: Dp = 2.dp, adentro: Dp = 0.dp): Modifier = composed {
    val prendida by animateFloatAsState(if (activa) 1f else 0f, tween(260), label = "línea")
    if (prendida <= 0f) return@composed Modifier
    val reducido = LocalReducido.current
    val vuelta = rememberInfiniteTransition(label = "vuelta").animateFloat(
        0f, 1f, infiniteRepeatable(tween(if (reducido) 6000 else 1900, easing = LinearEasing), RepeatMode.Restart), label = "vuelta",
    )
    drawWithCache {
        val g = grosor.toPx()
        val m = adentro.toPx() + g / 2
        val r = min(radio.toPx() - m, min(size.width, size.height) / 2 - m).coerceAtLeast(0f)
        val borde = Path().apply { addRoundRect(RoundRect(Rect(m, m, size.width - m, size.height - m), CornerRadius(r))) }
        val medida = PathMeasure().apply { setPath(borde, true) }
        val largo = medida.length
        val cola = largo * 0.34f
        val trozo = Path()
        val pincel = Stroke(g, cap = StrokeCap.Round)
        onDrawWithContent {
            drawContent()
            val cabeza = vuelta.value * largo
            // La cola: trazos uno encima del otro. Todos llegan a la cabeza y cada uno empieza un poco más adelante,
            // así se apaga de a poco sin que se noten las uniones.
            var antes = 0f
            for (i in 1..PEDAZOS) {
                val total = (i / PEDAZOS.toFloat()).let { it * it }
                val suma = (total - antes) / (1f - antes)
                antes = total
                val desde = cabeza - cola * (1f - (i - 1f) / PEDAZOS)
                trozo.rewind()
                if (desde < 0f) {
                    medida.getSegment(desde + largo, largo, trozo, true)
                    medida.getSegment(0f, cabeza, trozo, false)
                } else medida.getSegment(desde, cabeza, trozo, true)
                drawPath(trozo, color, prendida * suma, pincel)
            }
        }
    }
}

private const val PEDAZOS = 26

/** El logo dibujado con su único trazo, hasta donde llegue [avance] (0 a 1). El resto queda apenas marcado. */
@Composable
fun LogoLinea(avance: () -> Float, modifier: Modifier = Modifier, color: Color = Color.White, resto: Color = Color(0xFF26282C), grosor: Float = 34f) {
    val trazo = remember { PathParser().parsePathString(TRAZO_LOGO).toPath() }
    val medida = remember { PathMeasure().apply { setPath(trazo, false) } }
    val parte = remember { Path() }
    Canvas(modifier) {
        val e = min(size.width / ANCHO_LOGO, size.height / ALTO_LOGO)
        val a = avance().coerceIn(0f, 1f)
        val estilo = Stroke(grosor, cap = StrokeCap.Butt, join = StrokeJoin.Miter, miter = 8f)
        scale(e, e, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            if (resto.alpha > 0f) drawPath(trazo, resto, style = estilo)
            if (a > 0f) {
                parte.rewind()
                medida.getSegment(0f, medida.length * a, parte, true)
                drawPath(parte, color, style = estilo)
            }
        }
    }
}

const val TRAZO_LOGO = "M238,396 V131 H85 L24,26 H873 L448,759 V547 L569,340 H448 V236 H630 L690,131 H343 V578"
const val ANCHO_LOGO = 897f
const val ALTO_LOGO = 783f
