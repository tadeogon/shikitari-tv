package com.shikitari.instalador.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shikitari.instalador.AccionesTv
import com.shikitari.instalador.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Las pantallas de inicio que se le pueden poner a la tele. */
enum class Launcher(val nombre: String, val resumen: String, @DrawableRes val foto: Int, val servicio: String) {
    ZIOTA("Ziota", "El de casa", R.drawable.f_ziota, AccionesTv.PACHI.servicioInicio),
    SHIKITARI("Shikitari TV", "Con tus gatos", R.drawable.f_shikitari, AccionesTv.SERVICIO_INICIO),
    SOLARI("Solari", "Para la inmobiliaria", R.drawable.f_solari, AccionesTv.SOLARI.servicioInicio),
}

/** Pestaña Más: lo que se usa cada tanto. */
@Composable
fun PestanaMas(app: EstadoApp, irA: (Ruta) -> Unit) {
    val margenes = LocalMargenes.current
    val rollo = rememberScrollState()
    // Se vuelve a mirar después de cada cosa que se le hace a la tele.
    val conInicio by produceState(emptySet<Launcher>(), app.conectada?.ip, app.cartel.vez) { value = withContext(Dispatchers.IO) { app.conInicio() } }
    Column(
        Modifier.fillMaxSize().padding(top = margenes.arriba).desvanecerArriba(cuanto = rememberApagado(rollo)).verticalScroll(rollo)
            .padding(top = 4.dp, bottom = margenes.abajo + 28.dp),
    ) {
        Column(Modifier.padding(horizontal = Espacio.borde)) { Seccion("Pantalla de inicio de la tele") }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).horizontalScroll(rememberScrollState()).padding(horizontal = Espacio.borde), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Launcher.entries.forEach { l ->
                Column(Modifier.width(216.dp).clickable(role = Role.Button) { irA(Ruta.Inicio(l)) }) {
                    Foto(l.foto, 14.dp)
                    Text(l.nombre, style = Letras.fuerte, modifier = Modifier.padding(top = 10.dp))
                    Crossfade(l in conInicio, label = "en uso") { enUso ->
                        if (enUso) Text("La abre el botón Inicio", style = Letras.detalle, color = Colores.texto) else Text(l.resumen, style = Letras.detalle)
                    }
                }
            }
        }
        Column(Modifier.padding(horizontal = Espacio.borde)) {
            Seccion("En la tele")
            Fila("Archivos", detalle = "Ver, borrar y pasar cosas de un lado al otro", icono = R.drawable.i_carpeta) { if (app.hayTv()) irA(Ruta.Archivos()) }
            Fila("Instalar una app", detalle = "Con un archivo APK que tengas en el celular", icono = R.drawable.i_paquete) { if (app.hayTv()) irA(Ruta.Archivos(instalar = true)) }
            Fila("Botones del control", detalle = "Elegir qué abre cada uno", icono = R.drawable.i_control) { if (app.hayTv()) irA(Ruta.Botones) }
            Seccion("En casa")
            Fila("Computadoras", detalle = "Prenderlas y apagarlas, también con la voz", icono = R.drawable.i_pc) { irA(Ruta.Pcs) }
            Seccion("Esta app")
            Fila("Actualizar", detalle = app.nueva?.let { "Ya está la ${it.version}" } ?: "Buscar si hay una versión nueva", icono = R.drawable.i_bajar) { app.buscarVersion() }
            Seccion("Ayuda")
            Fila("Preguntarle a Claude", detalle = "Le contás el problema y revisa la tele", icono = R.drawable.i_chat) { irA(Ruta.Claude) }
            Fila("Historial", detalle = "Todo lo que se cambió en las teles", icono = R.drawable.i_reloj) { irA(Ruta.Historial) }
            Nota("Shikitari ${version()}", Modifier.padding(top = 26.dp))
        }
    }
}

@Composable
private fun version(): String {
    val c = LocalContext.current
    return runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull() ?: ""
}

@Composable
private fun Foto(@DrawableRes foto: Int, radio: Dp, modifier: Modifier = Modifier) {
    Image(
        painterResource(foto), null,
        modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(radio)).background(Colores.pieza).drawWithContent {
            drawContent()
            val g = 1.dp.toPx()
            drawRoundRect(Color.White.copy(alpha = 0.10f), Offset(g / 2, g / 2), Size(size.width - g, size.height - g), CornerRadius(radio.toPx()), Stroke(g))
        },
        contentScale = ContentScale.Crop,
    )
}

@Composable
fun PantallaLauncher(app: EstadoApp, cual: Launcher, volver: () -> Unit, elegirPortada: () -> Unit) {
    val modelo = if (cual == Launcher.SOLARI) AccionesTv.SOLARI else AccionesTv.PACHI
    var version by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(app.conectada?.ip, app.cartel.vez) {
        version = withContext(Dispatchers.IO) {
            val nota = if (cual == Launcher.SHIKITARI) app.notaDeVersion(AccionesTv.PAQUETE_SHIKITARI, "shikitari-tv.apk") else app.notaDeVersion(modelo.paquete, modelo.apk)
            if (cual in app.conInicio()) listOfNotNull(nota, "La abre el botón Inicio.").joinToString(" ") else nota
        }
    }
    val paquete = if (cual == Launcher.SHIKITARI) AccionesTv.PAQUETE_SHIKITARI else modelo.paquete
    // Al terminar de instalar, la deja puesta a punto para que ande fluida desde la primera vez.
    val instalar = { titulo: String, pasos: () -> String ->
        app.ejecutar(titulo) { pasos().let { if ("No se pudo instalar" in it) it else (it + "\n" + app.afinar(paquete)).trim() } }
    }
    val todo = {
        instalar("Dejando ${cual.nombre} lista") {
            when (cual) {
                Launcher.ZIOTA -> app.todoZiota()
                Launcher.SHIKITARI -> app.acciones.todoEnUno()
                Launcher.SOLARI -> app.acciones.todoEnUnoModelo(modelo)
            }
        }
    }
    Pagina(cual.nombre, volver, pie = { Boton("Instalar y dejar listo", todo) }) {
        Foto(cual.foto, 18.dp, Modifier.padding(top = 18.dp))
        Text(
            when (cual) {
                Launcher.ZIOTA -> "Tus apps, la hora grande y la música que suena, sobre los fondos que elegiste. El botón lo instala, le da los permisos y hace que Inicio lo abra."
                Launcher.SHIKITARI -> "La portada con tus gatos. El botón lo instala, le da los permisos y activa Inicio y el protector de pantalla."
                Launcher.SOLARI -> "La versión para las teles del trabajo: propiedades con video y código QR, y un protector sobrio. Puede estar junto con Ziota."
            },
            style = Letras.cuerpo, color = Colores.texto2, modifier = Modifier.padding(top = 18.dp),
        )
        // El renglón ya tiene su lugar guardado: cuando la tele contesta, aparece sin empujar lo de abajo.
        if (app.conectada != null) {
            val seVe by animateFloatAsState(if (version != null) 1f else 0f, tween(260), label = "versión")
            Text(version ?: "", style = Letras.fuerte, modifier = Modifier.padding(top = 14.dp).graphicsLayer { alpha = seVe })
        }
        Seccion("De a un paso")
        if (cual == Launcher.SHIKITARI) {
            Fila("Solo instalar", icono = R.drawable.i_bajar) { instalar("Instalando Shikitari TV") { app.acciones.instalarShikitari() } }
            Fila("Solo dar los permisos", icono = R.drawable.i_escudo) { app.ejecutar("Dando los permisos") { app.acciones.darPermisos() } }
            Fila("Solo activar Inicio y el protector", icono = R.drawable.i_inicio) { app.ejecutar("Activando Inicio y el protector") { app.acciones.activarInicioYProtector() } }
            Seccion("Portada")
            Fila("Elegir una foto", detalle = "La imagen grande del inicio y del protector", icono = R.drawable.i_fondo) { if (app.hayTv()) elegirPortada() }
            Fila("Volver a la original", icono = R.drawable.i_reiniciar) { app.ejecutar("Volviendo a la portada original") { app.acciones.portadaOriginal() } }
        } else {
            Fila("Solo instalar y dar los permisos", icono = R.drawable.i_bajar) {
                instalar("Instalando ${cual.nombre}") { listOf(app.acciones.instalarModelo(modelo), app.acciones.prepararModelo(modelo)).joinToString("\n") }
            }
            Fila("Solo hacer que Inicio la abra", icono = R.drawable.i_inicio) { app.ejecutar("Usar ${cual.nombre} con Inicio") { if (cual == Launcher.ZIOTA) app.inicioZiota() else app.acciones.usarModeloConInicio(modelo) } }
        }
    }
}
