package com.pachi.tv

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * El complemento de YouTube Music: Alunara (github.com/Kh1zZ/Alunara), una app libre de otra persona.
 *
 * Va como app aparte y no adentro de Ziota: cuando YouTube cambia algo hay que actualizarla enseguida, y su licencia
 * (GPL 3) obligaría a Ziota entera a pasar a ser GPL. Ziota la baja de la página de su autor, comprueba que esté firmada
 * por él y la instala. Lo que suena llega por [Musica], como con Spotify.
 */
object Alunara {
    const val PAQUETE = "com.alunara.app"
    private const val LUGAR = "Kh1zZ/Alunara"
    var servidor = "https://api.github.com"
    var descargas = "https://github.com"

    /** Con qué firma su autor (SHA-256 del certificado). Si un día llega algo firmado por otro, no se instala. */
    var firma = "2587f9064fd274e18708664a26f698bb024d8b9f51b5af0989fc769d34af2b02"

    private val principal = Handler(Looper.getMainLooper())
    private val ocupada = AtomicBoolean(false)
    private fun prefs(c: Context) = c.getSharedPreferences("alunara", Context.MODE_PRIVATE)

    /** Alunara necesita Android 9 o más nuevo. */
    val sirveAca get() = Build.VERSION.SDK_INT >= 28 && procesador() != null

    private fun procesador() = Build.SUPPORTED_ABIS.firstNotNullOfOrNull {
        when (it) { "arm64-v8a" -> "armv8a"; "armeabi-v7a" -> "armv7a"; else -> null }
    }

    private fun puesta(c: Context): PackageInfo? = try { c.packageManager.getPackageInfo(PAQUETE, 0) } catch (e: PackageManager.NameNotFoundException) { null }

    /** La versión instalada, o null si no está. */
    fun version(c: Context): String? = puesta(c)?.let { it.versionName ?: "" }

    @Suppress("DEPRECATION")
    private fun codigo(c: Context): Long = puesta(c)?.let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong() } ?: 0L

    // ---------- Qué hay para bajar ----------

    /** Lo que cuenta GitHub de la última publicación; null si no es más nueva que [instalada]. */
    fun leer(texto: String, procesador: String, instalada: Long): Actualizar.Nueva? {
        val j = JSONObject(texto)
        val etiqueta = j.getString("tag_name")
        val n = Regex("v?(\\d{1,4})\\.(\\d{1,2})\\.(\\d{1,2})").matchEntire(etiqueta)?.groupValues ?: throw IOException("etiqueta rara")
        // Así arma su autor el número de versión: 0.2.6 es 206.
        val codigo = n[1].toLong() * 10_000 + n[2].toLong() * 100 + n[3].toLong()
        if (codigo <= instalada) return null
        val archivos = j.getJSONArray("assets")
        val a = (0 until archivos.length()).map { archivos.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".$procesador.apk") }
            ?: throw IOException("sin archivo para esta tele")
        val nombre = a.getString("name")
        val suma = a.optString("digest").removePrefix("sha256:").lowercase()
        val bytes = a.getLong("size")
        if (!Regex("[A-Za-z0-9._-]+").matches(nombre) || suma.length != 64 || bytes !in 1..TOPE) throw IOException("publicación rara")
        return Actualizar.Nueva(codigo, etiqueta.removePrefix("v"), "", "$descargas/$LUGAR/releases/download/$etiqueta/$nombre", suma, bytes)
    }

    private fun mirar(c: Context): Actualizar.Nueva? {
        val x = (URL("$servidor/repos/$LUGAR/releases/latest").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            useCaches = false
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        val texto = try { x.inputStream.bufferedReader().use { it.readText() } } finally { x.disconnect() }
        return leer(texto, procesador() ?: throw IOException("procesador"), codigo(c))
    }

    // ---------- Bajar e instalar ----------

    private var alTerminar: ((String?) -> Unit)? = null
    /** Esta misma Ziota, sin haberse cerrado, ya le dio Alunara al sistema. */
    @Volatile private var entregada = false

    /**
     * Busca la última versión, la baja y se la da al sistema. [cuenta] dice por dónde va; [termino] recibe null si quedó
     * instalada, o qué pasó. Todo contesta en el hilo de la pantalla.
     */
    fun instalar(contexto: Context, cuenta: (String) -> Unit, termino: (String?) -> Unit) {
        if (!ocupada.compareAndSet(false, true)) return
        val c = contexto.applicationContext
        alTerminar = termino
        cuenta("Buscando Alunara…")
        Thread({
            val copia = File(c.cacheDir, "alunara.apk")
            var bytes = 0L
            val problema = try {
                val n = mirar(c)
                if (n == null) "Ya tenés la última versión de Alunara" else {
                    bytes = n.bytes
                    Actualizar.bajar(n, copia) { p -> principal.post { cuenta(if (p < 100) "Bajando Alunara ${n.version}… $p %" else "Instalando Alunara…") } }
                    if (!esDelAutor(c, copia)) "Lo que llegó no está firmado por el autor de Alunara. No se instaló."
                    else { entregar(c, copia); null }
                }
            } catch (e: Throwable) {
                when {
                    e is Actualizar.Rota -> "La descarga llegó mal. Probá de nuevo."
                    e is IOException && c.cacheDir.usableSpace < bytes * 2 -> "No hay lugar para bajar Alunara."
                    e is IOException -> "No se pudo bajar Alunara. Revisá internet y probá de nuevo."
                    else -> "No se pudo instalar Alunara (${e.message ?: e.javaClass.simpleName})."
                }
            }
            copia.delete()
            if (problema != null) terminar(problema)
        }, "alunara").start()
    }

    @Suppress("DEPRECATION")
    private fun esDelAutor(c: Context, apk: File): Boolean {
        val pm = c.packageManager
        val nueva = if (Build.VERSION.SDK_INT >= 28) pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES) else null
        val firmas = (if (Build.VERSION.SDK_INT >= 28) nueva?.signingInfo?.apkContentsSigners else null)
            // Algunas teles no leen la firma nueva de un archivo suelto: se pide de la manera vieja.
            ?: pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNATURES)?.signatures
        val paquete = (nueva ?: pm.getPackageArchiveInfo(apk.path, 0))?.packageName
        return paquete == PAQUETE && firmas?.size == 1 &&
            MessageDigest.getInstance("SHA-256").digest(firmas[0].toByteArray()).joinToString("") { "%02x".format(it) } == firma
    }

    private fun entregar(c: Context, apk: File) {
        val instalador = c.packageManager.packageInstaller
        val pedido = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        pedido.setAppPackageName(PAQUETE)
        // Si ya la había puesto Ziota, desde Android 12 se actualiza sin preguntar. Si no, sale el cartel del sistema.
        if (Build.VERSION.SDK_INT >= 31) pedido.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = instalador.createSession(pedido)
        try {
            instalador.openSession(id).use { s ->
                s.openWrite("app", 0, apk.length()).use { sale -> apk.inputStream().use { it.copyTo(sale) }; s.fsync(sale) }
                entregada = true
                prefs(c).edit().putLong("empezada", System.currentTimeMillis()).commit()
                val banderas = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                s.commit(PendingIntent.getBroadcast(c, id, Intent(c, ReceptorAlunara::class.java), banderas).intentSender)
            }
        } catch (e: Exception) {
            try { instalador.abandonSession(id) } catch (x: Exception) {}
            prefs(c).edit().remove("empezada").apply()
            throw e
        }
    }

    /** true una sola vez si la instalación quedó cortada: al darle a Ziota el permiso para instalar, Android la cierra. */
    fun quedoCortada(c: Context): Boolean {
        val cuando = prefs(c).getLong("empezada", 0)
        if (cuando == 0L || entregada) return false
        prefs(c).edit().remove("empezada").apply()
        return System.currentTimeMillis() - cuando in 0..10 * 60 * 1000L
    }

    private fun terminar(problema: String?) {
        ocupada.set(false)
        principal.post { alTerminar?.invoke(problema); alTerminar = null }
    }

    /** Lo que contesta el sistema: que hace falta el sí de la persona, o cómo terminó. */
    fun contesto(c: Context, i: Intent) {
        val estado = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (estado == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val cartel = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            try {
                c.startActivity(cartel!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                // Si se sale del cartel sin contestar, el sistema puede no avisar: que se pueda volver a intentar.
                ocupada.set(false)
            } catch (e: Exception) {
                prefs(c).edit().remove("empezada").apply()
                terminar("El sistema no dejó abrir el cartel para instalar.")
            }
            return
        }
        prefs(c).edit().remove("empezada").apply()
        terminar(when (estado) {
            PackageInstaller.STATUS_SUCCESS -> null
            PackageInstaller.STATUS_FAILURE_ABORTED -> "Alunara no se instaló: quedó cancelado."
            PackageInstaller.STATUS_FAILURE_STORAGE -> "No hay lugar para instalar Alunara."
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "El sistema bloqueó la instalación de Alunara."
            else -> "No se pudo instalar Alunara (${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: estado})."
        })
    }

    private const val TOPE = 150L * 1024 * 1024
}

class ReceptorAlunara : BroadcastReceiver() {
    override fun onReceive(contexto: Context, intent: Intent) = Alunara.contesto(contexto, intent)
}
