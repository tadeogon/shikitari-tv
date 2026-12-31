package com.pachi.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Lo que falló últimamente, guardado en la tele para que la app del celular lo pueda leer por ADB. */
object Informes {
    private const val SEPARADOR = "\n----\n"

    fun instalar(c: Context) {
        val app = c.applicationContext
        val anterior = Thread.getDefaultUncaughtExceptionHandler()
        if (anterior is Anotador) return
        Thread.setDefaultUncaughtExceptionHandler(Anotador(app, anterior))
    }

    private class Anotador(val c: Context, val anterior: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            try {
                val version = c.packageManager.getPackageInfo(c.packageName, 0).versionName
                val nuevo = "${java.text.DateFormat.getDateTimeInstance().format(java.util.Date())} · Ziota $version\n${android.util.Log.getStackTraceString(e).take(3000)}"
                val viejos = lista(c).takeLast(9)
                archivo(c)?.writeText((viejos + nuevo).joinToString(SEPARADOR))
            } catch (x: Exception) {
            }
            anterior?.uncaughtException(t, e)
        }
    }

    private fun archivo(c: Context): File? = c.getExternalFilesDir(null)?.let { File(it, "informes.txt") }

    fun lista(c: Context): List<String> = try {
        archivo(c)?.takeIf { it.exists() }?.readText()?.split(SEPARADOR)?.filter { it.isNotBlank() } ?: emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    fun borrar(c: Context) { archivo(c)?.delete() }
}

/**
 * Tu configuración: el orden de las apps, categorías, ocultas, tema y PCs, en un archivo que la app del celular copia
 * por ADB (Android/data/com.pachi.tv/files/configuracion.json) y le pasa a otra tele con el extra "configuracion".
 */
object Configuracion {
    fun guardar(c: Context): Boolean = try {
        val json = JSONObject()
        for ((clave, valor) in Apps.prefs(c).all) {
            // Cosas de esta tele y no de la persona: el clima, la música y la lista de lo instalado.
            if (clave.startsWith("clima") || clave.startsWith("isla_") || clave == "apps_guardadas") continue
            json.put(clave, if (valor is Set<*>) JSONArray(valor.toList()) else valor)
        }
        val dir = c.getExternalFilesDir(null) ?: throw IllegalStateException()
        File(dir, "configuracion.json").writeText(json.toString(2))
        true
    } catch (e: Exception) {
        false
    }

    fun cargar(c: Context, texto: String): Boolean = try {
        val json = JSONObject(texto)
        val editor = Apps.prefs(c).edit()
        for (clave in json.keys()) {
            if (clave == "apps_guardadas") continue
            when (val v = json.get(clave)) {
                is Boolean -> editor.putBoolean(clave, v)
                is Int -> editor.putInt(clave, v)
                is Long -> editor.putLong(clave, v)
                is Double -> editor.putFloat(clave, v.toFloat())
                is JSONArray -> editor.putStringSet(clave, (0 until v.length()).map { v.getString(it) }.toSet())
                else -> editor.putString(clave, v.toString())
            }
        }
        editor.commit()
    } catch (e: Exception) {
        false
    }
}
