package com.shikitari.instalador.ui

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.shikitari.instalador.R
import com.shikitari.instalador.TvGuardada
import kotlinx.coroutines.delay

/** Qué está pasando con la tele, en una palabra: lo usan la imagen, el encabezado y la luz. */
enum class Situacion { SIN_TELES, SIN_ELEGIR, CONECTANDO, NO_CONTESTA, ESPERANDO, VIENDO, PAUSA }

fun situacion(app: EstadoApp, control: EstadoControl): Situacion = when {
    app.conectandoCon != null -> Situacion.CONECTANDO
    app.conectada != null -> when {
        app.enlace == EstadoApp.Enlace.RECONECTANDO -> Situacion.CONECTANDO
        app.enlace == EstadoApp.Enlace.PERDIDO -> Situacion.NO_CONTESTA
        control.pausa -> Situacion.PAUSA
        if (control.videoFallo) control.imagen != null else control.enVivo -> Situacion.VIENDO
        else -> Situacion.ESPERANDO
    }
    app.noContesto != null -> Situacion.NO_CONTESTA
    app.tvs.isEmpty() -> Situacion.SIN_TELES
    else -> Situacion.SIN_ELEGIR
}

/**
 * La pantalla de la tele dentro del celular. En «Control» se ve grande y en vivo; en las otras pestañas queda chiquita
 * arriba a la derecha con la última imagen, y sigue iluminando.
 */
@Composable
fun PantallaTele(app: EstadoApp, control: EstadoControl, mirando: Boolean, chica: Boolean, radio: Dp, irATeles: () -> Unit, alTocarChica: () -> Unit, modifier: Modifier = Modifier) {
    val s = situacion(app, control)
    val imagen = control.imagen
    val opaca by animateFloatAsState(
        when (s) { Situacion.VIENDO -> if (control.protegida) 0f else 1f; Situacion.PAUSA -> 0.45f; Situacion.ESPERANDO -> if (chica) 1f else 0.6f; else -> if (chica) 0.16f else 0.07f }, tween(420), label = "imagen",
    )
    Box(
        modifier
            .lineaCorriendo(s == Situacion.CONECTANDO || (s == Situacion.ESPERANDO && mirando), radio, control.luz.acento)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(radio))
            .background(Color(0xFF08090A))
            .drawWithContent {
                drawContent()
                // El canto de la pantalla, para que una imagen negra no se pierda en el fondo.
                val g = 1.dp.toPx()
                drawRoundRect(Color.White.copy(alpha = 0.10f), Offset(g / 2, g / 2), Size(size.width - g, size.height - g), CornerRadius(radio.toPx() - g / 2), Stroke(g))
            }
            .clickable(
                enabled = chica || s == Situacion.VIENDO || s == Situacion.PAUSA, role = Role.Button,
                onClickLabel = if (chica) "Ir al control" else if (s == Situacion.PAUSA) "Seguir viendo" else "Pausar la imagen",
            ) { if (chica) alTocarChica() else control.alternarPausa() }
            .semantics { contentDescription = "Pantalla de la tele" },
        contentAlignment = Alignment.Center,
    ) {
        if (imagen != null) Image(imagen, null, Modifier.fillMaxSize().graphicsLayer { alpha = opaca }, contentScale = ContentScale.FillBounds)
        // key: si cambia la tele o se reconecta, el video arranca de nuevo.
        val t = app.conectada
        if (mirando && t != null && (!control.videoFallo || control.probando)) androidx.compose.runtime.key(t.ip, t.puerto) {
            VistaVideo(app, control, Modifier.fillMaxSize().graphicsLayer { alpha = if (control.enVivo) opaca else 0f })
        }
        if (chica && control.protegida && !control.dormida && s == Situacion.VIENDO) control.abierta?.let { control.caras.de(it) }?.let { Logo(it, Modifier.fillMaxSize().padding(9.dp)) }
        if (!chica) Crossfade(if (s == Situacion.VIENDO && control.protegida) null else s, animationSpec = tween(240), label = "aviso") { que ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Aviso(que, app, control, irATeles) }
        }
    }
}

@Composable
private fun Aviso(s: Situacion?, app: EstadoApp, control: EstadoControl, irATeles: () -> Unit) {
    val nombre = (app.conectandoCon ?: app.conectada ?: app.noContesto)?.nombre ?: "la tele"
    Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        when (s) {
            null -> if (control.dormida) {
                Text("La tele está en reposo", style = Letras.fuerte, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 14.dp))
                Pastilla("Prenderla") { control.mandarTecla("KEYCODE_WAKEUP") }
            } else {
                val cara = control.abierta?.let { control.caras.de(it) }
                if (cara?.dibujo != null) Logo(cara, Modifier.size(150.dp, 64.dp))
                Text("Esta app no deja mostrar su imagen. El control anda igual.", style = Letras.detalle, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
            }
            Situacion.VIENDO, Situacion.SIN_TELES -> Unit
            Situacion.CONECTANDO -> if (app.pidePermiso) {
                Text("Falta tu permiso en la tele", style = Letras.fuerte, textAlign = TextAlign.Center)
                Text("Con su control, marcá «Permitir siempre» y aceptá.", style = Letras.detalle, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 3.dp))
            } else Text(if (app.conectandoCon == null) "Reconectando con $nombre" else "Conectando con $nombre", style = Letras.fuerte, textAlign = TextAlign.Center)
            Situacion.ESPERANDO -> Text(control.aviso ?: "Esperando la imagen", style = Letras.detalle, textAlign = TextAlign.Center)
            Situacion.PAUSA -> {
                Icono(R.drawable.i_play_lleno, tamano = 34.dp)
                Text("En pausa", style = Letras.detalle, modifier = Modifier.padding(top = 8.dp))
            }
            Situacion.NO_CONTESTA -> {
                Text(if (app.pidePermiso) "Falta tu permiso en la tele" else "$nombre no contesta", style = Letras.fuerte, textAlign = TextAlign.Center)
                Text(porQueNo(app), style = Letras.detalle, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 3.dp, bottom = 14.dp))
                Pastilla("Probar de nuevo") { (app.conectada ?: app.noContesto)?.let { app.conectar(it) } }
            }
            Situacion.SIN_ELEGIR -> {
                Text("Elegí qué tele querés manejar", style = Letras.fuerte, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 14.dp))
                Pastilla("Ver mis teles", irATeles)
            }
        }
    }
}

/** Qué hacer con una tele que no contesta. */
fun porQueNo(app: EstadoApp) =
    if (app.pidePermiso) "Si no ves el cartel, desenchufala 10 segundos y probá de nuevo." else "Fijate que esté prendida y en el mismo Wi-Fi."

/** Botón chico, para adentro de otra cosa. */
@Composable
fun Pastilla(texto: String, alTocar: () -> Unit) {
    Box(Modifier.clickable(role = Role.Button, onClick = alTocar).heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
        Text(texto, style = Letras.fuerte.copy(fontSize = Letras.detalle.fontSize), color = Colores.fondo, modifier = Modifier.background(Colores.texto, Formas.redonda).padding(horizontal = 18.dp, vertical = 9.dp))
    }
}

/** El video de la tele. Al salir, deja la última imagen guardada para que no quede un hueco negro. */
@Composable
private fun VistaVideo(app: EstadoApp, control: EstadoControl, modifier: Modifier) {
    val vista = remember { arrayOfNulls<TextureView>(1) }
    DisposableEffect(Unit) {
        onDispose {
            val v = vista[0]
            if (v != null && v.isAvailable && control.enVivo) runCatching { v.getBitmap(640, 360) }.getOrNull()?.let { control.recordarImagen(it) }
            control.alVideo(VideoTv.Estado.CONECTANDO)
        }
    }
    AndroidView(
        factory = { ctx ->
            TextureView(ctx).apply {
                isOpaque = false
                vista[0] = this
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    private var video: VideoTv? = null
                    private var superficie: Surface? = null
                    private val chica = Bitmap.createBitmap(EstadoLuz.MEDIO_ANCHO, EstadoLuz.MEDIO_ALTO, Bitmap.Config.ARGB_8888)
                    private var ultima = 0L
                    // Unas pocas veces por segundo se mira de qué color es la imagen, para la luz. La última de una tanda
                    // también cuenta: con la tele quieta no llega otra.
                    private val mirar = object : Runnable {
                        override fun run() {
                            if (!control.enVivo) { postDelayed(this, 100); return }
                            ultima = System.currentTimeMillis()
                            runCatching { getBitmap(chica) }
                            control.llegoLuz(chica)
                        }
                    }

                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                        st.setDefaultBufferSize(VideoTv.ANCHO, VideoTv.ALTO)
                        val s = Surface(st)
                        superficie = s
                        control.viendoLaTele(true)
                        video = VideoTv(app.tv, s) { e -> app.enUi { control.alVideo(e) } }.also { it.empezar() }
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}

                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        video?.parar()
                        video = null
                        superficie?.release()
                        superficie = null
                        removeCallbacks(mirar)
                        return true
                    }

                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                        removeCallbacks(mirar)
                        val falta = 220 - (System.currentTimeMillis() - ultima)
                        if (falta <= 0) mirar.run() else postDelayed(mirar, falta)
                    }
                }
            }
        },
        modifier = modifier,
    )
}

// ---------- Encabezado ----------

/** El nombre de la tele que estás manejando. Se toca para cambiar de tele. */
@Composable
fun NombreTele(app: EstadoApp, alTocar: () -> Unit, modifier: Modifier = Modifier) {
    val t = app.conectandoCon ?: app.conectada ?: app.noContesto
    Row(
        modifier.clickable(role = Role.Button, onClickLabel = "Cambiar de tele", onClick = alTocar).heightIn(min = Espacio.toque),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(t?.nombre?.takeIf { it != "la tele nueva" } ?: if (t != null) "Tele nueva" else "Sin tele", style = Letras.tele, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(6.dp))
        Icono(R.drawable.i_abajo, tamano = 18.dp, color = Colores.texto2)
    }
}

// ---------- Elegir tele ----------

@Composable
fun ColumnScope.HojaTeles(app: EstadoApp, luz: Color, irAgregar: () -> Unit, cerrar: () -> Unit) {
    TituloHoja("Tus teles", if (app.tvs.isEmpty()) "Buscala en el Wi-Fi o agregala con el código que muestra la tele." else null)
    Hueco(12)
    app.tvs.forEach { t -> FilaTele(t, app, luz) { cerrar(); if (app.conectada?.ip != t.ip || app.enlace != EstadoApp.Enlace.BIEN) app.conectar(t) } }
    app.nuevas.forEach { (ip, puerto) ->
        Fila("Tele nueva", detalle = "Está en $ip. Tocá para agregarla", icono = R.drawable.i_tv_nueva) { cerrar(); app.conectarNueva(ip, puerto) }
    }
    Hueco(14)
    Boton(if (app.buscando) "Buscando en el Wi-Fi" else "Buscar en el Wi-Fi", { app.buscarTvs() }, peso = Peso.SUAVE, cargando = app.buscando)
    Hueco(10)
    Boton("Agregar con un código", { cerrar(); irAgregar() }, peso = Peso.SUAVE)
}

@Composable
private fun FilaTele(t: TvGuardada, app: EstadoApp, luz: Color, alTocar: () -> Unit) {
    val activa = app.conectada?.ip == t.ip && app.enlace == EstadoApp.Enlace.BIEN
    Fila(
        t.nombre,
        detalle = if (activa) app.infoConectada.ifBlank { "Conectada" } else modeloDeTele(t.modelo).ifBlank { t.ip },
        icono = if (activa) R.drawable.i_tele_lleno else R.drawable.i_tele,
        color = if (activa) luz else Colores.texto,
        derecha = { BotonRedondo(R.drawable.i_puntos, "Opciones de ${t.nombre}", { app.opcionesTv(t) }, tamano = 40.dp, fondo = Color.Transparent, color = Colores.texto2) },
        alMantener = { app.opcionesTv(t) }, alTocar = alTocar,
    )
}

/** La primera vez: todavía no hay ninguna tele guardada. */
@Composable
fun Bienvenida(app: EstadoApp, luz: Color, irAgregar: () -> Unit) {
    val dibujo = remember { androidx.compose.animation.core.Animatable(0f) }
    val reducido = LocalReducido.current
    LaunchedEffect(Unit) { if (reducido) dibujo.snapTo(1f) else { delay(250); dibujo.animateTo(1f, tween(1500, easing = androidx.compose.animation.core.FastOutSlowInEasing)) } }
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp)) {
        Spacer(Modifier.weight(0.9f))
        LogoLinea({ dibujo.value }, Modifier.size(132.dp, 115.dp))
        Text("Conectá tu primera tele", style = Letras.titulo, modifier = Modifier.padding(top = 34.dp))
        Text(
            "Tiene que estar prendida, en el mismo Wi-Fi que este celular y con la depuración activada.",
            style = Letras.cuerpo, color = Colores.texto2, modifier = Modifier.padding(top = 10.dp),
        )
        AnimatedVisibility(app.nuevas.isNotEmpty(), enter = fadeIn(), exit = fadeOut()) {
            Column(Modifier.padding(top = 18.dp)) {
                app.nuevas.forEach { (ip, puerto) -> Fila("Encontré una tele", detalle = "Está en $ip. Tocá para conectarla", icono = R.drawable.i_tv_nueva, color = luz) { app.conectarNueva(ip, puerto) } }
            }
        }
        Spacer(Modifier.weight(1f))
        Boton(if (app.buscando) "Buscando en el Wi-Fi" else "Buscar en el Wi-Fi", { app.buscarTvs() }, cargando = app.buscando)
        Hueco(10)
        Boton("Cómo se activa en la tele", irAgregar, peso = Peso.SUAVE)
        Hueco(26)
    }
}

// ---------- Dibujo de una app ----------

/** El logo de una app con el mismo peso a la vista que los demás (por superficie, no por caja). */
@Composable
fun Logo(cara: CaraTele, modifier: Modifier = Modifier, parte: Float = 0.34f) {
    val b = cara.dibujo ?: return
    androidx.compose.foundation.Canvas(modifier) {
        val superficie = size.width * size.height * parte
        val e = minOf(kotlin.math.sqrt(superficie / (b.width.toFloat() * b.height)), size.width / b.width, size.height / b.height)
        val w = b.width * e
        val h = b.height * e
        drawImage(
            b,
            dstOffset = androidx.compose.ui.unit.IntOffset(((size.width - w) / 2).toInt(), ((size.height - h) / 2).toInt()),
            dstSize = androidx.compose.ui.unit.IntSize(w.toInt(), h.toInt()),
            filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
        )
    }
}

