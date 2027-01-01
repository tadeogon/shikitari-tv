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

    /** [listo] recibe los renglones (vacío: no tiene letra con tiempos), o null si no se pudo preguntar. Llega en el hilo de la pantalla. */
    fun buscar(c: Context, titulo: String, artista: String, disco: String, dura: Long, listo: (List<Renglon>?) -> Unit) {
        val app = c.applicationContext
        hilo.execute {
            val l = try { traer(app, titulo, artista, disco, dura) } catch (e: Exception) { null }
            principal.post { listo(l) }
        }
    }

    private fun traer(c: Context, titulo: String, artista: String, disco: String, dura: Long): List<Renglon> {
        val carpeta = File(c.cacheDir, "letras").apply { mkdirs() }
        val clave = MessageDigest.getInstance("SHA-1").digest("$titulo|$artista|${dura / 1000}".toByteArray()).joinToString("") { "%02x".format(it) }
        val archivo = File(carpeta, clave)
        if (archivo.exists()) return leer(archivo.readText())
        val segundos = Math.round(dura / 1000.0)
        val nombre = limpio(titulo)
        val quien = artista.split(",", ";", " & ", " feat", " ft.").first().trim()
        var letra: String? = null
        for (a in listOf(titulo to artista, nombre to quien).distinct()) {
            val p = "get?track_name=${a.first.url()}&artist_name=${a.second.url()}" + (if (disco.isBlank()) "" else "&album_name=${disco.url()}") + if (segundos in 1..3600) "&duration=$segundos" else ""
            letra = pedir(p)?.let { JSONObject(it) }?.tiempos()
            if (letra != null) break
        }
        if (letra == null) {
            // La misma canción en otro disco: vale si dura casi lo mismo, porque si no los tiempos no coinciden.
            val l = JSONArray(pedir("search?track_name=${nombre.url()}&artist_name=${quien.url()}") ?: "[]")
            letra = (0 until l.length()).map { l.getJSONObject(it) }.filter { it.tiempos() != null && (segundos <= 0 || abs(it.optDouble("duration", 0.0) - segundos) <= 3) }
                .minByOrNull { abs(it.optDouble("duration", 0.0) - segundos) }?.tiempos()
        }
        if (letra == null) return emptyList()
        try {
            archivo.writeText(letra)
            carpeta.listFiles()?.sortedByDescending { it.lastModified() }?.drop(GUARDADAS)?.forEach { it.delete() }
        } catch (e: IOException) {
            // Sin lugar en la tele: la próxima vez se pide de nuevo.
        }
        return leer(letra)
    }

    private fun JSONObject.tiempos() = if (isNull("syncedLyrics")) null else optString("syncedLyrics").takeIf { leer(it).isNotEmpty() }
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
