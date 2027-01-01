package com.pachi.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max

/**
 * La letra de lo que suena, con el momento en que se canta cada renglón. Sale de LRCLIB (lrclib.net): gratis, abierta y
 * sin cuenta. Solo se le manda el nombre del tema, el artista, el disco y cuánto dura. Lo encontrado queda guardado en la tele.
 */
object Karaoke {
    class Renglon(val desde: Long, val texto: String)

    /** Desde acá; las pruebas la cambian. */
    internal var sitio = "https://lrclib.net/api/"
    private const val GUARDADAS = 150
    private val hilo = Executors.newSingleThreadExecutor()
    private val principal = android.os.Handler(android.os.Looper.getMainLooper())

    /** Las letras que hay para un tema, de la que más coincide con las demás a la que menos, y lo que se le ajustó a mano. */
    class Letra(internal val archivo: File, val versiones: List<List<Renglon>>, cual: Int, corrida: Long) {
        var cual = cual.coerceIn(0, max(0, versiones.lastIndex))
            private set
        /** Cuánto se adelanta, en milisegundos (negativo: se atrasa). */
        var corrida = corrida
            private set
        val renglones get() = versiones.getOrElse(cual) { emptyList() }

        fun correr(ms: Long) { corrida = if (ms == 0L) 0 else (corrida + ms).coerceIn(-15_000, 15_000); guardar() }
        fun otra() { cual = (cual + 1) % versiones.size; corrida = 0; guardar() }

        internal fun guardar() {
            val o = JSONObject().put("cual", cual).put("corrida", corrida).put("versiones", JSONArray(versiones.map { v -> JSONArray(v.map { JSONArray(listOf(it.desde, it.texto)) }) }))
            hilo.execute { try { archivo.writeText(o.toString()) } catch (e: IOException) { /* Sin lugar en la tele. */ } }
        }
    }

    /** [listo] recibe la letra (sin versiones: no tiene una con tiempos), o null si no se pudo preguntar. Llega en el hilo de la pantalla. */
    fun buscar(c: Context, titulo: String, artista: String, disco: String, dura: Long, listo: (Letra?) -> Unit) {
        val app = c.applicationContext
        hilo.execute {
            val l = try { traer(app, titulo, artista, disco, dura) } catch (e: Exception) { null }
            principal.post { listo(l) }
        }
    }

    private fun traer(c: Context, titulo: String, artista: String, disco: String, dura: Long): Letra {
        File(c.cacheDir, "letras").deleteRecursively() // Las de la 2.0.17 y 2.0.18: una sola por tema.
        val carpeta = File(c.cacheDir, "letras2").apply { mkdirs() }
        val clave = MessageDigest.getInstance("SHA-1").digest("$titulo|$artista|${dura / 1000}".toByteArray()).joinToString("") { "%02x".format(it) }
        val archivo = File(carpeta, clave)
        if (archivo.exists()) try {
            val o = JSONObject(archivo.readText())
            val v = o.getJSONArray("versiones")
            return Letra(archivo, (0 until v.length()).map { i -> v.getJSONArray(i).let { r -> (0 until r.length()).map { k -> r.getJSONArray(k).let { Renglon(it.getLong(0), it.getString(1)) } } } }, o.getInt("cual"), o.getLong("corrida"))
        } catch (e: org.json.JSONException) {
            archivo.delete() // Quedó a medio escribir.
        }
        val segundos = dura / 1000.0
        val nombre = limpio(titulo)
        val quien = artista.split(",", ";", " & ", " feat", " ft.").first().trim()
        val halladas = ArrayList<Hallada>()
        var hubo = false
        var falla: IOException? = null
        for (a in listOf(titulo to artista, nombre to quien).distinct()) {
            val p = "get?track_name=${a.first.url()}&artist_name=${a.second.url()}" + (if (disco.isBlank()) "" else "&album_name=${disco.url()}") + if (segundos in 1.0..3600.0) "&duration=${Math.round(segundos)}" else ""
            try { pedir(p)?.let { JSONObject(it) }?.hallada()?.let { halladas += it } ; hubo = true } catch (e: IOException) { falla = e }
            if (halladas.isNotEmpty()) break
        }
        // Las demás que hay del mismo tema, también las de otra duración: sirven para descubrir una mal rotulada.
        try {
            val l = JSONArray(pedir("search?track_name=${nombre.url()}&artist_name=${quien.url()}") ?: "[]")
            hubo = true
            (0 until l.length()).mapNotNullTo(halladas) { l.getJSONObject(it).hallada() }
        } catch (e: IOException) {
            falla = e
        }
        if (halladas.isEmpty() && (!hubo || falla != null)) throw falla ?: IOException("Sin respuesta")
        val letra = Letra(archivo, ordenar(halladas, segundos), 0, 0)
        if (letra.versiones.isNotEmpty()) {
            carpeta.listFiles()?.sortedByDescending { it.lastModified() }?.drop(GUARDADAS)?.forEach { it.delete() }
            if (falla == null) letra.guardar()
        }
        return letra
    }

    internal class Hallada(val id: Long, val dura: Double, val renglones: List<Renglon>)

    /**
     * Las letras las sube gente y algunas son de otra grabación (el video, por ejemplo), aunque digan durar lo mismo. De las
     * que dicen durar lo que dura el tema, va primero la que termina antes que el tema, no coincide con las de otra duración,
     * dice lo mismo que más de las otras y dura más parecido. Las repetidas se sacan.
     */
    internal fun ordenar(todas: List<Hallada>, segundos: Double): List<List<Renglon>> {
        val l = todas.distinctBy { it.id }
        fun cerca(h: Hallada) = segundos <= 0 || abs(h.dura - segundos) <= 2.5
        val (sirven, ajenas) = l.partition(::cerca)
        val orden = sirven.sortedWith(compareBy(
            { segundos > 0 && it.renglones.last().desde > (segundos + 1) * 1000 },
            { a -> ajenas.any { parecidas(a.renglones, it.renglones) } },
            { a -> -sirven.count { it !== a && parecidas(a.renglones, it.renglones) } },
            { abs(it.dura - segundos) },
        ))
        val salida = ArrayList<List<Renglon>>()
        for (h in orden) if (salida.none { parecidas(it, h.renglones) }) salida += h.renglones
        return salida.take(5)
    }

    /** Los mismos renglones, en general a menos de 0,35 segundos. */
    private fun parecidas(a: List<Renglon>, b: List<Renglon>): Boolean {
        fun llave(t: String) = t.lowercase().filter { it.isLetterOrDigit() }
        // Solo los que aparecen una vez: un estribillo repetido no dice cuál es cuál.
        fun sueltos(l: List<Renglon>) = l.groupBy { llave(it.texto) }.filter { it.key.isNotEmpty() && it.value.size == 1 }.mapValues { it.value[0].desde }
        val otra = sueltos(b)
        val d = sueltos(a).mapNotNull { (t, x) -> otra[t]?.let { abs(it - x) } }.sorted()
        return d.size >= 3 && d[d.size * 3 / 4] < 350
    }

    /** Cuánto tarda en cantarse cada letra en este tema, en milisegundos: sale de los renglones que van uno atrás del otro. */
    internal fun paso(l: List<Renglon>): Float {
        val r = l.zipWithNext().filter { (a, _) -> a.texto.length >= 8 }.map { (a, b) -> (b.desde - a.desde).toFloat() / a.texto.length }.filter { it > 15f }.sorted()
        return if (r.size < 4) 75f else (r[r.size / 4] * 1.05f).coerceIn(35f, 140f)
    }

    private fun JSONObject.hallada() = if (isNull("syncedLyrics")) null else
        leer(optString("syncedLyrics")).takeIf { it.isNotEmpty() }?.let { Hallada(optLong("id"), optDouble("duration", 0.0), it) }
    private fun String.url() = URLEncoder.encode(this, "UTF-8")

    /** El nombre pelado: sin «Remastered 2011», «En vivo», «(feat. …)». */
    internal fun limpio(t: String) = t.replace(Regex("""\s*[(\[][^)\]]*(feat|ft\.|with|con |remaster|version|versión|video|audio|lyric|letra)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s+-\s+.*(remaster|version|versión|edit|mono|stereo).*$""", RegexOption.IGNORE_CASE), "").trim().ifBlank { t }

    /** null si no existe; si no se pudo preguntar, IOException. */
    private fun pedir(que: String): String? {
        val c = URL(sitio + que).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 12_000
            c.setRequestProperty("User-Agent", "TvLauncher/2.0")
            if (c.responseCode == 404) return null
            if (c.responseCode != 200) throw IOException("Contestó ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }.decodeToString()
        } finally {
            c.disconnect()
        }
    }

    private val MARCA = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val PALABRA = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")

    /** «[01:02.50] texto»; un renglón puede tener varias marcas si se repite. */
    internal fun leer(s: String): List<Renglon> = s.lines().flatMap { r ->
        val texto = r.replace(MARCA, "").replace(PALABRA, "").trim()
        MARCA.findAll(r).map { m ->
            val (min, seg, resto) = m.destructured
            Renglon(min.toLong() * 60_000 + seg.toLong() * 1000 + resto.padEnd(3, '0').toLong(), texto)
        }.toList()
    }.sortedBy { it.desde }.let { l -> if (l.any { it.texto.isNotEmpty() }) l else emptyList() }
}
