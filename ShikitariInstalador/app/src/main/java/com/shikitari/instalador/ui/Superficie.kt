package com.shikitari.instalador.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.shikitari.instalador.R
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

enum class Tecla(val codigo: String, val lado: Offset, val nombre: String) {
    ARRIBA("KEYCODE_DPAD_UP", Offset(0f, -1f), "Arriba"),
    ABAJO("KEYCODE_DPAD_DOWN", Offset(0f, 1f), "Abajo"),
    IZQUIERDA("KEYCODE_DPAD_LEFT", Offset(-1f, 0f), "Izquierda"),
    DERECHA("KEYCODE_DPAD_RIGHT", Offset(1f, 0f), "Derecha"),
    OK("KEYCODE_DPAD_CENTER", Offset.Zero, "Aceptar"),
}

enum class Toque { CORTO, REPETIDO, LARGO }

/** Lo que se mueve en la superficie: dónde está el dedo, cuánta luz deja y hacia qué lado empujó la última tecla. */
@Stable
private class LuzDelDedo(private val alcance: CoroutineScope, private val vista: View) {
    var dedo by mutableStateOf(Offset.Zero)
    val toque = Animatable(0f)
    val ok = Animatable(0f)
    var lado by mutableStateOf(Offset.Zero)
    val empuje = Animatable(0f)

    fun apoyar(p: Offset) {
        dedo = p
        alcance.launch { toque.animateTo(1f, tween(90)) }
    }

    fun levantar() {
        alcance.launch { toque.animateTo(0f, tween(420)) }
        alcance.launch { ok.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 420f)) }
    }

    fun hundirOk() { alcance.launch { ok.animateTo(1f, tween(80)) } }

    fun salio(t: Tecla, como: Toque) {
        vista.performHapticFeedback(
            when {
                como == Toque.LARGO -> HapticFeedbackConstants.LONG_PRESS
                t == Tecla.OK && Build.VERSION.SDK_INT >= 30 -> HapticFeedbackConstants.CONFIRM
                t == Tecla.OK -> HapticFeedbackConstants.VIRTUAL_KEY
                else -> HapticFeedbackConstants.CLOCK_TICK
            },
        )
        if (t == Tecla.OK) {
            alcance.launch { ok.snapTo(1f); ok.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = 380f)) }
        } else {
            lado = t.lado
            alcance.launch { empuje.snapTo(1f); empuje.animateTo(0f, tween(520, easing = FastOutSlowInEasing)) }
        }
    }
}

/**
 * El control: una sola superficie. Se puede tocar en los bordes (como las flechas), deslizar el dedo (cada tramo es un
 * paso) o tocar el medio para aceptar; manteniendo apretado un borde, sigue avanzando. La luz de la tele le cae desde
 * arriba, el dedo la enciende por donde pasa y el canto brilla del lado para el que se movió.
 */
@Composable
fun Superficie(luz: EstadoLuz, fuerza: () -> Float, activa: Boolean, modifier: Modifier = Modifier, alTocar: (Tecla, Toque) -> Unit) {
    val vista = LocalView.current
    val alcance = rememberCoroutineScope()
    val e = remember { LuzDelDedo(alcance, vista) }
    val avisar by rememberUpdatedState(alTocar)
    val prendida by rememberUpdatedState(activa)
    val pincel = remember { if (Build.VERSION.SDK_INT >= 33) PincelSuperficie() else null }
    val mandar: (Tecla, Toque) -> Unit = { t, como ->
        if (prendida) e.salio(t, como)
        avisar(t, como)
    }
    Box(
        modifier
            .clearAndSetSemantics {
                contentDescription = "Control de la tele"
                onClick("Aceptar") { mandar(Tecla.OK, Toque.CORTO); true }
                customActions = Tecla.entries.map { t -> CustomAccessibilityAction(t.nombre) { mandar(t, Toque.CORTO); true } }
            }
            .pointerInput(Unit) { gestos(e, mandar) }
            .drawBehind {
                val f = fuerza()
                val color = luz.acento
                if (pincel != null && Build.VERSION.SDK_INT >= 33) {
                    val p = pincel.preparar(this, luz.mapa, luz.exposicion, color, f, e.dedo, e.toque.value, e.lado * e.empuje.value)
                    drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, p) }
                } else {
                    superficieSimple(color, f, e.dedo, e.toque.value)
                }
            },
    ) {
        Flecha(R.drawable.i_arriba, Tecla.ARRIBA, e, Alignment.TopCenter)
        Flecha(R.drawable.i_abajo, Tecla.ABAJO, e, Alignment.BottomCenter)
        Flecha(R.drawable.i_atras, Tecla.IZQUIERDA, e, Alignment.CenterStart)
        Flecha(R.drawable.i_adelante, Tecla.DERECHA, e, Alignment.CenterEnd)
        Box(
            Modifier
                .align(Alignment.Center)
                .layout { pieza, espacio ->
                    val lado = minOf(BOTON_OK.roundToPx(), (espacio.maxHeight * PARTE_OK).toInt())
                    val p = pieza.measure(Constraints.fixed(lado, lado))
                    layout(lado, lado) { p.place(0, 0) }
                }
                .graphicsLayer { val s = 1f - 0.07f * e.ok.value; scaleX = s; scaleY = s }
                .drawBehind {
                    val g = 1.25.dp.toPx()
                    drawCircle(Color.White.copy(alpha = 0.035f + 0.13f * e.ok.value.coerceIn(0f, 1f)))
                    drawCircle(
                        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.07f))),
                        radius = size.minDimension / 2 - g / 2, style = Stroke(g),
                    )
                },
            contentAlignment = Alignment.Center,
        ) { Text("OK", style = Letras.seccion) }
    }
}

private val BOTON_OK = 96.dp
/** En un celular bajito el botón del medio se achica, para que las flechas no se le encimen. */
private const val PARTE_OK = 0.4f
private val RADIO = 40.dp

@Composable
private fun androidx.compose.foundation.layout.BoxScope.Flecha(icono: Int, t: Tecla, e: LuzDelDedo, donde: Alignment) {
    Box(Modifier.align(donde).padding(14.dp)) {
        Icono(
            icono, tamano = 28.dp,
            modifier = Modifier.graphicsLayer {
                val k = if (e.lado == t.lado) e.empuje.value else 0f
                alpha = 0.62f + 0.38f * k
                translationX = t.lado.x * k * 5.dp.toPx()
                translationY = t.lado.y * k * 5.dp.toPx()
            },
        )
    }
}

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.gestos(e: LuzDelDedo, mandar: (Tecla, Toque) -> Unit) {
    val paso = 36.dp.toPx()
    awaitEachGesture {
        val radioOk = minOf(BOTON_OK.toPx(), size.height * PARTE_OK) / 2 + 6.dp.toPx()
        val primero = awaitFirstDown()
        primero.consume()
        val medio = Offset(size.width / 2f, size.height / 2f)
        val d0 = primero.position - medio
        val zona = when {
            d0.getDistance() <= radioOk -> Tecla.OK
            abs(d0.x) / size.width > abs(d0.y) / size.height -> if (d0.x > 0) Tecla.DERECHA else Tecla.IZQUIERDA
            else -> if (d0.y > 0) Tecla.ABAJO else Tecla.ARRIBA
        }
        e.apoyar(primero.position)
        if (zona == Tecla.OK) e.hundirOk()
        var origen = primero.position
        var desliza = false
        var salio = false
        var espera = if (zona == Tecla.OK) 480L else 60L
        try {
            while (true) {
                val antes = System.nanoTime()
                val ev = if (desliza || (zona == Tecla.OK && salio)) awaitPointerEvent() else withTimeoutOrNull(espera) { awaitPointerEvent() }
                if (ev == null) {
                    // Pasó el tiempo sin moverse: el borde manda su tecla y después repite; el medio es «mantener».
                    mandar(zona, if (zona == Tecla.OK) Toque.LARGO else if (salio) Toque.REPETIDO else Toque.CORTO)
                    espera = if (salio) 120L else 380L
                    salio = true
                    continue
                }
                espera = (espera - (System.nanoTime() - antes) / 1_000_000).coerceAtLeast(1)
                val c = ev.changes.firstOrNull { it.id == primero.id } ?: break
                c.consume()
                if (!c.pressed) {
                    if (!desliza && !salio) mandar(zona, Toque.CORTO)
                    break
                }
                e.dedo = c.position
                if (!desliza && !salio && (c.position - primero.position).getDistance() > viewConfiguration.touchSlop * 1.4f) {
                    desliza = true
                    origen = c.position
                }
                if (desliza) {
                    val d = c.position - origen
                    if (abs(d.x) >= paso || abs(d.y) >= paso) {
                        val t = if (abs(d.x) > abs(d.y)) (if (d.x > 0) Tecla.DERECHA else Tecla.IZQUIERDA) else (if (d.y > 0) Tecla.ABAJO else Tecla.ARRIBA)
                        mandar(t, Toque.CORTO)
                        origen += t.lado * paso
                        // Lo que se torció para el otro lado no cuenta: así no salta en diagonal.
                        origen = if (t.lado.x != 0f) origen.copy(y = c.position.y) else origen.copy(x = c.position.x)
                    }
                }
            }
        } finally {
            e.levantar()
        }
    }
}

/** Para Android 12 y anteriores: lo mismo, con degradados comunes. */
private fun DrawScope.superficieSimple(color: Color, f: Float, dedo: Offset, toque: Float) {
    val r = CornerRadius(RADIO.toPx())
    val g = 1.25.dp.toPx()
    drawRoundRect(Color(0xFF0D0E10), cornerRadius = r)
    drawRoundRect(Brush.verticalGradient(listOf(color.copy(alpha = 0.13f * f), Color.Transparent), endY = size.height * 0.6f), cornerRadius = r)
    if (toque > 0f) drawRoundRect(Brush.radialGradient(listOf(color.copy(alpha = 0.2f * toque), Color.Transparent), dedo, 110.dp.toPx()), cornerRadius = r)
    drawRoundRect(
        Brush.verticalGradient(listOf(color.copy(alpha = 0.18f + 0.5f * f), Color.White.copy(alpha = 0.08f)), endY = size.height * 0.4f),
        topLeft = Offset(g / 2, g / 2), size = Size(size.width - g, size.height - g), cornerRadius = r, style = Stroke(g),
    )
}

@RequiresApi(33)
private class PincelSuperficie {
    private val s = RuntimeShader(
        """
        uniform shader luz;
        uniform float2 medida;
        uniform float2 tam;
        uniform float radio;
        uniform float dp;
        uniform float2 dedo;
        uniform float toque;
        uniform float2 empuje;
        uniform float fuerza;
        uniform float exposicion;
        uniform float3 propia;
        half4 main(float2 p) {
            float2 m = tam * 0.5;
            float2 v = p - m;
            float2 q = abs(v) - (m - radio);
            float d = length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - radio;
            float cubre = clamp(0.5 - d, 0.0, 1.0);
            if (cubre <= 0.0) return half4(0.0);
            float2 n;
            if (q.x > 0.0 && q.y > 0.0) n = normalize(q) * sign(v);
            else n = q.x > q.y ? float2(sign(v.x), 0.0) : float2(0.0, sign(v.y));
            float y = p.y / tam.y;
            float x = mix(0.10, 0.90, p.x / tam.x);
            float3 cae = (float3(luz.eval(float2(x, 0.86) * medida).rgb) * 0.55 + float3(luz.eval(float2(x, 0.45) * medida).rgb) * 0.45) * fuerza * exposicion;
            float3 c = float3(0.052, 0.054, 0.060) * (1.0 - 0.25 * y);
            c += cae * 0.17 * exp(-y * 3.0);
            float2 f = (p - dedo) / dp;
            float r2 = dot(f, f);
            c += propia * toque * (0.15 * exp(-r2 / 2400.0) + 0.05 * exp(-r2 / 14000.0));
            float canto = smoothstep(-2.0 * dp, -0.6 * dp, d);
            float techo = clamp(-n.y, 0.0, 1.0);
            float3 borde = float3(0.075) + cae * (0.95 * techo * techo + 0.10 * (1.0 - y));
            borde += propia * toque * 0.75 * exp(-r2 / 8000.0);
            float lado = clamp(dot(n, empuje), 0.0, 1.0);
            borde += propia * lado * lado * 0.95;
            c += borde * canto;
            c += propia * 0.13 * lado * exp(d / (30.0 * dp));
            float ruido = fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453) - 0.5;
            c = max(c + ruido * 0.006, float3(0.0));
            return half4(half3(min(c, float3(1.0))) * cubre, cubre);
        }
        """,
    )
    private val pintura = Paint()

    fun preparar(d: DrawScope, mapa: Bitmap, exposicion: Float, color: Color, fuerza: Float, dedo: Offset, toque: Float, empuje: Offset): Paint {
        s.setInputShader("luz", mapa.enSombra())
        s.setFloatUniform("medida", mapa.width.toFloat(), mapa.height.toFloat())
        s.setFloatUniform("tam", d.size.width, d.size.height)
        s.setFloatUniform("radio", with(d) { RADIO.toPx() })
        s.setFloatUniform("dp", d.density)
        s.setFloatUniform("dedo", dedo.x, dedo.y)
        s.setFloatUniform("toque", toque)
        s.setFloatUniform("empuje", empuje.x, empuje.y)
        s.setFloatUniform("fuerza", fuerza)
        s.setFloatUniform("exposicion", exposicion)
        s.setFloatUniform("propia", color.red, color.green, color.blue)
        return pintura.apply { shader = s }
    }
}

