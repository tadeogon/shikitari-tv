package com.shikitari.instalador.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shikitari.instalador.R

/*
 * El estilo de la app: «la luz de la tele».
 *
 * El celular es un cuarto a oscuras y lo único que lo ilumina es la imagen de la tele (Luz.kt). Por eso acá casi no
 * hay colores: negro puro, dos grises y blanco. El color lo trae lo que se esté viendo, y aparece en un solo lugar
 * a la vez: la línea de luz (Linea.kt), la misma del logo y de Ziota.
 */
object Colores {
    val fondo = Color(0xFF000000)
    val texto = Color(0xFFF4F5F7)
    /** Texto de apoyo. */
    val texto2 = Color(0xFFA6A9B0)
    /** Lo que menos importa; igual se lee sobre negro (5:1). */
    val texto3 = Color(0xFF7D818A)
    /** Teclas y piezas que se tocan. */
    val pieza = Color(0xFF17181B)
    val piezaAlta = Color(0xFF232529)
    /** Hojas que suben desde abajo. */
    val hoja = Color(0xFF111214)
    val borde = Color(0x1AFFFFFF)
    val error = Color(0xFFFF8073)
}

object Formas {
    val hoja = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    val cartel = RoundedCornerShape(24.dp)
    val campo = RoundedCornerShape(18.dp)
    val ficha = RoundedCornerShape(14.dp)
    val redonda = RoundedCornerShape(50)
}

object Espacio {
    /** Margen de los costados. */
    val borde = 20.dp
    /** Lo mínimo que se puede tocar sin errarle. */
    val toque = 48.dp
    /** Alto del encabezado con el nombre de la tele. */
    val encabezado = 60.dp
    /** Alto de la barra de abajo, sin contar la zona de gestos. */
    val pestanas = 66.dp
}

/** Zalando Sans en dos anchos (licencia OFL). «Ancha» para lo que nombra y «Texto» para lo que se lee. */
object Letras {
    private val ancha = FontFamily(
        Font(R.font.ancha_light, FontWeight.Light),
        Font(R.font.ancha_medium, FontWeight.Medium),
        Font(R.font.ancha_semibold, FontWeight.SemiBold),
    )
    private val normal = FontFamily(
        Font(R.font.texto_regular, FontWeight.Normal),
        Font(R.font.texto_medium, FontWeight.Medium),
        Font(R.font.texto_semibold, FontWeight.SemiBold),
    )

    /** Los renglones quedan de un largo parecido: sin esto, muchas explicaciones terminaban en una palabra suelta. */
    private val PAREJO = LineBreak(LineBreak.Strategy.Balanced, LineBreak.Strictness.Normal, LineBreak.WordBreak.Default)

    private fun estilo(
        familia: FontFamily, tamano: TextUnit, alto: TextUnit, peso: FontWeight,
        color: Color = Colores.texto, entre: TextUnit = 0.sp,
    ) = TextStyle(
        fontFamily = familia, fontSize = tamano, lineHeight = alto, fontWeight = peso, color = color, letterSpacing = entre,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        lineBreak = PAREJO,
    )

    val numero = estilo(ancha, 58.sp, 62.sp, FontWeight.Light, entre = (-1.6).sp)
    val titulo = estilo(ancha, 26.sp, 32.sp, FontWeight.Medium, entre = (-0.4).sp)
    val tele = estilo(ancha, 20.sp, 26.sp, FontWeight.Medium, entre = (-0.2).sp)
    val seccion = estilo(ancha, 16.sp, 22.sp, FontWeight.Medium)
    val cuerpo = estilo(normal, 16.sp, 22.sp, FontWeight.Normal)
    /** Para leer de corrido (las respuestas de Claude): los renglones se llenan. */
    val corrido = cuerpo.copy(lineBreak = LineBreak.Paragraph)
    val fuerte = estilo(normal, 16.sp, 22.sp, FontWeight.Medium)
    val boton = estilo(normal, 16.sp, 20.sp, FontWeight.SemiBold)
    val detalle = estilo(normal, 13.5.sp, 19.sp, FontWeight.Normal, Colores.texto2)
    val chica = estilo(normal, 12.sp, 16.sp, FontWeight.Medium, Colores.texto2)
    val cifras = estilo(normal, 13.5.sp, 19.sp, FontWeight.Medium, Colores.texto2)
}

/** true cuando el celular tiene las animaciones apagadas: entonces nada viaja, solo hay fundidos cortos. */
val LocalReducido = staticCompositionLocalOf { false }

@Composable
fun TemaShikitari(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Colores.fondo, onBackground = Colores.texto,
            surface = Colores.fondo, onSurface = Colores.texto,
            primary = Colores.texto, onPrimary = Colores.fondo,
        ),
    ) {
        CompositionLocalProvider(
            LocalContentColor provides Colores.texto,
            LocalTextStyle provides Letras.cuerpo,
            // Lo tocado se hunde un poco (Piezas.kt) en vez de llenarse con la mancha gris de Android.
            LocalIndication provides SinMancha,
            content = content,
        )
    }
}
