package com.shikitari.instalador.ui

import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shikitari.instalador.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Las cuatro pestañas de abajo. */
enum class Pestana(val titulo: String, @DrawableRes val icono: Int, @DrawableRes val lleno: Int) {
    CONTROL("Control", R.drawable.i_control, R.drawable.i_control_lleno),
    APPS("Apps", R.drawable.i_apps, R.drawable.i_apps_lleno),
    OPTIMIZAR("Optimizar", R.drawable.i_rayo, R.drawable.i_rayo_lleno),
    MAS("Más", R.drawable.i_puntos, R.drawable.i_puntos_lleno),
}

/** Pantallas que se abren encima de una pestaña (con «atrás» para volver). */
sealed interface Ruta {
    data object AgregarTele : Ruta
    data class Archivos(val instalar: Boolean = false) : Ruta
    data object Botones : Ruta
    data class Inicio(val cual: Launcher) : Ruta
    data object Claude : Ruta
    data object Historial : Ruta
    data object QueApagar : Ruta
}

/** Cuánto lugar ocupan arriba el encabezado y abajo las pestañas, para que las listas pasen por detrás. */
class Margenes(val arriba: Dp, val abajo: Dp)

val LocalMargenes = staticCompositionLocalOf { Margenes(0.dp, 0.dp) }

@Composable
fun AppShikitari(app: EstadoApp, control: EstadoControl, archivos: EstadoArchivos, elegirPortada: () -> Unit) {
    val reducido = LocalReducido.current
    val hojas = remember { Hojas() }
    var pestana by rememberSaveable { mutableStateOf(Pestana.CONTROL) }
    val pila = remember { mutableStateListOf<Ruta>() }
    val irA: (Ruta) -> Unit = { hojas.cerrar(); pila.add(it) }
    val volver: () -> Unit = { pila.removeLastOrNull() }
    val luz = control.luz
    val acento = luz.acento

    val ciclo by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val alFrente = ciclo.isAtLeast(Lifecycle.State.RESUMED)
    val s = situacion(app, control)
    val mirando = alFrente && pestana == Pestana.CONTROL && pila.isEmpty() && app.conectada != null && !control.pausa && app.enlace == EstadoApp.Enlace.BIEN

    luz.Mover()
    // La imagen: video si la tele puede; si no, una foto por segundo.
    LaunchedEffect(mirando, control.videoFallo) {
        while (mirando && control.videoFallo) {
            control.pedirCaptura()
            delay(1000)
        }
    }
    LaunchedEffect(mirando, control.videoFallo) {
        while (mirando && control.videoFallo) {
            delay(control.esperaVideo())
            control.probarVideo()
        }
    }
    DisposableEffect(mirando) {
        if (mirando) control.viendoLaTele(true)
        onDispose { if (mirando) control.viendoLaTele(false) }
    }
    // Si la app no deja ver su imagen, la luz es la de sus colores. Y se mira cada tanto cuál es, porque no hay otra forma de notarlo.
    val cara = control.abierta?.let { control.caras.de(it) }
    LaunchedEffect(control.protegida, control.dormida, cara) { if (control.protegida) { if (!control.dormida && cara != null) luz.alumbrar(cara.luz, cara.sombra) else luz.apagar() } }
    LaunchedEffect(control.protegida, mirando) {
        while (mirando && control.protegida) {
            control.mirarAbierta()
            delay(4000)
        }
    }
    LaunchedEffect(app.conectada?.ip, alFrente) {
        if (app.conectada == null || !alFrente) return@LaunchedEffect
        control.prepararMando()
        control.cargarApps()
        control.mirarAbierta()
    }
    LaunchedEffect(app.conectada?.ip) { control.otraTele() }
    LaunchedEffect(Unit) { app.conectarUltima() }
    LaunchedEffect(app.pedirAgregar) {
        if (app.pedirAgregar) {
            app.pedirAgregar = false
            irA(Ruta.AgregarTele)
        }
    }

    BackHandler(enabled = pila.isEmpty() && pestana != Pestana.CONTROL) { pestana = Pestana.CONTROL }
    // El gesto de volver se lleva la pantalla con el dedo (y la luz de la tele empieza a volver); si se arrepiente, queda donde estaba.
    val alcance = rememberCoroutineScope()
    val gesto = remember { Animatable(0f) }
    var arrastrada by remember { mutableStateOf<Ruta?>(null) }
    var ladoDelGesto by remember { mutableFloatStateOf(1f) }
    var hayPestana by remember { mutableStateOf(false) }
    PredictiveBackHandler(enabled = pila.isNotEmpty()) { avance ->
        try {
            avance.collect {
                arrastrada = pila.lastOrNull()
                hayPestana = pila.size == 1
                ladoDelGesto = if (it.swipeEdge == BackEventCompat.EDGE_LEFT) 1f else -1f
                if (!reducido) gesto.snapTo(it.progress)
            }
            volver()
            alcance.launch { delay(320); gesto.snapTo(0f); arrastrada = null }
        } catch (e: CancellationException) {
            alcance.launch { gesto.animateTo(0f, spring(stiffness = 500f)); arrastrada = null }
        }
    }
    SideEffect { control.alMando = pestana == Pestana.CONTROL && pila.isEmpty() && app.conectada != null && app.enlace == EstadoApp.Enlace.BIEN }

    CompositionLocalProvider(LocalHojas provides hojas) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Colores.fondo)) {
            val densidad = LocalDensity.current
            val barraArriba = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val barraAbajo = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val sinTeles = s == Situacion.SIN_TELES || (app.tvs.isEmpty() && app.conectada == null)

            // La tele: grande en Control, chiquita arriba a la derecha en las demás.
            val lejos by animateFloatAsState(
                if (pestana == Pestana.CONTROL) 0f else 1f, if (reducido) tween(1) else spring(dampingRatio = 0.84f, stiffness = 330f), label = "tele",
            )
            val adentro by animateFloatAsState(if (pila.isEmpty()) 0f else 1f, tween(if (reducido) 120 else 260), label = "adentro")
            // En un celular bajito la imagen se achica: la superficie del control necesita su lugar.
            val loDemas = barraArriba + Espacio.encabezado + Espacio.pestanas + barraAbajo + 320.dp + with(densidad) { 30.sp.toDp() }
            val grandeAlto = minOf((maxWidth - 32.dp) * 9f / 16f, maxOf(maxHeight - loDemas, 96.dp))
            val grandeAncho = grandeAlto * 16f / 9f
            val chicaAncho = 72.dp
            val chicaAlto = chicaAncho * 9f / 16f
            val x = androidx.compose.ui.unit.lerp((maxWidth - grandeAncho) / 2, maxWidth - Espacio.borde - chicaAncho, lejos)
            val y = barraArriba + androidx.compose.ui.unit.lerp(Espacio.encabezado, (Espacio.encabezado - chicaAlto) / 2, lejos)
            val ancho = androidx.compose.ui.unit.lerp(grandeAncho, chicaAncho, lejos)
            val alto = ancho * 9f / 16f

            val prendida by animateFloatAsState(
                when {
                    sinTeles -> 0f
                    s == Situacion.VIENDO || s == Situacion.PAUSA || s == Situacion.ESPERANDO -> 1f
                    else -> 0.25f
                },
                tween(700), label = "luz",
            )
            Resplandor(
                luz,
                // Adentro de una pantalla la tele queda atrás: su luz entra apenas por el borde de arriba.
                marco = {
                    with(densidad) {
                        val aca = Rect(Offset(x.toPx(), y.toPx()), Size(ancho.toPx(), alto.toPx()))
                        val arriba = Rect(Offset(0f, -(grandeAlto + 14.dp).toPx()), Size(maxWidth.toPx(), grandeAlto.toPx()))
                        androidx.compose.ui.geometry.lerp(aca, arriba, adentro * (1f - if (hayPestana) 0.5f * gesto.value else 0f))
                    }
                },
                fuerza = { prendida * lerp(1f, 0.7f, adentro) },
                modifier = Modifier.fillMaxSize(),
            )

            CompositionLocalProvider(LocalMargenes provides Margenes(barraArriba + Espacio.encabezado, barraAbajo + Espacio.pestanas)) {
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        // Con una hoja abierta, la app queda un paso atrás.
                        val e = 1f - 0.035f * hojas.subida
                        scaleX = e; scaleY = e
                    },
                ) {
                    // Las pestañas siguen armadas debajo de una pantalla abierta, para volver donde estabas.
                    Box(Modifier.fillMaxSize().ocultarSi { adentro >= 1f }.graphicsLayer { alpha = 1f - adentro }) {
                        if (sinTeles && pestana == Pestana.CONTROL) {
                            Box(Modifier.padding(bottom = barraAbajo + Espacio.pestanas)) { Bienvenida(app, acento) { irA(Ruta.AgregarTele) } }
                        } else {
                            Pestanas(pestana, app, control, barraArriba + Espacio.encabezado + grandeAlto, irA) { pestana = it }
                            Encabezado(app, control, s, { 1f - lejos }, Modifier.padding(top = barraArriba)) { hojas.abrir { cerrar -> HojaTeles(app, luz.acento, { irA(Ruta.AgregarTele) }, cerrar) } }
                            PantallaTele(
                                app, control, mirando, chica = lejos > 0.5f, radio = androidx.compose.ui.unit.lerp(20.dp, 8.dp, lejos),
                                irATeles = { hojas.abrir { cerrar -> HojaTeles(app, luz.acento, { irA(Ruta.AgregarTele) }, cerrar) } },
                                alTocarChica = { pestana = Pestana.CONTROL },
                                modifier = Modifier.offset(x, y).size(ancho, alto),
                            )
                        }
                        BarraPestanas(pestana, acento, barraAbajo, Modifier.align(Alignment.BottomCenter)) { pestana = it }
                    }
                    AnimatedContent(
                        pila.lastOrNull() to pila.size,
                        contentKey = { it.first },
                        transitionSpec = {
                            // «using null»: el tamaño no se anima. Si no, al irse la página se recortaba hacia una esquina.
                            if (reducido) return@AnimatedContent fadeIn(tween(130)) togetherWith fadeOut(tween(130)) using null
                            val lado = if (targetState.second >= initialState.second) 1 else -1
                            (fadeIn(tween(230, delayMillis = 60)) + slideInHorizontally(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)) { it / 9 * lado }) togetherWith
                                (fadeOut(tween(130)) + slideOutHorizontally(tween(230)) { -it / 12 * lado }) using null
                        },
                        label = "ruta",
                    ) { (ruta, _) ->
                        if (ruta != null) Box(
                            Modifier.fillMaxSize().clickable(enabled = false) {}.graphicsLayer {
                                if (ruta != arrastrada) return@graphicsLayer
                                val g = gesto.value
                                translationX = ladoDelGesto * g * 30.dp.toPx()
                                scaleX = 1f - 0.06f * g; scaleY = scaleX
                                alpha = 1f - 0.4f * g
                            },
                        ) { Pantalla(ruta, app, control, archivos, volver, irA, elegirPortada) }
                        else Spacer(Modifier.fillMaxSize())
                    }
                }
                Cartel(
                    app.cartel, acento,
                    Modifier.align(Alignment.BottomCenter).padding(start = 24.dp, end = 24.dp, bottom = barraAbajo + if (pila.isEmpty()) Espacio.pestanas + 12.dp else 90.dp),
                )
                CapaHojas(hojas, app.dialogos, acento)
            }
        }
    }
}

/** Sigue armado pero no se dibuja ni se puede tocar. */
private fun Modifier.ocultarSi(cuando: () -> Boolean): Modifier = layout { m, c ->
    val p = m.measure(c)
    layout(p.width, p.height) { if (!cuando()) p.place(0, 0) }
}

@Composable
private fun Pantalla(ruta: Ruta, app: EstadoApp, control: EstadoControl, archivos: EstadoArchivos, volver: () -> Unit, irA: (Ruta) -> Unit, elegirPortada: () -> Unit) {
    when (ruta) {
        Ruta.AgregarTele -> PantallaAgregar(app, control.luz.acento, volver)
        is Ruta.Archivos -> PantallaArchivos(app, archivos, control.luz.acento, ruta.instalar, volver)
        Ruta.Botones -> PantallaBotones(app, control, volver)
        is Ruta.Inicio -> PantallaLauncher(app, ruta.cual, volver, elegirPortada)
        Ruta.Claude -> PantallaClaude(app, control.luz.acento, volver)
        Ruta.Historial -> PantallaHistorial(app, volver)
        Ruta.QueApagar -> RutaOptimizar(app, control.luz.acento, volver)
    }
}

@Composable
private fun Pestanas(pestana: Pestana, app: EstadoApp, control: EstadoControl, finDeLaTele: Dp, irA: (Ruta) -> Unit, irAPestana: (Pestana) -> Unit) {
    val guardadas = rememberSaveableStateHolder()
    val reducido = LocalReducido.current
    AnimatedContent(
        pestana,
        transitionSpec = {
            if (reducido) return@AnimatedContent fadeIn(tween(130)) togetherWith fadeOut(tween(130))
            val lado = if (targetState.ordinal > initialState.ordinal) 1 else -1
            (fadeIn(tween(220, delayMillis = 70)) + slideInHorizontally(tween(280)) { it / 14 * lado }) togetherWith fadeOut(tween(90))
        },
        label = "pestaña",
    ) { p ->
        guardadas.SaveableStateProvider(p) {
            when (p) {
                Pestana.CONTROL -> PestanaControl(app, control, finDeLaTele)
                Pestana.APPS -> PestanaApps(app, control, irA)
                Pestana.OPTIMIZAR -> PestanaOptimizar(app, control, irA)
                Pestana.MAS -> PestanaMas(app, irA)
            }
        }
    }
}

@Composable
private fun Encabezado(app: EstadoApp, control: EstadoControl, s: Situacion, cerca: () -> Float, modifier: Modifier, elegirTele: () -> Unit) {
    Row(
        modifier.fillMaxWidth().height(Espacio.encabezado).padding(start = Espacio.borde, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { NombreTele(app, elegirTele) }
        val prendible = s != Situacion.SIN_ELEGIR && s != Situacion.CONECTANDO && s != Situacion.NO_CONTESTA
        // El botón de encendido le deja su lugar a la tele chiquita.
        Box(Modifier.size(84.dp, Espacio.toque), contentAlignment = Alignment.CenterEnd) {
            if (cerca() > 0.5f) {
                BotonRedondo(
                    R.drawable.i_encendido, "Prender o apagar la tele", { if (app.hayTv()) control.mandarTecla("KEYCODE_POWER") },
                    Modifier.graphicsLayer { alpha = ((cerca() - 0.5f) * 2f).coerceIn(0f, 1f) * if (prendible) 1f else 0.4f },
                )
            }
        }
    }
}

// ---------- Pestañas de abajo ----------

@Composable
private fun BarraPestanas(actual: Pestana, luz: Color, abajo: Dp, modifier: Modifier, alElegir: (Pestana) -> Unit) {
    val reducido = LocalReducido.current
    // La línea viaja entre pestañas: la punta que va adelante llega antes y la de atrás la sigue, así que se estira.
    val meta = actual.ordinal.toFloat()
    val rapido = spring<Float>(dampingRatio = 0.82f, stiffness = if (reducido) 100_000f else 620f)
    val lento = spring<Float>(dampingRatio = 0.86f, stiffness = if (reducido) 100_000f else 260f)
    var antes by remember { mutableStateOf(meta) }
    val sube = meta >= antes
    LaunchedEffect(meta) { antes = meta }
    val izquierda by animateFloatAsState(meta, if (sube) lento else rapido, label = "izquierda")
    val derecha by animateFloatAsState(meta, if (sube) rapido else lento, label = "derecha")
    Box(
        modifier
            .fillMaxWidth()
            .height(Espacio.pestanas + abajo + 38.dp)
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.16f to Color(0x80000000), 0.31f to Color(0xF0000000), 0.40f to Color.Black)),
    ) {
        Row(
            Modifier
                .padding(top = 38.dp)
                .fillMaxWidth()
                .height(Espacio.pestanas)
                .padding(horizontal = 10.dp)
                .drawBehind {
                    val w = size.width / Pestana.entries.size
                    val medio = 13.dp.toPx()
                    val alto = 3.dp.toPx()
                    val x0 = (izquierda + 0.5f) * w - medio
                    val x1 = (derecha + 0.5f) * w + medio
                    val a = minOf(x0, x1)
                    val b = maxOf(x0, x1)
                    // Resplandor de la línea sobre el ícono elegido.
                    val centro = Offset((a + b) / 2, alto / 2)
                    val lejos = 44.dp.toPx()
                    drawCircle(Brush.radialGradient(0f to luz.copy(alpha = 0.22f), 0.45f to luz.copy(alpha = 0.07f), 1f to Color.Transparent, center = centro, radius = lejos), lejos, centro)
                    drawRoundRect(luz, Offset(a, 0f), Size(b - a, alto), CornerRadius(alto / 2))
                },
        ) {
            Pestana.entries.forEach { p ->
                val elegida = p == actual
                val color by animateColorAsState(if (elegida) Colores.texto else Colores.texto3, tween(200), label = "color")
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clickable(role = Role.Tab) { alElegir(p) }
                        .semantics { selected = elegida }
                        .padding(top = 13.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icono(if (elegida) p.lleno else p.icono, color = color)
                    Text(p.titulo, style = Letras.chica, color = color, modifier = Modifier.padding(top = 5.dp))
                }
            }
        }
    }
}

// ---------- Qué apagar ----------

@Composable
private fun RutaOptimizar(app: EstadoApp, luz: Color, volver: () -> Unit) {
    val contexto = LocalContext.current
    val proveedor = remember { AdaptadorPlan(app) }
    var pendiente by remember { mutableStateOf<String?>(null) }
    val guardar = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val texto = pendiente
        pendiente = null
        if (uri == null || texto == null) return@rememberLauncherForActivityResult
        val ok = runCatching { contexto.contentResolver.openOutputStream(uri)?.use { it.write(texto.toByteArray()) } ?: error("sin archivo") }.isSuccess
        app.cartel.avisar(ok, if (ok) "La lista quedó guardada en el celular" else "No se pudo guardar la lista")
    }
    PantallaOptimizar(proveedor, luz, volver, app.cartel::avisar) { texto ->
        pendiente = texto
        guardar.launch("shikitari-optimizar.txt")
    }
}

/** La página de una pestaña: deja lugar arriba para el encabezado y abajo para las pestañas, y pasa por detrás de los dos. */
@Composable
fun rememberApagado(rollo: androidx.compose.foundation.ScrollState): () -> Float {
    val umbral = with(LocalDensity.current) { 40.dp.toPx() }
    val v by remember(rollo) { derivedStateOf { (rollo.value / umbral).coerceIn(0f, 1f) } }
    return { v }
}
