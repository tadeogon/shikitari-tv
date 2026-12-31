package com.shikitari.instalador

import android.media.MediaCodec
import android.media.MediaFormat
import com.shikitari.instalador.ui.RecetaVideo
import java.io.File
import kotlin.system.exitProcess

/**
 * Prueba en un celular de verdad, sin instalar nada, cuánto tarda su decodificador en mostrar la primera imagen de una
 * tele quieta: le da solo esa imagen y espera. Con adb, y un video sacado de la tele con
 * «screenrecord --output-format=h264 --size 960x540 --bit-rate 2000000 --time-limit 4 -»:
 *
 *   adb push app-debug.apk /data/local/tmp/prueba.apk ; adb push tele.h264 /data/local/tmp/
 *   adb shell CLASSPATH=/data/local/tmp/prueba.apk app_process / com.shikitari.instalador.ProbarVideo /data/local/tmp/tele.h264
 *
 * De segundo se le puede pasar el nombre de otro decodificador (los que hay: dumpsys media.player).
 */
object ProbarVideo {
    @JvmStatic
    fun main(a: Array<String>) {
        val datos = File(a[0]).readBytes()
        val cortes = (0 until datos.size - 3).filter { datos[it].toInt() == 0 && datos[it + 1].toInt() == 0 && datos[it + 2].toInt() == 1 }
        val trozos = cortes.mapIndexed { k, d -> datos.copyOfRange(d + 3, if (k + 1 < cortes.size) cortes[k + 1] - (if (datos[cortes[k + 1] - 1].toInt() == 0) 1 else 0) else datos.size) }
        println("trozos: " + trozos.joinToString(" ") { "${it[0].toInt() and 31}(${it.size})" }.take(200))
        for ((nombre, cambiar, qualcomm) in listOf(Triple("tal cual", false, false), Triple("con la receta cambiada", true, false), Triple("cambiada, y las llaves de Qualcomm", true, true))) try {
            val dec = if (a.size > 1) MediaCodec.createByCodecName(a[1]) else MediaCodec.createDecoderByType("video/avc")
            val f = MediaFormat.createVideoFormat("video/avc", 960, 540)
            if (dec.name.startsWith("c2.")) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1) // Los viejos fallan si no lo conocen.
            if (qualcomm) { f.setInteger("vendor.qti-ext-dec-low-latency.enable", 1); f.setInteger("vendor.qti-ext-dec-picture-order.enable", 1) }
            dec.configure(f, null, null, 0)
            dec.start()
            val info = MediaCodec.BufferInfo()
            var salieron = 0
            var primera = -1L
            var entro = 0L
            fun sacar(ms: Long) {
                val fin = System.currentTimeMillis() + ms
                do {
                    val i = dec.dequeueOutputBuffer(info, 10_000)
                    if (i >= 0) { dec.releaseOutputBuffer(i, false); salieron++; if (primera < 0) primera = System.currentTimeMillis() - entro }
                } while (System.currentTimeMillis() < fin)
            }
            var imagenes = 0
            for (t in trozos) {
                val tipo = t[0].toInt() and 31
                val i = dec.dequeueInputBuffer(1_000_000)
                val b = dec.getInputBuffer(i)!!
                b.clear(); b.put(byteArrayOf(0, 0, 0, 1)); b.put(if (tipo == 7 && cambiar) RecetaVideo.sinEspera(t) else t)
                if (tipo == 5 || tipo == 1) { if (imagenes++ == 0) entro = System.currentTimeMillis() }
                dec.queueInputBuffer(i, 0, b.position(), System.nanoTime() / 1000, if (tipo == 7 || tipo == 8) MediaCodec.BUFFER_FLAG_CODEC_CONFIG else 0)
                if (imagenes == 1) { sacar(1500); println("$nombre (${dec.name}): con una sola imagen salieron $salieron, la primera a los $primera ms") } else if (imagenes > 1) sacar(20)
            }
            sacar(500)
            println("$nombre: entraron $imagenes, salieron $salieron")
            dec.stop(); dec.release()
        } catch (e: Exception) { println("$nombre: $e") }
        exitProcess(0)
    }
}
