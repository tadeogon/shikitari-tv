package com.shikitari.instalador.ui

import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.shikitari.instalador.ConexionTv
import com.shikitari.instalador.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

/** Cómo se ve una app de la tele: su logo suelto (o su símbolo, y entonces se escribe el nombre) y sus dos colores. */
class CaraTele(val dibujo: ImageBitmap?, val conNombre: Boolean, val luz: Color, val sombra: Color)

/**
 * Los dibujos de las apps, iguales a los que muestra Ziota en la tele.
 *
 * Los más conocidos vienen en la app. Los demás se los pide a Ziota («Puente»), una sola vez: quedan guardados en el
 * celular y solo se vuelven a pedir cuando una app se actualiza. Sin Ziota, las desconocidas llevan su inicial.
 */
class CarasTele(private val app: EstadoApp) {

    class DeZiota(val nombres: Map<String, String>, val versiones: Map<String, Long>, val favoritas: List<String>)

    /** [conNombre] para las que tienen un dibujo que no dice cómo se llaman (igual que en la tele). */
    private class Marca(@DrawableRes val logo: Int, val luz: Long, val sombra: Long, val conNombre: Boolean = false)

    private val listas = mutableStateMapOf<String, CaraTele>()
    private val pedidas = HashSet<String>()
    private val hilo = Executors.newSingleThreadExecutor()
    private val carpeta = File(app.contexto.filesDir, "caras")

    /** La cara de la app, o null si todavía no está (o no hay). */
    fun de(pkg: String): CaraTele? {
        listas[pkg]?.let { return it }
        if (pedidas.add(pkg)) hilo.execute {
            val cara = incluida(pkg) ?: guardada(pkg) ?: return@execute
            app.enUi { listas[pkg] = cara }
        }
        return null
    }

    fun cerrar() { hilo.shutdownNow() }

    private fun incluida(pkg: String): CaraTele? {
        val m = MARCAS[pkg] ?: return null
        val o = BitmapFactory.Options().apply { inScaled = false }
        return CaraTele(BitmapFactory.decodeResource(app.contexto.resources, m.logo, o)?.asImageBitmap(), m.conNombre, Color(m.luz), Color(m.sombra))
    }

    /** El nombre del archivo lleva todo: app, versión, si va con nombre (s) o es el logo (l) y sus dos colores. */
    private fun guardada(pkg: String): CaraTele? {
        val f = carpeta.listFiles()?.find { it.name.startsWith("$pkg@") } ?: return null
        return try {
            val datos = f.name.removeSuffix(".png").substringAfterLast('@').split('_')
            CaraTele(BitmapFactory.decodeFile(f.path)?.asImageBitmap(), datos[0] == "s", Color(datos[1].toLong(16)), Color(datos[2].toLong(16)))
        } catch (e: Exception) {
            f.delete()
            null
        }
    }

    // ---------- Pedírselos a Ziota ----------

    /** Le pregunta a Ziota qué apps muestra y cómo se llaman. null si la tele tiene una Ziota vieja. */
    fun preguntar(): DeZiota? = try {
        val o = JSONObject(String(app.tv.leerBinario("content read --uri $PUENTE/apps 2>/dev/null", segundos = 8)))
        val lista = o.getJSONArray("apps")
        val nombres = LinkedHashMap<String, String>()
        val versiones = HashMap<String, Long>()
        for (i in 0 until lista.length()) {
            val a = lista.getJSONObject(i)
            nombres[a.getString("p")] = a.getString("n")
            versiones[a.getString("p")] = a.optLong("v")
        }
        DeZiota(nombres, versiones, o.optJSONArray("favoritas").aLista())
    } catch (e: Exception) {
        null
    }

    private fun JSONArray?.aLista(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }

    /** Trae los dibujos que faltan, todos juntos. */
    fun traer(z: DeZiota) {
        carpeta.mkdirs()
        val tengo = carpeta.list().orEmpty().map { it.substringBeforeLast('@') }.toSet()
        val faltan = z.versiones.filter { (p, v) -> p !in MARCAS && "$p@$v" !in tengo }.keys
        // De a tandas: la tele los tiene que dibujar la primera vez.
        faltan.chunked(12).forEach { tanda ->
            try {
                val datos = app.tv.leerBinario("content read --uri '$PUENTE/caras?p=${tanda.joinToString(",")}' 2>/dev/null", segundos = 25)
                val llegaron = ArrayList<String>()
                ZipInputStream(datos.inputStream()).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        val nombre = File(e.name).name // nunca fuera de la carpeta
                        val pkg = nombre.substringBefore('@')
                        if (pkg !in tanda) continue
                        carpeta.listFiles()?.filter { it.name.startsWith("$pkg@") }?.forEach { it.delete() }
                        File(carpeta, nombre).outputStream().use { zip.copyTo(it) }
                        llegaron += pkg
                    }
                }
                val caras = llegaron.mapNotNull { p -> guardada(p)?.let { p to it } }
                app.enUi { caras.forEach { (p, c) -> listas[p] = c } }
            } catch (e: Exception) {
                return // la próxima vez se piden los que falten
            }
        }
    }

    companion object {
        private const val PUENTE = "content://com.pachi.tv.puente"

        private val YOUTUBE = Marca(R.drawable.l_youtube, 0xFF5C1417, 0xFF17090A)
        private val PRIME = Marca(R.drawable.l_prime, 0xFF1490F5, 0xFF07429B)
        private val MAX = Marca(R.drawable.l_hbomax, 0xFF35327E, 0xFF0B0A26)
        private val PARAMOUNT = Marca(R.drawable.l_paramount, 0xFF0B6BFF, 0xFF0232A0)
        private val TWITCH = Marca(R.drawable.l_twitch, 0xFF3E1684, 0xFF140530)

        private val MARCAS = mapOf(
            "com.google.android.youtube.tv" to YOUTUBE, "com.amazon.firetv.youtube" to YOUTUBE,
            "com.netflix.ninja" to Marca(R.drawable.l_netflix, 0xFF3A070B, 0xFF0D0203),
            "com.wbd.stream" to MAX, "com.hbo.hbonow" to MAX,
            "com.amazon.amazonvideo.livingroom" to PRIME, "com.amazon.avod" to PRIME, "com.amazon.firebat" to PRIME,
            "com.apple.atve.androidtv.appletv" to Marca(R.drawable.l_appletv, 0xFF55565C, 0xFF17171A),
            "com.cbs.ca" to PARAMOUNT, "com.cbs.ott" to PARAMOUNT,
            "tv.twitch.android.app" to TWITCH, "tv.twitch.android.viewer" to TWITCH,
            "com.kick.mobile" to Marca(R.drawable.l_kick, 0xFF1E5A12, 0xFF071A05),
            "com.spotify.tv.android" to Marca(R.drawable.l_spotify, 0xFF11602F, 0xFF041A0C),
            "org.videolan.vlc" to Marca(R.drawable.l_vlc, 0xFF54270A, 0xFF140A02, conNombre = true),
            "com.android.vending" to Marca(R.drawable.l_play, 0xFF2D4650, 0xFF0C1418),
            "com.google.android.youtube.tvmusic" to Marca(R.drawable.l_ytmusic, 0xFF480A0D, 0xFF120304, conNombre = true),
        )
    }
}
