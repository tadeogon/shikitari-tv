package com.shikitari.instalador.ui

import io.github.muntashirakon.adb.Canales
import com.shikitari.instalador.ConexionTv
import io.github.muntashirakon.adb.AdbStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * El camino rápido para las teclas del control.
 *
 * Con el comando común (`input keyevent`) la tele abre y cierra un programa por cada tecla: en un Fire Stick es casi
 * medio segundo. Ziota 2 trae un ayudante (Mando) que queda abierto mientras se usa el control y recibe las teclas al
 * instante. Si la tele no lo tiene, [mandar] devuelve false y se usa el comando común.
 *
 * Se usa siempre desde el mismo hilo (el de las teclas).
 */
class MandoRapido(private val tv: ConexionTv) {
    private var canal: AdbStream? = null
    private var salida: OutputStream? = null
    private var tele = ""
    /** Teles donde no anduvo: no se insiste. */
    private val sinMando = HashSet<String>()

    fun preparar(ip: String): Boolean {
        if (ip == tele && salida != null && canal?.isClosed == false) return true
        cerrar()
        if (ip in sinMando) return false
        try {
            val c = tv.abrirCanal("P=\$(pm path com.pachi.tv | head -n 1 | cut -d: -f2); [ -n \"\$P\" ] && CLASSPATH=\$P exec app_process /system/bin com.pachi.tv.Mando")
            if (!contesta(c)) {
                runCatching { c.close() }
                sinMando += ip
                return false
            }
            canal = c
            salida = c.openOutputStream()
            tele = ip
            return true
        } catch (e: Exception) {
            return false
        }
    }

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
            }.get(4, TimeUnit.SECONDS)
        } catch (e: Exception) {
            false
        } finally {
            tarea.shutdownNow()
        }
    }

    fun mandar(ip: String, teclas: List<String>): Boolean {
        val s = salida
        if (ip != tele || s == null || canal?.isClosed != false) return false
        return try {
            s.write((teclas.joinToString("\n") + "\n").toByteArray())
            s.flush()
            true
        } catch (e: IOException) {
            cerrar()
            false
        }
    }

    fun cerrar() {
        val c = canal
        canal = null
        salida = null
        tele = ""
        if (c != null) runCatching { c.close() }
    }
}
