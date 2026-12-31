package com.shikitari.instalador.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// ---------- Lo que se puede pedir desde la lógica ----------

data class Opcion(val texto: String, @DrawableRes val icono: Int? = null, val peligro: Boolean = false, val accion: () -> Unit)

data class HojaPedida(val titulo: String, val detalle: String? = null, val opciones: List<Opcion>)

data class ConfirmacionPedida(
    val titulo: String,
    val mensaje: String,
    val si: String,
    val peligro: Boolean = false,
    val no: String = "Cancelar",
    val alResponder: (Boolean) -> Unit,
)

data class TextoPedido(val titulo: String, val valor: String, val pista: String, val guardar: String = "Guardar", val alGuardar: (String) -> Unit)

/** Lo que está abierto encima de todo. Se puede pedir desde cualquier hilo. */
class Dialogos {
    var hoja by mutableStateOf<HojaPedida?>(null)
    var confirmacion by mutableStateOf<ConfirmacionPedida?>(null)
    var texto by mutableStateOf<TextoPedido?>(null)
}

/** Para abrir una hoja con contenido propio desde cualquier pantalla. */
@Stable
class Hojas {
    internal var contenido by mutableStateOf<(@Composable ColumnScope.(cerrar: () -> Unit) -> Unit)?>(null)
    /** Cuánto subió la hoja (0 a 1): la app se aleja un poco mientras tanto. */
    internal var subida by mutableFloatStateOf(0f)

    fun abrir(c: @Composable ColumnScope.(cerrar: () -> Unit) -> Unit) {
        contenido = c
    }

    fun cerrar() {
        contenido = null
    }
}

val LocalHojas = staticCompositionLocalOf<Hojas> { error("Falta la capa de hojas") }

/** Todas las hojas de la app, dibujadas en la raíz. */
@Composable
fun CapaHojas(hojas: Hojas, d: Dialogos, luz: Color) {
    HojaBase(hojas.contenido, { hojas.contenido = null }, luz, alSubir = { hojas.subida = it }) { c -> c { hojas.contenido = null } }
    HojaBase(d.hoja, { d.hoja = null }, luz) { h -> Opciones(h) { d.hoja = null } }
    HojaBase(d.texto, { d.texto = null }, luz) { t -> PedirTexto(t) { d.texto = null } }
    HojaBase(d.confirmacion, {
        val c = d.confirmacion
        d.confirmacion = null
        c?.alResponder?.invoke(false)
    }, luz) { c ->
        Confirmar(c) { si ->
            d.confirmacion = null
            c.alResponder(si)
        }
    }
}

/**
 * Una hoja que sube desde abajo. Se cierra tocando afuera, con «atrás» o arrastrándola. Es parte de la misma pantalla
 * (no una ventana aparte), así la luz de la tele también le llega al borde.
 */
@Composable
private fun <T : Any> HojaBase(pedida: T?, alCerrar: () -> Unit, luz: Color, alSubir: (Float) -> Unit = {}, contenido: @Composable ColumnScope.(T) -> Unit) {
    var mostrada by remember { mutableStateOf<T?>(null) }
    if (pedida != null) mostrada = pedida
    val actual = mostrada ?: return
    val reducido = LocalReducido.current
    val alcance = rememberCoroutineScope()
    var alto by remember { mutableIntStateOf(1) }
    val subida = remember { Animatable(0f) }
    LaunchedEffect(pedida != null, alto > 1) {
        if (alto <= 1) return@LaunchedEffect
        if (pedida != null) {
            subida.animateTo(1f, if (reducido) tween(150) else spring(dampingRatio = 0.86f, stiffness = 360f)) { alSubir(value) }
        } else {
            subida.animateTo(0f, tween(210, easing = FastOutLinearInEasing)) { alSubir(value) }
            mostrada = null
        }
    }
    val mover: (Float) -> Unit = { dy -> alcance.launch { subida.snapTo((subida.value - dy / alto).coerceIn(0f, 1f)) } }
    val soltar: (Float) -> Unit = { v ->
        if (subida.value < 0.65f || v > 1400f) alCerrar()
        else alcance.launch { subida.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 420f)) }
    }
    val rollo = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (available.y < 0 && subida.value < 1f && subida.targetValue == subida.value) { mover(available.y); Offset(0f, available.y) } else Offset.Zero

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                if (available.y > 0 && source == NestedScrollSource.UserInput) { mover(available.y); Offset(0f, available.y) } else Offset.Zero

            override suspend fun onPreFling(available: Velocity): Velocity =
                if (subida.value < 1f && subida.targetValue == subida.value) { soltar(available.y); available } else Velocity.Zero
        }
    }
    // El gesto de volver la va bajando con el dedo.
    PredictiveBackHandler(enabled = pedida != null) { avance ->
        try {
            avance.collect { if (!reducido) subida.snapTo(1f - 0.14f * it.progress) }
            alCerrar()
        } catch (e: CancellationException) {
            alcance.launch { subida.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 420f)) }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = subida.value * 0.72f }.background(Color.Black)
                .pointerInput(Unit) { detectTapGestures { alCerrar() } },
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .imePadding()
                .heightIn(max = maxHeight * 0.88f)
                .onSizeChanged { alto = it.height }
                .graphicsLayer {
                    translationY = if (reducido) 0f else (1f - subida.value) * alto
                    alpha = if (reducido) subida.value else if (alto <= 1) 0f else 1f
                }
                .pointerInput(Unit) { detectTapGestures { } }
                .draggable(rememberDraggableState { mover(it) }, Orientation.Vertical, onDragStopped = { soltar(it) })
                .clip(Formas.hoja)
                .background(Colores.hoja)
                .drawWithContent {
                    drawContent()
                    // La luz de la tele le pega en el canto de arriba.
                    val g = 1.dp.toPx()
                    val r = 32.dp.toPx()
                    drawRoundRect(
                        Brush.verticalGradient(listOf(luz.copy(alpha = 0.55f), luz.copy(alpha = 0.06f), Color.Transparent), endY = r * 1.6f),
                        topLeft = Offset(g / 2, g / 2), size = Size(size.width - g, size.height + r), cornerRadius = CornerRadius(r), style = Stroke(g),
                    )
                }
                .nestedScroll(rollo)
                .semantics { paneTitle = "Opciones" },
        ) {
            Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(34.dp, 4.dp).background(Color(0xFF3A3D43), Formas.redonda))
            }
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 18.dp).navigationBarsPadding(),
            ) { contenido(actual) }
        }
    }
}

@Composable
fun TituloHoja(titulo: String, detalle: String? = null) {
    Text(titulo, style = Letras.tele, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
    if (!detalle.isNullOrBlank()) Text(detalle, style = Letras.detalle, modifier = Modifier.padding(top = 5.dp))
}

@Composable
private fun Opciones(h: HojaPedida, cerrar: () -> Unit) {
    TituloHoja(h.titulo, h.detalle)
    Hueco(10)
    h.opciones.forEach { o ->
        Fila(o.texto, icono = o.icono, color = if (o.peligro) Colores.error else Colores.texto) {
            cerrar()
            o.accion()
        }
    }
}

@Composable
private fun Confirmar(c: ConfirmacionPedida, responder: (Boolean) -> Unit) {
    TituloHoja(c.titulo)
    Text(c.mensaje, style = Letras.cuerpo, color = Colores.texto2, modifier = Modifier.padding(top = 8.dp, bottom = 22.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Boton(c.no, { responder(false) }, Modifier.weight(1f), Peso.SUAVE)
        Boton(c.si, { responder(true) }, Modifier.weight(1f), if (c.peligro) Peso.PELIGRO else Peso.LLENO)
    }
}

@Composable
private fun PedirTexto(t: TextoPedido, cerrar: () -> Unit) {
    var valor by remember(t) { mutableStateOf(t.valor) }
    val foco = remember { FocusRequester() }
    val guardar = {
        cerrar()
        t.alGuardar(valor.trim())
    }
    TituloHoja(t.titulo)
    Hueco(16)
    Campo(valor, { valor = it }, t.pista, Modifier.focusRequester(foco), accion = ImeAction.Done, alAceptar = guardar)
    Hueco(16)
    Boton(t.guardar, guardar)
    LaunchedEffect(Unit) { runCatching { foco.requestFocus() } }
}
