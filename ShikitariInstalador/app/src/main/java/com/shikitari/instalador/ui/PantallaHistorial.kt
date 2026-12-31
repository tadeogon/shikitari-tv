package com.shikitari.instalador.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shikitari.instalador.Bitacora
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Una cosa que se hizo en una tele: cuándo, qué y cómo salió. */
data class Hecho(val dia: String, val hora: String, val titulo: String, val detalle: String)

/** Separa el texto guardado («[30/12 21:05] ▸ Título», y abajo el resultado) en hechos, del más nuevo al más viejo. */
fun leerHechos(texto: String): List<Hecho> {
    val marcas = Regex("(?m)^\\[(\\d\\d/\\d\\d) (\\d\\d:\\d\\d)] ").findAll(texto).toList()
    return marcas.mapIndexed { i, m ->
        val cuerpo = texto.substring(m.range.last + 1, marcas.getOrNull(i + 1)?.range?.first ?: texto.length).trim()
        Hecho(m.groupValues[1], m.groupValues[2], cuerpo.lineSequence().first().removePrefix("▸").trim(), cuerpo.substringAfter('\n', "").trim())
    }.reversed()
}

/** «30/12» queda «Hoy», «Ayer» o «30 de diciembre». */
fun nombreDelDia(dia: String, ahora: Date = Date()): String {
    val corto = SimpleDateFormat("dd/MM", Locale.US)
    val ayer = Calendar.getInstance().apply { time = ahora; add(Calendar.DAY_OF_YEAR, -1) }.time
    if (dia == corto.format(ahora)) return "Hoy"
    if (dia == corto.format(ayer)) return "Ayer"
    val meses = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")
    val mes = dia.substringAfter('/').toIntOrNull()?.let { meses.getOrNull(it - 1) } ?: return dia
    return "${dia.substringBefore('/').toInt()} de $mes"
}

@Composable
fun PantallaHistorial(app: EstadoApp, volver: () -> Unit) {
    val dias = remember { leerHechos(Bitacora.leer(app.contexto)).groupBy { it.dia }.toList() }
    val lista = rememberLazyListState()
    MarcoPagina("Historial", lista.firstVisibleItemIndex > 0, volver) {
        LazyColumn(
            Modifier.fillMaxSize().desvanecerArriba { if (lista.firstVisibleItemIndex > 0) 1f else (lista.firstVisibleItemScrollOffset / 60f).coerceIn(0f, 1f) },
            lista, PaddingValues(start = Espacio.borde, end = Espacio.borde, bottom = 28.dp),
        ) {
            item { TituloPagina("Historial", if (dias.isEmpty()) "Acá va a quedar anotado todo lo que cambies en las teles." else "Todo lo que se cambió en las teles") }
            dias.forEach { (dia, hechos) ->
                item { Seccion(nombreDelDia(dia)) }
                items(hechos) { FilaHecho(it) }
            }
            item { Hueco(1); androidx.compose.foundation.layout.Spacer(Modifier.navigationBarsPadding()) }
        }
    }
}

@Composable
private fun FilaHecho(h: Hecho) {
    var abierto by rememberSaveable(h.dia, h.hora, h.titulo) { mutableStateOf(false) }
    val detalle = remember(h) { paraLeer(h.detalle) }
    val primera = detalle.lineSequence().firstOrNull { it.isNotBlank() } ?: ""
    val mal = listOf("no se pudo", "error", "falló", "no contesta").any { it in h.detalle.lowercase() }
    // Con la letra grande del celular, la hora necesita más lugar (si no, se partía en dos renglones).
    val columna = maxOf(56.dp, with(LocalDensity.current) { Letras.cifras.fontSize.toDp() } * 4.1f)
    Column(Modifier.fillMaxWidth().tocable { if (detalle.isNotEmpty()) abierto = !abierto }.padding(vertical = 10.dp)) {
        Row {
            Text(h.hora, style = Letras.cifras, maxLines = 1, softWrap = false, modifier = Modifier.width(columna).alignByBaseline())
            Text(paraLeer(h.titulo), style = Letras.cuerpo, modifier = Modifier.weight(1f).alignByBaseline())
        }
        AnimatedVisibility(!abierto && primera.isNotEmpty(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Text(primera, style = Letras.detalle, color = if (mal) Colores.error else Colores.texto2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = columna, top = 2.dp))
        }
        AnimatedVisibility(abierto, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            SelectionContainer { Text(detalle, style = Letras.detalle, modifier = Modifier.padding(start = columna, top = 4.dp)) }
        }
    }
}
