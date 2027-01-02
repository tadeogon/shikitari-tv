package com.pachi.tv

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import android.os.SystemClock
import android.util.Log
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * El ritmo de lo que suena en la tele, para que la pantalla de música se mueva con él. Android deja leer qué tan fuerte
 * suena cada tono con el permiso de audio; no usa ningún micrófono, no graba y no sale de la tele.
 */
class Ritmo(private val c: Context) {
    /** De grave a agudo, de 0 a 1, ya suavizadas. */
    val barras = FloatArray(CUANTAS)
    /** El golpe del bombo: salta a 1 y se apaga. */
    var golpe = 0f
        private set
    /** Está encendido, pero la tele no deja pasar nada (hay equipos donde el sonido va directo al parlante). */
    val mudo get() = oreja != null && SystemClock.uptimeMillis() - ultimoSonido > 6000

    private val metas = FloatArray(CUANTAS)
    private var oreja: Visualizer? = null
    private var ultimoSonido = 0L
    /** Lo más fuerte de hace un rato: los temas suaves también llenan las barras. */
    private var techo = 0.3f
    private var techoGrave = 0.3f
    private var graveComun = 0f
    val andando get() = oreja != null

    fun arrancar(): Boolean {
        if (oreja != null) return true
        if (!permitido(c)) return false
        ultimoSonido = SystemClock.uptimeMillis()
        var v: Visualizer? = null
        return try {
            v = Visualizer(0)
            v.captureSize = min(1024, Visualizer.getCaptureSizeRange()?.lastOrNull() ?: 1024)
            v.scalingMode = Visualizer.SCALING_MODE_NORMALIZED
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(x: Visualizer?, b: ByteArray?, hz: Int) {}
                override fun onFftDataCapture(x: Visualizer?, b: ByteArray?, hz: Int) { if (b != null && oreja != null) sumar(b, hz / 1000) }
            }, Visualizer.getMaxCaptureRate(), false, true)
            v.enabled = true
            oreja = v
            true
        } catch (e: RuntimeException) {
            Log.w("Ziota", "Ritmo: esta tele no deja leer el sonido", e)
            try { v?.release() } catch (x: RuntimeException) { }
            false
        }
    }

    fun parar() {
        val v = oreja ?: return
        oreja = null
        try { v.enabled = false; v.release() } catch (e: RuntimeException) { }
        metas.fill(0f); barras.fill(0f); golpe = 0f
    }

    /** Lo que manda Android: para cada tono, dos números (el primer par son el más grave y el más agudo). */
    internal fun sumar(b: ByteArray, hz: Int) {
        val n = b.size / 2
        val porTono = hz.toFloat() / b.size
        fun fuerza(i: Int) = hypot(b[i * 2].toFloat(), b[i * 2 + 1].toFloat())
        var tope = 0f
        for (k in metas.indices) {
            // Cada barra abarca un poco más que la anterior, como escucha el oído.
            val desde = (GRAVE * (AGUDO / GRAVE).pow(k / CUANTAS.toFloat()) / porTono).toInt().coerceIn(1, n - 1)
            val hasta = (GRAVE * (AGUDO / GRAVE).pow((k + 1f) / CUANTAS) / porTono).toInt().coerceIn(desde, n - 1)
            var f = 0f
            for (i in desde..hasta) f = max(f, fuerza(i))
            metas[k] = ln(1 + f) / ln(182f) * (0.75f + 0.5f * k / CUANTAS)
            tope = max(tope, metas[k])
        }
        if (tope > 0.02f) ultimoSonido = SystemClock.uptimeMillis()
        techo = max(max(tope, techo * 0.995f), 0.15f)
        for (k in metas.indices) metas[k] = (metas[k] / techo).coerceIn(0f, 1f).pow(1.5f)

        val grave = (1..max(1, (150 / porTono).toInt())).map { fuerza(it) }.average().toFloat()
        techoGrave = max(max(grave, techoGrave * 0.99f), 4f)
        val g = grave / techoGrave
        // Un golpe es un grave bastante más fuerte que lo que venía sonando.
        if (g > 0.35f && g > graveComun * 1.25f) golpe = max(golpe, min(1f, 0.45f + (g - graveComun)))
        graveComun += (g - graveComun) * 0.22f
    }

    /** Avanza [dt] segundos: las barras suben rápido y bajan despacio. */
    fun avanzar(dt: Float) {
        val sube = 1 - exp(-dt * 28)
        val baja = 1 - exp(-dt * 8)
        for (k in barras.indices) barras[k] += (metas[k] - barras[k]) * if (metas[k] > barras[k]) sube else baja
        golpe *= exp(-dt * 6.5f)
    }

    companion object {
        const val CUANTAS = 32
        private const val GRAVE = 50f
        private const val AGUDO = 11_000f
        private const val CLAVE = "musica_ritmo"
        /** La persona lo prendió y la tele lo deja. */
        fun prendido(c: Context) = Apps.prefs(c).getBoolean(CLAVE, false) && permitido(c)
        fun prender(c: Context, si: Boolean) = Apps.prefs(c).edit().putBoolean(CLAVE, si).apply()
        fun permitido(c: Context) = c.checkCallingOrSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
}
