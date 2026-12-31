package com.pachi.tv

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/*
 * Lo que comparten todas las pantallas: medidas, letras y colores.
 * Una sola familia de letra en dos anchos: «Ancha» para la hora y los títulos (ancha como la pantalla),
 * «Texto» para leer. Nada en mayúsculas espaciadas, nada más chico que 13.
 */

/** Medidas de la pantalla, en dp (la tele mide 960 × 540). */
object Medida {
    const val MARGEN = 48
    const val HUECO = 14
    const val FICHA_ANCHO = 132
    const val FICHA_ALTO = 74
    const val DOCK_ANCHO = 150
    const val DOCK_ALTO = 84
    const val RADIO = 12
}

object Tono {
    const val TEXTO = Color.WHITE
    val SUAVE = 0xC7FFFFFF.toInt()
    val TENUE = 0x94FFFFFF.toInt()
    val PELIGRO = 0xFFFF8A80.toInt()
    val BIEN = 0xFF7BE0A3.toInt()
}

object Letra {
    enum class Tipo(val archivo: String) {
        RELOJ("Ancha-Light"), TITULO("Ancha-Medium"), FUERTE("Ancha-SemiBold"),
        TEXTO("Texto-Regular"), MEDIO("Texto-Medium"), FIRME("Texto-SemiBold"),
    }

    private val cargadas = HashMap<Tipo, Typeface>()

    fun de(c: Context, t: Tipo): Typeface = cargadas.getOrPut(t) {
        try {
            Typeface.createFromAsset(c.assets, "letras/${t.archivo}.ttf")
        } catch (e: Exception) {
            Typeface.SANS_SERIF
        }
    }
}

fun Context.dp(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
fun Context.dp(v: Int): Int = Math.round(dp(v.toFloat()))
fun View.dp(v: Float): Float = context.dp(v)
fun View.dp(v: Int): Int = context.dp(v)

/** Un texto con la letra de la casa. El tamaño va en dp: la pantalla de la tele siempre mide lo mismo. */
fun Context.texto(s: CharSequence?, tamano: Float, tipo: Letra.Tipo = Letra.Tipo.TEXTO, color: Int = Tono.TEXTO, renglones: Int = 1): TextView =
    TextView(this).apply {
        text = s
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, tamano)
        typeface = Letra.de(this@texto, tipo)
        includeFontPadding = false
        maxLines = renglones
        ellipsize = android.text.TextUtils.TruncateAt.END
        if (renglones > 1) {
            setLineSpacing(0f, 1.18f)
            // Renglones de un largo parecido: que no quede una palabra sola en el último.
            if (Build.VERSION.SDK_INT >= 23) breakStrategy = Layout.BREAK_STRATEGY_BALANCED
        }
        // Sin esto, un FrameLayout lo toma como «del ancho de la pantalla» y al cambiar el texto no lo vuelve a medir.
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

fun Context.icono(id: Int, lado: Int = 22, color: Int = Tono.TEXTO): ImageView = ImageView(this).apply {
    setImageResource(id)
    imageTintList = ColorStateList.valueOf(color)
    layoutParams = LinearLayout.LayoutParams(dp(lado), dp(lado))
}

/** Un párrafo con los renglones de un largo parecido, para que no quede una palabra sola en el último. */
fun parrafo(t: CharSequence, p: TextPaint, ancho: Int, separacion: Float): StaticLayout =
    if (Build.VERSION.SDK_INT >= 23) StaticLayout.Builder.obtain(t, 0, t.length, p, ancho).setLineSpacing(0f, separacion)
        .setIncludePad(false).setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED).build()
    else @Suppress("DEPRECATION") StaticLayout(t, p, ancho, Layout.Alignment.ALIGN_NORMAL, separacion, 0f, false)

/** Una vista que es un solo dibujo: al desvanecerla, la tele no tiene que armarla aparte y después mezclarla. */
fun View.deUnaCapa(): View = apply { if (Build.VERSION.SDK_INT >= 24) forceHasOverlappingRendering(false) }

fun pastilla(color: Int, radio: Float) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radio
}

fun llenar() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

fun mezclar(a: Int, b: Int, t: Float): Int = Color.argb(
    (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t).toInt(),
    (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
    (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
    (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
)

fun conAlfa(color: Int, alfa: Float) = Color.argb((alfa.coerceIn(0f, 1f) * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))

fun mezclar(a: Float, b: Float, t: Float) = a + (b - a) * t

/** Qué tan adentro del tramo [desde, hasta] está [v], de 0 a 1. */
fun tramo(v: Float, desde: Float, hasta: Float) = ((v - desde) / (hasta - desde)).coerceIn(0f, 1f)
