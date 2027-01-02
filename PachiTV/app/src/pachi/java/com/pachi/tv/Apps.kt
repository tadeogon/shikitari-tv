package com.pachi.tv

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.text.Collator
import java.util.Locale

enum class Categoria(val titulo: String, val icono: Int) {
    STREAMING("Streaming", R.drawable.i_streaming),
    PELIS("Pelis y series", R.drawable.i_pelis),
    MUSICA("Música", R.drawable.i_musica),
    JUEGOS("Juegos", R.drawable.i_juegos),
    HERRAMIENTAS("Herramientas y más", R.drawable.i_herramientas),
}

class App(
    val pkg: String,
    val nombre: String,
    val sistema: Boolean,
    /** Categoría que declara la app (ApplicationInfo.category), o -1. */
    val tipo: Int,
    /** Cambia cuando la app se actualiza: así se sabe si su dibujo guardado sigue sirviendo. */
    val version: Long,
    val actividad: String,
)

/**
 * Las apps de la tele y cómo las tiene ordenadas la persona: favoritas, recientes, categorías y ocultas.
 *
 * La lista se guarda: al abrir, Ziota muestra enseguida la de la última vez y la revisa por detrás. Preguntarle todo
 * a Android en cada arranque era lo que más tardaba en el Fire Stick.
 */
object Apps {
    const val FAVORITAS = "favoritas"
    const val RECIENTES = "recientes"
    private const val OCULTAS = "ocultas"
    private const val GUARDADAS = "apps_guardadas"

    var lista: List<App> = emptyList()
        private set

    /** false = hay que volver a leerla (se instaló, actualizó o borró algo). */
    @Volatile var alDia = false
    private var leyendo = false

    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    private val iniciales = listOf(
        "com.google.android.youtube.tv", "com.amazon.firetv.youtube", "com.netflix.ninja", "com.wbd.stream", "com.hbo.hbonow",
        "com.disney.disneyplus", "com.amazon.amazonvideo.livingroom", "com.amazon.firebat", "com.apple.atve.androidtv.appletv",
        "com.spotify.tv.android",
    )

    private val conocidas = mapOf(
        "com.wbd.stream" to Categoria.STREAMING, "com.hbo.hbonow" to Categoria.STREAMING, "com.amazon.avod" to Categoria.STREAMING,
        "com.amazon.firebat" to Categoria.STREAMING, "com.amazon.amazonvideo.livingroom" to Categoria.STREAMING,
        "com.apple.atve.androidtv.appletv" to Categoria.STREAMING, "com.cbs.ca" to Categoria.STREAMING, "com.cbs.ott" to Categoria.STREAMING,
        "com.netflix.ninja" to Categoria.STREAMING, "com.disney.disneyplus" to Categoria.STREAMING, "com.crunchyroll.crunchyroid" to Categoria.STREAMING,
        "ar.com.flow.androidtv" to Categoria.STREAMING, "com.amco.clarovideo_atv" to Categoria.STREAMING, "tv.pluto.android" to Categoria.STREAMING,
        "com.google.android.youtube.tv" to Categoria.STREAMING, "com.amazon.firetv.youtube" to Categoria.STREAMING,
        "org.smarttube.stable" to Categoria.STREAMING, "com.teamsmart.videomanager.tv" to Categoria.STREAMING,
        "com.liskovsoft.smarttubetv.beta" to Categoria.STREAMING, "tv.twitch.android.app" to Categoria.STREAMING,
        "tv.twitch.android.viewer" to Categoria.STREAMING, "com.kick.mobile" to Categoria.STREAMING, "com.github.andreyasadchy.xtra" to Categoria.STREAMING,
        "tv.mxlmovies.app" to Categoria.PELIS, "com.mxlmovies.app" to Categoria.PELIS, "com.fylmo.tv" to Categoria.PELIS,
        "com.stremio.one" to Categoria.PELIS, "org.xbmc.kodi" to Categoria.PELIS, "com.plexapp.android" to Categoria.PELIS,
        "org.videolan.vlc" to Categoria.PELIS, "org.clipbox.player" to Categoria.PELIS,
        "com.google.android.youtube.tvmusic" to Categoria.MUSICA, "com.spotify.tv.android" to Categoria.MUSICA,
        Alunara.PAQUETE to Categoria.MUSICA,
        "com.limelight" to Categoria.JUEGOS, "com.valvesoftware.steamlink" to Categoria.JUEGOS, "com.nvidia.geforcenow" to Categoria.JUEGOS,
    )

    private val nombresCortos = mapOf(
        "com.android.tv.settings" to "Ajustes", "com.amazon.tv.settings.v2" to "Ajustes", "ar.wolpuente" to "Navegador",
        "com.yablio.sendfilestotv" to "Send Files", "tv.mxlmovies.app" to "MXL Movies", "com.google.android.youtube.tvmusic" to "YouTube Music",
        "com.estrongs.android.pop" to "ES Explorador",
    )

    // ---------- Leer la lista ----------

    /** Lo de la última vez, para mostrar algo en el primer cuadro. */
    fun recordar(c: Context) {
        if (lista.isNotEmpty()) return
        val texto = prefs(c).getString(GUARDADAS, null) ?: return
        lista = try {
            val a = JSONArray(texto)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                App(o.getString("p"), o.getString("n"), o.optBoolean("s"), o.optInt("t", -1), o.optLong("v"), o.optString("a"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Relee las apps en otro hilo si hace falta. [listo] recibe true si algo cambió. */
    fun revisar(c: Context, listo: (Boolean) -> Unit) {
        if (alDia && lista.isNotEmpty() || leyendo) return
        leyendo = true
        val app = c.applicationContext
        Thread({
            val nuevas = try { leer(app) } catch (e: Exception) { null }
            Handler(Looper.getMainLooper()).post {
                leyendo = false
                if (nuevas != null) {
                    val cambio = huella(nuevas) != huella(lista)
                    lista = nuevas
                    alDia = true
                    if (cambio) guardar(app)
                    primeraVez(app)
                    listo(cambio)
                }
            }
        }, "apps").start()
    }

    /** La lista para [Puente], aunque Ziota no esté abierta. Nunca en el hilo de la pantalla. */
    fun paraElCelular(c: Context): List<App> = lista.ifEmpty { leer(c.applicationContext) }

    private fun huella(l: List<App>) = l.joinToString("|") { "${it.pkg}@${it.version}@${it.nombre}" }

    private fun leer(c: Context): List<App> {
        val pm = c.packageManager
        val salida = LinkedHashMap<String, App>()
        // Primero las hechas para tele; después las comunes que falten.
        for (categoria in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            for (ri in pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(categoria), 0)) {
                val ai = ri.activityInfo
                if (ai.packageName == c.packageName || ai.packageName in salida) continue
                @Suppress("DEPRECATION")
                val juego = ai.applicationInfo.flags and ApplicationInfo.FLAG_IS_GAME != 0
                val version = try { pm.getPackageInfo(ai.packageName, 0).lastUpdateTime } catch (e: Exception) { 0L }
                salida[ai.packageName] = App(
                    ai.packageName,
                    nombresCortos[ai.packageName] ?: ri.loadLabel(pm).toString().substringBefore(":").substringBefore(" - ").trim().ifEmpty { ai.packageName },
                    ai.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                    if (juego) ApplicationInfo.CATEGORY_GAME else if (Build.VERSION.SDK_INT >= 26) ai.applicationInfo.category else -1,
                    version,
                    ai.name,
                )
            }
        }
        val orden = Collator.getInstance(Locale("es"))
        return salida.values.sortedWith { a, b -> orden.compare(a.nombre, b.nombre) }
    }

    private fun guardar(c: Context) {
        val a = JSONArray()
        lista.forEach { a.put(JSONObject().put("p", it.pkg).put("n", it.nombre).put("s", it.sistema).put("t", it.tipo).put("v", it.version).put("a", it.actividad)) }
        prefs(c).edit().putString(GUARDADAS, a.toString()).apply()
    }

    private fun primeraVez(c: Context) {
        if (prefs(c).getBoolean("iniciado", false)) return
        guardarLista(c, FAVORITAS, iniciales.filter { p -> lista.any { it.pkg == p } }.take(7))
        prefs(c).edit().putBoolean("iniciado", true).apply()
    }

    fun soltar() {
        lista = emptyList()
        alDia = false
    }

    // ---------- Cómo están ordenadas ----------

    fun buscar(pkg: String) = lista.find { it.pkg == pkg }

    fun leerLista(c: Context, clave: String): MutableList<String> =
        (prefs(c).getString(clave, "") ?: "").split(',').filter { it.isNotBlank() }.toMutableList()

    fun guardarLista(c: Context, clave: String, l: List<String>) {
        prefs(c).edit().putString(clave, l.joinToString(",")).apply()
    }

    fun categoriaDe(c: Context, a: App): Categoria {
        prefs(c).getString("cat_${a.pkg}", null)?.let { g -> Categoria.values().find { it.name == g }?.let { return it } }
        conocidas[a.pkg]?.let { return it }
        return when (a.tipo) {
            ApplicationInfo.CATEGORY_GAME -> Categoria.JUEGOS
            ApplicationInfo.CATEGORY_AUDIO -> Categoria.MUSICA
            ApplicationInfo.CATEGORY_VIDEO -> Categoria.STREAMING
            else -> Categoria.HERRAMIENTAS
        }
    }

    fun cambiarCategoria(c: Context, a: App, cat: Categoria) {
        prefs(c).edit().putString("cat_${a.pkg}", cat.name).apply()
    }

    fun ocultas(c: Context): Set<String> = leerLista(c, OCULTAS).toSet()

    fun ocultar(c: Context, pkg: String, si: Boolean) {
        val l = leerLista(c, OCULTAS)
        if (si) l.add(pkg) else l.remove(pkg)
        guardarLista(c, OCULTAS, l.distinct())
    }

    fun visibles(c: Context) = ocultas(c).let { o -> lista.filter { it.pkg !in o } }

    fun favoritas(c: Context): List<App> {
        val porPkg = visibles(c).associateBy { it.pkg }
        return leerLista(c, FAVORITAS).mapNotNull { porPkg[it] }
    }

    fun esFavorita(c: Context, pkg: String) = pkg in leerLista(c, FAVORITAS)

    /** Devuelve true si quedó como favorita. */
    fun alternarFavorita(c: Context, pkg: String): Boolean {
        val l = leerLista(c, FAVORITAS)
        val quedo = if (l.remove(pkg)) false else l.add(pkg)
        guardarLista(c, FAVORITAS, l)
        return quedo
    }

    /** Las últimas que se abrieron y que no están ya arriba, en Favoritas. */
    fun recientes(c: Context): List<App> {
        val porPkg = visibles(c).associateBy { it.pkg }
        val favs = leerLista(c, FAVORITAS).toSet()
        return leerLista(c, RECIENTES).filter { it !in favs }.mapNotNull { porPkg[it] }
    }

    fun anotarReciente(c: Context, pkg: String) =
        guardarLista(c, RECIENTES, (listOf(pkg) + leerLista(c, RECIENTES).filter { it != pkg }).take(12))

    /** Las de una categoría en el orden que eligió la persona; las nuevas van al final, por nombre. */
    fun de(c: Context, cat: Categoria): List<App> {
        val l = visibles(c).filter { categoriaDe(c, it) == cat }
        val porPkg = l.associateBy { it.pkg }
        val orden = leerLista(c, cat.name)
        return orden.mapNotNull { porPkg[it] } + l.filter { it.pkg !in orden }
    }

    /** Para abrir una app: primero su pantalla de tele. */
    fun intentDe(c: Context, pkg: String): Intent? =
        c.packageManager.getLeanbackLaunchIntentForPackage(pkg) ?: c.packageManager.getLaunchIntentForPackage(pkg)
}
