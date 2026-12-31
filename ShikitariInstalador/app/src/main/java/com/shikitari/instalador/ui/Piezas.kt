package com.shikitari.instalador.ui

import android.view.HapticFeedbackConstants
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shikitari.instalador.R
import kotlin.math.max
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

// ---------- Tocar ----------

/** Lo que se toca se hunde un poquito y vuelve con rebote. Vale para toda la app (está puesto en el tema). */
object SinMancha : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = NodoHundir(interactionSource)
    override fun hashCode() = 7
    override fun equals(other: Any?) = other === this
}

private class NodoHundir(private val fuente: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private val hundido = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            fuente.interactions.collectLatest { i ->
                when (i) {
                    is PressInteraction.Press -> hundido.animateTo(1f, tween(90))
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        // Un toque muy corto también se tiene que notar.
                        if (i is PressInteraction.Release && hundido.value < 0.7f) hundido.snapTo(0.7f)
                        hundido.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 520f))
                    }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val p = hundido.value
        if (p == 0f) return drawContent()
        // Siempre los mismos milímetros, sea una tecla o una fila entera.
        val menos = 5.dp.toPx() * p
        scale(1f - menos / max(size.width, 60.dp.toPx()), 1f - menos / max(size.height, 60.dp.toPx())) { this@draw.drawContent() }
    }
}

/** Tocar y mantener, con la vibración corta de mantener. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.tocable(nombre: String? = null, alMantener: (() -> Unit)? = null, alTocar: () -> Unit): Modifier {
    val vibrar = LocalHapticFeedback.current
    return combinedClickable(
        role = Role.Button, onClickLabel = nombre, onClick = alTocar,
        onLongClick = alMantener?.let { { vibrar.performHapticFeedback(HapticFeedbackType.LongPress); it() } },
    )
}

/** Como una tecla de verdad: anda apenas se apoya el dedo y, si se mantiene apretada, sigue. */
@Composable
fun Modifier.repetible(alTocar: (repetida: Boolean) -> Unit): Modifier {
    val fuente = remember { MutableInteractionSource() }
    val tocar by rememberUpdatedState(alTocar)
    val vista = LocalView.current
    return indication(fuente, LocalIndication.current)
        .semantics(mergeDescendants = true) {
            role = Role.Button
            onClick { tocar(false); true }
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                val dedo = PressInteraction.Press(awaitFirstDown().position)
                fuente.tryEmit(dedo)
                var espera = 420L
                var repetida = false
                do {
                    vista.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    tocar(repetida)
                    val solto = withTimeoutOrNull(espera) { waitForUpOrCancellation(); true } ?: false
                    repetida = true
                    espera = 140L
                } while (!solto)
                fuente.tryEmit(PressInteraction.Release(dedo))
            }
        }
}

// ---------- Íconos y botones ----------

/** Phosphor Icons (licencia MIT). */
@Composable
fun Icono(@DrawableRes id: Int, nombre: String? = null, tamano: Dp = 24.dp, color: Color = Colores.texto, modifier: Modifier = Modifier) =
    Icon(painterResource(id), nombre, modifier.size(tamano), color)

enum class Peso { LLENO, SUAVE, PELIGRO }

@Composable
fun Boton(
    texto: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    peso: Peso = Peso.LLENO,
    @DrawableRes icono: Int? = null,
    cargando: Boolean = false,
    activo: Boolean = true,
) {
    val fondo by animateColorAsState(
        when {
            cargando || peso == Peso.SUAVE -> Colores.pieza
            peso == Peso.PELIGRO -> Color(0xFF3A1715)
            else -> Colores.texto
        },
        tween(220), label = "fondo",
    )
    val color by animateColorAsState(
        when {
            cargando || peso == Peso.SUAVE -> Colores.texto
            peso == Peso.PELIGRO -> Colores.error
            else -> Colores.fondo
        },
        tween(220), label = "color",
    )
    Row(
        modifier
            .fillMaxWidth()
            .alpha(if (activo) 1f else 0.4f)
            .clickable(enabled = activo && !cargando, role = Role.Button, onClick = onClick)
            .lineaCorriendo(cargando, 27.dp)
            .background(fondo, Formas.redonda)
            .heightIn(min = 54.dp)
            .padding(horizontal = 22.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icono != null) {
            Icono(icono, tamano = 20.dp, color = color)
            Spacer(Modifier.width(10.dp))
        }
        Text(texto, style = Letras.boton, color = color, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Redondo, con un ícono adentro. */
@Composable
fun BotonRedondo(@DrawableRes icono: Int, nombre: String, onClick: () -> Unit, modifier: Modifier = Modifier, tamano: Dp = 44.dp, fondo: Color = Colores.pieza, color: Color = Colores.texto) {
    Box(
        modifier.size(max(tamano.value, 48f).dp).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(tamano).background(fondo, CircleShape), contentAlignment = Alignment.Center) {
            Icono(icono, nombre, (tamano.value * 0.5f).dp, color)
        }
    }
}

// ---------- Filas ----------

@Composable
fun Seccion(texto: String, modifier: Modifier = Modifier, extra: String? = null) {
    Row(modifier.fillMaxWidth().padding(top = 30.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(texto, style = Letras.seccion, modifier = Modifier.weight(1f).semantics { heading() })
        if (extra != null) Text(extra, style = Letras.cifras)
    }
}

/** Una cosa para tocar: ícono, qué es y, si hace falta, una aclaración. */
@Composable
fun Fila(
    titulo: String,
    modifier: Modifier = Modifier,
    detalle: String? = null,
    @DrawableRes icono: Int? = null,
    color: Color = Colores.texto,
    lineasDetalle: Int = 2,
    antes: (@Composable () -> Unit)? = null,
    derecha: (@Composable () -> Unit)? = null,
    alMantener: (() -> Unit)? = null,
    alTocar: (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (alTocar != null) Modifier.tocable(alMantener = alMantener, alTocar = alTocar) else Modifier)
            .heightIn(min = 60.dp)
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (antes != null) antes()
        if (icono != null) {
            Icono(icono, color = color)
            Spacer(Modifier.width(18.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(titulo, style = Letras.cuerpo, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!detalle.isNullOrBlank()) Text(detalle, style = Letras.detalle, maxLines = lineasDetalle, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
        }
        if (derecha != null) {
            Spacer(Modifier.width(14.dp))
            derecha()
        }
    }
}

/** Prendido = blanco (con luz); apagado = casi negro. */
@Composable
fun Interruptor(prendido: Boolean, alCambiar: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, nombre: String? = null) {
    val pista by animateColorAsState(if (prendido) Colores.texto else Colores.piezaAlta, tween(200), label = "pista")
    val perilla by animateColorAsState(if (prendido) Colores.fondo else Colores.texto3, tween(200), label = "perilla")
    val x by animateDpAsState(if (prendido) 23.dp else 3.dp, spring(dampingRatio = 0.72f, stiffness = 700f), label = "x")
    Box(
        modifier
            .then(if (alCambiar != null) Modifier.toggleable(prendido, role = Role.Switch, onValueChange = alCambiar) else Modifier)
            .semantics { if (nombre != null) contentDescriptionDe(nombre) }
            .size(50.dp, 30.dp)
            .background(pista, Formas.redonda),
    ) {
        Box(Modifier.offset(x = x, y = 3.dp).size(24.dp).background(perilla, CircleShape))
    }
}

private fun androidx.compose.ui.semantics.SemanticsPropertyReceiver.contentDescriptionDe(t: String) {
    this[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription] = listOf(t)
}

/** Dos opciones lado a lado; lo elegido queda con luz y se desliza de una a otra. */
@Composable
fun Selector(opciones: List<String>, elegida: Int, modifier: Modifier = Modifier, alElegir: (Int) -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().height(46.dp).background(Colores.pieza, Formas.redonda).padding(4.dp)) {
        val ancho = maxWidth / opciones.size
        val x by animateDpAsState(ancho * elegida, spring(dampingRatio = 0.8f, stiffness = 520f), label = "elegida")
        Box(Modifier.offset(x = x).width(ancho).height(38.dp).background(Colores.texto, Formas.redonda))
        Row {
            opciones.forEachIndexed { i, t ->
                val color by animateColorAsState(if (i == elegida) Colores.fondo else Colores.texto2, tween(180), label = "texto")
                Box(
                    Modifier.weight(1f).height(38.dp).clickable(role = Role.Tab) { alElegir(i) },
                    contentAlignment = Alignment.Center,
                ) { Text(t, style = Letras.fuerte.copy(fontSize = Letras.detalle.fontSize), color = color, maxLines = 1) }
            }
        }
    }
}

/** Texto que explica, sin caja. */
@Composable
fun Nota(texto: String, modifier: Modifier = Modifier) = Text(texto, style = Letras.detalle, modifier = modifier)

@Composable
fun Hueco(alto: Int) = Spacer(Modifier.height(alto.dp))

// ---------- Escribir ----------

@Composable
fun Campo(
    valor: String,
    alCambiar: (String) -> Unit,
    pista: String,
    modifier: Modifier = Modifier,
    teclado: KeyboardType = KeyboardType.Text,
    accion: ImeAction = ImeAction.Default,
    alAceptar: () -> Unit = {},
    oculto: Boolean = false,
    lineas: Int = 1,
    derecha: (@Composable () -> Unit)? = null,
) {
    val fuente = remember { MutableInteractionSource() }
    val conFoco by fuente.collectIsFocusedAsState()
    val borde by animateColorAsState(if (conFoco) Colores.texto2 else Color.Transparent, tween(160), label = "borde")
    BasicTextField(
        value = valor,
        onValueChange = alCambiar,
        modifier = modifier.fillMaxWidth(),
        textStyle = Letras.cuerpo,
        singleLine = lineas == 1,
        maxLines = lineas,
        keyboardOptions = KeyboardOptions(keyboardType = teclado, imeAction = accion),
        keyboardActions = KeyboardActions { alAceptar() },
        visualTransformation = if (oculto) PasswordVisualTransformation() else VisualTransformation.None,
        cursorBrush = SolidColor(Colores.texto),
        interactionSource = fuente,
        decorationBox = { campo ->
            Row(
                Modifier
                    .background(Colores.pieza, Formas.campo)
                    .border(1.5.dp, borde, Formas.campo)
                    .heightIn(min = 54.dp)
                    .padding(start = 18.dp, end = if (derecha != null) 4.dp else 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f).padding(vertical = 15.dp)) {
                    if (valor.isEmpty()) Text(pista, style = Letras.cuerpo, color = Colores.texto3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    campo()
                }
                if (derecha != null) derecha()
            }
        },
    )
}

// ---------- Cartel: lo que está haciendo y cómo salió ----------

class EstadoCartel {
    enum class Tipo { TRABAJANDO, OK, ERROR }

    var tipo by mutableStateOf(Tipo.OK)
        private set
    var texto by mutableStateOf<String?>(null)
        private set
    var vez by mutableIntStateOf(0)
        private set

    fun trabajando(mensaje: String) {
        tipo = Tipo.TRABAJANDO
        texto = mensaje
        vez++
    }

    fun avisar(ok: Boolean, mensaje: String) {
        tipo = if (ok) Tipo.OK else Tipo.ERROR
        texto = paraLeer(mensaje)
        vez++
    }

    fun cerrar() {
        texto = null
    }
}

/** Una sola pieza para todos los avisos: mientras trabaja la luz le da vueltas; al terminar dice cómo salió y se va. */
@Composable
fun Cartel(estado: EstadoCartel, luz: Color, modifier: Modifier = Modifier) {
    val sube = with(LocalDensity.current) { 18.dp.roundToPx() }
    var ultimo by remember { mutableStateOf("") }
    var tipo by remember { mutableStateOf(EstadoCartel.Tipo.OK) }
    estado.texto?.let {
        ultimo = it
        tipo = estado.tipo
    }
    LaunchedEffect(estado.vez) {
        when (estado.tipo) {
            EstadoCartel.Tipo.TRABAJANDO -> Unit
            EstadoCartel.Tipo.OK -> { delay(3200); estado.cerrar() }
            EstadoCartel.Tipo.ERROR -> { delay(7500); estado.cerrar() }
        }
    }
    AnimatedVisibility(
        visible = estado.texto != null, modifier = modifier,
        enter = fadeIn(tween(180)) + slideInVertically(spring(dampingRatio = 0.75f, stiffness = 420f)) { sube },
        exit = fadeOut(tween(160)) + slideOutVertically(tween(180)) { sube / 2 },
    ) {
        Row(
            Modifier
                .clickable { estado.cerrar() }
                .lineaCorriendo(tipo == EstadoCartel.Tipo.TRABAJANDO, 24.dp, luz)
                .background(Colores.piezaAlta, Formas.cartel)
                .heightIn(min = 50.dp)
                .padding(horizontal = 18.dp, vertical = 13.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (tipo != EstadoCartel.Tipo.TRABAJANDO) {
                val bien = tipo == EstadoCartel.Tipo.OK
                Icono(if (bien) R.drawable.i_check else R.drawable.i_aviso, tamano = 20.dp, color = if (bien) luz else Colores.error)
                Spacer(Modifier.width(12.dp))
            }
            Text(ultimo, style = Letras.fuerte.copy(fontSize = Letras.detalle.fontSize, lineHeight = Letras.detalle.lineHeight), maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---------- Páginas que se abren encima ----------

/** Pantalla de adentro: botón para volver, título grande que se guarda arriba al bajar, y un pie fijo si hace falta. */
@Composable
fun Pagina(
    titulo: String,
    alVolver: () -> Unit,
    detalle: String? = null,
    accion: (@Composable () -> Unit)? = null,
    pie: (@Composable ColumnScope.() -> Unit)? = null,
    contenido: @Composable ColumnScope.() -> Unit,
) {
    val rollo = rememberScrollState()
    val umbral = with(LocalDensity.current) { 44.dp.toPx() }
    val bajo by remember { derivedStateOf { rollo.value > umbral } }
    MarcoPagina(titulo, bajo, alVolver, accion, pie) {
        Column(Modifier.fillMaxSize().desvanecerArriba { (rollo.value / umbral).coerceIn(0f, 1f) }.verticalScroll(rollo).padding(horizontal = Espacio.borde)) {
            TituloPagina(titulo, detalle)
            contenido()
            Hueco(28)
            if (pie == null) Spacer(Modifier.navigationBarsPadding())
        }
    }
}

@Composable
fun TituloPagina(titulo: String, detalle: String? = null) {
    Text(titulo, style = Letras.titulo, modifier = Modifier.padding(top = 6.dp).semantics { heading() })
    if (!detalle.isNullOrBlank()) Text(detalle, style = Letras.detalle, modifier = Modifier.padding(top = 6.dp))
}

/** La estructura de una página, para las que arman su propia lista. */
@Composable
fun MarcoPagina(
    titulo: String,
    tituloArriba: Boolean,
    alVolver: () -> Unit,
    accion: (@Composable () -> Unit)? = null,
    pie: (@Composable ColumnScope.() -> Unit)? = null,
    contenido: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().height(Espacio.encabezado).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            BotonRedondo(R.drawable.i_volver, "Volver", alVolver)
            Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                androidx.compose.animation.AnimatedVisibility(tituloArriba, enter = fadeIn(tween(160)) + slideInVertically(tween(200)) { it / 3 }, exit = fadeOut(tween(120))) {
                    Text(titulo, style = Letras.seccion, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (accion != null) accion()
        }
        Box(
            // Arriba de un pie fijo la lista también se apaga de a poco: acá el fondo siempre es negro, alcanza con taparla.
            if (pie == null) Modifier.weight(1f) else Modifier.weight(1f).drawWithContent {
                drawContent()
                val h = 26.dp.toPx()
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Colores.fondo), size.height - h, size.height), Offset(0f, size.height - h))
            },
        ) { contenido() }
        if (pie != null) {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(start = Espacio.borde, end = Espacio.borde, top = 10.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), content = pie,
            )
        }
    }
}

/** Algo que está pasando: qué es, con la línea dando vueltas alrededor. */
@Composable
fun Esperando(texto: String, luz: Color, modifier: Modifier = Modifier) =
    Box(modifier.lineaCorriendo(true, 22.dp, luz).background(Colores.pieza, RoundedCornerShape(22.dp)).padding(horizontal = 18.dp, vertical = 12.dp)) {
        Text(texto, style = Letras.detalle)
    }

/** Lo que se va por arriba se apaga de a poco en lugar de cortarse. */
fun Modifier.desvanecerArriba(alto: Dp = 26.dp, cuanto: () -> Float): Modifier = this
    .graphicsLayer { compositingStrategy = if (cuanto() > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
    .drawWithContent {
        drawContent()
        val c = cuanto()
        if (c > 0f) {
            val h = alto.toPx()
            drawRect(
                Brush.verticalGradient(listOf(Color.Black.copy(alpha = 1f - c), Color.Black), endY = h),
                size = androidx.compose.ui.geometry.Size(size.width, h), blendMode = BlendMode.DstIn,
            )
        }
    }

/** Barra de avance: la misma línea, derecha. Sin [parte] no se sabe cuánto falta. */
@Composable
fun Avance(parte: Float?, color: Color, modifier: Modifier = Modifier) {
    val p by androidx.compose.animation.core.animateFloatAsState(parte ?: 0.3f, tween(220), label = "avance")
    Box(
        modifier.fillMaxWidth().height(4.dp).drawBehind {
            val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
            drawRoundRect(Colores.piezaAlta, cornerRadius = r)
            drawRoundRect(color, size = size.copy(width = max(size.height, size.width * p.coerceIn(0f, 1f))), cornerRadius = r)
        },
    )
}
