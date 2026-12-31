package com.shikitari.instalador.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.shikitari.instalador.R

/** Le contás qué le pasa a la tele y Claude la revisa. Lo que cambia algo lo pregunta antes. */
@Composable
fun PantallaClaude(app: EstadoApp, luz: Color, volver: () -> Unit) {
    var conClave by rememberSaveable { mutableStateOf(app.claveGuardada().isNotBlank()) }
    if (!conClave) return PedirClave(app, volver) { conClave = true }
    var pregunta by rememberSaveable { mutableStateOf("") }
    val lista = rememberLazyListState()
    val mandar: (String) -> Unit = { t ->
        if (t.isNotBlank() && !app.pensando && app.hayTv()) {
            app.preguntarAClaude(t.trim(), app.claveGuardada())
            pregunta = ""
        }
    }
    LaunchedEffect(app.chat.size, app.pensando) { if (app.chat.isNotEmpty()) lista.animateScrollToItem(app.chat.size) }
    MarcoPagina(
        "Claude", app.chat.isNotEmpty(), volver,
        accion = { BotonRedondo(R.drawable.i_candado, "Cambiar la clave", { conClave = false }, fondo = Color.Transparent, color = Colores.texto2) },
    ) {
        Column(Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(), lista,
                PaddingValues(start = Espacio.borde, end = Espacio.borde, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                item("cabeza") {
                    if (app.chat.isEmpty()) Column {
                        TituloPagina("¿Qué le pasa a la tele?")
                        Text(
                            "Claude la revisa por su cuenta. Si para arreglarla hay que cambiar algo, te pregunta antes. Lo que consulta de la tele se manda a Anthropic.",
                            style = Letras.cuerpo, color = Colores.texto2, modifier = Modifier.padding(top = 10.dp, bottom = 18.dp),
                        )
                        listOf("Anda lenta desde ayer", "Una app se cierra sola", "No tengo lugar para instalar nada").forEach { t ->
                            Fila(t, icono = R.drawable.i_chat) { mandar(t) }
                        }
                    }
                }
                itemsIndexed(app.chat) { _, m -> Mensaje(m) }
                if (app.pensando) item("pensando") {
                    Esperando("Revisando la tele", luz)
                }
            }
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
                Campo(pregunta, { pregunta = it }, "Contale el problema", Modifier.weight(1f), lineas = 4)
                Box(Modifier.width(6.dp))
                Box(Modifier.height(54.dp), contentAlignment = Alignment.Center) {
                    val listo = pregunta.isNotBlank() && !app.pensando
                    BotonRedondo(R.drawable.i_enviar, "Mandar", { mandar(pregunta) }, fondo = if (listo) Colores.texto else Colores.pieza, color = if (listo) Colores.fondo else Colores.texto3)
                }
            }
        }
    }
}

@Composable
private fun Mensaje(m: EstadoApp.Mensaje) {
    if (m.deClaude) {
        // Lo que contesta Claude va suelto, a todo el ancho: suele ser largo.
        SelectionContainer { Text(m.texto, style = Letras.corrido) }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(Modifier.widthIn(max = 290.dp).background(Colores.piezaAlta, RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp)).padding(horizontal = 16.dp, vertical = 11.dp)) {
                SelectionContainer { Text(m.texto, style = Letras.corrido) }
            }
        }
    }
}

@Composable
private fun PedirClave(app: EstadoApp, volver: () -> Unit, listo: () -> Unit) {
    var clave by rememberSaveable { mutableStateOf("") }
    val guardar = {
        app.guardarClave(clave)
        listo()
    }
    Pagina("Preguntarle a Claude", volver, pie = { Boton("Guardar", guardar, activo = clave.trim().length > 20) }) {
        Text(
            "Para que pueda revisar la tele hace falta una clave tuya. Se saca en console.anthropic.com, en «API keys», y se paga por lo que se usa.",
            style = Letras.cuerpo, color = Colores.texto2, modifier = Modifier.padding(top = 12.dp, bottom = 22.dp),
        )
        Campo(clave, { clave = it }, "Pegá la clave (empieza con sk-ant)", teclado = KeyboardType.Password, accion = ImeAction.Done, alAceptar = { if (clave.trim().length > 20) guardar() }, oculto = true)
        Nota(if (app.claveGuardada().isNotBlank()) "Ya hay una guardada. Si guardás otra, la reemplaza." else "Queda guardada solo en este celular.", Modifier.padding(top = 12.dp))
        if (app.claveGuardada().isNotBlank()) Fila("Seguir con la que ya está", icono = R.drawable.i_check, modifier = Modifier.padding(top = 10.dp)) { listo() }
    }
}
