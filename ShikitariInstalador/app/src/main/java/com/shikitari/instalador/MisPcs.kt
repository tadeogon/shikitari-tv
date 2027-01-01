package com.shikitari.instalador

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Una computadora de la casa. [mac] va siempre como «AA:BB:CC:DD:EE:FF»; [ip] puede estar vacía. [voz] es su número en
 * Sinric Pro, si se maneja con la voz, y [codigo] el que hace falta para apagarla (ver [Apagar]).
 */
data class Pc(val nombre: String, val mac: String, val ip: String, val voz: String = "", val codigo: String = "")

/**
 * Las computadoras de la casa: guardarlas, encontrarlas en el Wi-Fi y prenderlas (Wake on LAN). Es lo que hacía la app
 * WoL Puente. La lista tiene el mismo formato que la de Ziota (Pcs.kt): [{"name":..,"mac":..,"ip":..}].
 */
object MisPcs {

    private const val CLAVE = "mis_pcs"
    /** Puertos que una PC con Windows suele tener abiertos aunque no conteste el ping (los mismos que mira Ziota). */
    private val PUERTOS = intArrayOf(445, 5357, 3389, 135, 139, 22)

    // ---------- La lista ----------

    fun cargar(c: Context): List<Pc> = leer(prefs(c).getString(CLAVE, null).orEmpty()).orEmpty()

    fun guardar(c: Context, lista: List<Pc>) = prefs(c).edit().putString(CLAVE, escribir(lista)).apply()

    /** null si no es una lista de computadoras (por ejemplo, el error de una Ziota vieja). */
    fun leer(json: String): List<Pc>? = try {
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            mac(o.optString("mac"))?.let { Pc(o.optString("name").ifBlank { "PC ${i + 1}" }, it, o.optString("ip").trim(), o.optString("voz"), Apagar.codigo(o.optString("codigo")).orEmpty()) }
        }
    } catch (e: Exception) {
        null
    }

    fun escribir(lista: List<Pc>): String =
        JSONArray().apply { lista.forEach { put(JSONObject().put("name", it.nombre).put("mac", it.mac).put("ip", it.ip).put("voz", it.voz).put("codigo", it.codigo)) } }.toString()

    // ---------- Las claves de Sinric Pro ----------

    /** La clave y el secreto. Vacíos si no se usa la voz. */
    fun claves(c: Context): Pair<String, String> = prefs(c).getString("voz_clave", "").orEmpty() to prefs(c).getString("voz_secreto", "").orEmpty()

    fun guardarClaves(c: Context, clave: String, secreto: String) = prefs(c).edit().putString("voz_clave", clave).putString("voz_secreto", secreto).apply()

    fun claveBien(t: String) = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}").matches(t)
    fun secretoBien(t: String) = Regex("[0-9a-zA-Z-]{32,128}").matches(t)
    fun numeroBien(t: String) = Regex("[0-9a-fA-F]{24}").matches(t)

    /** Acepta la dirección con guiones (como la muestra Windows), con dos puntos o toda junta. null si no sirve. */
    fun mac(texto: String): String? {
        val hex = texto.filterNot { it in ":-. " }.uppercase()
        if (hex.length != 12 || hex.any { it !in "0123456789ABCDEF" } || hex.all { it == '0' } || hex.all { it == 'F' }) return null
        return hex.chunked(2).joinToString(":")
    }

    fun ipValida(texto: String): Boolean = texto.split('.').let { p -> p.size == 4 && p.all { it.length in 1..3 && it.all(Char::isDigit) && it.toInt() <= 255 } }

    private fun prefs(c: Context) = c.getSharedPreferences("app", Context.MODE_PRIVATE)

    // ---------- Prender ----------

    /** Seis FF y dieciséis veces la dirección de la placa de red. */
    fun paquete(mac: String): ByteArray {
        val m = mac.split(':').map { it.toInt(16).toByte() }
        return ByteArray(6) { 0xFF.toByte() } + ByteArray(96) { m[it % 6] }
    }

    /** Manda la señal tres veces, a toda la red y directo a la PC, igual que Ziota. Llamar desde atrás. */
    fun prender(pc: Pc): Boolean {
        val datos = paquete(pc.mac)
        val destinos = LinkedHashSet<InetAddress>()
        redes().forEach { destinos += it.second }
        destinos += InetAddress.getByName("255.255.255.255")
        if (ipValida(pc.ip)) destinos += InetAddress.getByName(pc.ip)
        var bien = 0
        DatagramSocket().use { s ->
            s.broadcast = true
            repeat(3) { vuelta ->
                for (d in destinos) for (puerto in intArrayOf(9, 7)) {
                    try {
                        s.send(DatagramPacket(datos, datos.size, d, puerto))
                        bien++
                    } catch (e: Exception) {
                        // Esa red no deja: alcanza con que salga por otra.
                    }
                }
                if (vuelta < 2) Thread.sleep(300)
            }
        }
        return bien > 0
    }

    /** ¿Está prendida? Solo cuenta si acepta la conexión en un puerto típico de Windows. Llamar desde atrás. */
    fun prendida(ip: String, espera: Int = 700): Boolean {
        if (!ipValida(ip)) return false
        val hilos = Executors.newFixedThreadPool(PUERTOS.size)
        return try {
            hilos.invokeAny(PUERTOS.map { p -> Callable { atiende(ip, p, espera) || throw java.io.IOException() } }, espera + 400L, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            false
        } finally {
            hilos.shutdownNow()
        }
    }

    private fun atiende(ip: String, puerto: Int, espera: Int) = try {
        Socket().use { it.connect(InetSocketAddress(ip, puerto), espera) }
        true
    } catch (e: Exception) {
        false
    }

    // ---------- Buscarlas en el Wi-Fi ----------

    /** Lo que se encontró. [mac] es null si la computadora no la dijo: hay que averiguarla de otra forma. */
    data class Hallada(val nombre: String?, val mac: String?, val ip: String)

    /**
     * Le pregunta a cada dirección de la casa cómo se llama. Una PC con Windows que comparte archivos contesta el nombre y la
     * dirección de su placa de red. Las que no contestan pero parecen Windows vienen sin [Hallada.mac]. Tarda unos 3 segundos.
     */
    fun buscar(): List<Hallada> {
        val propias = redes()
        val ips = propias.flatMap { (mia, _) ->
            val base = mia.hostAddress!!.substringBeforeLast('.')
            (1..254).map { "$base.$it" }
        }.distinct() - propias.map { it.first.hostAddress!! }.toSet()
        if (ips.isEmpty()) return emptyList()
        val dichas = preguntarNombres(ips)
        val hilos = Executors.newFixedThreadPool(64)
        val conWindows = try {
            hilos.invokeAll(ips.filter { it !in dichas }.map { ip -> Callable { ip.takeIf { atiende(it, 445, 500) || atiende(it, 5357, 300) } } })
                .mapNotNull { try { it.get() } catch (e: Exception) { null } }
        } finally {
            hilos.shutdownNow()
        }
        return dichas.values + conWindows.map { Hallada(null, null, it) }
    }

    private fun preguntarNombres(ips: List<String>, puerto: Int = 137): Map<String, Hallada> {
        val dichas = LinkedHashMap<String, Hallada>()
        DatagramSocket().use { s ->
            s.soTimeout = 150
            val buf = ByteArray(1024)
            repeat(2) {
                ips.filter { it !in dichas }.forEach { ip ->
                    try { s.send(DatagramPacket(PREGUNTA, PREGUNTA.size, InetAddress.getByName(ip), puerto)) } catch (e: Exception) { }
                }
                val fin = System.nanoTime() + 900_000_000L
                while (System.nanoTime() < fin) {
                    val p = DatagramPacket(buf, buf.size)
                    try { s.receive(p) } catch (e: SocketTimeoutException) { continue } catch (e: java.io.IOException) { continue }
                    val ip = p.address.hostAddress ?: continue
                    if (ip in ips) respuesta(buf.copyOf(p.length), ip)?.let { dichas[ip] = it }
                }
            }
        }
        return dichas
    }

    /** «¿Qué nombres tenés?» (NetBIOS, consulta de estado al nombre «*»). */
    private val PREGUNTA: ByteArray = byteArrayOf(0x53, 0x54, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0x20) +
        ("CK" + "A".repeat(30)).toByteArray() + byteArrayOf(0, 0, 0x21, 0, 1)

    /** Lee lo que contestó: una lista de nombres de 18 bytes y, al final, la dirección de la placa. */
    fun respuesta(b: ByteArray, ip: String): Hallada? {
        // Encabezado (12), el nombre repetido (34), tipo, clase y vencimiento (8), largo (2).
        val cuantos = b.getOrNull(56)?.toInt()?.and(0xFF) ?: return null
        val finNombres = 57 + cuantos * 18
        if (b[2].toInt() and 0x80 == 0 || b.size < finNombres + 6) return null
        val nombre = (0 until cuantos).map { 57 + it * 18 }.firstOrNull { b[it + 15].toInt() == 0 && b[it + 16].toInt() and 0x80 == 0 }
            ?.let { String(b, it, 15, Charsets.ISO_8859_1).trim() }?.ifBlank { null }
        val placa = b.copyOfRange(finNombres, finNombres + 6).joinToString(":") { "%02X".format(it) }
        return Hallada(nombre, mac(placa), ip)
    }

    /**
     * Las direcciones de placa que ya conoce la tele, de lo que contesta «ip neigh» (IP → dirección). El celular no puede
     * verlas: Android se lo tiene prohibido a las apps desde la versión 10.
     */
    fun vecinos(salida: String): Map<String, String> =
        Regex("(?m)^(\\d+(?:\\.\\d+){3})\\s.*?lladdr\\s+([0-9a-fA-F:]{17})").findAll(salida)
            .mapNotNull { m -> mac(m.groupValues[2])?.let { m.groupValues[1] to it } }.toMap()

    /** Las redes de la casa en las que está el celular: su dirección y la que le llega a todos. */
    private fun redes(): List<Pair<Inet4Address, InetAddress>> = try {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.flatMap { ni ->
            ni.interfaceAddresses.mapNotNull { a ->
                val mia = a.address as? Inet4Address ?: return@mapNotNull null
                if (mia.isSiteLocalAddress && a.broadcast != null) mia to a.broadcast else null
            }
        }
    } catch (e: Exception) {
        emptyList()
    }
}
