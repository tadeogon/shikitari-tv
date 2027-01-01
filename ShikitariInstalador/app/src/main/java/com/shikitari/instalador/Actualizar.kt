package com.shikitari.instalador

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * La app se actualiza sola desde GitHub: mira el version.json de la última publicación (lo arma publicar/publicar.ps1)
 * y, si trae un número más alto que el instalado, baja el APK y se lo da al sistema.
 * Android solo acepta la actualización si está firmada con la misma clave que la instalada.
 *
 * Este archivo está igual en Ziota y en el instalador del celular (cambia el paquete): si se toca uno, tocar el otro.
 */
object Actualizar {

    /** De dónde se baja. Tiene que ser un proyecto público: si pasa a privado, las apps dejan de encontrar las versiones. */
    private const val LUGAR = "tadeogon/shikitari-tv"
    var servidor = "https://github.com"

    private const val CADA = 6 * 60 * 60 * 1000L
    private const val REINTENTO = 30 * 60 * 1000L
    private const val TOPE = 300L * 1024 * 1024

    class Nueva(val codigo: Long, val version: String, val novedades: String, val url: String, val sha256: String, val bytes: Long)

    enum class Estado { HAY, AL_DIA, SIN_PUBLICAR, SIN_INTERNET }

    private val principal = Handler(Looper.getMainLooper())
    private val mirando = AtomicBoolean(false)
    private val instalando = AtomicBoolean(false)
    private fun prefs(c: Context) = c.getSharedPreferences("actualizar", Context.MODE_PRIVATE)

    @Suppress("DEPRECATION")
    private fun instalada(c: Context): Long = c.packageManager.getPackageInfo(c.packageName, 0).let {
        if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong()
    }

    // ---------- Mirar si hay algo nuevo ----------

    /** Lo que dice el version.json para esta app, o null si no hay nada más nuevo que [instalada]. */
    fun leer(texto: String, paquete: String, instalada: Long): Nueva? {
        val j = JSONObject(texto)
        val a = j.getJSONObject("apps").optJSONObject(paquete) ?: return null
        val codigo = a.getLong("codigo")
        if (codigo <= instalada) return null
        val etiqueta = j.getString("etiqueta")
        val archivo = a.getString("archivo")
        val simple = Regex("[A-Za-z0-9][A-Za-z0-9._-]*")
        val sha = a.getString("sha256").lowercase()
        val bytes = a.getLong("bytes")
        require(simple.matches(etiqueta) && simple.matches(archivo) && sha.length == 64 && bytes in 1..TOPE) { "version.json raro" }
        // Con la etiqueta en la dirección: si justo se publica otra versión, no se mezclan los archivos.
        return Nueva(codigo, a.getString("version"), a.optString("novedades"), "$servidor/$LUGAR/releases/download/$etiqueta/$archivo", sha, bytes)
    }

    /** La versión nueva que ya se encontró antes, sin salir a internet. */
    fun guardada(c: Context): Nueva? = try {
        prefs(c).getString("json", null)?.let { leer(it, c.packageName, instalada(c)) }
    } catch (e: Exception) {
        null
    }

    /** Mira en GitHub, como mucho cada 6 horas (o ya mismo, si se [pide]). Contesta en el hilo de la pantalla. */
    fun revisar(contexto: Context, pide: Boolean = false, listo: (Estado, Nueva?) -> Unit) {
        val c = contexto.applicationContext
        val p = prefs(c)
        val ahora = System.currentTimeMillis()
        // Si el reloj estaba adelantado, la próxima hora guardada no vale.
        if (!pide && ahora < p.getLong("proxima", 0) && p.getLong("proxima", 0) - ahora <= CADA) return
        if (!mirando.compareAndSet(false, true)) {
            // Ya se estaba mirando: si la persona lo pidió, se espera el turno para poder contestarle.
            if (pide) principal.postDelayed({ revisar(c, true, listo) }, 500)
            return
        }
        Thread({
            val (estado, nueva) = try {
                mirar(c)
            } catch (e: Exception) {
                Estado.SIN_INTERNET to null
            }
            p.edit().putLong("proxima", System.currentTimeMillis() + if (estado == Estado.SIN_INTERNET) REINTENTO else CADA).apply()
            mirando.set(false)
            principal.post { listo(estado, nueva) }
        }, "mirar-version").start()
    }

    private fun mirar(c: Context): Pair<Estado, Nueva?> {
        val texto = try {
            val x = abrir("$servidor/$LUGAR/releases/latest/download/version.json")
            try { x.inputStream.bufferedReader().use { it.readText() } } finally { x.disconnect() }
        } catch (e: FileNotFoundException) {
            return Estado.SIN_PUBLICAR to null
        }
        val nueva = leer(texto, c.packageName, instalada(c))
        prefs(c).edit().putString("json", texto).apply()
        return (if (nueva != null) Estado.HAY else Estado.AL_DIA) to nueva
    }

    private fun abrir(direccion: String) = (URL(direccion).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        useCaches = false
    }

    /** Esta misma app, sin haberse cerrado, ya le dio una versión al sistema. */
    @Volatile private var entregada = false

    /**
     * true una sola vez por versión: para ofrecerla sin cansar. Después queda a mano en el menú.
     * Se ofrece de nuevo si la instalación quedó cortada: al darle el permiso para instalar, Android cierra la app.
     */
    fun ofrecer(c: Context, n: Nueva): Boolean {
        val p = prefs(c)
        val cortada = !entregada && p.getLong("volver", 0) != 0L && instalada(c) == p.getLong("volver_de", 0)
        if (cortada) p.edit().remove("volver").apply()
        else if (p.getLong("ofrecida", 0) >= n.codigo) return false
        prefs(c).edit().putLong("ofrecida", n.codigo).apply()
        return true
    }

    // ---------- Bajar e instalar ----------

    private var alFallar: ((String) -> Unit)? = null

    /**
     * Baja la versión y se la da al sistema. [avance] va de 0 a 100; [falla] explica qué pasó. Si sale bien no avisa:
     * Android cierra la app para cambiarla. Todo contesta en el hilo de la pantalla.
     */
    fun instalar(contexto: Context, n: Nueva, avance: (Int) -> Unit, falla: (String) -> Unit) {
        if (!instalando.compareAndSet(false, true)) return
        val c = contexto.applicationContext
        alFallar = falla
        Thread({
            val copia = File(c.cacheDir, "actualizacion.apk")
            val problema = try {
                bajar(n, copia) { p -> principal.post { avance(p) } }
                entregar(c, copia)
                null
            } catch (e: Exception) {
                when {
                    e is Rota -> "La descarga llegó mal. Probá de nuevo."
                    e is IOException && c.cacheDir.usableSpace < n.bytes * 2 -> "No hay lugar para bajar la actualización."
                    e is IOException -> "No se pudo bajar. Revisá internet y probá de nuevo."
                    else -> "No se pudo actualizar (${e.message ?: e.javaClass.simpleName})."
                }
            }
            // Primero se limpia y después se avisa: si no, un segundo intento podía quedarse sin su archivo.
            copia.delete()
            if (problema != null) termino(problema)
        }, "actualizar").start()
    }

    class Rota : IOException()

    fun bajar(n: Nueva, destino: File, avance: (Int) -> Unit) {
        val x = abrir(n.url)
        try {
            val suma = MessageDigest.getInstance("SHA-256")
            var van = 0L
            var dicho = -1
            x.inputStream.use { entra ->
                destino.outputStream().use { sale ->
                    val pedazo = ByteArray(64 * 1024)
                    while (true) {
                        val k = entra.read(pedazo)
                        if (k < 0) break
                        van += k
                        if (van > n.bytes) throw Rota()
                        suma.update(pedazo, 0, k)
                        sale.write(pedazo, 0, k)
                        val p = (van * 100 / n.bytes).toInt()
                        if (p / 10 != dicho / 10 || dicho < 0) { dicho = p; avance(p) }
                    }
                }
            }
            if (van != n.bytes || suma.digest().joinToString("") { "%02x".format(it) } != n.sha256) throw Rota()
        } finally {
            x.disconnect()
        }
    }

    private fun entregar(c: Context, apk: File) {
        val instalador = c.packageManager.packageInstaller
        val pedido = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        pedido.setAppPackageName(c.packageName)
        // Desde Android 12 una app puede actualizarse a sí misma sin preguntar. En las anteriores sale el cartel del sistema.
        if (Build.VERSION.SDK_INT >= 31) pedido.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = instalador.createSession(pedido)
        try {
            instalador.openSession(id).use { s ->
                s.openWrite("app", 0, apk.length()).use { sale -> apk.inputStream().use { it.copyTo(sale) }; s.fsync(sale) }
                entregada = true
                prefs(c).edit().putLong("volver", System.currentTimeMillis()).putLong("volver_de", instalada(c)).apply()
                val banderas = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                s.commit(PendingIntent.getBroadcast(c, id, Intent(c, ReceptorInstalacion::class.java), banderas).intentSender)
            }
        } catch (e: Exception) {
            try { instalador.abandonSession(id) } catch (x: Exception) {}
            throw e
        }
    }

    /** true si recién se actualizó desde acá y hay que volver a mostrar la app. Vale una sola vez. */
    fun hayQueVolver(c: Context): Boolean {
        val p = prefs(c)
        val cuando = p.getLong("volver", 0)
        // Android también cierra la app al tocarle el permiso para instalar: ahí sigue la misma versión y no hay que tapar el cartel.
        if (cuando == 0L || instalada(c) <= p.getLong("volver_de", Long.MAX_VALUE)) return false
        p.edit().remove("volver").apply()
        return System.currentTimeMillis() - cuando in 0..5 * 60 * 1000L
    }

    private fun termino(problema: String?) {
        instalando.set(false)
        principal.post { problema?.let { alFallar?.invoke(it) }; alFallar = null }
    }

    /** Lo que contesta el sistema: que hace falta el sí de la persona, o cómo terminó. */
    fun contesto(c: Context, i: Intent) {
        val estado = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (estado == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val cartel = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            // El cartel del sistema también guía si falta permitirle a esta app instalar.
            try {
                c.startActivity(cartel!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                // Si se sale del cartel sin contestar, el sistema puede no avisar: que se pueda volver a intentar.
                instalando.set(false)
            } catch (e: Exception) {
                termino("El sistema no dejó abrir el cartel para instalar.")
            }
            return
        }
        if (estado != PackageInstaller.STATUS_SUCCESS) prefs(c).edit().remove("volver").apply()
        termino(when (estado) {
            PackageInstaller.STATUS_SUCCESS -> null
            PackageInstaller.STATUS_FAILURE_ABORTED -> "No se actualizó: quedó cancelado."
            PackageInstaller.STATUS_FAILURE_STORAGE -> "No hay lugar para instalar la actualización."
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "Esta versión no se puede poner encima de la que tenés."
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "El sistema bloqueó la instalación."
            else -> "No se pudo actualizar (${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: estado})."
        })
    }
}

class ReceptorInstalacion : BroadcastReceiver() {
    override fun onReceive(contexto: Context, intent: Intent) = Actualizar.contesto(contexto, intent)
}
