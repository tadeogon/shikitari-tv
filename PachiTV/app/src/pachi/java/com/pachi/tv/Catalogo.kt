package com.pachi.tv

import android.content.Context
import java.nio.ByteBuffer
import java.util.Random
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Las series que se pueden recomendar: unas 8.500, cada una con su año, su nota, qué tan conocida es y sus géneros. La
 * lista viene con la app (la arma `series/armar.py` con los datos de TVmaze), así que elegir es instantáneo y no gasta
 * internet: solo se baja la ficha de la que salió.
 */
object Catalogo {

    /** [exactas], cuántas cumplen todo; [nota], hasta dónde hubo que bajar. */
    class Cuenta(val exactas: Int, val nota: Double)

    private class Lista(val ids: IntArray, val anios: ByteArray, val notas: ByteArray, val fama: ByteArray, val generos: ShortArray)

    private var lista: Lista? = null

    @Synchronized private fun leer(c: Context): Lista = lista ?: run {
        val b = ByteBuffer.wrap(c.assets.open("series.bin").use { it.readBytes() })
        check(b.int == 0x5A534531) { "series.bin no es una lista de series" } // "ZSE1"
        b.int // la fecha en que se armó
        val n = b.int
        var anterior = 0
        val ids = IntArray(n) {
            var d = 0
            var corrimiento = 0
            do {
                val x = b.get().toInt()
                d = d or ((x and 127) shl corrimiento)
                corrimiento += 7
            } while (x < 0)
            anterior += d
            anterior
        }
        fun columna() = ByteArray(n).also { b.get(it) }
        Lista(ids, columna(), columna(), columna(), ShortArray(n) { b.short }).also { lista = it }
    }

    private fun Lista.encaja(i: Int, genero: Int, desde: Int) =
        1900 + (anios[i].toInt() and 255) >= desde && (genero == 0 || (generos[i].toInt() shr (genero - 1)) and 1 == 1)

    /**
     * Cuántas cumplen con los gustos, y hasta qué nota conviene bajar. Si son muy pocas, la nota baja de a poco hasta juntar
     * [MINIMO]: con gustos difíciles es mejor una que quedó cerca que ninguna. Es al instante: Ajustes lo muestra en vivo.
     * [genero] es su lugar en [Recomendacion.GENEROS] (0 = todos).
     */
    fun contar(c: Context, genero: Int, nota: Double, desde: Int): Cuenta {
        val l = leer(c)
        val porNota = IntArray(101)
        for (i in l.ids.indices) if (l.encaja(i, genero, desde)) porNota[l.notas[i].toInt().coerceIn(0, 100)]++
        var tope = (nota * 10).roundToInt()
        var hay = 0
        for (n in tope..100) hay += porNota[n]
        val exactas = hay
        while (tope > 60 && hay < MINIMO) hay += porNota[--tope]
        return Cuenta(exactas, tope / 10.0)
    }

    /** Las que se van a ir mostrando, en orden. */
    fun elegir(c: Context, genero: Int, nota: Double, desde: Int): IntArray {
        val l = leer(c)
        val tope = (contar(c, genero, nota, desde).nota * 10).roundToInt()
        val porFama = l.ids.indices.filter { l.notas[it] >= tope && l.encaja(it, genero, desde) }.sortedWith(compareBy({ -l.fama[it] }, { l.ids[it] }))
        // Habiendo de sobra, solo las bien conocidas.
        val conocidas = porFama.count { l.fama[it] >= CONOCIDA }.coerceAtLeast(min(porFama.size, 40))
        val ids = porFama.take(conocidas).map { l.ids[it] }.toMutableList()
        // Mezcladas siempre igual: cada día toca la siguiente, y no se repite ninguna hasta haberlas visto todas.
        ids.shuffle(Random(genero * 1_000_003L + tope * 1009L + desde))
        return ids.toIntArray()
    }

    private const val MINIMO = 12
    private const val CONOCIDA = 95
}
