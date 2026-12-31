package com.pachi.tv

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.max
import kotlin.math.abs
import kotlin.math.roundToInt

/** Cómo se ve una app: su logo suelto (o su símbolo y el nombre) y los colores que se prenden al elegirla. */
class Cara(
    val dibujo: Bitmap?,
    /** true = es un símbolo chico: la ficha escribe el nombre abajo. */
    val conNombre: Boolean,
    val luz: Int,
    val sombra: Int,
)

/**
 * Los dibujos de las apps. Todas las fichas son del mismo material y solo cambia el logo, así que a cada app se le
 * saca el suyo: los más conocidos vienen incluidos; de las demás se toma el banner y se le quita el fondo liso; y si no
 * se puede, su símbolo con el nombre abajo.
 *
 * Sacar un logo cuesta, así que se guarda en el disco de la tele y la próxima vez se lee directo.
 */
object Caras {

    /** [conNombre] para las que tienen un dibujo que no dice cómo se llaman. */
    private class Marca(val logo: Int, val luz: Long, val sombra: Long, val conNombre: Boolean = false)

    private val YOUTUBE = Marca(R.drawable.hero_youtube, 0xFF5C1417, 0xFF17090A)
    private val PRIME = Marca(R.drawable.hero_prime, 0xFF1490F5, 0xFF07429B)
    private val MAX = Marca(R.drawable.hero_hbomax, 0xFF35327E, 0xFF0B0A26)
    private val PARAMOUNT = Marca(R.drawable.hero_paramount, 0xFF0B6BFF, 0xFF0232A0)
    private val TWITCH = Marca(R.drawable.hero_twitch, 0xFF3E1684, 0xFF140530)

    private val marcas = mapOf(
        "com.google.android.youtube.tv" to YOUTUBE, "com.amazon.firetv.youtube" to YOUTUBE,
        "com.netflix.ninja" to Marca(R.drawable.hero_netflix, 0xFF3A070B, 0xFF0D0203),
        "com.wbd.stream" to MAX, "com.hbo.hbonow" to MAX,
        "com.amazon.amazonvideo.livingroom" to PRIME, "com.amazon.avod" to PRIME, "com.amazon.firebat" to PRIME,
        "com.apple.atve.androidtv.appletv" to Marca(R.drawable.hero_appletv, 0xFF55565C, 0xFF17171A),
        "com.cbs.ca" to PARAMOUNT, "com.cbs.ott" to PARAMOUNT,
        "tv.twitch.android.app" to TWITCH, "tv.twitch.android.viewer" to TWITCH,
        "com.kick.mobile" to Marca(R.drawable.hero_kick, 0xFF1E5A12, 0xFF071A05),
        "com.spotify.tv.android" to Marca(R.drawable.hero_spotify, 0xFF11602F, 0xFF041A0C),
        "org.videolan.vlc" to Marca(R.drawable.hero_vlc, 0xFF54270A, 0xFF140A02, conNombre = true),
        "com.android.vending" to Marca(R.drawable.hero_play, 0xFF2D4650, 0xFF0C1418),
        "com.google.android.youtube.tvmusic" to Marca(R.drawable.hero_ytmusic, 0xFF480A0D, 0xFF120304, conNombre = true),
    )

    private val NEUTRA_LUZ = 0xFF43464E.toInt()
    private val NEUTRA_SOMBRA = 0xFF131417.toInt()

    /** Las que traen un banner feo o ilegible: van con símbolo y nombre. */
    private val soloSimbolo = setOf(
        "com.android.tv.settings", "com.amazon.tv.settings.v2", "ar.wolpuente", "com.apgsolutionsllc.APGSOLUTIONSLLC0007",
        "de.blinkt.openvpn", "tv.mxlmovies.app", "com.limelight",
    )

    private val listas = HashMap<String, Cara>()
    private val esperando = HashMap<String, MutableList<(Cara) -> Unit>>()
    private val principal = Handler(Looper.getMainLooper())
    private val hilo = Executors.newSingleThreadExecutor { r ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "caras")
    }

    fun lista(pkg: String): Cara? = listas[pkg]

    /** Da la cara de la app: en el momento si ya está, o un ratito después. */
    fun pedir(c: Context, a: App, listo: (Cara) -> Unit) {
        listas[a.pkg]?.let { return listo(it) }
        val otros = esperando[a.pkg]
        if (otros != null) {
            otros.add(listo)
            return
        }
        esperando[a.pkg] = mutableListOf(listo)
        val app = c.applicationContext
        hilo.execute {
            val cara = try {
                guardada(app, a) ?: sacar(app, a).also { guardar(app, a, it) }
            } catch (e: Throwable) {
                Cara(null, true, NEUTRA_LUZ, NEUTRA_SOMBRA)
            }
            val lista = Cara(cara.dibujo?.let { alinear(it) }, cara.conNombre, cara.luz, cara.sombra)
            principal.post {
                listas[a.pkg] = lista
                esperando.remove(a.pkg)?.forEach { it(lista) }
            }
        }
    }

    fun olvidar(pkg: String) { listas.remove(pkg) }

    fun soltar() = listas.clear()

    /** Con mipmap se ve limpio también en las fichas chicas; en la placa de video no ocupa memoria dos veces. */
    private fun alinear(b: Bitmap): Bitmap = Escena.enPlaca(b).apply { setHasMipMap(true) }

    // ---------- Sacar el logo ----------

    private const val CAJA_ANCHO = 400
    private const val CAJA_ALTO = 225
    private const val SIMBOLO = 144

    private fun sacar(c: Context, a: App): Cara {
        marcas[a.pkg]?.let { m ->
            val o = BitmapFactory.Options().apply { inScaled = false; inSampleSize = if (chicaMemoria(c)) 2 else 1 }
            return Cara(BitmapFactory.decodeResource(c.resources, m.logo, o), m.conNombre, m.luz.toInt(), m.sombra.toInt())
        }
        val pm = c.packageManager
        val componente = android.content.ComponentName(a.pkg, a.actividad)
        if (a.pkg !in soloSimbolo) {
            val banner = try { pm.getActivityBanner(componente) } catch (e: Exception) { null } ?: try { pm.getApplicationBanner(a.pkg) } catch (e: Exception) { null }
            if (banner != null) recortar(banner)?.let { logo ->
                val (luz, sombra) = queSeLea(logo, coloresDe(banner))
                return Cara(logo, false, luz, sombra)
            }
        }
        val icono = try { pm.getActivityIcon(componente) } catch (e: Exception) { null } ?: try { pm.getApplicationIcon(a.pkg) } catch (e: Exception) { null }
            ?: return Cara(null, true, NEUTRA_LUZ, NEUTRA_SOMBRA)
        val dibujo = simbolo(icono)
        val (luz, sombra) = queSeLea(dibujo, coloresDe(icono))
        return Cara(dibujo, true, luz, sombra)
    }

    private var pocaMemoria: Boolean? = null
    fun chicaMemoria(c: Context): Boolean = pocaMemoria ?: run {
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        (am.isLowRamDevice || info.totalMem < 2_500L * 1024 * 1024).also { pocaMemoria = it }
    }

    /** El dibujo del ícono sin su cuadrado de fondo; si queda oscuro o es un ícono viejo, entero y con esquinas redondas. */
    private fun simbolo(icono: Drawable): Bitmap {
        val lado = SIMBOLO
        if (Build.VERSION.SDK_INT >= 26 && icono is AdaptiveIconDrawable) {
            icono.foreground?.let { frente ->
                // La capa mide 108 y lo visible son los 72 del medio.
                frente.setBounds(-lado / 4, -lado / 4, lado + lado / 4, lado + lado / 4)
                val b = llenar { frente.draw(it) }
                if (seVe(b)) return b
            }
        }
        val entero = aBitmap(icono, lado, lado)
        val esquinas = intArrayOf(entero.getPixel(3, 3), entero.getPixel(lado - 4, 3), entero.getPixel(3, lado - 4), entero.getPixel(lado - 4, lado - 4))
        val pincel = Paint(Paint.FILTER_BITMAP_FLAG)
        if (!esquinas.all { Color.alpha(it) > 200 }) return llenar { it.drawBitmap(entero, 0f, 0f, pincel) }
        val b = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888)
        Canvas(b).apply {
            clipPath(Path().apply { addRoundRect(RectF(0f, 0f, lado.toFloat(), lado.toFloat()), lado * 0.24f, lado * 0.24f, Path.Direction.CW) })
            drawBitmap(entero, 0f, 0f, pincel)
        }
        return b
    }

    /** Muchos íconos traen el dibujo chiquito en el medio: se agranda hasta que ocupe su lugar como los demás. */
    private fun llenar(dibujar: (Canvas) -> Unit): Bitmap {
        val lado = SIMBOLO
        val b = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888)
        dibujar(Canvas(b))
        val px = IntArray(lado * lado)
        b.getPixels(px, 0, lado, 0, 0, lado, lado)
        var x0 = lado; var y0 = lado; var x1 = -1; var y1 = -1
        for (i in px.indices) if (Color.alpha(px[i]) > 60) {
            x0 = min(x0, i % lado); x1 = max(x1, i % lado)
            y0 = min(y0, i / lado); y1 = max(y1, i / lado)
        }
        if (x1 < 0) return b
        val k = min(lado * 0.92f / max(x1 - x0 + 1, y1 - y0 + 1), 1.6f)
        if (k < 1.08f) return b
        b.eraseColor(0)
        Canvas(b).apply {
            translate(lado / 2f, lado / 2f)
            scale(k, k)
            translate(-(x0 + x1 + 1) / 2f, -(y0 + y1 + 1) / 2f)
            dibujar(this)
        }
        return b
    }

    /** ¿Se distingue sobre una ficha oscura? */
    private fun seVe(b: Bitmap): Boolean {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        var luz = 0f
        var peso = 0f
        for (p in px) {
            val a = Color.alpha(p) / 255f
            luz += a * brillo(p)
            peso += a
        }
        return peso > px.size * 0.03f && luz / peso > 0.34f
    }

    private fun brillo(p: Int) = (0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p)) / 255f

    /** El tono más vivo del dibujo (no el promedio: así YouTube da rojo y no gris). Sin color, gris neutro. */
    private fun coloresDe(d: Drawable): Pair<Int, Int> {
        val b = aBitmap(d, 40, 24)
        val pesos = FloatArray(24)
        val tonos = FloatArray(24)
        val hsv = FloatArray(3)
        for (y in 0 until b.height) for (x in 0 until b.width) {
            val p = b.getPixel(x, y)
            if (Color.alpha(p) < 128) continue
            Color.colorToHSV(p, hsv)
            if (hsv[1] < 0.35f || hsv[2] < 0.2f) continue
            val i = (hsv[0] / 15f).toInt().coerceAtMost(23)
            val peso = hsv[1] * hsv[2]
            pesos[i] += peso
            tonos[i] += hsv[0] * peso
        }
        val mejor = pesos.indices.maxByOrNull { pesos[it] } ?: 0
        if (pesos[mejor] < 8f) return NEUTRA_LUZ to NEUTRA_SOMBRA
        val tono = tonos[mejor] / pesos[mejor]
        return Color.HSVToColor(floatArrayOf(tono, 0.82f, 0.5f)) to Color.HSVToColor(floatArrayOf(tono, 0.85f, 0.13f))
    }

    /** Un logo rojo sobre una ficha roja se pierde: la ficha se oscurece, sin cambiar de tono, hasta que el logo se lea. */
    private fun queSeLea(logo: Bitmap, colores: Pair<Int, Int>): Pair<Int, Int> {
        val b = Bitmap.createScaledBitmap(logo, 48, 32, true)
        var suma = 0f
        var peso = 0f
        for (y in 0 until b.height) for (x in 0 until b.width) {
            val p = b.getPixel(x, y)
            val a = Color.alpha(p) / 255f
            if (a < 0.5f) continue
            suma += a * claridad(p)
            peso += a
        }
        if (peso == 0f) return colores
        val delLogo = suma / peso + 0.05f
        var k = 1f
        while (k > 0.45f && delLogo / (claridad(oscuro(colores.first, k)) + 0.05f) < 3.4f) k -= 0.05f
        return oscuro(colores.first, k) to oscuro(colores.second, k)
    }

    private fun oscuro(c: Int, k: Float) = Color.rgb((Color.red(c) * k).toInt(), (Color.green(c) * k).toInt(), (Color.blue(c) * k).toInt())

    /** Cuánta luz da un color a la vista (la cuenta que se usa para saber si un texto se lee). */
    private fun claridad(c: Int): Float {
        fun lineal(v: Int): Double = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return (0.2126 * lineal(Color.red(c)) + 0.7152 * lineal(Color.green(c)) + 0.0722 * lineal(Color.blue(c))).toFloat()
    }

    /**
     * Saca el fondo liso que muchas apps traen pintado en su banner y deja el logo solo. Devuelve null si el fondo no es
     * liso (una foto, un degradado) o si el logo es oscuro y no se vería sobre la ficha.
     */
    private fun recortar(d: Drawable): Bitmap? {
        val ancho = CAJA_ANCHO
        val alto = CAJA_ALTO
        val px = IntArray(ancho * alto)
        aBitmap(d, ancho, alto).also { it.getPixels(px, 0, ancho, 0, 0, ancho, alto); it.recycle() }
        // El fondo es el color que más se repite en el borde.
        val borde = IntArray(2 * (ancho + alto))
        var n = 0
        for (x in 0 until ancho) { borde[n++] = px[x]; borde[n++] = px[(alto - 1) * ancho + x] }
        for (y in 0 until alto) { borde[n++] = px[y * ancho]; borde[n++] = px[y * ancho + ancho - 1] }
        val transparente = borde.count { Color.alpha(it) < 128 } > borde.size * 0.8f
        var fondo = 0
        if (!transparente) {
            val cuenta = HashMap<Int, Int>()
            for (p in borde) if (Color.alpha(p) >= 128) cuenta[p and 0xE0E0E0] = (cuenta[p and 0xE0E0E0] ?: 0) + 1
            val grupo = cuenta.maxByOrNull { it.value }?.key ?: return null
            var r = 0L; var g = 0L; var b = 0L; var k = 0
            for (p in borde) if (Color.alpha(p) >= 128 && (p and 0xE0E0E0) == grupo) {
                r += Color.red(p); g += Color.green(p); b += Color.blue(p); k++
            }
            fondo = Color.rgb((r / k).toInt(), (g / k).toInt(), (b / k).toInt())
            if (borde.count { Color.alpha(it) >= 128 && distancia(it, fondo) < 48 } < borde.size * 0.85f) return null
        }
        val fr = Color.red(fondo); val fg = Color.green(fondo); val fb = Color.blue(fondo)
        var izq = ancho; var der = -1; var arriba = alto; var abajo = -1
        var luz = 0.0
        var peso = 0.0
        for (y in 0 until alto) for (x in 0 until ancho) {
            val i = y * ancho + x
            val p = px[i]
            var a = Color.alpha(p) / 255f
            var r = Color.red(p); var g = Color.green(p); var b = Color.blue(p)
            if (!transparente) {
                // Cuanto más se parece al fondo, más transparente; en los bordes del logo se le quita el tinte del fondo.
                val f = ((distancia(p, fondo) - 40) / 80f).coerceIn(0f, 1f)
                if (f in 0.05f..0.999f) {
                    r = ((r - (1 - f) * fr) / f).toInt().coerceIn(0, 255)
                    g = ((g - (1 - f) * fg) / f).toInt().coerceIn(0, 255)
                    b = ((b - (1 - f) * fb) / f).toInt().coerceIn(0, 255)
                }
                a *= f
            }
            px[i] = Color.argb((a * 255).toInt(), r, g, b)
            if (a > 0.15f) {
                if (x < izq) izq = x
                if (x > der) der = x
                if (y < arriba) arriba = y
                if (y > abajo) abajo = y
                luz += a * (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
                peso += a
            }
        }
        if (der < 0 || peso < ancho * alto * 0.02) return null
        if (luz / peso < 0.3) return null
        val w = der - izq + 1
        val h = abajo - arriba + 1
        // El logo llena casi todo el banner: no era un logo sobre un fondo, era un dibujo entero.
        if (w > ancho * 0.97f && h > alto * 0.9f) return null
        return Bitmap.createBitmap(px, arriba * ancho + izq, ancho, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun distancia(a: Int, b: Int) =
        abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))

    private fun aBitmap(d: Drawable, ancho: Int, alto: Int): Bitmap {
        val b = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)
        val copia = d.constantState?.newDrawable()?.mutate() ?: d
        copia.setBounds(0, 0, ancho, alto)
        copia.draw(Canvas(b))
        return b
    }

    // ---------- Guardadas en el disco ----------

    private fun carpeta(c: Context) = File(c.cacheDir, "caras").apply { mkdirs() }

    /** El nombre del archivo lleva todo lo que hace falta: app, versión, si va con nombre y sus dos colores. */
    private fun prefijo(a: App) = "${a.pkg}@${a.version}@$FORMATO@"

    private fun guardada(c: Context, a: App): Cara? {
        if (a.pkg in marcas) return null // vienen incluidas en Ziota
        val f = carpeta(c).listFiles()?.find { it.name.startsWith(prefijo(a)) } ?: return null
        val datos = f.name.removePrefix(prefijo(a)).removeSuffix(".png").split('_')
        val b = BitmapFactory.decodeFile(f.path) ?: return null
        return Cara(b, datos[0] == "s", datos[1].toLong(16).toInt(), datos[2].toLong(16).toInt())
    }

    private fun guardar(c: Context, a: App, cara: Cara) {
        val b = cara.dibujo ?: return
        if (a.pkg in marcas) return
        carpeta(c).listFiles()?.filter { it.name.startsWith("${a.pkg}@") }?.forEach { it.delete() }
        val f = File(carpeta(c), prefijo(a) + (if (cara.conNombre) "s" else "l") + "_%08x_%08x.png".format(cara.luz, cara.sombra))
        try {
            f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (e: Exception) {
            f.delete()
        }
    }

    /**
     * El dibujo guardado de una app y el nombre con el que viaja al celular (app, versión, tipo y colores). Si todavía no
     * está, lo saca. Las marcas incluidas no hacen falta: el celular también las trae. Nunca en el hilo de la pantalla.
     */
    fun paraElCelular(c: Context, a: App): Pair<String, File>? {
        if (a.pkg in marcas) return null
        fun buscar() = carpeta(c).listFiles()?.find { it.name.startsWith(prefijo(a)) }
        val f = hilo.submit<File?> { buscar() ?: run { guardar(c, a, sacar(c, a)); buscar() } }.get() ?: return null
        return "${a.pkg}@${a.version}@${f.name.removePrefix(prefijo(a))}" to f
    }

    /** Subirlo cuando cambia la forma de sacar los logos: los guardados viejos dejan de servir. */
    private const val FORMATO = 3

    /** Medida de un dibujo para que entre en un cuadrado sin deformarse. */
    fun enCuadro(b: Bitmap, lado: Float): Pair<Float, Float> {
        val e = lado / max(b.width, b.height)
        return b.width * e to b.height * e
    }

    /**
     * Medida de un logo según su superficie y no según su caja: así todos pesan lo mismo a la vista y uno alto
     * (HBO Max) no queda enorme al lado de uno largo (Netflix).
     */
    fun medida(b: Bitmap, maxAncho: Float, maxAlto: Float, superficie: Float): Pair<Float, Float> {
        val w = b.width.toFloat()
        val h = b.height.toFloat()
        val e = minOf(Math.sqrt((superficie / (w * h)).toDouble()).toFloat(), maxAncho / w, maxAlto / h)
        return (w * e).roundToInt().toFloat() to (h * e).roundToInt().toFloat()
    }
}
