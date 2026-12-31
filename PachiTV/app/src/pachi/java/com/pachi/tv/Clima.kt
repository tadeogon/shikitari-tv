package com.pachi.tv

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Pronóstico del lugar. La ubicación sale de la IP de la conexión (ipwho.is), porque la TV no tiene GPS,
 * y el tiempo de Open-Meteo. Ninguno pide clave. Se guarda 30 minutos para no consultar a cada rato.
 */
object Clima {

    class Dato(val grados: Int, val codigo: Int, val deDia: Boolean, val ciudad: String, val maxima: Int, val minima: Int) {
        val icono get() = when (codigo) {
            0, 1 -> if (deDia) R.drawable.i_sol else R.drawable.i_dormir
            2 -> if (deDia) R.drawable.i_sol_nube else R.drawable.i_noche_nube
            3 -> R.drawable.i_nube
            45, 48 -> R.drawable.i_niebla
            in 51..67, in 80..82 -> R.drawable.i_lluvia
            in 71..77, 85, 86 -> R.drawable.i_nieve
            in 95..99 -> R.drawable.i_tormenta
            else -> R.drawable.i_nube
        }

        /** Códigos de tiempo de la OMM que usa Open-Meteo. */
        val estado get() = when (codigo) {
            0 -> "Despejado"
            1 -> "Casi despejado"
            2 -> "Algo nublado"
            3 -> "Nublado"
            45, 48 -> "Niebla"
            in 51..57 -> "Llovizna"
            in 61..67, in 80..82 -> "Lluvia"
            in 71..77, 85, 86 -> "Nieve"
            in 95..99 -> "Tormenta"
            else -> ""
        }
    }

    private const val VIGENCIA = 30 * 60 * 1000L
    private const val CLAVE = "clima_dato"
    private val enCurso = AtomicBoolean(false)

    fun guardado(c: Context): Dato? = try {
        Apps.prefs(c).getString(CLAVE, null)?.let { leer(JSONObject(it)) }
    } catch (e: Exception) {
        null
    }

    private fun leer(j: JSONObject) =
        Dato(j.getInt("g"), j.getInt("c"), j.optBoolean("d", true), j.optString("l"), j.optInt("x"), j.optInt("n"))

    /** Actualiza en otro hilo si hace falta; avisa solo si consiguió datos nuevos. */
    fun actualizar(c: Context, listo: (Dato) -> Unit) {
        val p = Apps.prefs(c)
        if (System.currentTimeMillis() - p.getLong("clima_hora", 0) < VIGENCIA && p.contains(CLAVE)) return
        // Si ya hay una consulta en camino (salir y volver rápido), no se larga otra.
        if (!enCurso.compareAndSet(false, true)) return
        Thread({
            try {
                val lugar = JSONObject(bajar("https://ipwho.is/?fields=success,city,latitude,longitude"))
                if (lugar.optBoolean("success")) {
                    val datos = JSONObject(bajar(
                        "https://api.open-meteo.com/v1/forecast?latitude=${lugar.getDouble("latitude")}&longitude=${lugar.getDouble("longitude")}" +
                            "&current=temperature_2m,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min&forecast_days=1&timezone=auto",
                    ))
                    val ahora = datos.getJSONObject("current")
                    val dia = datos.getJSONObject("daily")
                    val j = JSONObject()
                        .put("g", ahora.getDouble("temperature_2m").roundToInt())
                        .put("c", ahora.getInt("weather_code"))
                        .put("d", ahora.optInt("is_day", 1) == 1)
                        .put("l", lugar.optString("city"))
                        .put("x", dia.getJSONArray("temperature_2m_max").getDouble(0).roundToInt())
                        .put("n", dia.getJSONArray("temperature_2m_min").getDouble(0).roundToInt())
                    p.edit().putString(CLAVE, j.toString()).putLong("clima_hora", System.currentTimeMillis()).apply()
                    val dato = leer(j)
                    Handler(Looper.getMainLooper()).post { listo(dato) }
                }
            } catch (e: Exception) {
                // Sin internet o servicio caído: queda lo último guardado y se reintenta la próxima vez.
            } finally {
                enCurso.set(false)
            }
        }, "clima").start()
    }

    private fun bajar(direccion: String): String {
        val conexion = URL(direccion).openConnection() as HttpURLConnection
        conexion.connectTimeout = 8000
        conexion.readTimeout = 8000
        return try {
            conexion.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conexion.disconnect()
        }
    }
}
