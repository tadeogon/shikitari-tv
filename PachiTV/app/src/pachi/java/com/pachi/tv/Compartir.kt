package com.pachi.tv

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import org.json.JSONObject
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Las teles de la casa se pasan solas los botones del BroadLink, por el Wi-Fi: lo que se agrega o se borra en una aparece en la
 * otra. Van cifrados con algo que ya tienen las dos: la clave de la voz o la de un aparato de Smart Life. Una tele de otra
 * casa, o sin esas claves, no los entiende.
 *
 * «hola» lleva un resumen de lo que tengo. Quien tenga otra cosa contesta con sus botones y pide los míos.
 */
class Compartir(private val c: Context, private val escucho: Int = PUERTO, private val hablo: Int = PUERTO, private val todos: String = "255.255.255.255") {
    @Volatile private var hilo: Thread? = null
    @Volatile private var enchufe: DatagramSocket? = null
    /** Avisa que llegó algo nuevo de la otra tele. Viene desde atrás. */
    @Volatile var alCambiar: (() -> Unit)? = null

    @Synchronized
    fun arrancar() {
        if (hilo?.isAlive == true) return
        hilo = Thread({ escuchar() }, "compartir").apply { isDaemon = true; start() }
    }

    fun parar() { val h = hilo; hilo = null; enchufe?.close(); h?.interrupt() }

    /** Pregunta si la otra tele tiene algo distinto. Dos veces, por si un aviso se pierde: si ya están iguales, no pasa nada. */
    fun saludar() {
        arrancar()
        Thread({ repeat(2) { mandar(hola(false), todos); Thread.sleep(1_500) } }, "compartir-hola").start()
    }

    private fun hola(vuelta: Boolean) = JSONObject().put("t", "hola").put("h", MiCasa.resumenBotones(c)).put("v", vuelta)

    private fun escuchar() {
        // Sin esto, el Wi-Fi descarta lo que va para todos.
        val permiso = try {
            (c.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).createMulticastLock("ziota:compartir").apply { setReferenceCounted(false); acquire() }
        } catch (e: Exception) { null }
        try {
            while (hilo === Thread.currentThread()) {
                try {
                    DatagramSocket(null).use { s ->
                        enchufe = s
                        s.reuseAddress = true
                        s.bind(InetSocketAddress(escucho))
                        val p = DatagramPacket(ByteArray(TOPE), TOPE)
                        while (hilo === Thread.currentThread()) {
                            p.length = TOPE
                            s.receive(p)
                            try { atender(abrir(p.data.copyOf(p.length)) ?: continue, p.address.hostAddress ?: continue) }
                            catch (e: Exception) { Log.w("Ziota", "Compartir: no se entendió un aviso", e) }
                        }
                    }
                } catch (e: IOException) {
                    if (hilo === Thread.currentThread()) Thread.sleep(10_000)
                }
            }
        } catch (e: InterruptedException) {
            // Lo pararon.
        } finally {
            try { permiso?.release() } catch (e: Exception) { }
        }
    }

    private fun atender(o: JSONObject, quien: String) {
        when (o.optString("t")) {
            "hola" -> {
                if (o.getString("h") == MiCasa.resumenBotones(c)) return
                for (b in MiCasa.todosLosBotones(c)) { mandar(b.put("t", "boton"), quien); Thread.sleep(15) }
                if (!o.optBoolean("v")) mandar(hola(true), quien)
            }
            "boton" -> if (MiCasa.recibirBoton(c, o)) alCambiar?.invoke()
        }
    }

    // ---------- El sobre ----------

    private fun llaves() = MiCasa.secretosDeLaCasa(c).map { SecretKeySpec(MessageDigest.getInstance("SHA-256").digest("ziota-botones:$it".toByteArray()).copyOf(16), "AES") }

    private fun mandar(o: JSONObject, a: String) {
        for (k in llaves()) try {
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val x = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, k, GCMParameterSpec(128, iv)) }
            val b = MARCA + iv + x.doFinal(o.toString().toByteArray())
            DatagramSocket().use { it.broadcast = true; it.send(DatagramPacket(b, b.size, InetAddress.getByName(a), hablo)) }
        } catch (e: IOException) {
            Log.w("Ziota", "Compartir: no salió (${e.message})")
        }
    }

    private fun abrir(b: ByteArray): JSONObject? {
        if (b.size < 33 || !b.copyOf(4).contentEquals(MARCA)) return null
        for (k in llaves()) try {
            val x = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, b, 4, 12)) }
            return JSONObject(x.doFinal(b, 16, b.size - 16).decodeToString())
        } catch (e: Exception) {
            // Es de otra llave.
        }
        return null
    }

    companion object {
        private const val PUERTO = 38917
        private const val TOPE = 16_384
        private val MARCA = "ZIO1".toByteArray()

        @android.annotation.SuppressLint("StaticFieldLeak") // Es el contexto de la aplicación.
        private var unico: Compartir? = null
        @Synchronized fun de(c: Context) = unico ?: Compartir(c.applicationContext).also { unico = it }
    }
}
