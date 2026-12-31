package com.shikitari.instalador

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.shikitari.instalador.ui.Boton
import com.shikitari.instalador.ui.Colores
import com.shikitari.instalador.ui.Espacio
import com.shikitari.instalador.ui.Letras
import com.shikitari.instalador.ui.MarcoPagina
import com.shikitari.instalador.ui.TemaShikitari
import java.io.File

/**
 * Editor de encuadre: muestra la foto con un recuadro de la misma forma que la portada de la tele.
 * Se arrastra con un dedo y se acerca o aleja pellizcando; al confirmar, se recorta exactamente lo del recuadro.
 */
class RecorteActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        val uri = intent.data ?: return finish()
        val foto = try {
            leerFoto(this, uri)
        } catch (e: Exception) {
            null
        } ?: run {
            setResult(RESULT_CANCELED)
            return finish()
        }
        val cancelar = {
            setResult(RESULT_CANCELED)
            finish()
        }
        setContent {
            TemaShikitari {
                val editor = remember { EditorRecorte(this, foto) }
                Box(Modifier.fillMaxSize().background(Colores.fondo)) {
                    MarcoPagina("Portada", true, cancelar, pie = { Boton("Mandar a la tele", { mandar(editor.recortar()) }) }) {
                        Column(Modifier.fillMaxSize()) {
                            AndroidView({ editor }, Modifier.weight(1f).fillMaxWidth())
                            Text(
                                "Mové la foto con un dedo y separá dos para acercarla. En la tele se ve lo que queda adentro del recuadro.",
                                style = Letras.detalle, modifier = Modifier.padding(horizontal = Espacio.borde, vertical = 12.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun mandar(recorte: Bitmap) {
        val archivo = File(cacheDir, "portada_recortada.jpg")
        archivo.outputStream().use { recorte.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        setResult(RESULT_OK, Intent().putExtra(EXTRA_RUTA, archivo.path))
        finish()
    }

    companion object {
        const val EXTRA_RUTA = "ruta"

        /** Forma de la portada en la tele: ancho dividido alto (1792 × 580 píxeles). */
        const val PROPORCION = 1792f / 580f

        /** Lee la foto achicada (máximo ~2500 px) y enderezada según la cámara (EXIF). */
        fun leerFoto(contexto: Context, uri: Uri): Bitmap? {
            val medidas = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contexto.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, medidas) }
            var muestra = 1
            while (maxOf(medidas.outWidth, medidas.outHeight) / (muestra * 2) >= 2500) muestra *= 2
            val foto = contexto.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = muestra })
            } ?: return null
            val giro = contexto.contentResolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
            if (giro == 0f) return foto
            return Bitmap.createBitmap(foto, 0, 0, foto.width, foto.height, Matrix().apply { postRotate(giro) }, true)
        }
    }
}

/** Vista que muestra la foto debajo de un recuadro fijo; la foto se mueve y se escala con los dedos. */
class EditorRecorte(contexto: Context, private val foto: Bitmap) : View(contexto) {

    private val marco = RectF()
    private var escala = 1f
    private var escalaMinima = 1f
    private var x0 = 0f
    private var y0 = 0f
    private var ultimoX = 0f
    private var ultimoY = 0f

    private val pintura = Paint(Paint.FILTER_BITMAP_FLAG)
    private val sombra = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB8000000.toInt() }
    private val afuera = Path()
    private val radio = resources.displayMetrics.density * 14
    /** Las guías solo se ven mientras se mueve. */
    private var moviendo = 0f
    private val borde = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1.5f
    }
    private val guias = Paint().apply {
        color = 0x66FFFFFF
        strokeWidth = resources.displayMetrics.density
    }

    private val pellizco = ScaleGestureDetector(contexto, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val nueva = (escala * d.scaleFactor).coerceIn(escalaMinima, escalaMinima * 6)
            val f = nueva / escala
            // Acercar alrededor del punto entre los dedos.
            x0 = d.focusX - (d.focusX - x0) * f
            y0 = d.focusY - (d.focusY - y0) * f
            escala = nueva
            limitar()
            invalidate()
            return true
        }
    })

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val margen = 16 * resources.displayMetrics.density
        var ancho = w - 2 * margen
        var alto = ancho / RecorteActivity.PROPORCION
        if (alto > h - 2 * margen) {
            alto = h - 2 * margen
            ancho = alto * RecorteActivity.PROPORCION
        }
        marco.set((w - ancho) / 2, (h - alto) / 2, (w + ancho) / 2, (h + alto) / 2)
        // Al empezar, la foto cubre justo el recuadro y queda centrada.
        afuera.reset()
        afuera.fillType = Path.FillType.EVEN_ODD
        afuera.addRect(0f, 0f, w.toFloat(), h.toFloat(), Path.Direction.CW)
        afuera.addRoundRect(marco, radio, radio, Path.Direction.CW)
        escalaMinima = maxOf(marco.width() / foto.width, marco.height() / foto.height)
        escala = escalaMinima
        x0 = marco.centerX() - foto.width * escala / 2
        y0 = marco.centerY() - foto.height * escala / 2
    }

    /** La foto nunca deja huecos adentro del recuadro. */
    private fun limitar() {
        x0 = x0.coerceIn(marco.right - foto.width * escala, marco.left)
        y0 = y0.coerceIn(marco.bottom - foto.height * escala, marco.top)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        pellizco.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) guiar(1f)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) guiar(0f)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                val i = if (e.actionMasked == MotionEvent.ACTION_POINTER_UP && e.actionIndex == 0) 1 else 0
                ultimoX = e.getX(i)
                ultimoY = e.getY(i)
            }
            MotionEvent.ACTION_MOVE -> if (e.pointerCount == 1 && !pellizco.isInProgress) {
                x0 += e.x - ultimoX
                y0 += e.y - ultimoY
                ultimoX = e.x
                ultimoY = e.y
                limitar()
                invalidate()
            }
        }
        return true
    }

    private fun guiar(hasta: Float) {
        android.animation.ValueAnimator.ofFloat(moviendo, hasta).setDuration(160).apply {
            addUpdateListener { moviendo = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawBitmap(foto, Matrix().apply { setScale(escala, escala); postTranslate(x0, y0) }, pintura)
        // Oscurece lo que queda afuera del recuadro.
        canvas.drawPath(afuera, sombra)
        // Guías en tercios para centrar mejor.
        guias.alpha = (0x60 * moviendo).toInt()
        if (moviendo > 0f) for (k in 1..2) {
            val gx = marco.left + marco.width() * k / 3
            val gy = marco.top + marco.height() * k / 3
            canvas.drawLine(gx, marco.top, gx, marco.bottom, guias)
            canvas.drawLine(marco.left, gy, marco.right, gy, guias)
        }
        canvas.drawRoundRect(marco, radio, radio, borde)
    }

    /** Devuelve lo que está adentro del recuadro, a 1920 px de ancho. */
    fun recortar(): Bitmap {
        val origen = Rect(
            ((marco.left - x0) / escala).toInt(),
            ((marco.top - y0) / escala).toInt(),
            ((marco.right - x0) / escala).toInt(),
            ((marco.bottom - y0) / escala).toInt(),
        )
        val ancho = 1920
        val alto = (ancho / RecorteActivity.PROPORCION).toInt()
        val salida = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)
        Canvas(salida).drawBitmap(foto, origen, Rect(0, 0, ancho, alto), pintura)
        return salida
    }
}
