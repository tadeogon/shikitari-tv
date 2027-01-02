package com.pachi.tv

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.io.File
import java.io.FileNotFoundException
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
    var servidor = "https://github.com"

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

    // ---------- Que no se corte ----------

    private var sosten: Sosten? = null

    /**
     * Mientras suena Alunara, Ziota queda conectada a su servicio de música.
     *
     * Entre un tema y otro Alunara frena del todo, y desde Android 12 el sistema no la deja volver a primer plano si no
     * está en pantalla: al minuto le cortaba el servicio, y la música seguía sin que Ziota la viera ni la pudiera pausar.
     * Con alguien conectado, el sistema no le corta el servicio. En las teles anteriores no pasa, y no hace falta.
     */
    fun sostener(contexto: Context, c: MediaController) {
        if (Build.VERSION.SDK_INT < 31 || sosten?.de(c) == true) return
        sosten?.soltar()
        sosten = Sosten(contexto.applicationContext, c).takeIf { it.conectar() }
    }

    private class Sosten(private val app: Context, private val c: MediaController) : MediaController.Callback(), ServiceConnection {
        private val irse = Runnable { soltar() }
        private var suelta = false

        fun de(otro: MediaController) = c.sessionToken == otro.sessionToken

        fun conectar(): Boolean {
            val servicio = Intent("androidx.media3.session.MediaSessionService").setClassName(PAQUETE, "$PAQUETE.playback.AlunaraPlaybackService")
            val anda = try { app.bindService(servicio, this, Context.BIND_AUTO_CREATE) } catch (e: Exception) { false }
            // Aunque conteste que no, Android pide desconectarse.
            if (!anda) { try { app.unbindService(this) } catch (e: Exception) {}; return false }
            c.registerCallback(this, principal)
            onPlaybackStateChanged(c.playbackState)
            return true
        }

        /** En pausa por un minuto ya no hace falta: si se sigue conectado, la tele no puede recuperar esa memoria. */
        override fun onPlaybackStateChanged(estado: PlaybackState?) {
            principal.removeCallbacks(irse)
            if (estado?.state != PlaybackState.STATE_PLAYING) principal.postDelayed(irse, 60_000)
        }

        override fun onSessionDestroyed() = soltar()
        override fun onServiceConnected(nombre: ComponentName?, s: IBinder?) {}
        override fun onNullBinding(nombre: ComponentName?) = soltar()
        // Alunara se cerró: sin soltarla, Android la volvería a abrir sola.
        override fun onServiceDisconnected(nombre: ComponentName?) = soltar()

        fun soltar() {
            if (suelta) return
            suelta = true
            principal.removeCallbacks(irse)
            c.unregisterCallback(this)
            try { app.unbindService(this) } catch (e: Exception) {}
            if (sosten === this) sosten = null
        }
    }

    // ---------- Qué hay para bajar ----------

    class Nueva(val codigo: Long, val version: String, val url: String)

    /** Con el nombre de la última publicación (v0.2.6), qué hay que bajar; null si no es más nueva que [instalada]. */
    fun leer(etiqueta: String, procesador: String, instalada: Long): Nueva? {
        val n = Regex("v?(\\d{1,4})\\.(\\d{1,2})\\.(\\d{1,2})").matchEntire(etiqueta)?.groupValues ?: throw IOException("etiqueta rara")
        // Así arma su autor el número de versión: 0.2.6 es 206.
        val codigo = n[1].toLong() * 10_000 + n[2].toLong() * 100 + n[3].toLong()
        if (codigo <= instalada) return null
        val version = etiqueta.removePrefix("v")
        return Nueva(codigo, version, "$servidor/$LUGAR/releases/download/$etiqueta/alunara-$version.$procesador.apk")
    }

    /**
     * La página de «la última versión» manda a la de esa versión: con esa dirección alcanza. No se usa la API de GitHub
     * porque sin cuenta contesta 60 veces por hora para toda la casa, y cuando se acaban falla.
     */
    private fun mirar(c: Context): Nueva? {
        val x = abrir("$servidor/$LUGAR/releases/latest").apply { instanceFollowRedirects = false }
        val lugar = try {
            if (x.responseCode !in 300..399) throw IOException("GitHub contestó ${x.responseCode}")
            x.getHeaderField("Location") ?: throw IOException("sin dirección")
        } finally { x.disconnect() }
        return leer(lugar.substringAfter("/releases/tag/", ""), procesador() ?: throw IOException("procesador"), codigo(c))
    }

    private fun abrir(direccion: String) = (URL(direccion).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        useCaches = false
    }

    /** Lo baja entero. Que sea el verdadero lo dice la firma, que cubre todo el archivo: se mira después, en [esDelAutor]. */
    private fun bajar(n: Nueva, destino: File, avance: (Int) -> Unit) {
        val x = abrir(n.url)
        try {
            val total = x.contentLengthLong
            if (x.responseCode == 200 && total !in 1..TOPE) throw Actualizar.Rota()
            var van = 0L
            var dicho = -1
            x.inputStream.use { entra ->
                destino.outputStream().use { sale ->
                    val pedazo = ByteArray(64 * 1024)
                    while (true) {
                        val k = entra.read(pedazo)
                        if (k < 0) break
                        van += k
                        if (van > total) throw Actualizar.Rota()
                        sale.write(pedazo, 0, k)
                        val p = (van * 100 / total).toInt()
                        if (p / 10 != dicho) { dicho = p / 10; avance(p) }
                    }
                }
            }
            if (van != total) throw Actualizar.Rota()
        } finally {
            x.disconnect()
        }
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
            val problema = try {
                val n = mirar(c)
                if (n == null) "Ya tenés la última versión de Alunara" else {
                    bajar(n, copia) { p -> principal.post { cuenta(if (p < 100) "Bajando Alunara ${n.version}… $p %" else "Instalando Alunara…") } }
                    if (!esDelAutor(c, copia)) "Lo que llegó no está firmado por el autor de Alunara. No se instaló."
                    else { entregar(c, copia); null }
                }
            } catch (e: Throwable) {
                when {
                    // La versión ya figura pero su autor todavía no subió el archivo.
                    e is FileNotFoundException -> "La versión nueva de Alunara todavía no se puede bajar. Probá más tarde."
                    e is Actualizar.Rota -> "La descarga llegó mal. Probá de nuevo."
                    e is IOException && c.cacheDir.usableSpace < LUGAR_LIBRE -> "No hay lugar para bajar Alunara."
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
    private const val LUGAR_LIBRE = 50L * 1024 * 1024
}

class ReceptorAlunara : BroadcastReceiver() {
    override fun onReceive(contexto: Context, intent: Intent) = Alunara.contesto(contexto, intent)
}
