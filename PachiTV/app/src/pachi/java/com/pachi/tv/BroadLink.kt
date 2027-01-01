package com.pachi.tv

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.Calendar
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

/**
 * El emisor infrarrojo BroadLink (RM mini 3 y RM4 mini), por el Wi-Fi de casa. Aprende el botón de un control apuntándole y
 * después lo repite. Si en la app de BroadLink está puesto «Bloquear dispositivo», no contesta. Se llama desde atrás.
 */
object BroadLink {
    internal var puerto = 80
    internal var todos = "255.255.255.255"

    class Emisor(val ip: String, val placa: ByteArray, val tipo: Int, val bloqueado: Boolean)

    private val LLAVE = bytes("097628343fe99e23765c1513accf8b02")
    private val VECTOR = bytes("562e17996d093d28ddb3ba695a2e6f58")

    /** Los mini de antes; los demás llevan el largo adelante de cada orden. */
    private val VIEJOS = setOf(0x2737, 0x278F, 0x27B7, 0x27C2, 0x27C7, 0x27CC, 0x27CD, 0x27D0, 0x27D1, 0x27D3, 0x27DC, 0x27DE)
    private val NUEVOS = setOf(0x5F36, 0x6507, 0x6508, 0x51DA, 0x5209, 0x520C, 0x520D, 0x5211, 0x5212, 0x5216, 0x521C, 0x6070, 0x610E, 0x610F, 0x62BC, 0x62BE, 0x6364, 0x648D, 0x6539, 0x653A)

    /** El primer emisor que contesta, o null. */
    fun buscar(ms: Long): Emisor? = DatagramSocket().use { s ->
        s.broadcast = true
        s.soTimeout = 700
        val b = ByteArray(0x30)
        val c = Calendar.getInstance()
        val zona = c.timeZone.getOffset(c.timeInMillis) / 3_600_000
        poner(b, 0x08, zona, 4); poner(b, 0x0C, c.get(Calendar.YEAR), 2)
        b[0x0E] = c.get(Calendar.MINUTE).toByte(); b[0x0F] = c.get(Calendar.HOUR_OF_DAY).toByte(); b[0x10] = (c.get(Calendar.YEAR) % 100).toByte()
        b[0x11] = ((c.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1).toByte(); b[0x12] = c.get(Calendar.DAY_OF_MONTH).toByte(); b[0x13] = (c.get(Calendar.MONTH) + 1).toByte()
        b[0x26] = 6
        poner(b, 0x20, suma(b), 2)
        val fin = System.currentTimeMillis() + ms
        val r = DatagramPacket(ByteArray(1024), 1024)
        while (System.currentTimeMillis() < fin) {
            s.send(DatagramPacket(b, b.size, InetAddress.getByName(todos), puerto))
            try {
                while (true) {
                    r.length = 1024
                    s.receive(r)
                    val d = r.data
                    if (r.length < 0x40) continue
                    val tipo = leer(d, 0x34, 2)
                    if (tipo in VIEJOS || tipo in NUEVOS) return Emisor(r.address.hostAddress!!, d.copyOfRange(0x3A, 0x40), tipo, r.length > 0x7F && d[0x7F].toInt() != 0)
                }
            } catch (e: SocketTimeoutException) {
                // Se vuelve a preguntar.
            }
        }
        null
    }

    fun mandar(e: Emisor, boton: ByteArray) { Charla(e).orden(2, boton) }

    /** Espera a que le apunten con un control y aprieten un botón. null si no llegó nada en [ms] o si [sigue] dice que no. */
    fun aprender(e: Emisor, ms: Long, sigue: () -> Boolean): ByteArray? {
        val x = Charla(e)
        x.orden(3)
        val fin = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < fin && sigue()) {
            Thread.sleep(700)
            try {
                // El primer byte dice de qué es: 0x26, infrarrojo.
                val b = x.orden(4)
                if (b.size > 4 && b[0].toInt() == 0x26) return b.copyOf(minOf(b.size, leer(b, 2, 2) + 4))
            } catch (_: Todavia) {
            }
        }
        return null
    }

    /** El aparato contestó, pero con un «no» (al aprender: todavía no le llegó nada). */
    class Todavia(n: Int) : IOException("contestó $n")

    private class Charla(private val e: Emisor) {
        private var llave = LLAVE
        private var id = 0
        private var cuenta = Random.nextInt(0x8000, 0xFFFF)

        init {
            val b = ByteArray(0x50)
            for (i in 0x04 until 0x14) b[i] = 0x31
            b[0x1E] = 1; b[0x2D] = 1
            "Ziota".toByteArray().copyInto(b, 0x30)
            val r = enviar(0x65, b)
            id = leer(r, 0, 4)
            llave = r.copyOfRange(4, 0x14)
        }

        fun orden(n: Int, datos: ByteArray = ByteArray(0)): ByteArray {
            val corto = ByteArray(4).also { poner(it, 0, n, 4) } + datos
            if (e.tipo in VIEJOS) return enviar(0x6A, corto).let { it.copyOfRange(minOf(4, it.size), it.size) }
            val r = enviar(0x6A, ByteArray(2).also { poner(it, 0, corto.size, 2) } + corto)
            return if (r.size < 6) ByteArray(0) else r.copyOfRange(6, (leer(r, 0, 2) + 2).coerceIn(6, r.size))
        }

        private fun enviar(tipo: Int, datos: ByteArray): ByteArray {
            cuenta = (cuenta + 1 or 0x8000) and 0xFFFF
            val cab = ByteArray(0x38)
            bytes("5aa5aa555aa5aa55").copyInto(cab)
            poner(cab, 0x24, e.tipo, 2); poner(cab, 0x26, tipo, 2); poner(cab, 0x28, cuenta, 2)
            e.placa.copyInto(cab, 0x2A)
            poner(cab, 0x30, id, 4); poner(cab, 0x34, suma(datos), 2)
            val b = cab + cifrar(Cipher.ENCRYPT_MODE, datos.copyOf((datos.size + 15) / 16 * 16))
            poner(b, 0x20, suma(b), 2)
            DatagramSocket().use { s ->
                s.soTimeout = 1_000
                val r = DatagramPacket(ByteArray(2048), 2048)
                for (vez in 0 until 4) {
                    s.send(DatagramPacket(b, b.size, InetAddress.getByName(e.ip), puerto))
                    try {
                        do { r.length = 2048; s.receive(r) } while (r.length < 0x38 || leer(r.data, 0x28, 2) != cuenta)
                    } catch (x: SocketTimeoutException) { continue }
                    val error = leer(r.data, 0x22, 2)
                    if (error != 0) throw Todavia(error.toShort().toInt())
                    return if (r.length == 0x38) ByteArray(0) else cifrar(Cipher.DECRYPT_MODE, r.data.copyOfRange(0x38, 0x38 + (r.length - 0x38) / 16 * 16))
                }
            }
            throw IOException("El emisor no contesta")
        }

        private fun cifrar(modo: Int, b: ByteArray): ByteArray =
            Cipher.getInstance("AES/CBC/NoPadding").run { init(modo, SecretKeySpec(llave, "AES"), IvParameterSpec(VECTOR)); doFinal(b) }
    }

    private fun suma(b: ByteArray) = b.fold(0xBEAF) { a, x -> a + (x.toInt() and 0xFF) } and 0xFFFF
    private fun poner(b: ByteArray, d: Int, n: Int, cuantos: Int) { for (i in 0 until cuantos) b[d + i] = (n shr (8 * i)).toByte() }
    private fun leer(b: ByteArray, d: Int, cuantos: Int) = (0 until cuantos).sumOf { (b[d + it].toInt() and 0xFF) shl (8 * it) }
    private fun bytes(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
