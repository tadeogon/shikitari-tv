package com.pachi.tv

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * El volumen de la tele Samsung por el Wi-Fi de casa. Un Fire Stick conectado por HDMI no puede cambiarlo, y su control lo hace
 * por infrarrojo: hay que apuntarle a la tele. La primera vez la tele pregunta si deja manejarla y después se acuerda.
 * La conexión es la misma que usa la app del celular (SamsungTv.kt del instalador), con permiso propio.
 */
class SamsungTv private constructor(private val c: Context) {

    private val prefs = c.getSharedPreferences("samsung", Context.MODE_PRIVATE)
    private var socket: SSLSocket? = null
    private var conectadaA = ""
    private var ultimoUso = 0L
    private val hilo = Executors.newSingleThreadExecutor()
    private val enCola = AtomicInteger()
    @Volatile private var buscadaA = 0L

    /** Dónde está la tele, si la última vez contestó. Mientras sea null, los botones del control siguen su camino de siempre. */
    @Volatile private var donde: String? = null

    /** El interruptor de «Mi casa». */
    var usar: Boolean
        get() = prefs.getBoolean("usar", true)
        set(si) { prefs.edit().putBoolean("usar", si).apply(); if (!si) { donde = null; hilo.execute { cerrar() } } }

    /** Solo un Fire Stick que suena por la tele: los demás manejan su volumen. */
    fun sirve() = usar && Sistema.esFireTv && !Sistema.suenaPorBluetooth(c.getSystemService(Context.AUDIO_SERVICE) as AudioManager)

    /** Ya dio permiso y contesta: se le puede mandar sin preguntar nada. */
    fun lista() = donde != null && sirve()

    fun yaDioPermiso() = prefs.getString("ultima", null)?.let { conPermiso(it) } == true

    /** Busca una tele que ya haya dado permiso, para tenerla lista. No muestra nada en la pantalla. */
    fun preparar() {
        if (donde != null || !yaDioPermiso() || !sirve()) return
        val ahora = SystemClock.elapsedRealtime()
        if (buscadaA != 0L && ahora - buscadaA < 60_000) return
        buscadaA = ahora
        hilo.execute { try { donde = buscar()?.takeIf { conPermiso(it) } } catch (e: Exception) { Log.w("Ziota", "Samsung: ${e.message}") } }
    }

    enum class Fin { BIEN, NO_ESTA, SIN_PERMISO, NO_CONTESTA }

    /**
     * Aprieta una tecla de la tele (KEY_VOLUP, KEY_VOLDOWN o KEY_MUTE). Con el botón apretado no se amontonan: al soltar, para
     * enseguida. [alPedir]: la tele va a preguntar en la pantalla. Los avisos llegan desde atrás.
     */
    fun apretar(tecla: String, alPedir: () -> Unit = {}, fin: (Fin) -> Unit = {}) {
        if (enCola.get() >= 2) return
        enCola.incrementAndGet()
        hilo.execute {
            fin(try {
                val ip = donde ?: buscar()
                if (ip == null) Fin.NO_ESTA else {
                    if (!conPermiso(ip)) alPedir()
                    tecla(ip, tecla)
                    donde = ip
                    Fin.BIEN
                }
            } catch (e: SinPermiso) {
                donde = null
                Fin.SIN_PERMISO
            } catch (e: Exception) {
                Log.w("Ziota", "Samsung: ${e.message}")
                donde = null
                cerrar()
                Fin.NO_CONTESTA
            } finally {
                enCola.decrementAndGet()
            })
        }
    }

    private fun miIp(): String? = NetworkInterface.getNetworkInterfaces()?.asSequence().orEmpty()
        .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }.flatMap { it.inetAddresses.asSequence() }
        .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress

    private fun buscar(): String? = (vecina ?: miIp())?.let(::buscar)

    class SinPermiso : IOException("la tele no dio permiso")

    private fun conPermiso(ip: String) = prefs.contains("permiso_$ip")

    /** La Samsung de la misma red que [ipVecina], o null. Se acuerda de la última. */
    private fun buscar(ipVecina: String): String? {
        val red = ipVecina.substringBeforeLast('.', "")
        if (red.isBlank()) return null
        val antes = prefs.getString("ultima", null)
        if (antes != null && esSamsung(antes)) return antes
        val hilos = Executors.newFixedThreadPool(64)
        try {
            val encontrada = hilos.invokeAll((1..254).map { n -> Callable { "$red.$n".takeIf { esSamsung(it) } } }, 12, TimeUnit.SECONDS)
                .firstNotNullOfOrNull { runCatching { it.get() }.getOrNull() } ?: return null
            val permiso = antes?.let { prefs.getString("permiso_$it", null) }
            // El router le cambió la dirección: es la misma tele, con el mismo permiso.
            prefs.edit().apply { if (permiso != null) remove("permiso_$antes").putString("permiso_$encontrada", permiso) }.putString("ultima", encontrada).apply()
            return encontrada
        } finally {
            hilos.shutdownNow()
        }
    }

    private fun esSamsung(ip: String): Boolean = try {
        Socket().use { s ->
            s.connect(InetSocketAddress(ip, puerto), 1500)
            s.soTimeout = 2000
            s.getOutputStream().write("GET /api/v2/ HTTP/1.1\r\nHost: $ip:$puerto\r\nConnection: close\r\n\r\n".toByteArray())
            val b = ByteArray(4096)
            var texto = ""
            while (texto.length < 4096 && "TokenAuthSupport" !in texto) {
                val n = s.getInputStream().read(b)
                if (n < 0) break
                texto += String(b, 0, n)
            }
            "TokenAuthSupport" in texto
        }
    } catch (e: Exception) {
        false
    }

    /** Aprieta una tecla de la tele (por ejemplo KEY_VOLUP). */
    @Synchronized
    private fun tecla(ip: String, tecla: String) {
        val viva = socket != null && conectadaA == ip && System.currentTimeMillis() - ultimoUso < 15_000
        if (!viva) conectar(ip)
        val orden = """{"method":"ms.remote.control","params":{"Cmd":"Click","DataOfCmd":"$tecla","Option":"false","TypeOfRemote":"SendRemoteKey"}}"""
        try {
            mandar(orden)
        } catch (e: IOException) {
            conectar(ip)
            mandar(orden)
        }
        ultimoUso = System.currentTimeMillis()
    }

    @Synchronized
    private fun cerrar() {
        try { socket?.close() } catch (_: Exception) {}
        socket = null
    }

    private fun conectar(ip: String) {
        cerrar()
        val base = Socket()
        base.connect(InetSocketAddress(ip, puerto + 1), 3000)
        val s = tlsDeLaTele().createSocket(base, ip, puerto + 1, true) as SSLSocket
        try {
            // Si va a preguntar en la pantalla, hay que dar tiempo a contestarle.
            s.soTimeout = if (conPermiso(ip)) 8_000 else 35_000
            s.startHandshake()
            val nombre = Base64.encodeToString("Ziota".toByteArray(), Base64.NO_WRAP or Base64.URL_SAFE)
            val permiso = prefs.getString("permiso_$ip", null)
            val camino = "/api/v2/channels/samsung.remote.control?name=$nombre" + if (permiso.isNullOrBlank()) "" else "&token=$permiso"
            val llave = Base64.encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) }, Base64.NO_WRAP)
            s.outputStream.write(
                ("GET $camino HTTP/1.1\r\nHost: $ip:${puerto + 1}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                    "Sec-WebSocket-Key: $llave\r\nSec-WebSocket-Version: 13\r\n\r\n").toByteArray(),
            )
            val entrada = s.inputStream
            if (" 101 " !in leerCabecera(entrada).lineSequence().first()) throw IOException("la tele no abrió el control")
            while (true) {
                val json = try { JSONObject(leerMensaje(entrada)) } catch (e: SocketTimeoutException) {
                    // Está preguntando en la pantalla y nadie contestó: el permiso que había ya no vale.
                    prefs.edit().remove("permiso_$ip").apply()
                    throw SinPermiso()
                }
                when (json.optString("event")) {
                    "ms.channel.connect" -> {
                        val nuevo = json.optJSONObject("data")?.optString("token").orEmpty()
                        if (nuevo.isNotBlank() || !conPermiso(ip)) prefs.edit().putString("permiso_$ip", nuevo).apply()
                        break
                    }
                    "ms.channel.unauthorized", "ms.channel.timeOut" -> {
                        prefs.edit().remove("permiso_$ip").apply()
                        throw SinPermiso()
                    }
                }
            }
            socket = s
            conectadaA = ip
        } catch (e: Exception) {
            try { s.close() } catch (_: Exception) {}
            throw e
        }
    }

    private fun leerCabecera(entrada: InputStream): String {
        val sb = StringBuilder()
        while (!sb.endsWith("\r\n\r\n")) {
            val c = entrada.read()
            if (c < 0 || sb.length > 16_384) throw IOException("la tele cortó la conexión")
            sb.append(c.toChar())
        }
        return sb.toString()
    }

    /** Lee un mensaje de texto de la tele (salteando los de control). */
    private fun leerMensaje(entrada: InputStream): String {
        fun byte(): Int = entrada.read().also { if (it < 0) throw IOException("la tele cortó la conexión") }
        val texto = ByteArrayOutputStream()
        while (true) {
            val b0 = byte()
            val b1 = byte()
            var largo = (b1 and 0x7f).toLong()
            if (largo == 126L) largo = ((byte() shl 8) or byte()).toLong()
            else if (largo == 127L) { largo = 0; repeat(8) { largo = (largo shl 8) or byte().toLong() } }
            if (largo < 0 || largo > 1_000_000) throw IOException("mensaje inválido")
            val datos = ByteArray(largo.toInt())
            var i = 0
            while (i < datos.size) {
                val n = entrada.read(datos, i, datos.size - i)
                if (n < 0) throw IOException("la tele cortó la conexión")
                i += n
            }
            when (b0 and 0x0f) {
                0x8 -> throw IOException("la tele cortó la conexión")
                0x0, 0x1 -> {
                    texto.write(datos)
                    if (b0 and 0x80 != 0) return texto.toString(Charsets.UTF_8.name())
                }
            }
        }
    }

    private fun mandar(texto: String) {
        val s = socket ?: throw IOException("sin conexión")
        val datos = texto.toByteArray()
        val mascara = ByteArray(4).also { SecureRandom().nextBytes(it) }
        val salida = ByteArrayOutputStream()
        salida.write(0x81)
        if (datos.size < 126) {
            salida.write(0x80 or datos.size)
        } else {
            salida.write(0x80 or 126)
            salida.write(datos.size shr 8)
            salida.write(datos.size and 0xff)
        }
        salida.write(mascara)
        datos.forEachIndexed { i, b -> salida.write(b.toInt() xor mascara[i % 4].toInt()) }
        s.outputStream.write(salida.toByteArray())
        s.outputStream.flush()
    }

    /** Las Samsung usan un certificado propio que nadie firma; se acepta solo en esta conexión, dentro de casa. */
    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private fun tlsDeLaTele() = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, tipo: String) {}
            override fun checkServerTrusted(chain: Array<X509Certificate>, tipo: String) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }), SecureRandom())
    }.socketFactory

    companion object {
        internal var puerto = 8001
        /** Para las pruebas: en qué red buscar. */
        internal var vecina: String? = null

        @SuppressLint("StaticFieldLeak") // Es el contexto de la aplicación.
        private var unica: SamsungTv? = null
        @Synchronized fun de(c: Context) = unica ?: SamsungTv(c.applicationContext).also { unica = it }
    }
}
