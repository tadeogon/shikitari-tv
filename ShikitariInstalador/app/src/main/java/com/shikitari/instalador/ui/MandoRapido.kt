package com.shikitari.instalador.ui

import io.github.muntashirakon.adb.Canales
import com.shikitari.instalador.ConexionTv
import io.github.muntashirakon.adb.AdbStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.Executors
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
class MandoRapido(private val tv: ConexionTv) {
    private class Abierto(val tele: String, val canal: AdbStream, val salida: OutputStream)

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
            if (contesta(c)) {
                abierto = Abierto(ip, c, c.openOutputStream())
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

    /** El ayudante saluda con «listo» cuando puede recibir teclas. */
    private fun contesta(c: AdbStream): Boolean {
        val tarea = Executors.newSingleThreadExecutor()
        return try {
            tarea.submit<Boolean> {
                val entrada = Canales.entrada(c)
                val texto = StringBuilder()
                val trozo = ByteArray(256)
                while (texto.length < 2000 && !texto.contains("listo")) {
                    val n = entrada.read(trozo)
                    if (n < 0) break
                    texto.append(String(trozo, 0, n))
                }
                texto.contains("listo")
            }.get(12, TimeUnit.SECONDS)
        } catch (e: Exception) {
            false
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

    fun cerrar() {
        val a = abierto ?: return
        abierto = null
        runCatching { a.canal.close() }
    }

    /** Para siempre: se cierra la app. */
    fun apagar() {
        hilo.shutdownNow()
        Thread { cerrar() }.start() // se despide de la tele por la red, y eso no se puede hacer desde la pantalla
    }

    private companion object {
        /** Cada cuántos segundos se avisa. */
        const val LATIDO = 4L
        const val SIGO_ACA = "."
    }
}
