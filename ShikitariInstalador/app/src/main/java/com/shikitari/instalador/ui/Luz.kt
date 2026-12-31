package com.shikitari.instalador.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * La luz que sale de la tele.
 *
 * De lo que muestra la tele se guarda una versión mínima (32 × 18 puntos, muy desenfocada). Con eso se ilumina la app:
 * el negro alrededor de la imagen, el borde del control y la línea que marca lo elegido. Cambia despacio, como la luz
 * de una tele en la pared, y cuando no hay cambios no trabaja.
 */
@Stable
class EstadoLuz {
    private val ahora = FloatArray(PUNTOS * 3)
    private val meta = FloatArray(PUNTOS * 3)
    private val pixeles = IntArray(PUNTOS)

    /** La imagen mínima que se está viendo ahora. */
    var mapa by mutableStateOf(negro())
        private set

    /** El color más vivo de la imagen, aclarado para que se lea sobre negro. Blanco si no hay ninguno. */
    var acento by mutableStateOf(Color.White)
        private set

    /** Cambia cada vez que llega una imagen nueva. */
    var vez by mutableIntStateOf(0)
        private set

    /** Qué tan oscura es la última imagen que llegó (0 = negra). Sirve para notar las apps que no se dejan ver. */
    var brillo = 0f
        private set

    /** En un cuarto a oscuras el ojo se acostumbra: cuanto más oscura la imagen, más se levanta su luz. */
    var exposicion = 1f
        private set

    /** Toma la luz de una imagen (puede ser chica). */
    fun alumbrar(imagen: Bitmap) {
        val b = if (imagen.width == MEDIO_ANCHO && imagen.height == MEDIO_ALTO) imagen
        else Bitmap.createScaledBitmap(imagen, MEDIO_ANCHO, MEDIO_ALTO, true)
        val p = IntArray(MEDIO_ANCHO * MEDIO_ALTO)
        b.getPixels(p, 0, MEDIO_ANCHO, 0, 0, MEDIO_ANCHO, MEDIO_ALTO)
        var suma = 0f
        for (y in 0 until ALTO) for (x in 0 until ANCHO) {
            var r = 0f; var g = 0f; var a = 0f
            for (j in 0 until 3) for (i in 0 until 3) {
                val c = p[(y * 3 + j) * MEDIO_ANCHO + x * 3 + i]
                r += (c shr 16 and 255); g += (c shr 8 and 255); a += (c and 255)
            }
            r /= 9f; g /= 9f; a /= 9f
            // Un poco más de color que en la imagen: la luz reflejada se ve más lavada.
            val gris = (r + g + a) / 3f
            suma += gris
            val k = (y * ANCHO + x) * 3
            meta[k] = (gris + (r - gris) * 1.35f).coerceIn(0f, 255f)
            meta[k + 1] = (gris + (g - gris) * 1.35f).coerceIn(0f, 255f)
            meta[k + 2] = (gris + (a - gris) * 1.35f).coerceIn(0f, 255f)
        }
        brillo = suma / PUNTOS / 255f
        repeat(2) { desenfocar() }
        vez++
    }

    /** Luz inventada con los colores de una app, para cuando no deja ver su imagen. */
    fun alumbrar(arriba: Color, abajo: Color) {
        // Algunas fichas son oscuras para que se lea el logo; la luz conserva el tono pero nunca baja de esto.
        val fuerza = 255f * (0.43f / maxOf(arriba.red, arriba.green, arriba.blue, 0.01f)).coerceAtLeast(1f)
        for (y in 0 until ALTO) for (x in 0 until ANCHO) {
            val t = (x / (ANCHO - 1f) * 0.45f + y / (ALTO - 1f) * 0.55f)
            val k = (y * ANCHO + x) * 3
            meta[k] = fuerza * (arriba.red + (abajo.red - arriba.red) * t)
            meta[k + 1] = fuerza * (arriba.green + (abajo.green - arriba.green) * t)
            meta[k + 2] = fuerza * (arriba.blue + (abajo.blue - arriba.blue) * t)
        }
        vez++
    }

    fun apagar() {
        meta.fill(0f)
        vez++
    }

    private fun desenfocar() {
        val copia = meta.copyOf()
        for (y in 0 until ALTO) for (x in 0 until ANCHO) for (c in 0 until 3) {
            var s = 0f; var n = 0
            for (j in -1..1) for (i in -1..1) {
                val xx = x + i; val yy = y + j
                if (xx in 0 until ANCHO && yy in 0 until ALTO) { s += copia[(yy * ANCHO + xx) * 3 + c]; n++ }
            }
            meta[(y * ANCHO + x) * 3 + c] = s / n
        }
    }

    /** Se acerca a la imagen nueva. Devuelve false cuando ya llegó. */
    private fun avanzar(segundos: Float): Boolean {
        val k = 1f - exp(-segundos / 0.38f)
        var falta = 0f
        for (i in ahora.indices) {
            val d = meta[i] - ahora[i]
            ahora[i] += d * k
            falta = max(falta, abs(d))
        }
        val sigue = falta > 1.2f
        if (!sigue) meta.copyInto(ahora)
        pintar()
        return sigue
    }

    /** Sin animación (al empezar, o con las animaciones apagadas). */
    fun saltar() {
        meta.copyInto(ahora)
        pintar()
    }

    private fun pintar() {
        var pr = 0f; var pg = 0f; var pb = 0f; var peso = 0f; var total = 0f
        for (i in 0 until PUNTOS) {
            val r = ahora[i * 3]; val g = ahora[i * 3 + 1]; val b = ahora[i * 3 + 2]
            pixeles[i] = (255 shl 24) or (r.roundToInt() shl 16) or (g.roundToInt() shl 8) or b.roundToInt()
            val mayor = max(r, max(g, b)); val menor = min(r, min(g, b))
            total += mayor
            val viveza = if (mayor < 24f) 0f else (mayor - menor) / mayor * (mayor / 255f)
            val w = viveza * viveza
            pr += r * w; pg += g * w; pb += b * w; peso += w
        }
        exposicion = (0.34f / (total / PUNTOS / 255f + 0.02f)).coerceIn(1f, 2.8f)
        mapa = Bitmap.createBitmap(pixeles, ANCHO, ALTO, Bitmap.Config.ARGB_8888)
        acento = aclarar(pr, pg, pb, peso)
    }

    private fun aclarar(r: Float, g: Float, b: Float, peso: Float): Color {
        if (peso < 0.5f) return Color.White
        val mayor = max(r, max(g, b))
        // Se lleva a brillo pleno y se mezcla con blanco: es luz, no pintura.
        val fuerza = (peso / 30f).coerceIn(0.25f, 0.72f)
        fun canal(v: Float) = 1f - (1f - v / mayor) * fuerza
        return Color(canal(r), canal(g), canal(b))
    }

    /** Mantiene la luz en movimiento mientras haga falta. */
    @Composable
    fun Mover() {
        val reducido = LocalReducido.current
        LaunchedEffect(vez) {
            if (reducido) {
                saltar()
                return@LaunchedEffect
            }
            var antes = withFrameNanos { it }
            while (true) {
                val t = withFrameNanos { it }
                if (!avanzar(((t - antes) / 1e9f).coerceIn(0.001f, 0.05f))) break
                antes = t
            }
        }
    }

    companion object {
        const val ANCHO = 32
        const val ALTO = 18
        private const val PUNTOS = ANCHO * ALTO
        /** Tamaño al que conviene pedirle la imagen a la tele: el triple, para promediar y que no titile. */
        const val MEDIO_ANCHO = ANCHO * 3
        const val MEDIO_ALTO = ALTO * 3

        private fun negro() = Bitmap.createBitmap(ANCHO, ALTO, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLACK) }
    }
}

/** El resplandor alrededor de la imagen: cada punto del fondo toma el color del borde de la tele que le queda más cerca. */
@Composable
fun Resplandor(luz: EstadoLuz, marco: () -> Rect, fuerza: () -> Float, modifier: Modifier = Modifier) {
    val pincel = remember { if (Build.VERSION.SDK_INT >= 33) PincelResplandor() else null }
    Canvas(modifier) {
        val m = marco()
        val f = fuerza()
        if (m.width <= 0f || f <= 0f) return@Canvas
        if (pincel != null && Build.VERSION.SDK_INT >= 33) {
            val p = pincel.preparar(luz.mapa, luz.exposicion, m, f, 150.dp.toPx() * (0.45f + 0.55f * m.width / size.width), (1.22f - 1.25f * m.width / size.width).coerceIn(0f, 1f))
            drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, p) }
        } else {
            resplandorSimple(luz, m, f)
        }
    }
}

/** Para Android 12 y anteriores: la misma imagen mínima, agrandada y apagándose hacia los bordes. */
private fun DrawScope.resplandorSimple(luz: EstadoLuz, m: Rect, f: Float) {
    val crece = m.height * 0.55f
    val arriba = m.top - crece * 0.6f
    val alto = m.height + crece * 1.9f
    drawImage(
        luz.mapa.asImageBitmap(),
        dstOffset = IntOffset((m.left - crece).roundToInt(), arriba.roundToInt()),
        dstSize = IntSize((m.width + crece * 2).roundToInt(), alto.roundToInt()),
        alpha = (0.34f * f * luz.exposicion).coerceAtMost(0.8f),
        filterQuality = FilterQuality.High,
    )
    drawRect(
        Brush.verticalGradient(0f to Color.Black, 0.22f to Color.Transparent, 0.45f to Color.Transparent, 1f to Color.Black, startY = arriba, endY = arriba + alto),
        topLeft = Offset(0f, arriba - 1), size = Size(size.width, alto + 2),
    )
    val izquierda = m.left - crece
    val ancho = m.width + crece * 2
    drawRect(
        Brush.horizontalGradient(0f to Color.Black, 0.24f to Color.Transparent, 0.76f to Color.Transparent, 1f to Color.Black, startX = izquierda, endX = izquierda + ancho),
        topLeft = Offset(izquierda - 1, arriba - 1), size = Size(ancho + 2, alto + 2),
    )
}

@RequiresApi(33)
private class PincelResplandor {
    private val s = RuntimeShader(
        """
        uniform shader luz;
        uniform float2 medida;
        uniform float4 marco;
        uniform float fuerza;
        uniform float alcance;
        uniform float exposicion;
        uniform float suave;
        half4 main(float2 p) {
            float2 c = clamp(p, marco.xy, marco.zw);
            float2 u = (c - marco.xy) / (marco.zw - marco.xy);
            // Cerca de la tele manda el borde que queda al lado; más lejos se mezcla la imagen entera.
            float3 cerca = float3(luz.eval(mix(float2(0.5), u, mix(0.80, 0.34, suave)) * medida).rgb);
            float3 lejos = float3(luz.eval(mix(float2(0.5), u, mix(0.45, 0.16, suave)) * medida).rgb) * 0.6
                + float3(luz.eval(float2(0.28, 0.5) * medida).rgb) * 0.2 + float3(luz.eval(float2(0.72, 0.5) * medida).rgb) * 0.2;
            float d = distance(p, c) / alcance;
            float3 luces = cerca * 0.42 * exp(-d * 4.6) + lejos * 0.30 * exp(-d * d * 1.5);
            float ruido = fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453) - 0.5;
            float3 salida = luces * exposicion * fuerza + ruido * 0.0065;
            return half4(half3(max(salida, float3(0.0))), 1.0);
        }
        """,
    )
    private val pintura = Paint().apply { shader = s }

    fun preparar(mapa: Bitmap, exposicion: Float, m: Rect, fuerza: Float, alcance: Float, suave: Float): Paint {
        s.setInputShader("luz", mapa.enSombra())
        s.setFloatUniform("medida", mapa.width.toFloat(), mapa.height.toFloat())
        s.setFloatUniform("marco", m.left, m.top, m.right, m.bottom)
        s.setFloatUniform("fuerza", fuerza)
        s.setFloatUniform("alcance", alcance)
        s.setFloatUniform("exposicion", exposicion)
        s.setFloatUniform("suave", suave) // en la tele chiquita los rayos de cada borde quedarían como una cruz
        return pintura.apply { shader = s }
    }
}

@RequiresApi(33)
fun Bitmap.enSombra() = BitmapShader(this, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }

/** Mezcla de colores para lo que apenas se tiñe con la luz. */
fun Color.con(otro: Color, parte: Float) = androidx.compose.ui.graphics.lerp(this, otro, parte)

