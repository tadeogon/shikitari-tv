package com.pachi.tv

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent

/**
 * Temporizador para dormir. Al terminar baja el volumen de a poco (si la tele deja), pausa lo que suena y deja el
 * volumen como estaba.
 */
object Dormir {
    val MINUTOS = intArrayOf(15, 30, 60, 90)
    private val mano = Handler(Looper.getMainLooper())
    private var termina = 0L

    val activo get() = termina > System.currentTimeMillis()

    private fun minutosQueFaltan() = (termina - System.currentTimeMillis()) / 60_000 + 1
    fun falta() = "${minutosQueFaltan()} min"

    fun nombre(minutos: Int) = when (minutos) { 60 -> "En 1 hora"; 90 -> "En 1 hora y media"; else -> "En $minutos minutos" }

    fun poner(c: Context, minutos: Int) {
        mano.removeCallbacksAndMessages(null)
        termina = if (minutos == 0) 0L else System.currentTimeMillis() + minutos * 60_000L
        val app = c.applicationContext
        if (minutos > 0) mano.postDelayed({ apagar(app) }, minutos * 60_000L)
    }

    private fun apagar(c: Context) {
        termina = 0
        val audio = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (audio.isVolumeFixed) {
            pausar(audio)
            return
        }
        val original = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        var nivel = original
        mano.post(object : Runnable {
            override fun run() {
                if (nivel > 0) {
                    nivel--
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, nivel, 0)
                    mano.postDelayed(this, 1500)
                } else {
                    pausar(audio)
                    mano.postDelayed({ audio.setStreamVolume(AudioManager.STREAM_MUSIC, original, 0) }, 1500)
                }
            }
        })
    }

    private fun pausar(audio: AudioManager) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
    }
}
