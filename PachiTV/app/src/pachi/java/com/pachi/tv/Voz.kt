package com.pachi.tv

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * «Ok Google, prendé la computadora». Google Home le avisa a Sinric Pro (sinric.pro) y Sinric Pro le avisa a esta tele, que
 * manda la señal de [Pcs.prender] (o, para apagarla, la orden de [Apagar]). La tele se conecta para afuera y queda escuchando: no se abre nada en la casa.
 *
 * Las claves y a qué computadora corresponde cada una llegan desde la app del celular (ver [Puente]). Sin claves, no hace nada.
 * Lo mantiene vivo [InicioService], así que hace falta que el botón Inicio de Ziota esté activado.
 */
@SuppressLint("StaticFieldLeak") // Guarda el contexto de la aplicación, que vive lo mismo que ella.
object Voz {
    private const val CLAVE = "voz_clave"
    private const val SECRETO = "voz_secreto"

    // Se cambian solo en las pruebas.
    internal var servidor = "ws.sinric.pro"
    internal var puerto = 443
    internal var segura = true
    internal var prender: (Pcs.Pc) -> Boolean = { Pcs.prender(it) }
    @Volatile private var codigos: Map<String, String> = emptyMap()

    /** Lo que ve el celular: «apagada», «conectando», «conectada», «rechazada» (claves mal) o «sin internet». */
    @Volatile var estado = "apagada"
        private set
    /** Si [InicioService] está prendido: sin él, el sistema la corta al rato. */
    @Volatile var conServicio = false
    @Volatile private var hilo: Thread? = null
    @Volatile private var enchufe: Socket? = null
    private val azar = SecureRandom()

    fun guardar(c: Context, clave: String, secreto: String) {
        c.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().putString(CLAVE, clave).putString(SECRETO, secreto).commit()
    }

    /** Arranca, o vuelve a arrancar con lo último que se guardó. */
    @Synchronized
    fun arrancar(contexto: Context) {
        parar()
        val c = contexto.applicationContext ?: contexto
        val p = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)
        val clave = p.getString(CLAVE, "").orEmpty()
        val secreto = p.getString(SECRETO, "").orEmpty()
        val pcs = Pcs.porVoz(c)
        if (clave.isBlank() || secreto.isBlank() || pcs.isEmpty()) return
        codigos = Apagar.codigos(c)
        estado = "conectando"
        val nuevo = Thread({ quedarse(c, clave, secreto, pcs) }, "voz").apply { isDaemon = true }
        hilo = nuevo // Antes de prenderlo: lo primero que hace es mirar si sigue siendo él.
        nuevo.start()
    }

    @Synchronized
    fun parar() {
        val h = hilo
        hilo = null
        h?.interrupt()
        try { enchufe?.close() } catch (e: IOException) {}
        enchufe = null
        estado = "apagada"
    }

    private fun sigue() = hilo === Thread.currentThread()
    private fun decir(e: String) = synchronized(this) { if (sigue()) estado = e }

    private fun quedarse(c: Context, clave: String, secreto: String, pcs: Map<String, Pcs.Pc>) {
        // Con la tele en reposo, que el procesador y el Wi-Fi no se duerman del todo: si no, el aviso no llega.
        val despierta = try { (c.getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ziota:voz") } catch (e: Exception) { null }
        @Suppress("DEPRECATION")
        val wifi = try { (c.getSystemService(Context.WIFI_SERVICE) as WifiManager).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "ziota:voz") } catch (e: Exception) { null }
        try {
            try { despierta?.acquire(); wifi?.acquire() } catch (e: Exception) { Log.w("Ziota", "Voz: sin permiso para quedarse despierta", e) }
            var espera = 5_000L
            while (sigue()) {
                var conecto = false
                try {
                    escuchar(clave, secreto, pcs) { conecto = true; decir("conectada") }
                } catch (e: Rechazada) {
                    decir("rechazada")
                    espera = 300_000
                    Log.w("Ziota", "Voz: Sinric Pro no aceptó la conexión: ${e.message}")
                } catch (e: Exception) {
                    if (sigue()) Log.w("Ziota", "Voz: se cortó: $e")
                    decir("sin internet")
                }
                if (!sigue()) return
                if (conecto) espera = 5_000
                Thread.sleep(espera)
                espera = minOf(espera * 2, 60_000)
            }
        } catch (e: InterruptedException) {
            // La pararon.
        } finally {
            try { if (despierta?.isHeld == true) despierta.release() } catch (e: Exception) {}
            try { if (wifi?.isHeld == true) wifi.release() } catch (e: Exception) {}
        }
    }

    private class Rechazada(m: String) : IOException(m)

    // ---------- La conexión (WebSocket, RFC 6455) ----------

    private fun escuchar(clave: String, secreto: String, pcs: Map<String, Pcs.Pc>, alConectar: () -> Unit) {
        val directo = Socket()
        synchronized(this) { if (!sigue()) return; enchufe = directo }
        directo.use {
            directo.connect(InetSocketAddress(servidor, puerto), 15_000)
            directo.soTimeout = 15_000
            val s = if (!segura) directo else ((SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(directo, servidor, puerto, true) as SSLSocket).also {
                it.startHandshake()
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(servidor, it.session)) throw IOException("El certificado no es de $servidor")
            }
            val entrada = DataInputStream(BufferedInputStream(s.getInputStream()))
            saludar(s, entrada, clave, pcs.keys)

            // Las claves están bien recién cuando manda algo (lo primero es la hora). Si corta sin decir nada, no las aceptó.
            var acepto = false
            val aceptar = { if (!acepto) { acepto = true; s.soTimeout = 60_000; alConectar() } }
            val juntado = ByteArrayOutputStream()
            var callada = 0
            while (sigue()) {
                val primero = try { entrada.readUnsignedByte() } catch (e: java.io.EOFException) { throw if (acepto) e else Rechazada("cortó apenas entró") } catch (e: SocketTimeoutException) {
                    if (!acepto) { aceptar(); continue }
                    // Un minuto sin noticias: se le pregunta si sigue ahí. A la segunda, se conecta de nuevo.
                    if (++callada > 1) throw e
                    mandar(s, 9, ByteArray(0))
                    continue
                }
                callada = 0
                if (!acepto && primero and 0x0F == 8) throw Rechazada("cortó apenas entró")
                aceptar()
                val segundo = entrada.readUnsignedByte()
                val largo = when (val n = segundo and 0x7F) { 126 -> entrada.readUnsignedShort().toLong(); 127 -> entrada.readLong(); else -> n.toLong() }
                if (segundo and 0x80 != 0 || largo < 0 || largo + juntado.size() > 256 * 1024) throw IOException("Mensaje inválido")
                val datos = ByteArray(largo.toInt()).also { entrada.readFully(it) }
                when (primero and 0x0F) {
                    0, 1 -> {
                        juntado.write(datos)
                        if (primero and 0x80 != 0) {
                            val texto = juntado.toString("UTF-8")
                            juntado.reset()
                            atender(texto, secreto, pcs)?.let { mandar(s, 1, it.toByteArray()) }
                        }
                    }
                    8 -> { mandar(s, 8, datos.copyOf(minOf(2, datos.size))); return }
                    9 -> mandar(s, 10, datos)
                }
            }
        }
    }

    private fun saludar(s: Socket, entrada: DataInputStream, clave: String, aparatos: Set<String>) {
        val llave = Base64.encodeToString(ByteArray(16).also { azar.nextBytes(it) }, Base64.NO_WRAP)
        s.getOutputStream().apply {
            write(("GET / HTTP/1.1\r\nHost: $servidor\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: $llave\r\nSec-WebSocket-Version: 13\r\n" +
                "appkey: $clave\r\ndeviceids: ${aparatos.joinToString(";")}\r\nplatform: Android\r\nSDKVersion: 1.0.0\r\n\r\n").toByteArray())
            flush()
        }
        val respuesta = StringBuilder()
        while (!respuesta.endsWith("\r\n\r\n")) {
            if (respuesta.length > 16_384) throw IOException("Respuesta demasiado larga")
            respuesta.append(entrada.readUnsignedByte().toChar())
        }
        val renglones = respuesta.lines()
        val codigo = renglones[0].split(' ').getOrNull(1)?.toIntOrNull() ?: 0
        if (codigo in 400..499 && codigo != 408 && codigo != 429) throw Rechazada(renglones[0])
        val firma = Base64.encodeToString(MessageDigest.getInstance("SHA-1").digest((llave + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()), Base64.NO_WRAP)
        val dicha = renglones.firstOrNull { it.startsWith("Sec-WebSocket-Accept:", ignoreCase = true) }?.substringAfter(':')?.trim()
        if (codigo != 101 || dicha != firma) throw IOException(renglones[0])
    }

    private fun mandar(s: Socket, tipo: Int, datos: ByteArray) {
        val mascara = ByteArray(4).also { azar.nextBytes(it) }
        val b = ByteArrayOutputStream(datos.size + 14)
        b.write(0x80 or tipo)
        when {
            datos.size < 126 -> b.write(0x80 or datos.size)
            datos.size < 65_536 -> { b.write(0x80 or 126); b.write(datos.size shr 8); b.write(datos.size and 0xFF) }
            else -> throw IOException("Mensaje demasiado largo")
        }
        b.write(mascara)
        datos.forEachIndexed { i, x -> b.write(x.toInt() xor mascara[i % 4].toInt()) }
        s.getOutputStream().apply { write(b.toByteArray()); flush() }
    }

    // ---------- Los pedidos de Sinric Pro ----------

    internal fun firmar(texto: String, secreto: String): String {
        val m = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secreto.toByteArray(), "HmacSHA256")) }
        return Base64.encodeToString(m.doFinal(texto.toByteArray()), Base64.NO_WRAP)
    }

    /** null si la PC aceptó. Google no espera mucho: si en 4 segundos no contestó, es que está apagada o sin internet. */
    private fun apagar(pc: Pcs.Pc): String? {
        val codigo = codigos[pc.mac] ?: return "Falta cargar su código de apagado"
        return when (Apagar.mandar(codigo, "shutdown", 4_000)) {
            Apagar.Respuesta.BIEN -> null
            // Con dos teles en casa el pedido le llega a las dos: la que llega segunda recibe un «no» porque ya se está apagando.
            Apagar.Respuesta.MAL -> if (Apagar.yaSeApaga(codigo)) null else "La computadora no aceptó"
            else -> "La computadora no contesta"
        }
    }

    /** Qué contestar, o null si no hay nada que contestar. Lo que no viene firmado con el secreto se ignora. */
    internal fun atender(texto: String, secreto: String, pcs: Map<String, Pcs.Pc>): String? {
        val pedido = try { JSONObject(texto) } catch (e: Exception) { return null }
        val p = pedido.optJSONObject("payload") ?: return null // Al conectar manda la hora: no es un pedido.
        // La firma es de los bytes tal como llegaron, no de volver a escribirlos.
        val desde = texto.indexOf("\"payload\":") + 10
        val hasta = texto.indexOf(",\"signature\"", desde)
        val firma = pedido.optJSONObject("signature")?.optString("HMAC").orEmpty()
        if (desde < 10 || hasta < desde || !MessageDigest.isEqual(firmar(texto.substring(desde, hasta), secreto).toByteArray(), firma.toByteArray())) {
            Log.w("Ziota", "Voz: llegó un pedido con la firma mal")
            return null
        }
        if (p.optString("type") != "request") return null
        val pc = pcs[p.optString("deviceId")]
        val estado = p.optJSONObject("value")?.optString("state").orEmpty()
        val error = when {
            pc == null -> "No es de esta tele"
            p.optString("action") != "setPowerState" -> "Solo sirve para prender y apagar"
            estado.equals("Off", ignoreCase = true) -> apagar(pc)
            !estado.equals("On", ignoreCase = true) -> "No se entiende el pedido"
            !(try { prender(pc) } catch (e: Exception) { false }) -> "No se pudo mandar la señal"
            else -> null
        }
        Log.i("Ziota", "Voz: ${pc?.nombre ?: "?"} ${error ?: estado}")
        val respuesta = JSONObject()
            .put("action", p.optString("action")).put("clientId", p.optString("clientId")).put("createdAt", System.currentTimeMillis() / 1000)
            .put("deviceId", p.optString("deviceId")).put("message", error ?: "OK").put("replyToken", p.optString("replyToken"))
            .put("scope", "device").put("success", error == null).put("type", "response")
            .put("value", if (error == null) JSONObject().put("state", estado) else JSONObject()).toString()
        return "{\"header\":{\"payloadVersion\":2,\"signatureVersion\":1},\"payload\":$respuesta,\"signature\":{\"HMAC\":\"${firmar(respuesta, secreto)}\"}}"
    }
}
