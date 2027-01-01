package com.pachi.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * La isla de la música: una píldora negra arriba, al centro. Muestra la tapa y el tema; al bajar por las filas se
 * achica, y al elegirla se abre con sus controles (OK pausa, izquierda y derecha cambian de tema).
 *
 * Se dibuja entera en una sola vista: así se estira y se achica sin volver a medir nada.
 */
class Isla(contexto: Context, private val musica: Musica) : Pieza(contexto) {

    override val clave = "isla"

    private val fondo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pinturaTapa = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val letraTitulo = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(contexto, Letra.Tipo.MEDIO); textSize = dp(13f) }
    private val letraArtista = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(contexto, Letra.Tipo.TEXTO); textSize = dp(12f) }
    private val barra = Paint(Paint.ANTI_ALIAS_FLAG)
    private val nota: Drawable = contexto.getDrawable(R.drawable.i_musica_lleno)!!.mutate()
    private val controles = arrayOf(R.drawable.i_anterior_lleno, R.drawable.i_pausa_lleno, R.drawable.i_siguiente_lleno).map { contexto.getDrawable(it)!!.mutate() }
    private val seguir: Drawable = contexto.getDrawable(R.drawable.i_play_lleno)!!.mutate()

    private var titulo: CharSequence = ""
    private var artista: CharSequence = ""
    private var anchoTexto = 0f
    private var tapa: Bitmap? = null
    private var tono: BitmapShader? = null
    private val pildora = RectF()
    private val matriz = Matrix()

    /** Está arriba de todo (abierta) o más abajo (chiquita). */
    private var compacta = false
    private val largo = Vaiven(0f, 0.38f, 0.84f, 0.3f) { invalidate() }
    private val entra = Vaiven(0f, 0.36f, 0.86f) { acomodar() }
    private var prestado = 0f
    private var apagada = 0f

    private fun acomodar() {
        val a = entra.valor.coerceIn(0f, 1f) * (1 - tramo(prestado, 0f, 0.5f)) * (1 - apagada)
        alpha = a
        translationY = (1 - entra.valor) * -dp(24f)
        visibility = if (a <= 0.01f) INVISIBLE else VISIBLE
    }

    /** Un aviso ocupa su lugar por un rato (1 = del todo). */
    fun prestarLugar(p: Float) { prestado = p; acomodar() }

    /** El menú está abierto. */
    fun apagar(p: Float) { apagada = p; acomodar() }
    private val tema = Vaiven(1f, 0.4f, 1f) { invalidate() }
    private var pulsado = -1
    private val pulso = Vaiven(0f, 0.3f, 1f) { invalidate() }

    val visible get() = entra.meta > 0f

    init {
        visibility = INVISIBLE
        entra.poner(0f)
        contentDescription = "Música"
    }

    /** Vuelve a leer qué suena. */
    fun refrescar() {
        if (!musica.hay) {
            entra.ir(0f)
            return
        }
        val nuevo = musica.titulo
        if (nuevo != titulo.toString() || musica.artista != artista.toString()) {
            titulo = nuevo
            artista = musica.artista
            contentDescription = "Música: $nuevo, ${musica.artista}. OK pausa, izquierda y derecha cambian de tema. Mantené OK para verla en pantalla completa."
            if (visible) { tema.poner(0f); tema.ir(1f) }
        }
        if (musica.tapa !== tapa) {
            tapa = musica.tapa
            tono = tapa?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        }
        anchoTexto = min(ANCHO_TEXTO.let { dp(it) }, max(letraTitulo.measureText(titulo.toString()), letraArtista.measureText(artista.toString())))
        if (!visible) {
            largo.poner(anchoFinal())
            entra.ir(1f)
        } else {
            largo.ir(anchoFinal())
        }
        invalidate()
    }

    fun achicar(si: Boolean) {
        if (compacta == si) return
        compacta = si
        largo.ir(anchoFinal())
    }

    override fun elegir(si: Boolean) {
        super.elegir(si)
        elegida = si
        largo.ir(anchoFinal())
    }
    private var elegida = false

    /** Muestra qué botón se usó. */
    fun marcar(cual: Int) {
        pulsado = cual
        pulso.poner(1f)
        pulso.ir(0f)
    }

    private fun anchoFinal(): Float {
        val base = dp(7f) + dp(30f)
        return when {
            elegida -> base + dp(10f) + anchoTexto + dp(16f) + dp(32f) * 3 + dp(8f)
            compacta -> base + dp(11f) + dp(13f) + dp(14f)
            else -> base + dp(10f) + anchoTexto + dp(16f) + dp(13f) + dp(16f)
        }
    }

    /** Dónde queda la píldora, contando desde el borde de la pantalla. */
    fun lugarFinal(): RectF {
        val w = anchoFinal()
        val cx = left + width / 2f
        return RectF(cx - w / 2, top.toFloat(), cx + w / 2, bottom.toFloat())
    }

    override val radio get() = height / 2f

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(dp(420), dp(44))

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        val w = largo.valor
        val x0 = (width - w) / 2
        pildora.set(x0, 0f, x0 + w, h)
        fondo.color = mezclar(0xD1000000.toInt(), 0xFF000000.toInt(), prendida)
        c.drawRoundRect(pildora, h / 2, h / 2, fondo)
        c.save()
        c.clipRect(pildora)

        // Tapa del disco; si la app no la manda (Spotify en el Fire Stick), una nota.
        val r = dp(15f)
        val tx = x0 + dp(7f) + r
        val ty = h / 2
        val t = tono
        val b = tapa
        if (t != null && b != null) {
            val e = r * 2 / min(b.width, b.height)
            matriz.setScale(e, e)
            matriz.postTranslate(tx - b.width * e / 2, ty - b.height * e / 2)
            t.setLocalMatrix(matriz)
            pinturaTapa.shader = t
        } else {
            pinturaTapa.shader = null
            pinturaTapa.color = 0xFF26272C.toInt()
        }
        c.drawCircle(tx, ty, r, pinturaTapa)
        if (b == null) {
            val l = dp(8f)
            nota.setTint(Tono.SUAVE)
            nota.setBounds((tx - l).toInt(), (ty - l).toInt(), (tx + l).toInt(), (ty + l).toInt())
            nota.draw(c)
        }

        // Textos: aparecen a medida que hay lugar.
        val x = tx + r + dp(10f)
        val lugar = x0 + w - x - dp(if (prendida > 0.5f) 110f else 43f)
        val visible = tramo(lugar, dp(24f), dp(70f)).coerceAtMost(1f)
        if (visible > 0f) {
            val q = tema.valor
            val corre = (1 - q) * dp(10f)
            letraTitulo.color = conAlfa(Tono.TEXTO, visible * q)
            letraArtista.color = conAlfa(Tono.TEXTO, 0.62f * visible * q)
            val tit = TextUtils.ellipsize(titulo, letraTitulo, max(lugar, 1f) + 1, TextUtils.TruncateAt.END)
            if (artista.isBlank()) {
                c.drawText(tit, 0, tit.length, x + corre, h / 2 + letraTitulo.textSize * 0.36f, letraTitulo)
            } else {
                val art = TextUtils.ellipsize(artista, letraArtista, max(lugar, 1f) + 1, TextUtils.TruncateAt.END)
                c.drawText(tit, 0, tit.length, x + corre, h / 2 - dp(3.2f), letraTitulo)
                c.drawText(art, 0, art.length, x + corre, h / 2 + dp(12.6f), letraArtista)
            }
        }

        val derecha = x0 + w
        if (prendida < 1f) barritas(c, derecha - dp(16f) - dp(12.5f), h / 2, 1 - prendida)
        if (prendida > 0f) {
            for (i in 0..2) {
                val cx = derecha - dp(8f) - dp(32f) * (3 - i) + dp(16f)
                val d = if (i == 1 && !musica.sonando) seguir else controles[i]
                val golpe = if (i == pulsado) pulso.valor else 0f
                val l = dp(9f) * (1 + 0.28f * golpe)
                d.setTint(conAlfa(Tono.TEXTO, prendida * mezclar(if (i == 1) 1f else 0.72f, 1f, golpe)))
                d.setBounds((cx - l).toInt(), (h / 2 - l).toInt(), (cx + l).toInt(), (h / 2 + l).toInt())
                d.draw(c)
            }
        }
        c.restore()
    }

    /** Tres barritas que suben y bajan mientras suena la música. */
    private fun barritas(c: Canvas, x: Float, cy: Float, alfa: Float) {
        barra.color = conAlfa(Tono.TEXTO, alfa)
        val t = SystemClock.uptimeMillis() / 190.0
        val an = dp(2.5f)
        for (i in 0..2) {
            val nivel = if (musica.sonando) 0.4f + 0.6f * ((sin(t + i * 2.1) + 1) / 2).toFloat() else 0.24f
            val al = dp(14f) * nivel
            val bx = x + i * dp(5f)
            c.drawRoundRect(bx, cy - al / 2, bx + an, cy + al / 2, an / 2, an / 2, barra)
        }
        // 12 cuadros por segundo alcanzan para las barritas; a 60 la tele redibujaba sin parar mientras sonaba música.
        if (musica.sonando && isShown && !Motor.quieto) postInvalidateDelayed(80)
    }

    private companion object {
        const val ANCHO_TEXTO = 200f
    }
}
