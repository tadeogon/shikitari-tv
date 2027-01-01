package com.pachi.tv

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * La cuenta de Smart Life (Tuya). Se vincula escaneando un QR con la app Smart Life, con el mismo permiso que usa Home
 * Assistant: no hace falta contraseña ni cuenta de programador. De acá salen los aparatos y la clave de cada uno, que después
 * sirve para hablarles por el Wi-Fi de casa ([TuyaLocal]). Si por el Wi-Fi no contestan, las órdenes van por internet.
 * Todo se llama desde atrás, nunca desde la pantalla.
 */
object TuyaNube {
    // Se cambian solo en las pruebas.
    internal var entrada = "https://apigw.iotbing.com"

    /** Los datos públicos con los que se presenta Home Assistant (homeassistant/components/tuya/const.py). */
    private const val CLIENTE = "HA_3y9q4ak7g4ephrvke"
    private const val ESQUEMA = "haauthorize"

    class Error(mensaje: String) : IOException(mensaje)

    private fun datos(c: Context) = c.getSharedPreferences("smartlife", Context.MODE_PRIVATE)
    fun vinculada(c: Context) = datos(c).getString("refresh", "").orEmpty().isNotEmpty()
    fun olvidar(c: Context) = datos(c).edit().clear().apply()

    // ---------- Vincular ----------

    /** Pide un QR para ese «código de usuario». Devuelve el pase que va adentro. */
    fun pedirQr(usuario: String): String {
        val r = pedirSimple("POST", "$entrada/v1.0/m/life/home-assistant/qrcode/tokens?clientid=$CLIENTE&usercode=${url(usuario)}&schema=$ESQUEMA")
        if (!r.optBoolean("success")) throw Error(r.optString("msg").ifBlank { "El código no sirve" })
        return r.getJSONObject("result").getString("qrcode")
    }

    fun textoQr(pase: String) = "tuyaSmart--qrLogin?token=$pase"

    /** true cuando ya lo escanearon y aceptaron. */
    fun escaneado(c: Context, pase: String, usuario: String): Boolean {
        val r = pedirSimple("GET", "$entrada/v1.0/m/life/home-assistant/qrcode/tokens/${url(pase)}?clientid=$CLIENTE&usercode=${url(usuario)}")
        if (!r.optBoolean("success")) return false
        val d = r.getJSONObject("result")
        datos(c).edit()
            .putString("token", d.getString("access_token")).putString("refresh", d.getString("refresh_token"))
            .putString("lugar", d.getString("endpoint")).putLong("vence", r.optLong("t") + d.optLong("expire_time") * 1000).apply()
        return true
    }

    private fun pedirSimple(metodo: String, direccion: String): JSONObject = JSONObject(llamar(metodo, direccion, emptyMap(), null))

    // ---------- Aparatos ----------

    fun aparatos(c: Context): List<Aparato> {
        val casas = pedir(c, "GET", "/v1.0/m/life/users/homes") as? JSONArray ?: return emptyList()
        val salen = LinkedHashMap<String, Aparato>()
        for (i in 0 until casas.length()) {
            val lista = pedir(c, "GET", "/v1.0/m/life/ha/home/devices", JSONObject().put("homeId", casas.getJSONObject(i).get("ownerId").toString())) as? JSONArray ?: continue
            for (j in 0 until lista.length()) {
                val o = lista.getJSONObject(j)
                val estado = estado(o)
                // Lo que no se prende ni se apaga (sensores, puentes) no va.
                val llave = Aparato.LLAVES.firstOrNull { it in estado } ?: estado.entries.firstOrNull { it.key.startsWith("switch") && it.value is Boolean }?.key ?: continue
                val id = o.getString("id")
                salen[id] = Aparato(id, o.optString("name").ifBlank { "Aparato" }, o.optString("local_key"), llave, estado.keys.toList(), if (o.optBoolean("sub")) emptyMap() else numeros(c, id))
            }
        }
        return salen.values.toList()
    }

    /** Qué número usa cada cosa cuando se le habla por el Wi-Fi. Si no se sabe, ese aparato va siempre por internet. */
    private fun numeros(c: Context, id: String): Map<String, String> = try {
        val l = (pedir(c, "GET", "/v1.0/m/life/devices/$id/status") as JSONObject).getJSONArray("dpStatusRelationDTOS")
        (0 until l.length()).map { l.getJSONObject(it) }.filter { it.optBoolean("supportLocal") }.associate { it.getString("statusCode") to it.get("dpId").toString() }
    } catch (e: Exception) {
        emptyMap()
    }

    /** Cómo está cada uno: id → (en línea, estado). */
    fun estados(c: Context, ids: List<String>): Map<String, Pair<Boolean, Map<String, Any>>> {
        if (ids.isEmpty()) return emptyMap()
        val l = pedir(c, "GET", "/v1.0/m/life/ha/devices/detail", JSONObject().put("devIds", ids.joinToString(","))) as? JSONArray ?: return emptyMap()
        return (0 until l.length()).map { l.getJSONObject(it) }.associate { it.getString("id") to (it.optBoolean("online") to estado(it)) }
    }

    private fun estado(o: JSONObject): Map<String, Any> {
        val l = o.optJSONArray("status") ?: return emptyMap()
        return (0 until l.length()).map { l.getJSONObject(it) }.filter { it.has("code") && !it.isNull("value") }.associate { it.getString("code") to it.get("value") }
    }

    fun mandar(c: Context, id: String, valores: Map<String, Any>) {
        val l = JSONArray()
        for ((k, v) in valores) l.put(JSONObject().put("code", k).put("value", v))
        pedir(c, "POST", "/v1.1/m/thing/$id/commands", cuerpo = JSONObject().put("commands", l))
    }

    // ---------- El sobre de cada pedido: cifrado y firmado ----------

    @Synchronized
    private fun renovar(c: Context) {
        val d = datos(c)
        if (d.getLong("vence", 0) - 60_000 > System.currentTimeMillis()) return
        val (r, t) = pedirYa(c, "GET", "/v1.0/m/token/" + d.getString("refresh", ""), null, null)
        val n = r as? JSONObject ?: throw Error("No se pudo renovar el permiso")
        d.edit().putString("token", n.getString("accessToken")).putString("refresh", n.getString("refreshToken"))
            .putLong("vence", t + n.getLong("expireTime") * 1000).commit()
    }

    private fun pedir(c: Context, metodo: String, camino: String, consulta: JSONObject? = null, cuerpo: JSONObject? = null): Any? {
        if (!vinculada(c)) throw Error("Falta vincular Smart Life")
        renovar(c)
        return pedirYa(c, metodo, camino, consulta, cuerpo).first
    }

    private fun pedirYa(c: Context, metodo: String, camino: String, consulta: JSONObject?, cuerpo: JSONObject?): Pair<Any?, Long> {
        val d = datos(c)
        val rid = UUID.randomUUID().toString()
        val huella = hex(MessageDigest.getInstance("MD5").digest((rid + d.getString("refresh", "")).toByteArray()))
        val secreto = hex(hmac(rid.toByteArray(), huella.toByteArray())).take(16)
        val q = consulta?.let { cerrar(it.toString(), secreto) }.orEmpty()
        val b = cuerpo?.let { cerrar(it.toString(), secreto) }.orEmpty()
        val cabeceras = linkedMapOf("X-appKey" to CLIENTE, "X-requestId" to rid, "X-time" to System.currentTimeMillis().toString(), "X-token" to d.getString("token", "").orEmpty())
        val firma = hex(hmac(huella.toByteArray(), (cabeceras.entries.joinToString("||") { "${it.key}=${it.value}" } + q + b).toByteArray()))
        val texto = llamar(metodo, d.getString("lugar", "") + camino + if (q.isEmpty()) "" else "?encdata=${url(q)}",
            cabeceras + mapOf("X-sid" to "", "X-sign" to firma), if (b.isEmpty()) null else JSONObject().put("encdata", b).toString())
        val r = JSONObject(texto)
        if (!r.optBoolean("success")) throw Error(r.optString("msg").ifBlank { "Smart Life no aceptó el pedido" })
        val cifrado = r.opt("result") as? String ?: return r.opt("result") to r.optLong("t")
        val claro = if (cifrado.isEmpty()) "" else abrir(cifrado, secreto)
        val valor: Any? = when (claro.firstOrNull()) { '{' -> JSONObject(claro); '[' -> JSONArray(claro); else -> claro }
        return valor to r.optLong("t")
    }

    private fun llamar(metodo: String, direccion: String, cabeceras: Map<String, String>, cuerpo: String?): String {
        val c = URL(direccion).openConnection() as HttpURLConnection
        try {
            c.requestMethod = metodo
            c.connectTimeout = 8_000
            c.readTimeout = 8_000
            for ((k, v) in cabeceras) c.setRequestProperty(k, v)
            if (cuerpo != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(cuerpo.toByteArray()) }
            } else if (metodo == "POST") {
                c.doOutput = true
                c.setFixedLengthStreamingMode(0)
                c.outputStream.close()
            }
            if (c.responseCode != 200) throw Error("Smart Life contestó ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }.decodeToString()
        } finally {
            c.disconnect()
        }
    }

    private fun cerrar(texto: String, secreto: String): String {
        val n = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val x = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(secreto.toByteArray(), "AES"), GCMParameterSpec(128, n)) }
        return Base64.encodeToString(n + x.doFinal(texto.toByteArray()), Base64.NO_WRAP)
    }

    private fun abrir(texto: String, secreto: String): String {
        val b = Base64.decode(texto, Base64.DEFAULT)
        val x = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(secreto.toByteArray(), "AES"), GCMParameterSpec(128, b, 0, 12)) }
        return x.doFinal(b, 12, b.size - 12).decodeToString()
    }

    private fun hmac(clave: ByteArray, m: ByteArray) = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(clave, "HmacSHA256")) }.doFinal(m)
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun url(s: String): String = URLEncoder.encode(s, "UTF-8")
}
