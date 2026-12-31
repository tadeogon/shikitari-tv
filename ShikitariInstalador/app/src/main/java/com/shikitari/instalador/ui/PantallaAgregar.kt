package com.shikitari.instalador.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shikitari.instalador.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Agregar una tele. La app busca sola la que muestra el código, así que solo hay que escribir los seis números. */
@Composable
fun PantallaAgregar(app: EstadoApp, luz: Color, volver: () -> Unit) {
    var clase by rememberSaveable { mutableStateOf(0) }
    Pagina("Agregar una tele", volver) {
        Selector(listOf("Google TV", "Fire TV"), clase, Modifier.padding(top = 18.dp)) { clase = it }
        AnimatedContent(clase, transitionSpec = { fadeIn(tween(200, delayMillis = 60)) togetherWith fadeOut(tween(90)) using SizeTransform(clip = false) }, label = "clase") {
            Column { if (it == 0) ConCodigo(app, luz, volver) else ConDepuracion(app, luz, volver) }
        }
    }
}

@Composable
private fun ConCodigo(app: EstadoApp, luz: Color, volver: () -> Unit) {
    var tele by remember { mutableStateOf<String?>(null) }
    var codigo by rememberSaveable { mutableStateOf("") }
    var aMano by rememberSaveable { mutableStateOf(false) }
    var ip by rememberSaveable { mutableStateOf(app.ipGuardada()) }
    val ciclo by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val alFrente = ciclo.isAtLeast(Lifecycle.State.RESUMED)
    val vinculando = app.cartel.texto != null && app.cartel.tipo == EstadoCartel.Tipo.TRABAJANDO
    LaunchedEffect(alFrente, vinculando) {
        while (alFrente && !vinculando) {
            tele = withContext(Dispatchers.IO) { app.teleConCodigo() } ?: tele.takeIf { codigo.isNotEmpty() }
            delay(700)
        }
    }
    val destino = if (aMano) ip.trim() else tele
    val vincular = { if (codigo.length == 6 && !destino.isNullOrBlank() && !vinculando) app.vincular(destino, codigo, volver) }

    Paso(1, "En la tele, abrí Ajustes, Sistema, Opciones para desarrolladores.")
    Paso(2, "Prendé la Depuración inalámbrica y entrá.")
    Paso(3, "Elegí «Vincular dispositivo con código de sincronización». Aparecen seis números.")

    Row(
        Modifier.padding(top = 26.dp).fillMaxWidth().height(54.dp).lineaCorriendo(destino == null, 27.dp, luz).background(Colores.pieza, RoundedCornerShape(27.dp)).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (destino != null) {
            Icono(R.drawable.i_check, tamano = 20.dp, color = luz)
            Box(Modifier.width(12.dp))
        }
        Text(
            when {
                aMano -> "Voy a buscarla en esa dirección"
                tele != null -> "Encontré la tele. Escribí los números"
                else -> "Buscando una tele con código"
            },
            style = Letras.cuerpo, color = if (destino != null) Colores.texto else Colores.texto2,
        )
    }
    SeisNumeros(codigo, luz, Modifier.padding(top = 18.dp), { nuevo ->
        codigo = nuevo
        // Con la tele a la vista no hace falta tocar nada más.
        if (nuevo.length == 6) vincular()
    }, vincular)
    AnimatedVisibility(codigo.length == 6, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        Boton("Vincular", vincular, Modifier.padding(top = 22.dp), activo = !destino.isNullOrBlank(), cargando = vinculando)
    }
    Fila(
        "No la encuentra", Modifier.padding(top = 14.dp), detalle = "Escribir la dirección que muestra la tele",
        icono = if (aMano) R.drawable.i_arriba else R.drawable.i_abajo,
    ) { aMano = !aMano }
    AnimatedVisibility(aMano, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        Column {
            Campo(ip, { ip = it }, "Por ejemplo, 192.168.100.2", teclado = KeyboardType.Phone, accion = ImeAction.Done, alAceptar = vincular)
            Nota("Es la de cuatro partes. Lo que viene después de los dos puntos no hace falta.", Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun ConDepuracion(app: EstadoApp, luz: Color, volver: () -> Unit) {
    var ip by rememberSaveable { mutableStateOf("") }
    var aMano by rememberSaveable { mutableStateOf(false) }
    Paso(1, "En la tele, abrí Ajustes, Mi Fire TV, Acerca de, y tocá siete veces el nombre del aparato.")
    Paso(2, "Volvé un paso, entrá a Opciones para desarrolladores y prendé la Depuración ADB.")
    Paso(3, "Buscala acá abajo. Cuando la tele pregunte, elegí permitir siempre.")

    Boton(if (app.buscando) "Buscando en el Wi-Fi" else "Buscar teles", { app.buscarTvs() }, Modifier.padding(top = 26.dp), if (app.nuevas.isEmpty()) Peso.LLENO else Peso.SUAVE, cargando = app.buscando)
    app.nuevas.forEach { (donde, puerto) ->
        Fila("Tele nueva", detalle = donde, icono = R.drawable.i_tele, derecha = { Text("Conectar", style = Letras.fuerte, color = luz) }) {
            app.conectarManual(donde, puerto, volver)
        }
    }
    Fila(
        "No aparece", Modifier.padding(top = 14.dp), detalle = "Escribir la dirección de la tele",
        icono = if (aMano) R.drawable.i_arriba else R.drawable.i_abajo,
    ) { aMano = !aMano }
    AnimatedVisibility(aMano, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        Column {
            val conectar = {
                if (ip.isNotBlank()) app.conectarManual(ip.substringBefore(':'), ip.substringAfter(':', "").trim().toIntOrNull() ?: 0, volver)
            }
            Campo(ip, { ip = it }, "Por ejemplo, 192.168.100.68", teclado = KeyboardType.Phone, accion = ImeAction.Done, alAceptar = conectar)
            Nota("La dice la tele en Ajustes, Mi Fire TV, Acerca de, Red.", Modifier.padding(top = 10.dp))
            Boton("Conectar", conectar, Modifier.padding(top = 14.dp), Peso.SUAVE, activo = ip.isNotBlank())
        }
    }
}

@Composable
private fun Paso(numero: Int, texto: String) {
    Row(Modifier.padding(top = if (numero == 1) 24.dp else 14.dp)) {
        Text("$numero", style = Letras.seccion, color = Colores.texto3, modifier = Modifier.width(28.dp).alignByBaseline())
        Text(texto, style = Letras.cuerpo, modifier = Modifier.weight(1f).alignByBaseline())
    }
}

/** Los seis números del código, cada uno sobre un tramo de la línea: al escribirlo, su tramo se prende. */
@Composable
private fun SeisNumeros(valor: String, luz: Color, modifier: Modifier, alCambiar: (String) -> Unit, alAceptar: () -> Unit) {
    BasicTextField(
        value = valor,
        onValueChange = { alCambiar(it.filter(Char::isDigit).take(6)) },
        modifier = modifier.fillMaxWidth().semantics { contentDescription = "Código de seis números" },
        singleLine = true,
        textStyle = Letras.cuerpo.copy(color = Color.Transparent),
        cursorBrush = SolidColor(Color.Transparent),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions { alAceptar() },
        decorationBox = { campo ->
            Box {
                // El campo de verdad está abajo, sin verse: maneja el teclado y el pegar.
                Box(Modifier.height(1.dp)) { campo() }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(6) { i ->
                        if (i == 3) Box(Modifier.width(6.dp))
                        val escrito = valor.getOrNull(i)
                        val prendido by animateFloatAsState(if (escrito != null) 1f else 0f, tween(220), label = "tramo")
                        val sigue = i == valor.length
                        Box(
                            Modifier.weight(1f).height(62.dp).drawBehind {
                                val g = 3.dp.toPx()
                                drawRoundRect(if (sigue) Colores.texto2 else Colores.borde, Offset(0f, size.height - g), Size(size.width, g), CornerRadius(g / 2))
                                if (prendido > 0f) drawRoundRect(luz, Offset(0f, size.height - g), Size(size.width * prendido, g), CornerRadius(g / 2))
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(escrito?.toString() ?: "", style = Letras.titulo.copy(fontSize = 32.sp, lineHeight = 38.sp), textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        },
    )
}
