package com.pachi.tv

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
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
 *   content read --uri content://com.pachi.tv.puente/pcs      (las computadoras de «Computadoras»)
 *   content call --uri content://com.pachi.tv.puente --method pcs --arg '{"pcs":[…],"clave":"…","secreto":"…"}'
 *   content call --uri content://com.pachi.tv.puente --method voz      (cómo está la conexión de [Voz])
 *   content call … --method vincular --arg <código de usuario de Smart Life>      (devuelve lo que va en el QR)
 *   content call … --method casa      (los aparatos de «Mi casa» y cómo están)
 *   content call … --method casaPoner --arg '{"nombre":"…","prender":true}'      (devuelve «wifi», «internet» o «mal»)
 *   content call … --method aire [--arg reconocer | apagar | 24]      (cómo está el aire y los botones que aprendió el BroadLink)
 *   content call … --method volumen --arg subir|bajar      (la tele Samsung por el Wi-Fi)
 */
class Puente : ContentProvider() {

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val c = context ?: return null
        val sinApps = uri.lastPathSegment == "pcs"
        return openPipeHelper(uri, "application/octet-stream", null, null) { salida, _, _, _, _ ->
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(salida).use { contestar(uri, it, if (sinApps) emptyList() else Apps.paraElCelular(c)) }
            } catch (e: Exception) {
                Log.w("Ziota", "El celular se quedó sin respuesta", e)
            }
        }
    }

    /** Android no revisa el permiso en «call», a diferencia de «read»: hay que hacerlo acá. */
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val c = context ?: return null
        c.enforceCallingOrSelfPermission(android.Manifest.permission.DUMP, "Solo la consola de adb")
        val r = when (method) {
            "pcs" -> try {
                val o = JSONObject(arg.orEmpty())
                val bien = Pcs.guardar(c, o.getJSONArray("pcs").toString())
                if (bien) {
                    Voz.guardar(c, o.optString("clave"), o.optString("secreto"))
                    Voz.arrancar(c)
                }
                if (bien) "ok" else "mal"
            } catch (e: Exception) {
                "mal"
            }
            "voz" -> if (Voz.estado != "apagada" && !Voz.conServicio) "sin servicio" else Voz.estado
            // «Mi casa» desde la consola: vincular sin estar frente a la tele, y mirar o cambiar un aparato. Nunca devuelve claves.
            "vincular" -> try {
                val usuario = arg.orEmpty().trim()
                val pase = TuyaNube.pedirQr(usuario)
                Thread({ if (PantallaQr.esperarQr(c, pase, usuario) { true }) try { MiCasa.traer(c) } catch (e: Exception) { Log.w("Ziota", "Casa: no se pudo traer la lista", e) } }, "casa-esperar").start()
                TuyaNube.textoQr(pase)
            } catch (e: Exception) {
                "mal"
            }
            "casa" -> {
                MiCasa.mirar(c) {}
                JSONArray(MiCasa.lista(c).map { a -> JSONObject().put("nombre", a.nombre).put("prendido", MiCasa.prendido(a) ?: "sin conexión") }).toString()
            }
            "casaPoner" -> try {
                val o = JSONObject(arg.orEmpty())
                MiCasa.prender(c, MiCasa.lista(c).single { it.nombre == o.getString("nombre") }, o.getBoolean("prender"))
            } catch (e: Exception) {
                "mal"
            }
            "aire" -> try {
                when (arg) {
                    null -> {}
                    "reconocer" -> Aire.reconocer(c, MiCasa.botones(c))?.let { Aire.guardar(c, it.codigos); Log.i("Ziota", "Aire: ${it.marca}") }
                    "apagar" -> check(Aire.apagar(c))
                    else -> check(Aire.pedir(c, arg.toInt()))
                }
                JSONObject().put("grados", JSONArray(Aire.grados(c))).put("puesto", Aire.puesto(c) ?: JSONObject.NULL).put("prendido", Aire.prendido(c)).put("apaga", Aire.sabeApagar(c))
                    .put("botones", JSONObject(MiCasa.botones(c).associate { it.nombre to android.util.Base64.encodeToString(it.datos, android.util.Base64.NO_WRAP) })).toString()
            } catch (e: Exception) {
                "mal: ${e.message}"
            }
            // La primera vez la tele pregunta en la pantalla si deja: lo contesta la persona.
            "volumen" -> {
                val s = SamsungTv.de(c)
                if (!s.sirve()) "no hace falta" else {
                    val fin = java.util.concurrent.SynchronousQueue<SamsungTv.Fin>()
                    s.apretar(if (arg == "bajar") "KEY_VOLDOWN" else "KEY_VOLUP") { fin.offer(it, 1, java.util.concurrent.TimeUnit.SECONDS) }
                    fin.poll(50, java.util.concurrent.TimeUnit.SECONDS)?.name ?: "ocupado"
                }
            }
            else -> return null
        }
        return Bundle().apply { putString("respuesta", r) }
    }

    private fun contestar(uri: Uri, salida: OutputStream, apps: List<App>) {
        val c = context ?: return
        when (uri.lastPathSegment) {
            "apps" -> {
                val lista = JSONArray()
                apps.forEach { lista.put(JSONObject().put("p", it.pkg).put("n", it.nombre).put("v", it.version)) }
                salida.write(JSONObject().put("apps", lista).put("favoritas", JSONArray(Apps.leerLista(c, Apps.FAVORITAS))).toString().toByteArray())
            }
            "pcs" -> salida.write(Pcs.comoTexto(c).toByteArray())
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
