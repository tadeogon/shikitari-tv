package com.shikitari.instalador.ui

import android.view.HapticFeedbackConstants
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shikitari.instalador.R

/** Pestaña Control: abajo de la imagen de la tele (que la dibuja la raíz), la superficie y las teclas. */
@Composable
fun PestanaControl(app: EstadoApp, control: EstadoControl, finDeLaTele: Dp) {
    val margenes = LocalMargenes.current
    val hojas = LocalHojas.current
    val s = situacion(app, control)
    val anda = app.conectada != null && s != Situacion.NO_CONTESTA
    val vivo by animateFloatAsState(if (anda) 1f else 0.38f, label = "vivo")
    val mandar: (String) -> Unit = { if (app.hayTv()) control.mandarTecla(it) }
    Column(
        Modifier.fillMaxSize().padding(top = finDeLaTele + 18.dp, bottom = margenes.abajo + 16.dp, start = 16.dp, end = 16.dp).graphicsLayer { alpha = vivo },
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Superficie(control.luz, { vivo }, anda, Modifier.weight(1f).fillMaxWidth().heightIn(min = 150.dp)) { t, como ->
            if (!app.hayTv()) return@Superficie
            when (como) {
                Toque.LARGO -> control.mantenerTecla(t.codigo)
                else -> control.mandarTecla(t.codigo, repetida = como == Toque.REPETIDO)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Tecla(R.drawable.i_volver, "Atrás") { mandar("KEYCODE_BACK") }
            Tecla(R.drawable.i_inicio, "Inicio") { mandar("KEYCODE_HOME") }
            Tecla(R.drawable.i_menu, "Menú") { mandar("KEYCODE_MENU") }
            Tecla(R.drawable.i_teclado, "Escribir") { if (app.hayTv()) hojas.abrir { cerrar -> HojaEscribir(control, cerrar) } }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tira {
                Boton(R.drawable.i_menos, "Bajar el volumen", sigue = true) { if (app.hayTv()) control.volumen("KEYCODE_VOLUME_DOWN", "KEY_VOLDOWN", it) }
                Boton(R.drawable.i_silencio, "Silenciar") { if (app.hayTv()) control.volumen("KEYCODE_VOLUME_MUTE", "KEY_MUTE") }
                Boton(R.drawable.i_mas, "Subir el volumen", sigue = true) { if (app.hayTv()) control.volumen("KEYCODE_VOLUME_UP", "KEY_VOLUP", it) }
            }
            Tira {
                Boton(R.drawable.i_retroceder_lleno, "Retroceder") { mandar("KEYCODE_MEDIA_REWIND") }
                Boton(R.drawable.i_pausa_lleno, "Pausar o seguir") { mandar("KEYCODE_MEDIA_PLAY_PAUSE") }
                Boton(R.drawable.i_avanzar_lleno, "Adelantar") { mandar("KEYCODE_MEDIA_FAST_FORWARD") }
            }
        }
    }
}

@Composable
private fun RowScope.Tecla(@DrawableRes icono: Int, nombre: String, alTocar: () -> Unit) {
    val vista = LocalView.current
    Column(
        Modifier.weight(1f).clickable(role = Role.Button) { vista.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); alTocar() },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(54.dp).background(Colores.pieza, CircleShape), contentAlignment = Alignment.Center) { Icono(icono, tamano = 25.dp) }
        Text(nombre, style = Letras.chica, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun RowScope.Tira(contenido: @Composable RowScope.() -> Unit) =
    Row(Modifier.weight(1f).height(54.dp).background(Colores.pieza, Formas.redonda), content = contenido)

@Composable
private fun RowScope.Boton(@DrawableRes icono: Int, nombre: String, sigue: Boolean = false, alTocar: (repetida: Boolean) -> Unit) {
    val vista = LocalView.current
    Box(
        Modifier.weight(1f).fillMaxHeight().then(
            if (sigue) Modifier.repetible(alTocar)
            else Modifier.clickable(role = Role.Button) { vista.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); alTocar(false) },
        ),
        contentAlignment = Alignment.Center,
    ) { Icono(icono, nombre, 23.dp) }
}

/** Escribir en la tele con el teclado del celular. */
@Composable
private fun ColumnScope.HojaEscribir(control: EstadoControl, cerrar: () -> Unit) {
    var texto by remember { mutableStateOf("") }
    val foco = remember { FocusRequester() }
    val mandar = {
        control.escribir(texto, entrar = true)
        cerrar()
    }
    TituloHoja("Escribir en la tele", "Primero abrí el buscador o el campo en la tele. Los acentos llegan sin tilde.")
    Hueco(16)
    Campo(
        texto, { texto = it }, "Qué querés escribir", Modifier.focusRequester(foco), accion = ImeAction.Send, alAceptar = mandar,
        derecha = { BotonRedondo(R.drawable.i_borrar_letra, "Borrar una letra en la tele", { control.mandarTecla("KEYCODE_DEL") }, fondo = androidx.compose.ui.graphics.Color.Transparent) },
    )
    Hueco(16)
    Boton("Mandar y buscar", mandar, activo = texto.isNotBlank())
    Hueco(10)
    Boton("Solo escribir", { control.escribir(texto, entrar = false); cerrar() }, peso = Peso.SUAVE, activo = texto.isNotBlank())
    LaunchedEffect(Unit) { runCatching { foco.requestFocus() } }
}
