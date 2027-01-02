package com.pachi.tv

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** Un aparato de Smart Life. [numeros]: qué número usa cada código al hablarle por el Wi-Fi de casa. */
class Aparato(val id: String, val nombre: String, val clave: String, val llave: String, val codigos: List<String>, val numeros: Map<String, String>) {
    val esFoco get() = llave == "switch_led"
    /** Los que calientan: antes de prenderlos o apagarlos se pregunta. */
    val deCuidado get() = Regex("termo|calef|estufa|horno|plancha|caldera|calent", RegexOption.IGNORE_CASE).containsMatchIn(nombre)
    val brillo get() = codigos.firstOrNull { it == "bright_value_v2" || it == "bright_value" }
    val calidez get() = codigos.firstOrNull { it == "temp_value_v2" || it == "temp_value" }
    val color get() = codigos.firstOrNull { it == "colour_data_v2" || it == "colour_data" }

    companion object { val LLAVES = listOf("switch_led", "switch_1", "switch") }
}

/** Un botón que el emisor BroadLink aprendió de un control. */
class BotonIr(val nombre: String, val datos: ByteArray)

/** Los aparatos de la casa: la lista guardada, cómo está cada uno y cómo se les da una orden. */
object MiCasa {
    class Estado(val enLinea: Boolean, val valores: Map<String, Any>)

    private val estados = ConcurrentHashMap<String, Estado>()
    fun estado(a: Aparato): Estado? = estados[a.id]
    fun prendido(a: Aparato): Boolean? = estados[a.id]?.takeIf { it.enLinea }?.valores?.get(a.llave) as? Boolean

    private fun datos(c: Context) = c.getSharedPreferences("micasa", Context.MODE_PRIVATE)

    // ---------- La lista ----------

    fun lista(c: Context): List<Aparato> = try {
        val l = JSONArray(datos(c).getString("aparatos", "[]"))
        (0 until l.length()).map { l.getJSONObject(it) }.map { o ->
            val n = o.getJSONObject("numeros")
            val k = o.getJSONArray("codigos")
            Aparato(o.getString("id"), o.getString("nombre"), o.getString("clave"), o.getString("llave"), (0 until k.length()).map(k::getString), n.keys().asSequence().associateWith(n::getString))
        }
    } catch (e: JSONException) {
        emptyList()
    }

    /** Trae de Smart Life los aparatos y sus claves. Desde atrás. */
    fun traer(c: Context): Int {
        val l = TuyaNube.aparatos(c)
        val j = JSONArray()
        for (a in l) j.put(JSONObject().put("id", a.id).put("nombre", a.nombre).put("clave", a.clave).put("llave", a.llave).put("codigos", JSONArray(a.codigos)).put("numeros", JSONObject(a.numeros)))
        datos(c).edit().putString("aparatos", j.toString()).apply()
        return l.size
    }

    fun olvidar(c: Context) {
        TuyaNube.olvidar(c)
        datos(c).edit().remove("aparatos").remove("lugares").apply()
        estados.clear()
    }

    private fun lugares(c: Context): Map<String, TuyaLocal.Lugar> = try {
        val o = JSONObject(datos(c).getString("lugares", "{}")!!)
        o.keys().asSequence().associateWith { k -> o.getJSONArray(k).let { TuyaLocal.Lugar(it.getString(0), it.getString(1)) } }
    } catch (e: JSONException) {
        emptyMap()
    }

    private fun guardarLugares(c: Context, l: Map<String, TuyaLocal.Lugar>) {
        val o = JSONObject()
        for ((k, v) in l) o.put(k, JSONArray().put(v.ip).put(v.version))
        datos(c).edit().putString("lugares", o.toString()).apply()
    }

    // ---------- Cómo están ----------

    /** Mira cómo está cada uno: primero por el Wi-Fi de casa; los que no contestan, por internet. Avisa a medida que sabe. Desde atrás. */
    fun mirar(c: Context, alSaber: () -> Unit) {
        val todos = lista(c)
        val donde = lugares(c)
        val faltan = java.util.Collections.synchronizedList(ArrayList<Aparato>())
        todos.map { a ->
            Thread({ if (!mirarPorWifi(a, donde[a.id])) faltan += a else alSaber() }, "casa-mirar").apply { start() }
        }.forEach { it.join() }
        if (faltan.isEmpty()) return
        val porNube = try { TuyaNube.estados(c, faltan.map { it.id }) } catch (e: Exception) { emptyMap() }
        for (a in faltan) estados[a.id] = porNube[a.id]?.let { Estado(it.first, it.second) } ?: Estado(false, emptyMap())
        alSaber()
        // Los que no estaban donde se creía se buscan, para hablarles directo la próxima vez.
        val buscados = faltan.filter { it.numeros.isNotEmpty() }
        if (buscados.isEmpty()) return
        val hallados = TuyaLocal.buscar(c, buscados.map { it.id }.toSet(), 7_000)
        if (hallados.isEmpty()) return
        guardarLugares(c, lugares(c) + hallados)
        for (a in buscados) if (estados[a.id]?.enLinea != true && mirarPorWifi(a, hallados[a.id])) alSaber()
    }

    private fun mirarPorWifi(a: Aparato, l: TuyaLocal.Lugar?): Boolean = try {
        val v = TuyaLocal.estado(a.id, a.clave, l!!)
        val codigos = a.numeros.entries.associate { it.value to it.key }
        val leido = v.entries.mapNotNull { (n, x) -> codigos[n]?.let { it to x } }.toMap()
        if (leido[a.llave] is Boolean) { estados[a.id] = Estado(true, leido); true } else false
    } catch (e: Exception) {
        false
    }

    // ---------- Darles una orden ----------

    fun prender(c: Context, a: Aparato, si: Boolean) = poner(c, a, mapOf(a.llave to si))

    /** Manda los valores (código → valor). Devuelve por dónde fue. Lanza una excepción si no se pudo. Desde atrás. */
    fun poner(c: Context, a: Aparato, valores: Map<String, Any>): String {
        val l = lugares(c)[a.id]
        val porWifi = l != null && valores.keys.all { it in a.numeros } && try {
            TuyaLocal.mandar(a.id, a.clave, l, valores.entries.associate { (k, v) -> a.numeros.getValue(k) to if (v is Color) v.corto() else v })
            true
        } catch (e: Exception) {
            false
        }
        if (!porWifi) TuyaNube.mandar(c, a.id, valores.mapValues { (_, v) -> if (v is Color) v.largo() else v })
        val antes = estados[a.id]?.valores.orEmpty()
        estados[a.id] = Estado(true, antes + valores)
        return if (porWifi) "wifi" else "internet"
    }

    /** Un color: tono de 0 a 360, y fuerza y brillo de 0 a 1. Los focos viejos lo escriben de otra forma. */
    class Color(val h: Int, val s: Float, val v: Float, private val nuevo: Boolean) {
        private val tope = if (nuevo) 1000 else 255
        fun largo() = JSONObject().put("h", h).put("s", (s * tope).roundToInt()).put("v", (v * tope).roundToInt()).toString()
        fun corto(): String {
            val a = (s * tope).roundToInt(); val b = (v * tope).roundToInt()
            if (nuevo) return "%04x%04x%04x".format(h, a, b)
            val rgb = android.graphics.Color.HSVToColor(floatArrayOf(h.toFloat(), s, v)) and 0xFFFFFF
            return "%06x%04x%02x%02x".format(rgb, h, a, b)
        }
    }

    private fun leerColor(x: Any?, nuevo: Boolean): Color? = try {
        val t = x.toString()
        val tope = if (nuevo) 1000f else 255f
        when {
            x is Color -> x
            t.startsWith("{") -> JSONObject(t).let { Color(it.getInt("h"), it.getInt("s") / tope, it.getInt("v") / tope, nuevo) }
            nuevo -> Color(t.substring(0, 4).toInt(16), t.substring(4, 8).toInt(16) / tope, t.substring(8, 12).toInt(16) / tope, true)
            else -> Color(t.substring(6, 10).toInt(16), t.substring(10, 12).toInt(16) / tope, t.substring(12, 14).toInt(16) / tope, false)
        }
    } catch (e: Exception) {
        null
    }

    /** Lo que hay que mandar para un color. */
    fun deColor(a: Aparato, h: Int, v: Float = 1f): Map<String, Any> =
        mapOf(a.llave to true, "work_mode" to "colour", a.color!! to Color(h, 1f, v, a.color == "colour_data_v2"))

    /** Luz blanca; [frio] de 0 (cálida) a 1 (fría). */
    fun deBlanco(a: Aparato, frio: Float): Map<String, Any> = buildMap {
        put(a.llave, true)
        if ("work_mode" in a.codigos) put("work_mode", "white")
        a.calidez?.let { put(it, (frio * if (it == "temp_value_v2") 1000 else 255).roundToInt()) }
    }

    /** Cambia el brillo sin cambiar el color que tenga. [n] de 0 a 1. */
    fun deBrillo(a: Aparato, n: Float): Map<String, Any> {
        val v = estados[a.id]?.valores.orEmpty()
        val color = a.color?.takeIf { v["work_mode"] == "colour" }?.let { leerColor(v[it], it == "colour_data_v2") }
        return when {
            color != null -> mapOf(a.llave to true, a.color!! to Color(color.h, color.s, n, a.color == "colour_data_v2"))
            a.brillo == "bright_value_v2" -> mapOf(a.llave to true, a.brillo!! to (10 + n * 990).roundToInt())
            a.brillo != null -> mapOf(a.llave to true, a.brillo!! to (25 + n * 230).roundToInt())
            else -> mapOf(a.llave to true)
        }
    }

    // ---------- El orden en la pantalla ----------

    /** Ordena como los dejó la persona; los nuevos, al final. Cada tele tiene el suyo. */
    fun <T> enOrden(c: Context, l: List<T>, clave: (T) -> String): List<T> {
        val orden = try { JSONArray(datos(c).getString("orden", "[]")).let { j -> (0 until j.length()).map(j::getString) } } catch (e: JSONException) { emptyList() }
        return l.sortedBy { x -> orden.indexOf(clave(x)).let { if (it < 0) Int.MAX_VALUE else it } }
    }

    fun guardarOrden(c: Context, claves: List<String>) = datos(c).edit().putString("orden", JSONArray(claves).toString()).apply()

    // ---------- El control infrarrojo ----------

    // De cada uno se guarda cuándo se agregó o se borró: entre dos teles vale lo último que se hizo ([Compartir]).

    fun todosLosBotones(c: Context): List<JSONObject> = try {
        val l = JSONArray(datos(c).getString("botones", "[]"))
        (0 until l.length()).map { l.getJSONObject(it) }.onEach { if (!it.has("cuando")) it.put("cuando", 1L) }
    } catch (e: JSONException) {
        emptyList()
    }

    /** Los que aprendió la persona; los del aire van aparte ([Aire]). */
    fun botones(c: Context): List<BotonIr> = vivos(c).filter { !it.nombre.startsWith(Aire.MARCA) }

    /** Los que guarda Ziota con un nombre que empieza con [marca], sin ella. */
    fun reservados(c: Context, marca: String): Map<String, ByteArray> = vivos(c).filter { it.nombre.startsWith(marca) }.associate { it.nombre.removePrefix(marca) to it.datos }

    private fun vivos(c: Context) = todosLosBotones(c).filter { !it.optBoolean("borrado") }.map { BotonIr(it.getString("nombre"), Base64.decode(it.getString("datos"), Base64.DEFAULT)) }

    fun agregarBoton(c: Context, nombre: String, b: ByteArray) = recibirBoton(c, JSONObject().put("nombre", nombre).put("datos", Base64.encodeToString(b, Base64.NO_WRAP)).put("cuando", ahora(c, nombre)))
    fun borrarBoton(c: Context, nombre: String) = recibirBoton(c, JSONObject().put("nombre", nombre).put("datos", "").put("borrado", true).put("cuando", ahora(c, nombre)))

    /** La hora, pero siempre después de lo último que se hizo con ese botón (hay teles con la hora corrida). */
    private fun ahora(c: Context, nombre: String) = maxOf(System.currentTimeMillis(), (todosLosBotones(c).firstOrNull { it.getString("nombre") == nombre }?.getLong("cuando") ?: 0) + 1)

    /** Guarda un botón (o que se borró) si es más nuevo que lo que hay. true si cambió algo. */
    @Synchronized
    fun recibirBoton(c: Context, o: JSONObject): Boolean {
        val nuevo = JSONObject().put("nombre", o.getString("nombre")).put("datos", o.getString("datos")).put("cuando", o.getLong("cuando")).put("borrado", o.optBoolean("borrado"))
        val l = todosLosBotones(c).toMutableList()
        val i = l.indexOfFirst { it.getString("nombre") == nuevo.getString("nombre") }
        // Si empatan (botones de antes de compartirse), las dos teles eligen el mismo.
        if (i >= 0 && compareValuesBy(nuevo, l[i], { it.getLong("cuando") }, { it.getString("datos") }) <= 0) return false
        if (i >= 0) l[i] = nuevo else l += nuevo
        datos(c).edit().putString("botones", JSONArray(l).toString()).apply()
        return true
    }

    /** Dos teles con los mismos botones tienen el mismo resumen. */
    fun resumenBotones(c: Context): String {
        val t = todosLosBotones(c).map { "${it.getString("nombre")}|${it.getString("datos")}|${it.getLong("cuando")}|${it.optBoolean("borrado")}" }.sorted().joinToString("\n")
        return Base64.encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(t.toByteArray()), Base64.NO_WRAP)
    }

    /** Lo que saben las teles de esta casa y nadie más: con eso se cifra lo que se pasan. */
    fun secretosDeLaCasa(c: Context): List<String> = listOfNotNull(
        c.getSharedPreferences("launcher", Context.MODE_PRIVATE).getString("voz_secreto", null),
        lista(c).filter { it.clave.length == 16 }.minByOrNull { it.id }?.clave,
    ).filter { it.isNotBlank() }

    @Volatile private var emisor: BroadLink.Emisor? = null

    /** El emisor, o null si no aparece. Desde atrás. */
    fun emisor(): BroadLink.Emisor? = emisor ?: BroadLink.buscar(4_000)?.also { emisor = it }

    fun apretar(b: BotonIr): Boolean {
        val conocido = emisor != null
        val e = emisor() ?: return false
        return try { BroadLink.mandar(e, b.datos); true } catch (x: Exception) {
            emisor = null
            // Pudo cambiar de dirección: se lo busca de nuevo una vez.
            if (!conocido) false else try { emisor()?.let { BroadLink.mandar(it, b.datos); true } ?: false } catch (y: Exception) { false }
        }
    }
}
