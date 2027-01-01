package com.pachi.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Apagar una PC. La señal de prender no sirve para esto: en la PC hay un programita de WoL Puente que espera la orden en un
 * canal de ntfy.sh, y la clave es el nombre del canal (el «código de apagado»). Quien tenga el código puede apagarla.
 * La PC avisa en pantalla y se apaga a los 30 segundos; cierra los programas aunque tengan algo sin guardar.
 * Es igual al del celular (MisPcs.kt, Apagar.kt).
 */
object Apagar {
    /** Se cambia solo en las pruebas. */
    internal var servidor = "https://ntfy.sh"

    /** El código de cada PC que lo tiene, por su dirección de placa. Lo carga la app del celular. */
    fun codigos(c: Context): Map<String, String> = try {
        val arr = JSONArray(Pcs.comoTexto(c))
        (0 until arr.length()).map { arr.getJSONObject(it) }.mapNotNull { o -> codigo(o.optString("codigo"))?.let { o.optString("mac") to it } }.toMap()
    } catch (e: JSONException) {
        emptyMap()
    }

    /** El código sin guiones y en minúsculas, o null si no sirve. */
    fun codigo(texto: String): String? = texto.filterNot { it == '-' || it.isWhitespace() }.lowercase().takeIf { Regex("[a-z0-9]{16}").matches(it) }

    /** Lo que contestó la PC. */
    enum class Respuesta { BIEN, MAL, CALLADA, SIN_INTERNET }

    /** [orden]: «shutdown» (se apaga a los 30 segundos), «cancel» o «ping». Espera la respuesta [espera] ms. Llamar desde atrás. */
    fun mandar(codigo: String, orden: String, espera: Int = 15_000): Respuesta {
        val canal = "$servidor/wolp_$codigo"
        val id = try {
            val c = URL(canal).openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"
                c.connectTimeout = 8_000
                c.readTimeout = 8_000
                c.doOutput = true
                c.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                c.outputStream.use { it.write(JSONObject().put("v", 1).put("from", "phone").put("cmd", orden).toString().toByteArray()) }
                if (c.responseCode != 200) return Respuesta.SIN_INTERNET
                JSONObject(c.inputStream.use { it.readBytes() }.decodeToString()).getString("id")
            } finally {
                c.disconnect()
            }
        } catch (e: Exception) {
            return Respuesta.SIN_INTERNET
        }
        val fin = System.nanoTime() + espera * 1_000_000L
        while (System.nanoTime() < fin) {
            try {
                val c = URL("$canal/json?since=$id").openConnection() as HttpURLConnection
                try {
                    // El canal queda abierto y va pasando lo que llega, de a un renglón.
                    c.connectTimeout = 5_000
                    c.readTimeout = ((fin - System.nanoTime()) / 1_000_000).toInt().coerceAtLeast(1)
                    c.inputStream.bufferedReader().use { r ->
                        while (System.nanoTime() < fin) {
                            val m = try { JSONObject(JSONObject(r.readLine() ?: break).optString("message")) } catch (e: JSONException) { continue }
                            if (m.optString("from") == "pc" && m.optString("re") == id) return if (m.optString("st") == "err") Respuesta.MAL else Respuesta.BIEN
                        }
                    }
                } finally {
                    c.disconnect()
                }
            } catch (e: IOException) {
                // Se cortó o se acabó el tiempo: si queda, se vuelve a escuchar.
            }
            Thread.sleep(200)
        }
        return Respuesta.CALLADA
    }

    /** Si en el último minuto la PC ya aceptó una orden de apagarse (la pudo mandar la otra tele o el celular). */
    fun yaSeApaga(codigo: String): Boolean = try {
        val c = URL("$servidor/wolp_$codigo/json?poll=1&since=60s").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 3_000
            c.readTimeout = 3_000
            val ordenes = HashMap<String, String>()
            var apagando = false
            c.inputStream.bufferedReader().forEachLine { renglon ->
                try {
                    val ev = JSONObject(renglon)
                    val m = JSONObject(ev.optString("message"))
                    if (m.optString("from") == "phone") ordenes[ev.optString("id")] = m.optString("cmd")
                    else if (m.optString("from") == "pc" && m.optString("st") == "ok") when (ordenes[m.optString("re")]) {
                        "shutdown" -> apagando = true
                        "cancel" -> apagando = false
                    }
                } catch (e: JSONException) {
                    // Un aviso que no es nuestro.
                }
            }
            apagando
        } finally {
            c.disconnect()
        }
    } catch (e: IOException) {
        false
    }
}
