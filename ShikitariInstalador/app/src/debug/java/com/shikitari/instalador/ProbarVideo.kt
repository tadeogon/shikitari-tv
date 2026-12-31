package com.shikitari.instalador

import android.media.MediaCodec
import com.shikitari.instalador.ui.RecetaVideo
import com.shikitari.instalador.ui.VideoTv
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
        for (modo in listOf("tal cual", "solo la receta", "solo las llaves", "como la app", "receta y repetir la imagen")) try {
            val dec = if (a.size > 1) MediaCodec.createByCodecName(a[1]) else MediaCodec.createDecoderByType("video/avc")
            val receta = modo != "tal cual" && modo != "solo las llaves"
            val llaves = modo == "como la app" || modo == "solo las llaves"
            // Sin las llaves de Qualcomm se le esconde el nombre: queda solo el pedido común.
            dec.configure(RecetaVideo.formato(960, 540, if (llaves) dec.name else dec.name.take(3)), null, null, 0)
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
            fun meter(t: ByteArray, antes: ByteArray = byteArrayOf()) {
                val tipo = t[0].toInt() and 31
                val i = dec.dequeueInputBuffer(1_000_000)
                val b = dec.getInputBuffer(i)!!
                b.clear(); b.put(antes); b.put(byteArrayOf(0, 0, 0, 1)); b.put(if (tipo == 7 && receta) RecetaVideo.sinEspera(t) else t)
                if (tipo == 5 || tipo == 1) { if (imagenes++ == 0) entro = System.currentTimeMillis() }
                dec.queueInputBuffer(i, 0, b.position(), System.nanoTime() / 1000, if (tipo == 7 || tipo == 8) MediaCodec.BUFFER_FLAG_CODEC_CONFIG else 0)
            }
            for (t in trozos) {
                meter(t)
                if (imagenes == 1) {
                    sacar(400)
                    if (modo.endsWith("repetir la imagen")) for (vez in 1..4) if (salieron == 0) { meter(t, VideoTv.OTRA_IMAGEN); sacar(150) }
                    sacar(600)
                    println("$modo (${dec.name}): con una sola imagen salieron $salieron, la primera a los $primera ms")
                } else if (imagenes > 1) sacar(20)
            }
            sacar(400)
            println("$modo: entraron $imagenes, salieron $salieron")
            dec.stop(); dec.release()
        } catch (e: Exception) { println("$modo: $e") }
        exitProcess(0)
    }
}
