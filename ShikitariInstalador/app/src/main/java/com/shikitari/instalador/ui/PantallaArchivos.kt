package com.shikitari.instalador.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shikitari.instalador.R
import kotlinx.coroutines.delay

/** Crear un archivo en el celular con nombre y tipo (para «Guardar en el celular»). */
private class CrearDocumento : ActivityResultContract<Pair<String, String>, Uri?>() {
    override fun createIntent(context: Context, input: Pair<String, String>) =
        Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(input.second)
            .putExtra(Intent.EXTRA_TITLE, input.first)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null
}

/** Las carpetas de la tele. Con [instalar], entra eligiendo un APK del celular. */
@Composable
fun PantallaArchivos(app: EstadoApp, archivos: EstadoArchivos, luz: Color, instalar: Boolean, volver: () -> Unit) {
    var paraGuardar by remember { mutableStateOf<EstadoArchivos.Archivo?>(null) }
    val guardar = rememberLauncherForActivityResult(CrearDocumento()) { uri ->
        val a = paraGuardar
        paraGuardar = null
        if (uri != null && a != null) archivos.traer(a, uri)
    }
    val subir = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { archivos.subirArchivos(it) }
    val apk = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { archivos.instalarDelCelular(it) }
    // Algunos celulares no marcan los APK con su tipo, así que se aceptan todos y se revisa después.
    val elegirApk = { apk.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")) }

    // Mientras pasa algo, la pantalla no se apaga.
    val vista = LocalView.current
    DisposableEffect(archivos.ocupado) {
        vista.keepScreenOn = archivos.ocupado
        onDispose { vista.keepScreenOn = false }
    }
    LaunchedEffect(Unit) {
        archivos.abrir(archivos.ruta)
        if (instalar) elegirApk()
    }
    LaunchedEffect(archivos.resultado) {
        if (archivos.resultado != null) {
            delay(if (archivos.resultado == true) 4000 else 9000)
            archivos.olvidarResultado()
        }
    }
    // Atrás sube una carpeta; en la principal, vuelve.
    val atras = { if (archivos.enRaiz) volver() else archivos.subir() }
    BackHandler(enabled = !archivos.enRaiz) { archivos.subir() }

    val pedirGuardar: (EstadoArchivos.Archivo) -> Unit = { a ->
        paraGuardar = a
        val tipo = MimeTypeMap.getSingleton().getMimeTypeFromExtension(a.nombre.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
        guardar.launch(a.nombre to tipo)
    }
    val lista = rememberLazyListState()
    LaunchedEffect(archivos.ruta) { lista.scrollToItem(0) }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            MarcoPagina(
                archivos.titulo(), lista.firstVisibleItemIndex > 0, atras,
                // El botón de pasar cosas y el avance ocupan el mismo lugar: uno se convierte en el otro.
                pie = {
                    AnimatedContent(
                        archivos.ocupado || archivos.resultado != null,
                        transitionSpec = { fadeIn(tween(220, delayMillis = 80)) togetherWith fadeOut(tween(90)) using SizeTransform(clip = false) },
                        label = "pie",
                    ) { pasando ->
                        if (pasando) Pasando(archivos, luz)
                        else Boton("Pasar algo del celular", {
                            app.dialogos.hoja = HojaPedida(
                                "Del celular a la tele", "Los archivos se guardan en ${if (archivos.enRaiz) "la carpeta principal" else archivos.titulo()}.",
                                listOf(
                                    Opcion("Pasar archivos", R.drawable.i_subir) { subir.launch(arrayOf("*/*")) },
                                    Opcion("Instalar una app (APK)", R.drawable.i_paquete) { elegirApk() },
                                ),
                            )
                        }, peso = Peso.SUAVE)
                    }
                },
            ) {
                AnimatedContent(
                    archivos.ruta to archivos.cosas,
                    contentKey = { it.first to (it.second != null) },
                    transitionSpec = {
                        val lado = if (targetState.first.length >= initialState.first.length) 1 else -1
                        (fadeIn(tween(200)) + slideInHorizontally(tween(240)) { if (targetState.first != initialState.first) it / 14 * lado else 0 }) togetherWith fadeOut(tween(90))
                    },
                    label = "carpeta",
                ) { (ruta, cosas) ->
                    LazyColumn(
                        Modifier.fillMaxSize().desvanecerArriba { if (lista.firstVisibleItemIndex > 0) 1f else (lista.firstVisibleItemScrollOffset / 60f).coerceIn(0f, 1f) },
                        // La que se está yendo no comparte el lugar de lectura con la que entra.
                        if (ruta == archivos.ruta) lista else rememberLazyListState(),
                        PaddingValues(start = Espacio.borde, end = Espacio.borde, bottom = 28.dp),
                    ) {
                        item("titulo") {
                            Column(Modifier.padding(bottom = 12.dp)) { TituloPagina(archivos.nombreDe(ruta), archivos.aclaracion(ruta)) }
                        }
                        when {
                            archivos.error != null -> item("error") {
                                Column {
                                    Nota(archivos.error ?: "")
                                    Boton("Probar de nuevo", { archivos.abrir(ruta) }, Modifier.padding(top = 18.dp), Peso.SUAVE)
                                }
                            }
                            cosas == null -> item("leyendo") { Esperando("Abriendo", luz, Modifier.padding(top = 6.dp)) }
                            cosas.isEmpty() -> item("vacía") { Nota("No hay nada adentro.") }
                            else -> items(cosas, key = { it.nombre }) { a -> Box(Modifier.animateItem()) { FilaArchivo(a, archivos, pedirGuardar) } }
                        }
                    }
                }
            }
        }
    }
}

/** Lo que se está pasando o cómo terminó, siempre a la vista. */
@Composable
private fun Pasando(archivos: EstadoArchivos, luz: Color) {
    Column(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalArrangement = Arrangement.Center) {
        Text(
            archivos.textoProgreso, style = Letras.fuerte, color = if (archivos.resultado == false) Colores.error else Colores.texto,
            maxLines = if (archivos.ocupado) 1 else 5, overflow = TextOverflow.Ellipsis,
        )
        if (archivos.detalleProgreso.isNotBlank()) Text(archivos.detalleProgreso, style = Letras.cifras, modifier = Modifier.padding(top = 3.dp))
        Avance(archivos.fraccion, if (archivos.resultado == false) Colores.error else luz, Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun FilaArchivo(a: EstadoArchivos.Archivo, archivos: EstadoArchivos, guardar: (EstadoArchivos.Archivo) -> Unit) {
    if (a.carpeta) Fila(archivos.nombreDe("${archivos.ruta}/${a.nombre}"), icono = R.drawable.i_carpeta, alMantener = { archivos.opciones(a, guardar) }) { archivos.abrir("${archivos.ruta}/${a.nombre}") }
    else Fila(
        a.nombre, icono = if (a.nombre.endsWith(".apk", true)) R.drawable.i_paquete else R.drawable.i_archivo,
        derecha = { Text(EstadoArchivos.tamano(a.tamano), style = Letras.cifras) },
    ) { archivos.opciones(a, guardar) }
}
