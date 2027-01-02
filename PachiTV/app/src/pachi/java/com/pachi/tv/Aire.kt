package com.pachi.tv

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.zip.CRC32

/**
 * El aire acondicionado, con su temperatura. Un control de aire no manda «subir»: cada vez manda todo junto (frío, 24 grados,
 * ventilador). Por eso repetir el botón «subir» no sube nada, y hace falta el código de cada temperatura. Se consiguen así:
 *  - reconociendo el modelo por los botones que el BroadLink ya aprendió ([reconocer]), con las tablas de SmartIR, o
 *  - enseñándole las temperaturas una por una ([guardar], desde [MiCasaMenus]).
 *
 * Se guardan como botones del BroadLink con un nombre reservado: así las teles se los pasan solas ([Compartir]), y también a
 * cuántos grados quedó. Lo que se sabe del aire es lo último que se le mandó desde Ziota: el aire no contesta.
 */
object Aire {
    /** Ningún nombre escrito con el teclado se confunde con estos. */
    const val MARCA = "aire#"
    private const val AHORA = "ahora"
    private const val APAGAR = "apagar"
    private const val PRENDER = "prender"
    /** La versión de SmartIR con la que se armó aires.bin (PachiTV/aire/armar.py). */
    private const val VERSION = "cab2eae59134f5248d26e1043d5cacd5196ecdd1"
    internal var tablas = "https://raw.githubusercontent.com/smartHomeHub/SmartIR/$VERSION/codes/climate/"

    class Modelo(val marca: String, val codigos: Map<String, ByteArray>)

    // ---------- Manejarlo ----------

    private fun codigos(c: Context) = MiCasa.reservados(c, MARCA)

    /** Las temperaturas que se le pueden pedir, de menor a mayor. Vacía: todavía no se sabe cómo es el aire. */
    fun grados(c: Context): List<Int> = codigos(c).keys.mapNotNull { it.toIntOrNull() }.sorted()

    private fun ahora(c: Context) = codigos(c)[AHORA]?.decodeToString()?.split(',').orEmpty()

    /** La última temperatura pedida; si nunca se pidió, 24. */
    fun puesto(c: Context): Int? {
        val l = grados(c)
        val n = ahora(c).getOrNull(0)?.toIntOrNull() ?: 24
        return l.minByOrNull { kotlin.math.abs(it - n) }
    }

    fun prendido(c: Context) = ahora(c).getOrNull(1) == "1"
    fun sabeApagar(c: Context) = APAGAR in codigos(c)

    /** Lo prende en frío a esos grados, o le cambia la temperatura. Desde atrás. */
    fun pedir(c: Context, n: Int): Boolean {
        val l = codigos(c)
        val b = l[n.toString()] ?: return false
        // Unos pocos modelos se prenden con un botón aparte.
        if (!prendido(c)) l[PRENDER]?.let { if (!MiCasa.apretar(BotonIr(PRENDER, it))) return false; Thread.sleep(600) }
        return MiCasa.apretar(BotonIr("$n", b)).also { if (it) anotar(c, n, true) }
    }

    fun apagar(c: Context): Boolean {
        val b = codigos(c)[APAGAR] ?: return false
        return MiCasa.apretar(BotonIr(APAGAR, b)).also { if (it) anotar(c, puesto(c) ?: 24, false) }
    }

    private fun anotar(c: Context, n: Int, si: Boolean) = MiCasa.agregarBoton(c, MARCA + AHORA, "$n,${if (si) 1 else 0}".toByteArray())

    /** Reemplaza lo que se sabía del aire. */
    fun guardar(c: Context, nuevos: Map<String, ByteArray>) {
        olvidar(c, menos = nuevos.keys)
        for ((k, b) in nuevos) MiCasa.agregarBoton(c, MARCA + k, b)
    }

    fun olvidar(c: Context, menos: Set<String> = emptySet()) { for (k in codigos(c).keys - menos) MiCasa.borrarBoton(c, MARCA + k) }

    // ---------- Reconocerlo ----------

    /** Busca qué modelo manda los mismos códigos que estos botones. null: ninguno. Necesita internet. Desde atrás. */
    fun reconocer(c: Context, botones: List<BotonIr>): Modelo? {
        val indice = ByteBuffer.wrap(c.assets.open("aires.bin").use { it.readBytes() })
        val firmas = botones.map { firmas(it.datos) }
        val votos = HashMap<Int, Int>()
        for (f in firmas) f.flatMap { buscar(indice, it) }.distinct().forEach { votos[it] = (votos[it] ?: 0) + 1 }
        // Primero el que explica más botones.
        for (n in votos.keys.sortedWith(compareBy({ -votos.getValue(it) }, { it })).take(3)) armar(JSONObject(bajar("$tablas$n.json")), firmas)?.let { return it }
        return null
    }

    private fun buscar(b: ByteBuffer, firma: String): List<Int> {
        val x = CRC32().apply { update(firma.toByteArray()) }.value
        fun clave(i: Int) = b.getInt(i * 6).toLong() and 0xFFFFFFFFL
        val total = b.capacity() / 6
        var a = 0
        var z = total
        while (a < z) { val m = (a + z) / 2; if (clave(m) < x) a = m + 1 else z = m }
        return generateSequence(a) { it + 1 }.takeWhile { it < total && clave(it) == x }.map { b.getShort(it * 6 + 4).toInt() and 0xFFFF }.toList()
    }

    private fun bajar(direccion: String): String {
        val x = URL(direccion).openConnection() as HttpURLConnection
        try {
            x.connectTimeout = 8_000
            x.readTimeout = 15_000
            if (x.responseCode != 200) throw IOException("contestó ${x.responseCode}")
            return x.inputStream.bufferedReader().readText().removePrefix("\uFEFF")
        } finally {
            x.disconnect()
        }
    }

    /**
     * La tabla tiene modo > ventilador > (a veces) paletas > grados. De ahí salen las temperaturas en frío, con el mismo
     * ventilador y paletas del botón reconocido. null si ningún botón está de verdad en la tabla.
     */
    internal fun armar(tabla: JSONObject, firmas: List<Set<String>>): Modelo? {
        if (tabla.optString("commandsEncoding") != "Base64") return null
        val todos = tabla.getJSONObject("commands")
        val buscadas = firmas.flatten().toSet()
        var camino: List<String>? = null
        fun recorrer(o: JSONObject, hasta: List<String>) {
            for (k in o.keys()) when (val v = o.get(k)) {
                is JSONObject -> recorrer(v, hasta + k)
                is String -> if (camino?.first() != "cool" && decodificar(v)?.let { firma(tiempos(it)) in buscadas } == true) camino = hasta + k
            }
        }
        recorrer(todos, emptyList())
        val hallado = camino ?: return null
        var rama = todos.optJSONObject("cool") ?: return null
        var paso = 1
        while (true) {
            val hijas = rama.keys().asSequence().filter { rama.opt(it) is JSONObject }.toList()
            if (hijas.isEmpty()) break
            val cual = hallado.getOrNull(paso).takeIf { it in hijas } ?: listOf("auto", "off").firstOrNull { it in hijas } ?: hijas.first()
            rama = rama.getJSONObject(cual)
            paso++
        }
        val r = LinkedHashMap<String, ByteArray>()
        for (k in rama.keys()) {
            val n = k.toDoubleOrNull() ?: continue
            if (n % 1.0 == 0.0) decodificar(rama.optString(k))?.let { r[n.toInt().toString()] = it }
        }
        if (r.size < 2) return null
        decodificar(todos.optString("off"))?.let { r[APAGAR] = it }
        decodificar(todos.optString("on"))?.let { r[PRENDER] = it }
        return Modelo(tabla.optString("manufacturer").trim(), r)
    }

    private fun decodificar(t: String): ByteArray? = try {
        Base64.decode(t, Base64.DEFAULT).takeIf { it.size > 20 && it[0].toInt() == 0x26 }
    } catch (e: IllegalArgumentException) {
        null
    }

    // ---------- La firma de un código ----------
    // Lo mismo que PachiTV/aire/armar.py: si se cambia una, cambiar la otra y volver a armar aires.bin.

    internal fun tiempos(b: ByteArray): List<Int> {
        fun en(i: Int) = b[i].toInt() and 0xFF
        val r = ArrayList<Int>()
        if (b.size < 4) return r
        val fin = minOf(b.size, 4 + (en(2) or (en(3) shl 8)))
        var i = 4
        while (i < fin) {
            var v = en(i++)
            if (v == 0) {
                if (i + 1 >= fin) break
                v = (en(i) shl 8) or en(i + 1)
                i += 2
            }
            r += v * 8192 / 269
        }
        return r
    }

    /** Cada tramo sin pausas largas, en cortos y largos. Los repetidos cuentan una vez: el control suele mandarlo doble. */
    internal fun firma(t: List<Int>, corte: Int = 950, salto: Int = 2600): String {
        val tramos = LinkedHashSet<String>()
        val a = StringBuilder()
        for (x in t + salto) if (x < salto) a.append(if (x >= corte) 'l' else 's') else {
            if (a.length >= 40) tramos += a.toString()
            a.clear()
        }
        return tramos.joinToString("|")
    }

    /** Lo aprendido de un control de verdad viene un poco corrido: se prueba también con otros cortes. */
    private fun firmas(b: ByteArray): Set<String> {
        val t = tiempos(b)
        return buildSet { for (corte in listOf(950, 850, 1050)) for (salto in listOf(2600, 2300, 3000)) firma(t, corte, salto).let { if (it.isNotEmpty()) add(it) } }
    }

    /** Dos apretadas del mismo botón dan lo mismo; sirve para saber si la temperatura cambió. */
    fun iguales(a: ByteArray, b: ByteArray) = firma(tiempos(a)).let { it.isNotEmpty() && it == firma(tiempos(b)) }
}
