package com.pachi.tv

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * La recomendación de hoy: una serie por día, conocida y con buena nota, elegida por género, nota mínima y años. Sale de
 * TVmaze (gratis, sin clave; solo series) y la reseña, cuando existe en castellano, de Wikipedia. Se busca una vez por
 * día y se guarda. La idea viene de Aura TV (github.com/cookedzera/aura-tv, licencia MIT); el código es propio.
 */
object Recomendacion {
    class Serie(val titulo: String, val anio: String, val nota: Double, val generos: List<String>, val resena: String, val canal: String, val apaisada: Boolean) {
        /** «Drama y suspenso de 2015, con nota 8,2» */
        val datos: String get() {
            val g = when (generos.size) { 0 -> "Serie"; 1 -> generos[0]; else -> "${generos[0]} y ${generos[1].lowercase()}" }
            val n = if (nota > 0) ", nota ${nota.toString().removeSuffix(".0").replace('.', ',')} en TVmaze" else ""
            return "$g${if (anio.isBlank()) "" else " de $anio"}$n"
        }
    }

    /** Géneros de TVmaze que se pueden elegir. */
    val GENEROS = listOf("" to "Todos", "Drama" to "Drama", "Comedy" to "Comedia", "Horror" to "Terror", "Science-Fiction" to "Ciencia ficción",
        "Crime" to "Policial", "Thriller" to "Suspenso", "Action" to "Acción", "Fantasy" to "Fantasía", "Romance" to "Romance")
    private val OTROS = mapOf("Adventure" to "Aventura", "Anime" to "Animé", "Children" to "Infantil", "Espionage" to "Espionaje", "Family" to "Familiar",
        "Food" to "Cocina", "History" to "Historia", "Legal" to "Juicios", "Medical" to "Médica", "Music" to "Música", "Mystery" to "Misterio",
        "Nature" to "Naturaleza", "Sports" to "Deportes", "Supernatural" to "Sobrenatural", "Travel" to "Viajes", "War" to "Guerra", "Western" to "Western")
    val NOTAS = listOf(6.0, 7.0, 7.5, 8.0)
    val ANIOS = listOf(0, 2010, 2015, 2020)

    /** Dónde se ve cada una, según quién la hizo, y las apps de la tele que la tienen. */
    private val CANALES = listOf(
        Triple("Netflix", "Netflix", listOf("com.netflix.ninja", "com.netflix.mediaclient")),
        Triple("Prime", "Prime Video", listOf("com.amazon.firebat", "com.amazon.amazonvideo.livingroom", "com.amazon.avod")),
        Triple("HBO", "Max", listOf("com.wbd.stream", "com.hbo.hbonow")),
        Triple("Max", "Max", listOf("com.wbd.stream", "com.hbo.hbonow")),
        Triple("Disney", "Disney+", listOf("com.disney.disneyplus")),
        Triple("Apple", "Apple TV", listOf("com.apple.atve.amazon.appletv", "com.apple.atve.androidtv.appletv")),
        Triple("Paramount", "Paramount+", listOf("com.cbs.ott", "com.cbs.ca")),
    )
    val YOUTUBE = listOf("com.amazon.firetv.youtube", "com.google.android.youtube.tv", "org.smarttube.stable", "org.smarttube.beta", "com.teamsmart.videomanager.tv", "com.liskovsoft.smarttubetv.beta")

    fun activa(c: Context) = Apps.prefs(c).getBoolean("reco_activa", true)
    fun genero(c: Context) = Apps.prefs(c).getString("reco_genero", "") ?: ""
    fun nota(c: Context) = Apps.prefs(c).getFloat("reco_nota", 7f).toDouble()
    fun desde(c: Context) = Apps.prefs(c).getInt("reco_desde", 0)
    fun nombreGenero(c: Context) = GENEROS.firstOrNull { it.first == genero(c) }?.second ?: "Todos"

    /** La plataforma de la serie (nombre y su app si está instalada); null si es de un canal de televisión. */
    fun plataforma(s: Serie): Pair<String, App?>? {
        val c = CANALES.firstOrNull { s.canal.contains(it.first, ignoreCase = true) } ?: return null
        return c.second to c.third.firstNotNullOfOrNull { Apps.buscar(it) }
    }

    /** Cambia un ajuste y olvida la de hoy, para buscar otra con los límites nuevos. */
    fun cambiar(c: Context, cambio: (SharedPreferences.Editor) -> Unit) {
        val e = Apps.prefs(c).edit()
        cambio(e)
        e.remove("reco_dia").remove("reco_json").putString("reco_estado", "").apply()
        cargada = null
    }

    fun saltar(c: Context) = cambiar(c) { it.putInt("reco_salto", Apps.prefs(c).getInt("reco_salto", 0) + 1) }

    private fun hoy() = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
    private var cargada: Pair<String, Serie>? = null

    /** La de hoy si ya está guardada; null si todavía no se buscó. */
    fun guardada(c: Context): Serie? {
        val p = Apps.prefs(c)
        val dia = p.getString("reco_dia", null)
        if (dia != hoy()) return null
        val texto = p.getString("reco_json", null) ?: return null
        cargada?.let { if (it.first == dia + texto) return it.second }
        return try {
            val j = JSONObject(texto)
            // Las de antes de la 2.0 guardaban los géneros en un solo texto y la reseña en inglés: se buscan de nuevo.
            val g = j.getJSONArray("g")
            Serie(j.getString("t"), j.getString("a"), j.getDouble("n"), (0 until g.length()).map { g.getString(it) }, j.getString("r"), j.getString("c"), j.getBoolean("w"))
                .also { cargada = dia + texto to it }
        } catch (e: Exception) {
            null
        }
    }

    /** Qué pasó con la última búsqueda, para mostrar en Ajustes. */
    fun estado(c: Context) = when {
        buscando -> "Buscando…"
        else -> guardada(c)?.titulo ?: (Apps.prefs(c).getString("reco_estado", "") ?: "")
    }

    fun archivo(c: Context) = File(c.cacheDir, "para_hoy.jpg")

    @Volatile var buscando = false
        private set

    /** Busca la de hoy en otro hilo y avisa en el principal cuando termina, la haya encontrado o no. */
    fun buscar(c: Context, listo: () -> Unit) {
        if (buscando || !activa(c) || guardada(c) != null) return
        buscando = true
        val app = c.applicationContext
        Thread({
            val p = Apps.prefs(app)
            try {
                val s = elegir(app)
                if (s == null) p.edit().putString("reco_estado", "Ninguna encaja").apply()
                else {
                    val apaisada = bajarImagen(app, s)
                    val g = s.optJSONArray("genres") ?: JSONArray()
                    val j = JSONObject()
                        .put("t", s.getString("name"))
                        .put("a", s.optString("premiered").take(4))
                        .put("n", s.optJSONObject("rating")?.optDouble("average", 0.0) ?: 0.0)
                        .put("g", JSONArray((0 until g.length()).mapNotNull { i -> val n = g.getString(i); GENEROS.firstOrNull { it.first == n }?.second ?: OTROS[n] }))
                        .put("r", resena(s))
                        .put("c", s.optJSONObject("webChannel")?.optString("name") ?: s.optJSONObject("network")?.optString("name") ?: "")
                        .put("w", apaisada)
                    p.edit().putString("reco_dia", hoy()).putString("reco_json", j.toString()).putString("reco_estado", "").apply()
                }
            } catch (e: Exception) {
                p.edit().putString("reco_estado", "Sin internet").apply()
            }
            buscando = false
            Handler(Looper.getMainLooper()).post(listo)
        }, "para-hoy").start()
    }

    /**
     * Prueba algunas páginas de TVmaze (250 series cada una) hasta que en una haya alguna conocida que encaje. Las
     * primeras páginas son las series más famosas; las nuevas están de la 140 en adelante.
     */
    private fun elegir(c: Context): JSONObject? {
        val azar = java.util.Random(hoy().toLong() * 31 + Apps.prefs(c).getInt("reco_salto", 0) * 7919L)
        val tramos = if (desde(c) >= 2020) listOf(150..340) else listOf(0..14, 140..340, 0..60)
        val arranque = azar.nextInt(tramos.size)
        var reserva: JSONObject? = null
        for (intento in 0 until 7) {
            val t = tramos[(arranque + intento) % tramos.size]
            val lista = try { JSONArray(leer("https://api.tvmaze.com/shows?page=${t.first + azar.nextInt(t.last - t.first + 1)}")) } catch (e: java.io.FileNotFoundException) { continue }
            val van = (0 until lista.length()).map { lista.getJSONObject(it) }.filter { encaja(c, it) }
            val conocidas = van.filter { it.optInt("weight") >= 96 }
            if (conocidas.isNotEmpty()) return conocidas[azar.nextInt(conocidas.size)]
            if (reserva == null) reserva = van.maxByOrNull { it.optInt("weight") }
        }
        return reserva
    }

    private fun encaja(c: Context, s: JSONObject): Boolean {
        val nota = s.optJSONObject("rating")?.optDouble("average") ?: return false
        if (nota.isNaN() || nota < nota(c)) return false
        // Ni noticieros, ni programas de charlas, ni concursos.
        if (s.optString("type") !in setOf("Scripted", "Animation", "Documentary")) return false
        val anio = s.optString("premiered").take(4).toIntOrNull() ?: return false
        if (anio < desde(c)) return false
        val g = s.optJSONArray("genres")
        val generos = if (g == null) emptyList() else (0 until g.length()).map { g.getString(it) }
        if (genero(c).isNotEmpty() && genero(c) !in generos) return false
        return "Adult" !in generos && s.optJSONObject("image") != null
    }

    /** Baja la imagen apaisada de la serie, o el afiche si no hay. Devuelve true si es apaisada. */
    private fun bajarImagen(c: Context, s: JSONObject): Boolean {
        try {
            val l = JSONArray(leer("https://api.tvmaze.com/shows/${s.getInt("id")}/images"))
            val fondos = (0 until l.length()).map { l.getJSONObject(it) }.filter { it.optString("type") == "background" }
            val elegido = fondos.firstOrNull { it.optBoolean("main") } ?: fondos.firstOrNull()
            val r = elegido?.getJSONObject("resolutions")?.getJSONObject("original")
            if (r != null && guardarImagen(c, r.getString("url"), 1100)) return true
        } catch (e: Exception) {
        }
        val afiche = s.optJSONObject("image") ?: return false
        guardarImagen(c, afiche.optString("original").ifBlank { afiche.optString("medium") }, 420)
        return false
    }

    /** La achica antes de guardarla: el original pesa varias veces más de lo que la tarjeta necesita. */
    private fun guardarImagen(c: Context, direccion: String, ancho: Int): Boolean {
        val datos = abrir(direccion).let { x -> try { x.inputStream.use { it.readBytes() } } finally { x.disconnect() } }
        val medida = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(datos, 0, datos.size, medida)
        if (medida.outWidth <= 0) return false
        val o = BitmapFactory.Options().apply { inSampleSize = max(1, Integer.highestOneBit(medida.outWidth / ancho)) }
        val b = BitmapFactory.decodeByteArray(datos, 0, datos.size, o) ?: return false
        val chica = if (b.width > ancho) Bitmap.createScaledBitmap(b, ancho, b.height * ancho / b.width, true) else b
        archivo(c).outputStream().use { chica.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        return true
    }

    /**
     * La reseña en castellano: con el número de IMDb se encuentra la serie en Wikidata, y de ahí su artículo en la
     * Wikipedia en español. Si algo de eso no está, la tarjeta va sin reseña: mejor eso que un texto en inglés.
     */
    private fun resena(s: JSONObject): String = try {
        val imdb = s.optJSONObject("externals")?.optString("imdb").orEmpty()
        if (!imdb.startsWith("tt")) "" else {
            val busca = JSONObject(leer("https://www.wikidata.org/w/api.php?action=query&list=search&format=json&srsearch=haswbstatement:P345=$imdb"))
            val q = busca.getJSONObject("query").getJSONArray("search").getJSONObject(0).getString("title")
            val ficha = JSONObject(leer("https://www.wikidata.org/w/api.php?action=wbgetentities&format=json&props=sitelinks&sitefilter=eswiki&ids=$q"))
            val articulo = ficha.getJSONObject("entities").getJSONObject(q).getJSONObject("sitelinks").getJSONObject("eswiki").getString("title")
            val r = JSONObject(leer("https://es.wikipedia.org/api/rest_v1/page/summary/${URLEncoder.encode(articulo.replace(' ', '_'), "UTF-8")}"))
            trama(r.optString("extract"))
        }
    } catch (e: Exception) {
        ""
    }

    /**
     * De qué trata. Los artículos arrancan con «es una serie estadounidense creada por…», que no le dice nada a quien
     * elige qué ver: se buscan las oraciones que cuentan la historia.
     */
    internal fun trama(extracto: String): String {
        val oraciones = limpiar(extracto).split(Regex("(?<=[.!?»])\\s+(?=[A-ZÁÉÍÓÚÑ¿¡«])"))
        val cuentan = oraciones.filter { CUENTA.containsMatchIn(it) && !DATOS.containsMatchIn(it) }
        val otras = oraciones.drop(1).filter { !DATOS.containsMatchIn(it) && it.length > 40 }
        return (cuentan.ifEmpty { otras }).joinToString(" ").ifBlank { oraciones.first() }
    }

    private val CUENTA = Regex("sigue|trata|narra|cuenta|relata|historia|gira en torno|ambientad|muestra|se centra|explora|vida de|protagonista|deber[áa]n?|descubre|intenta|lucha", RegexOption.IGNORE_CASE)
    private val DATOS = Regex("estren|temporada|episodio|cread[ao] por|producid|producción|emitid|emitió|transmit|premio|distribuid|renovad|cancelad|nominac|guion|dirigid|crítica|basad[ao] en|desarrollad", RegexOption.IGNORE_CASE)

    /** Saca los paréntesis (títulos originales, fonética) y las notas al pie. */
    internal fun limpiar(t: String) = t.replace(Regex("\\s*\\([^()]*\\)"), "").replace(Regex("\\[\\d+]"), "").replace("\u200B", "").replace(Regex("\\s+"), " ").trim()

    private fun abrir(direccion: String) = (URL(direccion).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8000
        readTimeout = 12000
        // Wikipedia pide que cada programa diga cómo se llama.
        setRequestProperty("User-Agent", "Ziota/2.0 (Android TV)")
    }

    private fun leer(direccion: String): String = abrir(direccion).let { c -> try { c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() } }
}

/** «Para hoy» en el Inicio: la serie del día, con su imagen de lado a lado. */
class ParaHoy(private val casa: MainActivity, val serie: Recomendacion.Serie) : Pieza(casa) {
    override val clave = "reco|${serie.titulo}"
    override val radio = dp(18f)

    private var foto: Bitmap? = null
    private val asoma = Vaiven(0f, 0.5f, 1f) { invalidate() }
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pintura = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val velo = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val letra = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.TITULO); color = Tono.TEXTO }
    private val datos = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.MEDIO); textSize = dp(14.5f); color = Tono.SUAVE }
    private val leer = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.TEXTO); textSize = dp(14f); color = 0xB3FFFFFF.toInt() }
    private val marco = RectF()
    private var titulo: StaticLayout? = null
    private var resena: StaticLayout? = null

    val plataforma = Recomendacion.plataforma(serie)
    private val pie = when {
        plataforma?.second != null -> "Está en ${plataforma.second!!.nombre}. OK la abre."
        plataforma != null -> "Está en ${plataforma.first}"
        else -> "OK busca el tráiler en YouTube"
    }

    init {
        contentDescription = listOf("Para hoy: ${serie.titulo}", serie.datos, serie.resena, pie).filter { it.isNotBlank() }.joinToString(". ")
        val archivo = Recomendacion.archivo(casa)
        Thread({
            val b = try { Escena.enPlaca(BitmapFactory.decodeFile(archivo.path)) } catch (e: Throwable) { null }
            post { foto = b; preparar(); asoma.ir(1f) }
        }, "para-hoy-foto").start()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = preparar()

    private fun preparar() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f) return
        val b = foto
        if (b != null && serie.apaisada) {
            // La imagen ocupa la derecha y se corta un poco arriba y abajo; las caras suelen estar en el tercio de arriba.
            val an = w * 0.66f
            val e = max(an / b.width, h / b.height)
            pintura.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setScale(e, e); postTranslate(w - an + (an - b.width * e) / 2, (h - b.height * e) * 0.22f) })
            }
            marco.set(w - an, 0f, w, h)
        }
        val ancho = (w * if (serie.apaisada) 0.5f else 0.66f).toInt()
        letra.textSize = dp(27f)
        titulo = parejo(TextUtils.ellipsize(serie.titulo, letra, ancho * 1.85f, TextUtils.TruncateAt.END), letra, ancho, Layout.Alignment.ALIGN_NORMAL, 1.02f, 0f, false)
        val renglones = if (titulo!!.lineCount > 1) 2 else 3
        resena = if (serie.resena.isBlank()) null else cortar(serie.resena, leer, (w * 0.47f).toInt(), renglones)
        invalidate()
    }

    /** Si va en dos renglones, los reparte parejos: mejor que dejar una palabra sola abajo. */
    private fun parejo(t: CharSequence, p: TextPaint, ancho: Int, a: Layout.Alignment, sep: Float, mas: Float, borde: Boolean): StaticLayout {
        val entero = StaticLayout(t, p, ancho, a, sep, mas, borde)
        if (entero.lineCount != 2) return entero
        var poco = ancho / 3
        var justo = ancho
        while (justo - poco > 6) {
            val medio = (poco + justo) / 2
            if (StaticLayout(t, p, medio, a, sep, mas, borde).lineCount <= 2) justo = medio else poco = medio
        }
        return StaticLayout(t, p, justo, a, sep, mas, borde)
    }

    /** Hasta [renglones] renglones. Si no entra, corta donde termina una frase; si no hay, con puntos suspensivos. */
    private fun cortar(t: String, p: TextPaint, ancho: Int, renglones: Int): StaticLayout {
        val entero = parrafo(t, p, ancho)
        if (entero.lineCount <= renglones) return entero
        val entra = t.substring(0, entero.getLineEnd(renglones - 1)).trimEnd()
        val punto = if (entra.endsWith('.')) entra.length - 1 else entra.lastIndexOf(". ")
        if (punto > entra.length * 0.45f) return parrafo(entra.substring(0, punto + 1), p, ancho)
        val hasta = entero.getLineStart(renglones - 1)
        // Sin partir la última palabra.
        val ultimo = TextUtils.ellipsize(t.substring(hasta), p, ancho.toFloat(), TextUtils.TruncateAt.END).toString().removeSuffix("…").substringBeforeLast(' ').trimEnd(',', '.', ';', ':', ' ') + "…"
        return StaticLayout(t.substring(0, hasta) + ultimo, p, ancho, Layout.Alignment.ALIGN_NORMAL, 1.2f, 0f, false)
    }

    /** Con los renglones repartidos parejos, para que no quede una palabra sola al final. */
    private fun parrafo(t: String, p: TextPaint, ancho: Int): StaticLayout =
        if (Build.VERSION.SDK_INT >= 23) StaticLayout.Builder.obtain(t, 0, t.length, p, ancho).setLineSpacing(0f, 1.2f).setIncludePad(false)
            .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED).build()
        else StaticLayout(t, p, ancho, Layout.Alignment.ALIGN_NORMAL, 1.2f, 0f, false)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = radio
        val lisa = Fondo.actual.ficha
        val solida = mezclar(0xFF000000.toInt(), lisa or 0xFF000000.toInt(), 0.86f)
        pincel.color = mezclar(lisa, solida, asoma.valor.coerceIn(0f, 1f))
        c.drawRoundRect(0f, 0f, w, h, r, r, pincel)
        val b = foto
        if (b != null) {
            val fuerza = asoma.valor.coerceIn(0f, 1f)
            if (serie.apaisada) {
                pintura.alpha = (mezclar(0.78f, 1f, prendida) * fuerza * 255).toInt()
                c.save()
                c.clipRect(marco)
                c.drawRoundRect(0f, 0f, w, h, r, r, pintura)
                velo.shader = velo.shader ?: LinearGradient(marco.left, 0f, marco.left + marco.width() * 0.62f, 0f, intArrayOf(solida, conAlfa(solida, 0.72f), conAlfa(solida, 0f)), floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP)
                c.drawRect(marco.left, 0f, marco.right, h, velo)
                c.restore()
            } else {
                // Solo hay afiche: entero, parado a la derecha.
                val al = h - dp(28f)
                val an = al * b.width / b.height
                val x = w - dp(14f) - an
                pintura.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(an / b.width, al / b.height); postTranslate(x, dp(14f)) }) }
                pintura.alpha = (mezclar(0.85f, 1f, prendida) * fuerza * 255).toInt()
                c.drawRoundRect(x, dp(14f), x + an, dp(14f) + al, dp(10f), dp(10f), pintura)
            }
        }
        val t = titulo ?: return
        val s = resena
        val alto = t.height + dp(8f) + datos.textSize + (if (s != null) dp(12f) + s.height else 0f) + dp(18f) + datos.textSize
        val x = dp(28f)
        var y = (h - alto) / 2
        c.save()
        c.translate(x, y)
        t.draw(c)
        c.restore()
        y += t.height + dp(8f) + datos.textSize * 0.9f
        datos.color = Tono.SUAVE
        c.drawText(serie.datos, x, y, datos)
        y += datos.textSize * 0.1f
        if (s != null) {
            c.save()
            c.translate(x, y + dp(12f))
            s.draw(c)
            c.restore()
            y += dp(12f) + s.height
        }
        // Qué hace OK: se lee cuando está elegida.
        datos.color = conAlfa(Tono.TEXTO, mezclar(0.55f, 1f, prendida))
        c.drawText(pie, x, y + dp(18f) + datos.textSize * 0.9f, datos)
    }
}
