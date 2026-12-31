package com.shikitari.instalador.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shikitari.instalador.R
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Pestaña Optimizar: cuánta memoria le queda a la tele, qué la está ocupando y cómo alivianarla. */
@Composable
fun PestanaOptimizar(app: EstadoApp, control: EstadoControl, irA: (Ruta) -> Unit) {
    val t = app.conectada.takeIf { app.enlace != EstadoApp.Enlace.PERDIDO } ?: return FaltaTele("Acá vas a ver cuánta memoria le queda y qué la está ocupando.", app)
    val margenes = LocalMargenes.current
    val luz = control.luz.acento
    var memoria by remember(t.ip) { mutableStateOf<Memoria?>(null) }
    var abiertas by remember(t.ip) { mutableStateOf<List<Abierta>?>(null) }
    var vez by remember { mutableIntStateOf(0) }
    var cerrando by remember { mutableStateOf(false) }
    val ciclo by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val mirando = ciclo.isAtLeast(Lifecycle.State.RESUMED) && app.enlace == EstadoApp.Enlace.BIEN
    LaunchedEffect(t.ip) { control.cargarApps() }
    LaunchedEffect(mirando, t.ip, vez, control.apps.size) {
        // Al entrar y después de cada cambio, y de ahí en más cada tanto: preguntar todo el tiempo también cansa a la tele.
        while (mirando) {
            leerMemoria(app.tv)?.let { memoria = it }
            if (control.apps.isNotEmpty()) leerAbiertas(app.tv, control.apps)?.let { abiertas = it }
            delay(if (memoria == null) 2500 else 12_000)
        }
    }
    val rollo = rememberScrollState()
    Column(
        Modifier.fillMaxSize().padding(top = margenes.arriba).desvanecerArriba(cuanto = rememberApagado(rollo)).verticalScroll(rollo)
            .padding(horizontal = Espacio.borde).padding(top = 14.dp, bottom = margenes.abajo + 28.dp),
    ) {
        Text("Memoria libre", style = Letras.cuerpo, color = Colores.texto2)
        NumeroMemoria(memoria?.libre)
        Medidor(memoria?.let { it.usada.toFloat() / it.total.coerceAtLeast(1) }, luz)
        Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
            Text(memoria?.let { "${enTexto(it.usada)} en uso" } ?: "Leyendo la tele", style = Letras.cifras, modifier = Modifier.weight(1f))
            Text(memoria?.let { "${enTexto(it.total)} en total" } ?: "", style = Letras.cifras)
        }

        val lista = abiertas
        Seccion("Abierto en este momento")
        if (lista == null) Nota("Mirando qué hay abierto.")
        else if (lista.isEmpty()) Nota("Ninguna app tuya quedó abierta.")
        val mayor = (lista?.firstOrNull()?.mb ?: 1).coerceAtLeast(1)
        lista?.take(8)?.forEach { a ->
            androidx.compose.runtime.key(a.app.pkg) {
                FilaAbierta(a, mayor, control) {
                    control.cerrarApp(a.app.pkg, a.app.nombre) {
                        abiertas = abiertas?.filter { it.app.pkg != a.app.pkg }
                        vez++
                    }
                }
            }
        }
        AnimatedVisibility(!lista.isNullOrEmpty() || cerrando, enter = fadeIn(), exit = fadeOut()) {
            Boton(
                if (cerrando) "Cerrando" else "Cerrar todo", {
                    cerrando = true
                    app.ejecutar("Cerrando lo que quedó abierto", alTerminar = { cerrando = false; vez++ }) { app.acciones.cerrarApps() }
                },
                Modifier.padding(top = 14.dp), peso = Peso.SUAVE, cargando = cerrando,
            )
        }

        Seccion("Para que ande más liviana")
        Fila("Elegir qué apagar", detalle = "Rastreo, publicidad y cosas que vienen con la tele y no usás", icono = R.drawable.i_limpiar) { irA(Ruta.QueApagar) }
        Fila("Volver a prender todo", detalle = "Deja la tele como estaba antes de apagar cosas", icono = R.drawable.i_reiniciar) {
            app.dialogos.confirmacion = ConfirmacionPedida("¿Volver a prender todo?", "Se prenden las cosas que se apagaron y los ajustes quedan como estaban.", "Prender todo") { si ->
                if (si) app.ejecutar("Volviendo a prender todo", alTerminar = { vez++ }) { app.acciones.deshacer() }
            }
        }
        Fila("El inicio de Amazon quedó en negro", detalle = "Lo arregla en los Fire TV", icono = R.drawable.i_escudo) {
            app.dialogos.confirmacion = ConfirmacionPedida("¿Arreglar el inicio de Amazon?", "Vuelve a prender las tres apps que lo dibujan y lo abre de nuevo.", "Arreglar") { si ->
                if (si) app.ejecutar("Arreglando el inicio de Amazon") { app.acciones.emergenciaFire() }
            }
        }
    }
}

@Composable
private fun FilaAbierta(a: Abierta, mayor: Int, control: EstadoControl, cerrar: () -> Unit) {
    val cara = control.caras.de(a.app.pkg)
    val parte by animateFloatAsState(a.mb / mayor.toFloat(), tween(400), label = "parte")
    Fila(
        a.app.nombre,
        antes = {
            Box(Modifier.size(64.dp, 36.dp).background(Colores.pieza, androidx.compose.foundation.shape.RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                if (cara?.dibujo != null) Logo(cara, Modifier.fillMaxSize().padding(horizontal = 9.dp, vertical = 7.dp), if (cara.conNombre) 1f else 0.42f)
                else Text(a.app.nombre.take(1).uppercase(), style = Letras.seccion)
            }
            Box(Modifier.width(16.dp))
        },
        derecha = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(74.dp), horizontalAlignment = Alignment.End) {
                    Text(enTexto(a.mb), style = Letras.cifras)
                    Box(Modifier.padding(top = 5.dp).fillMaxWidth().height(3.dp).drawBehind {
                        val r = CornerRadius(size.height / 2)
                        val w = size.width * parte.coerceIn(0.04f, 1f)
                        drawRoundRect(Colores.piezaAlta, cornerRadius = r)
                        drawRoundRect(Colores.texto2, size = Size(w, size.height), cornerRadius = r)
                    })
                }
                BotonRedondo(R.drawable.i_cerrar, "Cerrar ${a.app.nombre}", cerrar, Modifier.padding(start = 6.dp), tamano = 36.dp, fondo = Color.Transparent, color = Colores.texto2)
            }
        },
    )
}

/** El número grande; cuando cambia, cuenta hasta el nuevo. */
@Composable
private fun NumeroMemoria(mb: Int?) {
    val reducido = LocalReducido.current
    val valor = remember { Animatable(0f) }
    LaunchedEffect(mb) {
        if (mb == null) return@LaunchedEffect
        if (reducido) valor.snapTo(mb.toFloat()) else valor.animateTo(mb.toFloat(), tween(900, easing = FastOutSlowInEasing))
    }
    val (n, unidad) = if (mb == null) "0" to "MB" else partes(valor.value.roundToInt())
    Row(Modifier.padding(top = 2.dp)) {
        Text(n, style = Letras.numero, color = if (mb == null) Colores.texto3 else Colores.texto, modifier = Modifier.alignByBaseline())
        Text(unidad, style = Letras.titulo, color = Colores.texto2, modifier = Modifier.alignByBaseline().padding(start = 8.dp))
    }
}

/** Una línea del ancho de la pantalla: lo que está en uso tiene luz. */
@Composable
private fun Medidor(parte: Float?, luz: Color) {
    val p by animateFloatAsState(parte ?: 0f, tween(900, easing = FastOutSlowInEasing), label = "uso")
    Box(
        Modifier.fillMaxWidth().padding(top = 18.dp).height(8.dp).drawBehind {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(Colores.piezaAlta, cornerRadius = r)
            if (p > 0f) {
                val w = (size.width * p).coerceAtLeast(size.height)
                drawRoundRect(luz, size = Size(w, size.height), cornerRadius = r)
            }
        },
    )
}
