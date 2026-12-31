package com.shikitari.instalador.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shikitari.instalador.R

/** Las apps de la tele, con los mismos dibujos que tienen allá. La que se está viendo queda prendida. */
@Composable
fun PestanaApps(app: EstadoApp, control: EstadoControl, irA: (Ruta) -> Unit) {
    val margenes = LocalMargenes.current
    LaunchedEffect(app.conectada?.ip) { control.cargarApps(); control.mirarAbierta() }
    // Mientras se guarda una app en el celular, la pantalla no se apaga.
    val vista = LocalView.current
    DisposableEffect(control.guardando > 0) {
        vista.keepScreenOn = control.guardando > 0
        onDispose { vista.keepScreenOn = false }
    }
    if (app.conectada == null || (app.enlace == EstadoApp.Enlace.PERDIDO && control.apps.isEmpty())) return FaltaTele("Acá van a estar las apps de tu tele, para abrirlas con un toque.", app)
    val arriba = control.favoritas.mapNotNull { p -> control.apps.find { it.pkg == p } }
    val resto = control.apps.filter { it.pkg !in control.favoritas }
    val grilla = rememberLazyGridState()
    LazyVerticalGrid(
        GridCells.Fixed(6),
        Modifier.fillMaxSize().padding(top = margenes.arriba).desvanecerArriba { if (grilla.firstVisibleItemIndex > 0) 1f else (grilla.firstVisibleItemScrollOffset / 60f).coerceIn(0f, 1f) },
        state = grilla,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = margenes.abajo + 28.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(arriba, key = { "a" + it.pkg }, span = { GridItemSpan(3) }) { a -> FichaApp(a, control, true, Modifier.animateItem()) }
        item(key = "todas", span = { GridItemSpan(6) }) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = if (arriba.isEmpty()) 0.dp else 16.dp).animateItem(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (arriba.isEmpty()) "Apps" else "Todas las demás", style = Letras.seccion, modifier = Modifier.weight(1f).semantics { heading() })
                BotonRedondo(R.drawable.i_reiniciar, "Volver a leer las apps", { control.cargarApps(forzar = true) }, tamano = 38.dp, fondo = Color.Transparent, color = Colores.texto2)
                BotonRedondo(R.drawable.i_mas, "Instalar una app desde el celular", { irA(Ruta.Archivos(instalar = true)) }, tamano = 38.dp)
            }
        }
        if (control.apps.isEmpty()) {
            if (control.errorApps != null) item(key = "error", span = { GridItemSpan(6) }) { Nota(control.errorApps ?: "", Modifier.padding(4.dp)) }
            // Mientras llegan, el lugar de cada una ya está.
            else items(12, key = { "vacia$it" }, span = { GridItemSpan(2) }) { i -> FichaVacia(i) }
        }
        items(resto, key = { it.pkg }, span = { GridItemSpan(2) }) { a -> FichaApp(a, control, false, Modifier.animateItem()) }
        if (control.apps.isNotEmpty()) item(key = "ayuda", span = { GridItemSpan(6) }) {
            Nota("Mantené apretada una para dejarla arriba, cerrarla o desinstalarla.", Modifier.padding(start = 4.dp, top = 10.dp))
        }
    }
}

@Composable
private fun FichaVacia(i: Int) {
    val pulso by rememberInfiniteTransition(label = "espera").animateFloat(0.35f, 0.8f, infiniteRepeatable(tween(900, delayMillis = i * 60), RepeatMode.Reverse), label = "espera")
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).drawBehind { drawRoundRect(Colores.pieza, cornerRadius = CornerRadius(12.dp.toPx()), alpha = pulso) })
}

private val FICHA_ARRIBA = Color(0xFF202226)
private val FICHA_ABAJO = Color(0xFF141518)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FichaApp(a: AppTele, control: EstadoControl, grande: Boolean, modifier: Modifier) {
    val vibrar = LocalHapticFeedback.current
    val fuente = remember { MutableInteractionSource() }
    val apretada by fuente.collectIsPressedAsState()
    val cara = control.caras.de(a.pkg)
    val enTele = control.abierta == a.pkg
    // Apretada o abierta en la tele, toma sus colores.
    val color by animateFloatAsState(if (apretada || enTele) 1f else 0f, tween(if (apretada) 90 else 320), label = "color")
    val linea by animateFloatAsState(if (enTele) 1f else 0f, tween(320), label = "línea")
    val radio = if (grande) 16.dp else 12.dp
    val luz = control.luz.acento
    Box(
        modifier
            .fillMaxWidth()
            .combinedClickable(
                interactionSource = fuente, indication = SinMancha, role = Role.Button,
                onClickLabel = "Abrir en la tele", onLongClickLabel = "Más opciones",
                onLongClick = { vibrar.performHapticFeedback(HapticFeedbackType.LongPress); control.opcionesApp(a.pkg, a.nombre) },
                onClick = { control.abrirApp(a.pkg, a.nombre) },
            )
            .semantics { contentDescription = a.nombre + if (enTele) ", se está viendo" else "" }
            .aspectRatio(16f / 9f)
            .drawBehind {
                val r = CornerRadius(radio.toPx())
                drawRoundRect(Brush.verticalGradient(listOf(FICHA_ARRIBA, FICHA_ABAJO)), cornerRadius = r)
                if (color > 0f) drawRoundRect(
                    Brush.linearGradient(listOf(cara?.luz ?: Color(0xFF43464E), cara?.sombra ?: Color(0xFF131417)), Offset.Zero, Offset(size.width * 0.62f, size.height * 1.15f)),
                    cornerRadius = r, alpha = color,
                )
                val g = 1.dp.toPx()
                drawRoundRect(Color.White.copy(alpha = 0.06f), Offset(g / 2, g / 2), Size(size.width - g, size.height - g), r, Stroke(g))
                if (linea > 0f) {
                    val gl = 2.dp.toPx()
                    drawRoundRect(luz, Offset(gl / 2, gl / 2), Size(size.width - gl, size.height - gl), CornerRadius(radio.toPx() - gl / 2), Stroke(gl), alpha = linea)
                }
            },
        contentAlignment = Alignment.Center,
    ) { Dibujo(a.pkg, a.nombre, cara, grande) }
}

/** Adentro de la ficha: el logo; o el símbolo (o la inicial) y el nombre. */
@Composable
private fun Dibujo(pkg: String, nombre: String, cara: CaraTele?, grande: Boolean) {
    if (pkg == "com.pachi.tv") {
        // Ziota es la casa: va con su línea.
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            LogoLinea({ 1f }, Modifier.size(if (grande) 48.dp else 30.dp, if (grande) 42.dp else 26.dp), grosor = 52f)
            Text(nombre, style = Letras.chica.copy(fontSize = if (grande) 13.sp else 10.5.sp, lineHeight = if (grande) 17.sp else 13.sp), color = Colores.texto, modifier = Modifier.padding(top = if (grande) 7.dp else 5.dp))
        }
        return
    }
    if (cara?.dibujo != null && !cara.conNombre) {
        Logo(cara, Modifier.fillMaxSize().padding(horizontal = if (grande) 26.dp else 16.dp, vertical = if (grande) 20.dp else 13.dp), 0.30f)
        return
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = if (grande) 14.dp else 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (cara?.dibujo != null) Logo(cara, Modifier.weight(1f).fillMaxWidth(), 1f)
        else Text(nombre.take(1).uppercase(), style = Letras.titulo.copy(fontSize = if (grande) 34.sp else 22.sp, lineHeight = if (grande) 38.sp else 26.sp), color = Colores.texto)
        Text(
            nombre, style = Letras.chica.copy(fontSize = if (grande) 13.sp else 10.5.sp, lineHeight = if (grande) 17.sp else 13.sp), color = Colores.texto,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = if (grande) 6.dp else 3.dp),
        )
    }
}

/** Una pestaña que necesita una tele conectada y no la tiene. */
@Composable
fun FaltaTele(paraQue: String, app: EstadoApp) {
    val hojas = LocalHojas.current
    val margenes = LocalMargenes.current
    val conectando = app.conectandoCon
    val callada = if (conectando != null) null else app.conectada ?: app.noContesto
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp).padding(bottom = margenes.abajo), verticalArrangement = Arrangement.Center) {
        Text(
            when {
                app.pidePermiso -> "Falta tu permiso en la tele"
                conectando != null -> "Conectando con ${conectando.nombre}"
                callada != null -> "${callada.nombre} no contesta"
                else -> "No hay ninguna tele conectada"
            },
            style = Letras.titulo,
        )
        Text(if (callada != null) porQueNo(app) else if (app.pidePermiso) "Con su control, marcá «Permitir siempre» y aceptá." else paraQue, style = Letras.cuerpo, color = Colores.texto2, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
        if (callada != null) Boton("Probar de nuevo", { app.conectar(callada) }, peso = Peso.SUAVE)
        else Boton("Elegir tele", { hojas.abrir { cerrar -> HojaTeles(app, Color.White, { app.pedirAgregar = true }, cerrar) } }, peso = Peso.SUAVE, cargando = conectando != null)
    }
}
