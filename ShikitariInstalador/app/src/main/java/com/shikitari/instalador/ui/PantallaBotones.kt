package com.shikitari.instalador.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shikitari.instalador.ControlActivity
import com.shikitari.instalador.R

/** Un botón del control que se puede cambiar: dónde está en el dibujo (en dp, desde la esquina del control) y su renglón. */
private class Llamada(val codigo: String, val nombre: String, val x: Float, val y: Float, val renglon: Float)

private const val ANCHO = 92f
private const val ALTO = 452f

/** De arriba a abajo, como están en el control del Fire TV. */
private val LLAMADAS = listOf(
    Llamada("KEYCODE_CHANNEL_UP", "Canal más", 69f, 282f, 34f),
    Llamada("KEYCODE_LIVE_TV", "Guía de TV", 46f, 312f, 98f),
    Llamada("KEYCODE_CHANNEL_DOWN", "Canal menos", 69f, 322f, 162f),
    Llamada("KEYCODE_APP_1", "Prime Video", 27f, 368f, 226f),
    Llamada("KEYCODE_APP_2", "Netflix", 65f, 368f, 290f),
    Llamada("KEYCODE_APP_3", "Disney+", 27f, 398f, 354f),
    Llamada("KEYCODE_APP_4", "Peacock", 65f, 398f, 418f),
)

/** El control dibujado, con una línea de cada botón a lo que abre. */
@Composable
fun PantallaBotones(app: EstadoApp, control: EstadoControl, volver: () -> Unit) {
    val hojas = LocalHojas.current
    val mapa = remember { mutableStateMapOf<String, String>().apply { putAll(app.mapaBotones()) } }
    var guardado by remember { mutableStateOf(app.mapaBotones()) }
    val luz = control.luz.acento
    LaunchedEffect(app.conectada?.ip) {
        control.cargarApps()
        app.leerBotonesDeTv { enTv ->
            // Si ya cambiaste algo acá, no se pisa.
            if (mapa.toMap() == guardado) {
                mapa.clear()
                mapa.putAll(enTv)
            }
            guardado = enTv
        }
    }
    val cambio = mapa.toMap() != guardado
    Pagina(
        "Botones del control", volver, "Tocá uno para elegir qué abre",
        pie = {
            Boton("Guardar en la tele", {
                app.guardarBotones(mapa.toMap())
                guardado = mapa.toMap()
            }, activo = cambio)
        },
    ) {
        Box(Modifier.padding(top = 26.dp).fillMaxWidth().height(ALTO.dp)) {
            // El control va adelante; cada línea sale de su botón y llega a su renglón.
            val partes = LLAMADAS.map { l ->
                animateFloatAsState(if (l.codigo in mapa) 1f else 0f, tween(420), label = "línea").value
            }
            Box(
                Modifier.fillMaxSize().drawBehind {
                    dibujarControl()
                    LLAMADAS.forEachIndexed { i, l -> dibujarLlamada(l, partes[i], luz) }
                },
            )
            LLAMADAS.forEach { l ->
                val pkg = mapa[l.codigo]
                Renglon(l.nombre, pkg?.let { app.nombreDeApp(it) }, pkg?.let { control.caras.de(it) }, Modifier.padding(start = RENGLON.dp).offset(y = (l.renglon - 30f).dp)) {
                    if (app.hayTv()) hojas.abrir { cerrar ->
                        ElegirApp(l.nombre, control, app, pkg) { elegido ->
                            if (elegido == null) mapa.remove(l.codigo) else mapa[l.codigo] = elegido
                            cerrar()
                        }
                    }
                }
            }
        }
        Nota("Hace falta Ziota o Solari en la tele, con su botón Inicio activado.", Modifier.padding(top = 18.dp))
    }
}

private const val RENGLON = 146f

@Composable
private fun Renglon(boton: String, abre: String?, cara: CaraTele?, modifier: Modifier, alTocar: () -> Unit) {
    val color by animateColorAsState(if (abre != null) Colores.texto else Colores.texto2, tween(200), label = "color")
    Row(modifier.fillMaxWidth().height(60.dp).clickable(role = Role.Button, onClick = alTocar), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(boton, style = Letras.detalle, maxLines = 1)
            Text(abre ?: "Lo de siempre", style = Letras.cuerpo, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (abre != null) Miniatura(abre, cara, Modifier.padding(start = 10.dp))
    }
}

/** Una app en chiquito, con sus colores. */
@Composable
private fun Miniatura(nombre: String, cara: CaraTele?, modifier: Modifier = Modifier) {
    Box(
        modifier.size(60.dp, 34.dp).background(cara?.sombra ?: Colores.pieza, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (cara?.dibujo != null) Logo(cara, Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 7.dp), if (cara.conNombre) 1f else 0.42f)
        else Text(nombre.take(1).uppercase(), style = Letras.seccion)
    }
}

/** El contorno del control y sus botones, en líneas. */
private fun DrawScope.dibujarControl() {
    val u = 1.dp.toPx()
    val trazo = Stroke(1.5f * u)
    val linea = Color(0xFF5A5E66)
    val suave = Color(0xFF34373D)
    fun redondo(x: Float, y: Float, r: Float, color: Color = suave) = drawCircle(color, r * u, Offset(x * u, y * u), style = trazo)
    fun pastilla(x: Float, y: Float, w: Float, h: Float) = drawRoundRect(suave, Offset((x - w / 2) * u, (y - h / 2) * u), Size(w * u, h * u), CornerRadius(minOf(w, h) / 2 * u), trazo)
    drawRoundRect(Color(0xFF0D0E10), Offset(0.75f * u, 0.75f * u), Size((ANCHO - 1.5f) * u, (ALTO - 1.5f) * u), CornerRadius(26 * u))
    drawRoundRect(linea, Offset(0.75f * u, 0.75f * u), Size((ANCHO - 1.5f) * u, (ALTO - 1.5f) * u), CornerRadius(26 * u), trazo)
    redondo(23f, 28f, 8f)
    redondo(46f, 60f, 11f)
    redondo(46f, 126f, 35f); redondo(46f, 126f, 16f)
    listOf(21f, 46f, 71f).forEach { redondo(it, 186f, 9f); redondo(it, 216f, 9f) }
    pastilla(23f, 302f, 20f, 62f)
    redondo(46f, 287f, 8f)
    pastilla(69f, 302f, 20f, 62f)
    redondo(46f, 312f, 8f)
    listOf(27f, 65f).forEach { x -> listOf(368f, 398f).forEach { y -> pastilla(x, y, 32f, 20f) } }
    // La parte del medio, vacía, es la marca.
    pastilla(46f, 430f, 18f, 3f)
}

/** Del botón sale un punto, y del punto una línea hasta su renglón. Prendida si el botón abre algo tuyo. */
private fun DrawScope.dibujarLlamada(l: Llamada, parte: Float, luz: Color) {
    val u = 1.dp.toPx()
    val desde = Offset(l.x * u, l.y * u)
    val hasta = Offset((RENGLON - 14f) * u, l.renglon * u)
    val codo = (ANCHO + 6f) * u
    val camino = Path().apply {
        moveTo(desde.x, desde.y)
        lineTo(codo - 10 * u, desde.y)
        cubicTo(codo + 10 * u, desde.y, codo + 4 * u, hasta.y, hasta.x, hasta.y)
    }
    val estilo = Stroke(1.5f * u, cap = StrokeCap.Round)
    drawPath(camino, Color(0xFF3A3D44), style = estilo)
    drawCircle(Color(0xFF7D818A), 3f * u, desde)
    if (parte > 0f) {
        val medida = androidx.compose.ui.graphics.PathMeasure().apply { setPath(camino, false) }
        val tramo = Path()
        medida.getSegment(0f, medida.length * parte, tramo, true)
        drawPath(tramo, luz, style = Stroke(2.5f * u, cap = StrokeCap.Round))
        drawCircle(luz, 4f * u, desde, alpha = parte)
    }
}

/** Las apps de la tele en una hoja, para elegir una. Devuelve null si el botón hace lo de siempre. */
@Composable
private fun ColumnScope.ElegirApp(boton: String, control: EstadoControl, app: EstadoApp, actual: String?, listo: (String?) -> Unit) {
    TituloHoja("¿Qué abre $boton?")
    val apps = control.apps.filter { it.pkg !in ControlActivity.OCULTAR }
    if (actual != null) Fila("Volver a lo de siempre", icono = R.drawable.i_reiniciar) { listo(null) }
    if (apps.isEmpty()) Nota(control.errorApps ?: "Leyendo las apps de la tele", Modifier.padding(vertical = 14.dp))
    apps.chunked(3).forEach { tres ->
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            tres.forEach { a ->
                val cara = control.caras.de(a.pkg)
                val elegida = a.pkg == actual
                Column(Modifier.weight(1f).clickable(role = Role.Button) { listo(a.pkg) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(16f / 9f).drawBehind {
                            val r = CornerRadius(12.dp.toPx())
                            drawRoundRect(Colores.piezaAlta, cornerRadius = r)
                            if (elegida) {
                                val g = 2.dp.toPx()
                                drawRoundRect(Colores.texto, Offset(g / 2, g / 2), Size(size.width - g, size.height - g), r, Stroke(g))
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (cara?.dibujo != null) Logo(cara, Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 13.dp), if (cara.conNombre) 1f else 0.3f)
                        else Text(a.nombre.take(1).uppercase(), style = Letras.titulo)
                    }
                    Text(a.nombre, style = Letras.chica, color = Colores.texto2, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                }
            }
            repeat(3 - tres.size) { Box(Modifier.weight(1f)) }
        }
    }
    Hueco(16)
}
