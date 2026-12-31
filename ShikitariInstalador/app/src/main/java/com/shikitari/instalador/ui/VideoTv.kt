package com.shikitari.instalador.ui

import io.github.muntashirakon.adb.Canales
import android.media.MediaCodec
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import com.shikitari.instalador.ConexionTv
import io.github.muntashirakon.adb.AdbStream
import java.io.IOException

/**
 * La pantalla de la TV como video en vivo (en vez de una foto por segundo).
 *
 * Cómo funciona:
 * 1. En la TV corre «screenrecord», la grabadora de pantalla que trae Android, mandando el video
 *    comprimido (H.264, 960×540) por la conexión en lugar de guardarlo en un archivo.
 * 2. Acá se corta ese chorro de datos en pedacitos (NAL) y se los pasa al decodificador de video
 *    del celular (MediaCodec), que dibuja directo en [superficie].
 * 3. screenrecord corta solo a los 3 minutos: se vuelve a abrir sin que se note.
 *
 * Si la TV no puede (o falla 3 veces seguidas), avisa con [Estado.FALLO] y la pantalla vuelve a las fotos.
 */
class VideoTv(
    private val tv: ConexionTv,
    private val superficie: Surface,
    private val alCambiar: (Estado) -> Unit,
) {
    enum class Estado { CONECTANDO, EN_VIVO, FALLO }

    @Volatile private var activo = true
    private val hilo = Thread({ bucle() }, "video-tv")

    fun empezar() = hilo.start()

    /**
     * Se llama desde la pantalla, y desde ahí Android no deja mandar nada por la red: el canal lo cierra el hilo del video,
     * que se entera en [QUIETO_MS] como mucho. Si no se cierra, la tele sigue grabando su pantalla para nadie.
     */
    fun parar() { activo = false }

    private fun bucle() {
        var fallos = 0
        alCambiar(Estado.CONECTANDO)
        while (activo) {
            val mostro = try { sesion() } catch (e: Exception) { false }
            if (!activo) break
            if (mostro) {
                fallos = 0
            } else if (++fallos >= 3) {
                alCambiar(Estado.FALLO)
                return
            } else {
                Thread.sleep(700)
            }
        }
    }

    /** Una tanda de video. Devuelve true si llegó a mostrar al menos una imagen. */
    private fun sesion(): Boolean {
        val c = tv.abrirCanal("screenrecord --output-format=h264 --size ${ANCHO}x$ALTO --bit-rate $BITS -")
        val dec = try {
            if (!activo) throw IOException("ya salió")
            MediaCodec.createDecoderByType("video/avc")
        } catch (e: Exception) {
            try { c.close() } catch (_: Exception) {}
            throw e
        }
        var motivo = "salió de la pantalla"
        val mostro = java.util.concurrent.atomic.AtomicBoolean(false)
        val andando = java.util.concurrent.atomic.AtomicBoolean(true)
        val salida = Thread({
            // Saca las imágenes ya decodificadas y las dibuja apenas están (sin esperar a la próxima).
            val info = MediaCodec.BufferInfo()
            while (andando.get()) {
                val i = try { dec.dequeueOutputBuffer(info, 20_000) } catch (e: Exception) { break }
                if (i >= 0) {
                    try { dec.releaseOutputBuffer(i, activo) } catch (e: Exception) { break }
                    if (mostro.compareAndSet(false, true)) alCambiar(Estado.EN_VIVO)
                }
            }
        }, "video-tv-salida")
        try {
            try {
                dec.configure(RecetaVideo.formato(ANCHO, ALTO, dec.name), superficie, null, 0)
            } catch (e: RuntimeException) { // no le gustó algún pedido: sin ninguno
                dec.reset()
                dec.configure(RecetaVideo.formato(ANCHO, ALTO, dec.name, apurado = false), superficie, null, 0)
            }
            dec.start()
            salida.start()

            // Un hilo solo lee de la conexión y deja los trozos en una cola; así acá se puede
            // esperar «un ratito» sin quedar trabado en la lectura.
            val entrada = Canales.entrada(c)
            val cola = java.util.concurrent.LinkedBlockingQueue<ByteArray>()
            val lector = Thread({
                val trozo = ByteArray(64 * 1024)
                while (andando.get()) {
                    val n = try { entrada.read(trozo) } catch (e: IOException) { -1 }
                    if (n < 0) {
                        cola.put(ByteArray(0)) // fin
                        break
                    }
                    if (n > 0) cola.put(trozo.copyOf(n))
                }
            }, "video-tv-lector")
            lector.start()

            var buf = ByteArray(512 * 1024)
            var largo = 0
            var imagenes = 0
            var primera = ByteArray(0)
            var llego = 0L
            var repetida = 0
            while (activo) {
                val nuevo = cola.poll(QUIETO_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
                if (nuevo != null) {
                    if (nuevo.isEmpty()) { // terminó la tanda (los 3 minutos) o se cortó
                        motivo = "la tele lo cerró"
                        break
                    }
                    if (largo + nuevo.size > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, largo + nuevo.size))
                    System.arraycopy(nuevo, 0, buf, largo, nuevo.size)
                    largo += nuevo.size
                }
                // Con la tele quieta llega una sola imagen, y hay decodificadores que se guardan las primeras: se les da la
                // misma hasta que la sueltan. (El del Galaxy la muestra enseguida, ver RecetaVideo.)
                if (imagenes == 1 && !mostro.get() && repetida < 6 && SystemClock.uptimeMillis() > llego + 300 + 150 * repetida) {
                    poner(dec, 0, OTRA_IMAGEN, primera)
                    repetida++
                }
                if (largo == 0) continue
                // Lo que hay que tener siempre: los datos arrancan con 00 00 01. Si no, algo se perdió
                // y la imagen quedaría «pegada»: se reabre el video para empezar limpio.
                if (!empiezaNal(buf, largo)) {
                    if (largo < 4) continue
                    throw IOException("video desfasado")
                }
                // Separar en NAL: cada uno empieza con 00 00 01 (o 00 00 00 01).
                val cortes = inicios(buf, largo)
                // Los que tienen otro detrás están completos. El último, solo si pasaron
                // QUIETO_MS sin que llegue nada (screenrecord manda cada imagen de un tirón).
                val completos = if (nuevo == null) cortes.size else cortes.size - 1
                for (k in 0 until completos) {
                    val desde = cortes[k]
                    val fin = if (k + 1 < cortes.size) cortes[k + 1] else largo
                    val tipo = meter(dec, buf, desde, fin - desde)
                    if ((tipo == 5 || tipo == 1) && imagenes++ == 0) {
                        primera = buf.copyOfRange(desde, fin)
                        llego = SystemClock.uptimeMillis()
                    }
                }
                val resto = if (completos == cortes.size) largo else cortes[completos]
                val quedan = largo - resto
                if (quedan > 0) System.arraycopy(buf, resto, buf, 0, quedan)
                largo = quedan
            }
        } catch (e: IOException) {
            motivo = e.message.orEmpty()
            // Video desfasado o decodificador trabado: se cierra esta tanda y el bucle abre otra limpia.
            // (Si ya se había visto algo, no cuenta como falla.)
        } catch (e: RuntimeException) {
            motivo = e.toString()
            throw e
        } finally {
            Log.i("Video", "Se cierra: $motivo")
            andando.set(false)
            try { c.close() } catch (_: Exception) {}
            try { salida.join(300) } catch (_: InterruptedException) {}
            try { dec.stop() } catch (_: Exception) {}
            try { dec.release() } catch (_: Exception) {}
        }
        return mostro.get()
    }

    /** Posiciones donde empieza cada NAL (contando el 00 de más del código de 4 bytes). */
    private fun inicios(b: ByteArray, largo: Int): List<Int> {
        val r = ArrayList<Int>()
        var i = 0
        while (i + 2 < largo) {
            if (b[i].toInt() == 0 && b[i + 1].toInt() == 0 && b[i + 2].toInt() == 1) {
                r += if (i > 0 && b[i - 1].toInt() == 0) i - 1 else i
                i += 3
            } else {
                i++
            }
        }
        return r
    }

    private fun empiezaNal(b: ByteArray, largo: Int): Boolean =
        largo >= 3 && b[0].toInt() == 0 && b[1].toInt() == 0 &&
            (b[2].toInt() == 1 || (largo >= 4 && b[2].toInt() == 0 && b[3].toInt() == 1))

    /** Le da al decodificador un pedazo del video. Devuelve de qué tipo era. */
    private fun meter(dec: MediaCodec, b: ByteArray, desde: Int, largo: Int): Int {
        if (largo <= 4) return 0
        val cabecera = if (b[desde + 2].toInt() == 1) desde + 3 else desde + 4
        val pedazo = b.copyOfRange(cabecera, desde + largo)
        // 7 = SPS y 8 = PPS: la «receta» del video, que va antes de las imágenes (5 = entera, 1 = lo que cambió).
        val tipo = pedazo[0].toInt() and 0x1f
        poner(dec, if (tipo == 7 || tipo == 8) MediaCodec.BUFFER_FLAG_CODEC_CONFIG else 0, EMPIEZA, if (tipo == 7) RecetaVideo.sinEspera(pedazo) else pedazo)
        return tipo
    }

    private fun poner(dec: MediaCodec, marca: Int, vararg partes: ByteArray) {
        // Nunca se saltea un pedazo: si se pierde uno, la imagen queda rota hasta reabrir.
        val i = dec.dequeueInputBuffer(1_000_000)
        if (i < 0) throw IOException("el decodificador no da abasto")
        val destino = dec.getInputBuffer(i) ?: throw IOException("sin lugar en el decodificador")
        destino.clear()
        for (p in partes) destino.put(p)
        dec.queueInputBuffer(i, 0, destino.position(), System.nanoTime() / 1000, marca)
    }

    companion object {
        const val ANCHO = 960
        const val ALTO = 540
        const val BITS = 2_000_000
        /** Cuánto silencio hace falta para dar por terminada la imagen que está llegando. */
        const val QUIETO_MS = 35L
        private val EMPIEZA = byteArrayOf(0, 0, 0, 1)
        /** Va adelante de una imagen para que el decodificador la tome como otra, aunque sea igual a la anterior. */
        val OTRA_IMAGEN = byteArrayOf(0, 0, 0, 1, 9, 0xF0.toByte())
    }
}
