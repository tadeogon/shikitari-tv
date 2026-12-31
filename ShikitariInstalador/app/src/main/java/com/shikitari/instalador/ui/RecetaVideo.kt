package com.shikitari.instalador.ui

import android.media.MediaFormat
import android.os.Build

/**
 * La «receta» del video (SPS): lo primero que manda la tele, con el tamaño y cómo vienen las imágenes.
 *
 * Algunas teles (el Chromecast) no dicen ahí que las imágenes ya llegan en orden. Entonces el decodificador del celular,
 * por las dudas, espera a tener varias antes de mostrar la primera; y con la tele quieta no llega ninguna más: el
 * recuadro quedaba vacío hasta que algo se moviera, y siempre unas imágenes atrasado. Acá se le agrega ese dato
 * (bitstream_restriction: cero imágenes para reordenar), sin tocar nada de lo demás.
 */
object RecetaVideo {

    /**
     * El video tal como se le pide a [decodificador] (su nombre): que muestre cada imagen apenas la tiene. Los de Qualcomm
     * (el del Galaxy) lo entienden con sus propias palabras, y sin eso se guardan siempre una: con la tele quieta, la única.
     */
    fun formato(ancho: Int, alto: Int, decodificador: String, apurado: Boolean = true): MediaFormat {
        val f = MediaFormat.createVideoFormat("video/avc", ancho, alto)
        if (!apurado) return f
        // Los decodificadores viejos fallan si no conocen este pedido.
        if (Build.VERSION.SDK_INT >= 30 && decodificador.startsWith("c2.")) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        if (Build.VERSION.SDK_INT >= 26 && (decodificador.startsWith("c2.qti.") || decodificador.startsWith("OMX.qcom."))) {
            f.setInteger("vendor.qti-ext-dec-low-latency.enable", 1)
            f.setInteger("vendor.qti-ext-dec-picture-order.enable", 1)
        }
        return f
    }

    /** [sps] sin el 00 00 01 de adelante. Si ya lo dice, o trae algo que no se entiende, vuelve tal cual. */
    fun sinEspera(sps: ByteArray): ByteArray = try { agregar(sps) ?: sps } catch (e: RuntimeException) { sps }

    private fun agregar(sps: ByteArray): ByteArray? {
        val e = Lector(sinRelleno(sps))
        e.saltar(8)
        val perfil = e.leer(8)
        e.saltar(16) // restricciones y nivel
        e.ue()
        if (perfil in CON_COLOR) {
            val color = e.ue()
            if (color == 3) e.saltar(1)
            e.ue(); e.ue(); e.saltar(1)
            if (e.leer(1) == 1) for (i in 0 until if (color == 3) 12 else 8) if (e.leer(1) == 1) escala(e, if (i < 6) 16 else 64)
        }
        e.ue()
        when (e.ue()) { // cómo se numeran las imágenes
            0 -> e.ue()
            1 -> { e.saltar(1); e.ue(); e.ue(); repeat(e.ue()) { e.ue() } }
        }
        val referencias = e.ue()
        e.saltar(1); e.ue(); e.ue()
        if (e.leer(1) == 0) e.saltar(1)
        e.saltar(1)
        if (e.leer(1) == 1) repeat(4) { e.ue() } // recorte

        val s = Escritor()
        if (e.leer(1) == 0) {
            // No trae los datos extra: se agregan, todos en «no dice».
            s.copiar(e, e.lugar - 1)
            s.poner(1, 1)
            s.poner(0, 8)
        } else {
            if (e.leer(1) == 1 && e.leer(8) == 255) e.saltar(32) // forma de los puntos
            if (e.leer(1) == 1) e.saltar(1)
            if (e.leer(1) == 1) { e.saltar(4); if (e.leer(1) == 1) e.saltar(24) }
            if (e.leer(1) == 1) { e.ue(); e.ue() }
            if (e.leer(1) == 1) e.saltar(65) // cada cuánto viene una imagen
            val a = e.leer(1) == 1
            if (a) deposito(e)
            val b = e.leer(1) == 1
            if (b) deposito(e)
            if (a || b) e.saltar(1)
            e.saltar(1)
            val antes = e.lugar
            if (e.leer(1) == 1) {
                e.saltar(1); e.ue(); e.ue(); e.ue(); e.ue()
                if (e.ue() == 0 && e.ue() <= maxOf(1, referencias)) return null // ya está
            }
            s.copiar(e, antes)
        }
        s.poner(1, 1) // ahora sí lo dice
        s.poner(1, 1); s.ue(2); s.ue(1); s.ue(16); s.ue(16) // lo mismo que se entiende cuando no se aclara
        s.ue(0) // ninguna imagen para reordenar
        s.ue(maxOf(1, referencias))
        s.poner(1, 1) // fin
        return conRelleno(s.bytes())
    }

    private val CON_COLOR = setOf(100, 110, 122, 244, 44, 83, 86, 118, 128)

    private fun escala(e: Lector, cuantos: Int) {
        var ultima = 8
        var proxima = 8
        repeat(cuantos) {
            if (proxima != 0) proxima = (ultima + e.se() + 256) % 256
            if (proxima != 0) ultima = proxima
        }
    }

    private fun deposito(e: Lector) {
        val n = e.ue() + 1
        e.saltar(8)
        repeat(n) { e.ue(); e.ue(); e.saltar(1) }
        e.saltar(20)
    }

    /** Adentro de un pedazo de video nunca van 00 00 seguidos de algo chico: se separan con un 03 que acá se saca… */
    private fun sinRelleno(b: ByteArray): ByteArray {
        val r = java.io.ByteArrayOutputStream(b.size)
        var ceros = 0
        for (x in b) {
            if (ceros >= 2 && x.toInt() == 3) { ceros = 0; continue }
            r.write(x.toInt())
            ceros = if (x.toInt() == 0) ceros + 1 else 0
        }
        return r.toByteArray()
    }

    /** …y acá se vuelve a poner. */
    private fun conRelleno(b: ByteArray): ByteArray {
        val r = java.io.ByteArrayOutputStream(b.size + 4)
        var ceros = 0
        for (x in b) {
            if (ceros >= 2 && x.toInt() in 0..3) { r.write(3); ceros = 0 }
            r.write(x.toInt())
            ceros = if (x.toInt() == 0) ceros + 1 else 0
        }
        return r.toByteArray()
    }

    /** Lee de a bits. ue y se son las dos formas de escribir números de largo variable que usa H.264. */
    private class Lector(val b: ByteArray) {
        var lugar = 0
        fun bit(i: Int) = (b[i shr 3].toInt() shr (7 - (i and 7))) and 1
        fun leer(n: Int): Int { var v = 0; repeat(n) { v = (v shl 1) or bit(lugar++) }; return v }
        fun saltar(n: Int) { check(lugar + n <= b.size * 8); lugar += n }
        fun ue(): Int { var z = 0; while (leer(1) == 0) check(++z < 32); return (1 shl z) - 1 + leer(z) }
        fun se(): Int { val k = ue(); return if (k and 1 == 1) (k + 1) / 2 else -(k / 2) }
    }

    private class Escritor {
        private val r = java.io.ByteArrayOutputStream()
        private var junto = 0
        private var cuantos = 0
        fun poner(v: Int, n: Int) { for (i in n - 1 downTo 0) { junto = (junto shl 1) or ((v shr i) and 1); if (++cuantos == 8) { r.write(junto); junto = 0; cuantos = 0 } } }
        fun ue(v: Int) { val n = 32 - Integer.numberOfLeadingZeros(v + 1); poner(0, n - 1); poner(v + 1, n) }
        fun copiar(e: Lector, hasta: Int) { for (i in 0 until hasta) poner(e.bit(i), 1) }
        fun bytes(): ByteArray { while (cuantos != 0) poner(0, 1); return r.toByteArray() }
    }
}
