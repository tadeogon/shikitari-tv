package com.pachi.tv

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Le pasa a la app del celular los nombres, las favoritas y los dibujos de las apps, para que allá se vean igual que acá.
 * Solo le contesta a la consola de adb: hace falta el permiso DUMP, que ninguna otra app tiene.
 *
 *   content read --uri content://com.pachi.tv.puente/apps
 *   content read --uri 'content://com.pachi.tv.puente/caras?p=com.disney.disneyplus,com.stremio.one'
 */
class Puente : ContentProvider() {

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val c = context ?: return null
        return openPipeHelper(uri, "application/octet-stream", null, null) { salida, _, _, _, _ ->
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(salida).use { contestar(uri, it, Apps.paraElCelular(c)) }
            } catch (e: Exception) {
                Log.w("Ziota", "El celular se quedó sin respuesta", e)
            }
        }
    }

    private fun contestar(uri: Uri, salida: OutputStream, apps: List<App>) {
        val c = context ?: return
        when (uri.lastPathSegment) {
            "apps" -> {
                val lista = JSONArray()
                apps.forEach { lista.put(JSONObject().put("p", it.pkg).put("n", it.nombre).put("v", it.version)) }
                salida.write(JSONObject().put("apps", lista).put("favoritas", JSONArray(Apps.leerLista(c, Apps.FAVORITAS))).toString().toByteArray())
            }
            "caras" -> {
                val pedidas = uri.getQueryParameter("p").orEmpty().split(',').toSet()
                ZipOutputStream(salida).use { zip ->
                    zip.setLevel(0) // son PNG: ya vienen comprimidos
                    for (a in apps) if (a.pkg in pedidas) {
                        val (nombre, dibujo) = Caras.paraElCelular(c, a) ?: continue
                        zip.putNextEntry(ZipEntry(nombre))
                        dibujo.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            }
        }
    }

    override fun getType(uri: Uri) = "application/octet-stream"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, v: ContentValues?): Uri? = null
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
}
