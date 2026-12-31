package com.shikitari.instalador.ui

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import com.shikitari.instalador.ConexionTv
import io.github.muntashirakon.adb.AdbStream
import io.github.muntashirakon.adb.Canales
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * El camino rápido para las teclas del control.
 *
 * Con el comando común (`input keyevent`) la tele abre y cierra un programa por cada tecla: en un Fire Stick es casi
 * medio segundo. Ziota 2 trae un ayudante (Mando) que queda abierto mientras se usa el control y recibe las teclas al
 * instante. Si la tele no lo tiene, [mandar] devuelve false y se usa el comando común.
 *
 * Mientras está abierto, cada unos segundos se le dice que el celular sigue ahí: si el Wi-Fi los deja incomunicados, el
 * ayudante se da cuenta y lo destraba desde la tele (ver Mando.kt, en Ziota).
 */
class MandoRapido(private val tv: ConexionTv, private val contexto: Context) {
    private class Abierto(val tele: String, val canal: AdbStream, val salida: OutputStream, val sabeSoltar: Boolean)

    @Volatile private var abierto: Abierto? = null
    // Se abre por atrás: con la tele recién prendida tarda, y mientras tanto las teclas van por el comando común.
    private val hilo = Executors.newSingleThreadScheduledExecutor()
    private val abriendo = AtomicBoolean(false)

    /** Donde no anduvo se vuelve a probar, cada vez más espaciado: puede que la tele recién se esté prendiendo. */
    private var noAndaEn = ""
    private var espera = 0L
    private var noAntesDe = 0L

    init {
        hilo.scheduleWithFixedDelay({ abierto?.let { escribir(it, SIGO_ACA) } }, LATIDO, LATIDO, TimeUnit.SECONDS)
    }

    private fun sirve(ip: String) = abierto?.takeIf { it.tele == ip && !it.canal.isClosed }

    /** Lo deja abriéndose, si hace falta. No espera. */
    fun preparar(ip: String) {
        if (sirve(ip) != null || !abriendo.compareAndSet(false, true)) return
        try {
            hilo.execute { try { abrir(ip) } finally { abriendo.set(false) } }
        } catch (e: RejectedExecutionException) { // se está cerrando la app
            abriendo.set(false)
        }
    }

    private fun abrir(ip: String) {
        if (sirve(ip) != null || (ip == noAndaEn && ahora() < noAntesDe)) return
        cerrar()
        try {
            // trap: al cerrarse la conexión la tele mata lo que se abrió por ella, y Mando tiene algo que hacer después.
            val c = tv.abrirCanal("P=\$(pm path com.pachi.tv | head -n 1 | cut -d: -f2); [ -n \"\$P\" ] && trap '' HUP && CLASSPATH=\$P exec app_process /system/bin com.pachi.tv.Mando ${tv.miDireccion}")
            val saludo = saludo(c)
            if (saludo != null) {
                abierto = Abierto(ip, c, c.openOutputStream(), SOLTAR in saludo)
                noAndaEn = ""
                espera = 0
            } else {
                runCatching { c.close() }
                espera = if (ip == noAndaEn) minOf(espera * 3, 300_000) else 10_000
                noAndaEn = ip
                noAntesDe = ahora() + espera
            }
        } catch (e: Exception) {
            // Se cortó la conexión con la tele: al volver se prepara de nuevo.
        }
    }

    private fun ahora() = System.nanoTime() / 1_000_000

    /** El ayudante saluda con «listo» cuando puede recibir teclas, y desde Ziota 2.0.6 agrega que sabe [SOLTAR]. */
    private fun saludo(c: AdbStream) = leer(c, Regex("listo[^\n]*\n"), 12_000)

    /** Espera un renglón de la tele, como mucho [tope] milisegundos. */
    private fun leer(c: AdbStream, renglon: Regex, tope: Long): String? {
        val tarea = Executors.newSingleThreadExecutor()
        return try {
            tarea.submit<String?> {
                val entrada = Canales.entrada(c)
                val texto = StringBuilder()
                val trozo = ByteArray(256)
                while (texto.length < 20_000 && !texto.contains(renglon)) {
                    val n = entrada.read(trozo)
                    if (n < 0) break
                    texto.append(String(trozo, 0, n))
                }
                renglon.find(texto)?.value
            }.get(tope, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            null
        } finally {
            tarea.shutdownNow()
        }
    }

    fun mandar(ip: String, teclas: List<String>): Boolean = sirve(ip)?.let { escribir(it, teclas.joinToString("\n")) } ?: false

    private fun escribir(a: Abierto, texto: String): Boolean = try {
        synchronized(a) {
            a.salida.write((texto + "\n").toByteArray())
            a.salida.flush()
        }
        true
    } catch (e: IOException) {
        if (abierto === a) cerrar()
        false
    }

    private var viendoA = ""
    private var alTerminar: Future<*>? = null

    /**
     * Mientras llega la imagen de la tele [ip], se mandan tanto que el celular arma con ella un enlace directo de Wi-Fi, sin
     * el router en el medio (TDLS). Cuando la imagen termina (null) lo deja abierto más de un minuto, y como ya se duerme de
     * a ratos, una parte de lo que se mandan no llega. Por eso lo sueltan los dos a la vez apenas termina. Antes no sirve:
     * con la imagen andando lo vuelve a armar en un segundo. Y si lo suelta uno solo, el otro le sigue hablando por ahí.
     */
    @Synchronized
    fun viendo(ip: String?) {
        if (ip == null || ip == viendoA) alTerminar?.cancel(false)
        if (ip != null) { viendoA = ip; return }
        val tele = viendoA.ifEmpty { return }
        alTerminar = try { hilo.schedule({ soltarEnlace(tele) }, CALMA, TimeUnit.MILLISECONDS) } catch (e: RejectedExecutionException) { null }
    }

    /** Primero la tele, que contesta si pudo. Recién ahí el celular: si ella no puede, queda como está. */
    private fun soltarEnlace(ip: String) {
        val a = sirve(ip)?.takeIf { it.sabeSoltar } ?: return
        val desde = ahora()
        if (!escribir(a, SOLTAR)) return
        val dijo = leer(a.canal, Regex("(soltado|no se pudo)[^\n]*\n"), 1500)
        Log.i("Enlace", "La tele dijo: ${dijo?.trim() ?: "nada"}, en ${ahora() - desde} ms")
        // Si no contestó pero el canal sigue abierto, lo que se cortó es el Wi-Fi: ella ya lo soltó.
        if (if (dijo == null) a.canal.isClosed else "soltado" !in dijo) return
        try {
            (contexto.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).setTdlsEnabled(InetAddress.getByName(ip), false)
        } catch (e: Exception) {
            // Este celular no deja.
        }
    }

    fun cerrar() {
        val a = abierto ?: return
        abierto = null
        runCatching { a.canal.close() }
    }

    /** Para siempre: se cierra la app. */
    @Synchronized
    fun apagar() {
        val falta = alTerminar?.isDone == false
        hilo.shutdownNow()
        Thread { if (falta) soltarEnlace(viendoA); cerrar() }.start()
    }

    private companion object {
        /** Cada cuántos segundos se avisa. */
        const val LATIDO = 4L
        const val SIGO_ACA = "."
        /** Cuánto se espera desde que terminó la imagen, en milisegundos: que ya no quede nada de ella dando vueltas. */
        const val CALMA = 2000L
        const val SOLTAR = "soltar"
    }
}
