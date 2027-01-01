package com.pachi.tv

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Habla con los aparatos de Smart Life por el Wi-Fi de casa, sin internet. Cada uno avisa solo, cada pocos segundos, su
 * dirección y su versión; con eso y su clave (de [TuyaNube]) alcanza. Versiones 3.1, 3.3, 3.4 y 3.5.
 */
object TuyaLocal {
    internal var puerto = 6668
    internal var puertosAviso = intArrayOf(6666, 6667)

    class Lugar(val ip: String, val version: String)

    private val CLAVE_AVISO = MessageDigest.getInstance("MD5").digest("yGAdlopoPVldABfn".toByteArray())

    // ---------- Encontrarlos ----------

    /** Escucha los avisos hasta [ms], o hasta haber encontrado todos los [ids]. */
    fun buscar(c: Context, ids: Set<String>, ms: Long): Map<String, Lugar> {
        val hallados = ConcurrentHashMap<String, Lugar>()
        val fin = System.currentTimeMillis() + ms
        // Sin esto, el Wi-Fi descarta los avisos que van para todos.
        val permiso = try {
            (c.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).createMulticastLock("ziota:casa").apply { setReferenceCounted(false); acquire() }
        } catch (e: Exception) { null }
        try {
            puertosAviso.map { p ->
                Thread({
                    try {
                        DatagramSocket(null).use { s ->
                            s.reuseAddress = true
                            s.bind(InetSocketAddress(p))
                            s.soTimeout = 300
                            val caja = DatagramPacket(ByteArray(2048), 2048)
                            while (System.currentTimeMillis() < fin && !hallados.keys.containsAll(ids)) {
                                try {
                                    caja.length = 2048
                                    s.receive(caja)
                                    val o = aviso(caja.data.copyOf(caja.length)) ?: continue
                                    val id = o.optString("gwId")
                                    if (id in ids) hallados[id] = Lugar(caja.address.hostAddress ?: continue, o.optString("version"))
                                } catch (e: SocketTimeoutException) {
                                    // Nadie habló todavía.
                                }
                            }
                        }
                    } catch (e: IOException) {
                        // Otra app está escuchando en ese puerto.
                    }
                }, "casa-$p").apply { start() }
            }.forEach { it.join() }
        } finally {
            try { permiso?.release() } catch (e: Exception) { }
        }
        return hallados
    }

    /** Lo que dice un aviso, o null si no se entiende. */
    internal fun aviso(b: ByteArray): JSONObject? = try {
        val prefijo = ByteBuffer.wrap(b).int
        val claro = if (prefijo == 0x6699) abrirSobre(b, CLAVE_AVISO) else {
            val adentro = sinCodigo(b.copyOfRange(16, b.size - 8))
            if (adentro.firstOrNull() == '{'.code.toByte()) adentro else ecb(Cipher.DECRYPT_MODE, CLAVE_AVISO, adentro)
        }
        val t = claro.decodeToString()
        JSONObject(t.substring(t.indexOf('{'), t.lastIndexOf('}') + 1))
    } catch (e: Exception) {
        null
    }

    // ---------- Hablarles ----------

    /** Manda los valores (número → valor). Lanza IOException si no contesta o no acepta. */
    fun mandar(id: String, clave: String, l: Lugar, valores: Map<String, Any>) = Charla(id, clave, l).use { it.mandar(JSONObject(valores)) }

    /** El estado (número → valor). Lanza IOException si no contesta. */
    fun estado(id: String, clave: String, l: Lugar): Map<String, Any> = Charla(id, clave, l).use { it.estado() }

    private class Mensaje(val orden: Int, val codigo: Int, val datos: ByteArray)

    private class Charla(private val id: String, clave: String, l: Lugar) : Closeable {
        private val suya = clave.toByteArray(Charsets.ISO_8859_1)
        private var llave = suya
        private val version = l.version
        private val nueva = version == "3.4" || version == "3.5"
        private var turno = 1
        private val socket = Socket()
        private val entrada: DataInputStream

        init {
            if (version !in setOf("3.1", "3.3", "3.4", "3.5")) throw IOException("versión $version")
            if (suya.size != 16) throw IOException("sin clave")
            try {
                socket.connect(InetSocketAddress(l.ip, puerto), 2_000)
                socket.soTimeout = 2_500
                socket.tcpNoDelay = true
                entrada = DataInputStream(socket.getInputStream().buffered())
                if (nueva) presentarse()
            } catch (e: Exception) {
                socket.close()
                throw if (e is IOException) e else IOException(e)
            }
        }

        override fun close() = socket.close()

        /** En las nuevas, las dos partes arman una llave para esta charla sola. */
        private fun presentarse() {
            val mio = ByteArray(16).also { SecureRandom().nextBytes(it) }
            enviar(3, mio)
            val r = recibir().takeIf { it.orden == 4 }?.let(::abrir)?.takeIf { it.size >= 48 } ?: throw IOException("no se presentó")
            if (!MessageDigest.isEqual(hmac(suya, mio), r.copyOfRange(16, 48))) throw IOException("la clave cambió")
            val suyo = r.copyOf(16)
            enviar(5, hmac(suya, suyo))
            val x = ByteArray(16) { (mio[it].toInt() xor suyo[it].toInt()).toByte() }
            llave = if (version == "3.4") ecb(Cipher.ENCRYPT_MODE, suya, x, relleno = false)
            else gcm(Cipher.ENCRYPT_MODE, suya, mio.copyOf(12), x, null).copyOf(16)
        }

        fun mandar(v: JSONObject) {
            val t = System.currentTimeMillis() / 1000
            val orden = if (nueva) 13 else 7
            val o = if (nueva) JSONObject().put("protocol", 5).put("t", t).put("data", JSONObject().put("dps", v))
            else JSONObject().put("devId", id).put("uid", id).put("t", t.toString()).put("dps", v)
            enviar(orden, o.toString().toByteArray())
            repeat(6) {
                val m = recibir()
                if (m.orden == orden) { if (m.codigo != 0) throw IOException("no lo aceptó") else return }
                if (m.orden == 8) return // Ya avisa que cambió.
            }
            throw IOException("no contestó")
        }

        fun estado(): Map<String, Any> {
            val t = (System.currentTimeMillis() / 1000).toString()
            if (nueva) enviar(16, "{}".toByteArray())
            else enviar(10, JSONObject().put("gwId", id).put("devId", id).put("uid", id).put("t", t).toString().toByteArray())
            repeat(6) {
                val m = recibir()
                if (m.datos.isEmpty()) return@repeat
                val o = try { JSONObject(abrir(m).decodeToString()) } catch (e: Exception) { throw IOException("no se entiende", e) }
                val d = o.optJSONObject("dps") ?: o.optJSONObject("data")?.optJSONObject("dps") ?: return@repeat
                if (m.orden == 10 || m.orden == 16) return d.keys().asSequence().associateWith { d.get(it) }
            }
            throw IOException("no contestó")
        }

        private fun enviar(orden: Int, texto: ByteArray) {
            val conVersion = orden == 7 || orden == 13
            val titulo = version.toByteArray() + ByteArray(12)
            val n = turno++
            val b = if (version == "3.5") {
                val claro = if (conVersion) titulo + texto else texto
                val cab = ByteBuffer.allocate(18).putInt(0x6699).putShort(0).putInt(n).putInt(orden).putInt(claro.size + 28).array()
                val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
                cab + iv + gcm(Cipher.ENCRYPT_MODE, llave, iv, claro, cab.copyOfRange(4, 18)) + ByteBuffer.allocate(4).putInt(0x9966).array()
            } else {
                val cuerpo = when {
                    version == "3.4" -> ecb(Cipher.ENCRYPT_MODE, llave, if (conVersion) titulo + texto else texto)
                    version == "3.3" -> ecb(Cipher.ENCRYPT_MODE, llave, texto).let { if (conVersion) titulo + it else it }
                    !conVersion -> texto
                    else -> {
                        val c = Base64.encode(ecb(Cipher.ENCRYPT_MODE, llave, texto), Base64.NO_WRAP)
                        val m = MessageDigest.getInstance("MD5").digest("data=".toByteArray() + c + "||lpv=3.1||".toByteArray() + llave)
                        "3.1".toByteArray() + m.joinToString("") { "%02x".format(it) }.substring(8, 24).toByteArray() + c
                    }
                }
                val fin = if (version == "3.4") 36 else 8
                val s = ByteArrayOutputStream()
                s.write(ByteBuffer.allocate(16).putInt(0x55AA).putInt(n).putInt(orden).putInt(cuerpo.size + fin).array())
                s.write(cuerpo)
                val control = if (version == "3.4") hmac(llave, s.toByteArray()) else ByteBuffer.allocate(4).putInt(CRC32().apply { update(s.toByteArray()) }.value.toInt()).array()
                s.write(control)
                s.write(ByteBuffer.allocate(4).putInt(0xAA55).array())
                s.toByteArray()
            }
            socket.getOutputStream().run { write(b); flush() }
        }

        private fun recibir(): Mensaje {
            val prefijo = entrada.readInt()
            val es35 = prefijo == 0x6699
            if (!es35 && prefijo != 0x55AA) throw IOException("no es Tuya")
            val extra = if (es35) entrada.readShort() else 0
            val n = entrada.readInt()
            val orden = entrada.readInt()
            val largo = entrada.readInt()
            if (largo !in 8..8192) throw IOException("largo $largo")
            val resto = ByteArray(largo + if (es35) 4 else 0).also { entrada.readFully(it) }
            if (es35) {
                val cab = ByteBuffer.allocate(18).putInt(prefijo).putShort(extra).putInt(n).putInt(orden).putInt(largo).array()
                val claro = try { abrirSobre(cab + resto, llave) } catch (e: Exception) { throw IOException("la clave cambió", e) }
                return Mensaje(orden, codigo(claro), sinCodigo(claro))
            }
            val fin = if (version == "3.4") 36 else 8
            if (largo < fin) throw IOException("largo $largo")
            val cab = ByteBuffer.allocate(16).putInt(prefijo).putInt(n).putInt(orden).putInt(largo).array()
            if (version == "3.4" && !MessageDigest.isEqual(hmac(llave, cab + resto.copyOf(largo - 36)), resto.copyOfRange(largo - 36, largo - 4))) throw IOException("la clave cambió")
            val cuerpo = resto.copyOf(largo - fin)
            return Mensaje(orden, codigo(cuerpo), sinCodigo(cuerpo))
        }

        private fun abrir(m: Mensaje): ByteArray {
            var b = m.datos
            fun titulo() = b.size >= 15 && b[0] == '3'.code.toByte() && b[1] == '.'.code.toByte()
            if (version == "3.4") b = ecb(Cipher.DECRYPT_MODE, llave, b)
            if (version == "3.1") return if (titulo()) ecb(Cipher.DECRYPT_MODE, llave, Base64.decode(b.copyOfRange(19, b.size), Base64.DEFAULT)) else b
            // La presentación son bytes al azar: no hay título que sacar.
            if (m.orden != 4 && titulo()) b = b.copyOfRange(15, b.size)
            return if (version == "3.3") ecb(Cipher.DECRYPT_MODE, llave, b) else b
        }
    }

    // ---------- Cuentas ----------

    /** Delante de lo que contesta viene un número (0 = bien), que los avisos no siempre traen. */
    private fun codigo(b: ByteArray) = if (conCodigo(b)) b[3].toInt() else 0
    private fun sinCodigo(b: ByteArray) = if (conCodigo(b)) b.copyOfRange(4, b.size) else b
    private fun conCodigo(b: ByteArray) = b.size >= 4 && b[0].toInt() == 0 && b[1].toInt() == 0 && b[2].toInt() == 0

    private fun abrirSobre(b: ByteArray, llave: ByteArray): ByteArray {
        val largo = ByteBuffer.wrap(b, 14, 4).int
        return gcm(Cipher.DECRYPT_MODE, llave, b.copyOfRange(18, 30), b.copyOfRange(30, 18 + largo), b.copyOfRange(4, 18))
    }

    private fun gcm(modo: Int, llave: ByteArray, iv: ByteArray, b: ByteArray, cabecera: ByteArray?): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run { init(modo, SecretKeySpec(llave, "AES"), GCMParameterSpec(128, iv)); cabecera?.let { updateAAD(it) }; doFinal(b) }

    private fun ecb(modo: Int, llave: ByteArray, b: ByteArray, relleno: Boolean = true): ByteArray =
        Cipher.getInstance(if (relleno) "AES/ECB/PKCS5Padding" else "AES/ECB/NoPadding").run { init(modo, SecretKeySpec(llave, "AES")); doFinal(b) }

    private fun hmac(llave: ByteArray, b: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(llave, "HmacSHA256")); doFinal(b) }
}
