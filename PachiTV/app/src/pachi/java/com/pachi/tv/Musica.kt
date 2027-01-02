package com.pachi.tv

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.KeyEvent
import java.io.File
import java.net.URL
import java.util.concurrent.Executors

/**
 * Android solo deja ver qué música suena a las apps con este servicio habilitado (permiso que se da una vez
 * por ADB: `cmd notification allow_listener com.pachi.tv/com.pachi.tv.MusicaListener`).
 * También le pasa al Centro de Control las notificaciones de la tele.
 */
class MusicaListener : NotificationListenerService() {
    override fun onListenerConnected() { activo = this }
    override fun onListenerDisconnected() { if (activo === this) activo = null }
    override fun onNotificationPosted(sbn: StatusBarNotification?) { avisar() }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { avisar() }

    private fun avisar() { alCambiar?.let { Handler(Looper.getMainLooper()).post(it) } }

    companion object {
        /** El servicio conectado; null si Android todavía no le dio permiso o no lo arrancó. */
        @Volatile var activo: MusicaListener? = null
            private set
        /** El Centro de Control, mientras está abierto, se entera de los avisos nuevos. */
        @Volatile var alCambiar: (() -> Unit)? = null
    }
}

/**
 * Qué música suena en la tele. La isla, la música en pantalla y los menús leen de acá y se enteran por [alCambiar].
 */
class Musica(private val contexto: Context) {

    private val administrador = contexto.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val audio = contexto.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val componente = ComponentName(contexto, MusicaListener::class.java)
    private val guardado = Apps.prefs(contexto)
    private val espera = Handler(Looper.getMainLooper())
    private var controlador: MediaController? = null
    private val observadas = mutableListOf<MediaController>()
    /** De qué imagen salió la tapa de ahora: la que mandó la app, una dirección o [GUARDADA]. */
    private var firmaTapa: Any? = null
    private val hiloTapas by lazy { Executors.newSingleThreadExecutor() }
    /** La última tapa queda en un archivo: así la isla la muestra aunque la app ya haya soltado la música. */
    private val archivoTapa = File(contexto.filesDir, "tapa.jpg")

    /** Avisa que cambió el tema, la tapa o la pausa. */
    val alCambiar = ArrayList<() -> Unit>()

    var titulo = ""
        private set
    var artista = ""
        private set
    var disco = ""
        private set
    var tapa: Bitmap? = null
        private set

    /** Sin música activa, mostrando el último tema que sonó (OK lo retoma). */
    var dormida = false
        private set

    val hay get() = controlador != null || dormida
    val sonando get() = controlador?.playbackState?.state == PlaybackState.STATE_PLAYING

    /** App que está sonando (null si no hay ninguna). */
    val app: String? get() = controlador?.packageName

    /** La última app de música que sonó, aunque ahora esté en pausa. */
    val ultimaApp: String? get() = guardado.getString("isla_paquete", null)

    private val sesionesCambiaron = MediaSessionManager.OnActiveSessionsChangedListener { refrescar() }
    private val estadoCambio = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = refrescar()
        override fun onMetadataChanged(metadata: MediaMetadata?) = refrescar()
    }

    /** Empieza a escuchar. Sin el permiso de música no pasa nada: la isla no aparece. */
    fun iniciar() {
        try {
            administrador.addOnActiveSessionsChangedListener(sesionesCambiaron, componente)
            refrescar()
        } catch (e: SecurityException) {
            controlador = null
            dormida = false
        }
    }

    fun detener() {
        administrador.removeOnActiveSessionsChangedListener(sesionesCambiaron)
        observadas.forEach { it.unregisterCallback(estadoCambio) }
        observadas.clear()
        controlador = null
        espera.removeCallbacksAndMessages(null)
        if (tapa == null) firmaTapa = null // Si justo se estaba buscando, la próxima vez se busca de nuevo.
    }

    private fun refrescar() {
        leer()
        alCambiar.toList().forEach { it() }
    }

    private fun leer() {
        val sesiones = try { administrador.getActiveSessions(componente) } catch (e: SecurityException) { emptyList() }
        // Se escuchan todas las sesiones: así la isla se entera aunque una empiece a sonar más tarde.
        for (s in sesiones) if (observadas.none { it.sessionToken == s.sessionToken }) {
            s.registerCallback(estadoCambio)
            observadas.add(s)
        }
        // Lo que está sonando siempre cuenta, aunque la app (como SmartTube) no diga el nombre del tema.
        // La sesión actual sigue valiendo mientras carga o cambia de tema, para que la isla no parpadee.
        // De las demás en pausa, solo las que dicen qué tema tienen: algunas apps dejan sesiones viejas vacías.
        // Si dos dicen que suenan, la que tiene nombre: la de YouTube del Fire Stick a veces queda colgada, sin nada.
        val suenan = sesiones.filter { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        suenan.firstOrNull { it.packageName == Alunara.PAQUETE }?.let { Alunara.sostener(contexto, it) }
        val elegido = suenan.firstOrNull { !it.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank() } ?: suenan.firstOrNull()
            ?: sesiones.firstOrNull { it.sessionToken == controlador?.sessionToken && it.playbackState?.state in DE_PASO }
            ?: sesiones.firstOrNull {
                it.playbackState?.state == PlaybackState.STATE_PAUSED && !it.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank()
            }
        controlador = elegido
        val datos = elegido?.metadata
        val nombre = datos?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: datos?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: elegido?.let { nombreDe(it.packageName) }
        if (elegido == null || nombre.isNullOrBlank()) {
            controlador = null
            // Spotify suelta la música al rato de pausarla: la isla queda con el último tema, lista para seguir.
            dormida = recordarUltimo()
            return
        }
        dormida = false
        titulo = nombre
        artista = datos?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: datos?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
        disco = datos?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""
        val imagen = datos?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: datos?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: datos?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        // La tapa que manda la app puede ser enorme: se guarda una copia chica, para no tener esa foto ocupando
        // memoria mientras Ziota está detrás de otra app. Algunas no mandan la imagen sino dónde está.
        val lugar = if (imagen != null) null else LUGARES.firstNotNullOfOrNull { datos?.getString(it)?.takeIf(String::isNotBlank) }
        val firma: Any? = imagen?.let { System.identityHashCode(it) to it.generationId } ?: lugar
        val deMusica = elegido.packageName in DE_MUSICA
        if (firma != firmaTapa) {
            firmaTapa = firma
            tapa = imagen?.let { achicar(it) }
            if (lugar != null) traerTapa(lugar, deMusica) else if (deMusica) guardarTapa(tapa)
        }
        anotar(elegido.packageName)
    }

    private fun nombreDe(paquete: String): String = Apps.buscar(paquete)?.nombre ?: try {
        val pm = contexto.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(paquete, 0)).toString()
    } catch (e: Exception) {
        "Música"
    }

    /** El nombre de la app de donde sale la música, para mostrarlo. */
    fun nombreDeLaApp(): String? = (app ?: ultimaApp.takeIf { dormida })?.let { nombreDe(it) }

    private fun anotar(paquete: String) {
        if (paquete !in DE_MUSICA) return
        if (guardado.getString("isla_titulo", null) == titulo && guardado.getString("isla_paquete", null) == paquete) return
        // Un tema sin tapa: que no quede la del anterior.
        if (firmaTapa == null) guardarTapa(null)
        guardado.edit().putString("isla_paquete", paquete).putString("isla_titulo", titulo).putString("isla_artista", artista).apply()
    }

    private fun recordarUltimo(): Boolean {
        val paquete = guardado.getString("isla_paquete", null) ?: return false
        val nombre = guardado.getString("isla_titulo", null) ?: return false
        if (Apps.intentDe(contexto, paquete) == null) return false
        titulo = nombre
        artista = guardado.getString("isla_artista", "") ?: ""
        if (firmaTapa != GUARDADA) {
            firmaTapa = GUARDADA
            tapa = null
            conTapa(GUARDADA) { if (archivoTapa.exists()) BitmapFactory.decodeFile(archivoTapa.path) else null }
        }
        return true
    }

    /** Por dónde va el tema y cuánto dura, en milisegundos; null si la app no lo dice. */
    fun progreso(): Pair<Long, Long>? {
        val total = controlador?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        if (total <= 0) return null
        return (posicion() ?: return null).coerceIn(0, total) to total
    }

    /** Por dónde va el tema, en milisegundos; null si la app no lo dice. */
    fun posicion(): Long? {
        val estado = controlador?.playbackState ?: return null
        if (estado.position < 0) return null
        var pos = estado.position
        if (estado.state == PlaybackState.STATE_PLAYING && estado.lastPositionUpdateTime > 0) {
            pos += ((SystemClock.elapsedRealtime() - estado.lastPositionUpdateTime) * estado.playbackSpeed).toLong()
        }
        return pos
    }

    /** Antes de darle una orden a Alunara: que arranque ya conectada. */
    private fun sostener() { controlador?.let { if (it.packageName == Alunara.PAQUETE) Alunara.sostener(contexto, it) } }

    fun anterior() { sostener(); controlador?.transportControls?.skipToPrevious() ?: tecla(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
    fun siguiente() { sostener(); controlador?.transportControls?.skipToNext() ?: tecla(KeyEvent.KEYCODE_MEDIA_NEXT) }

    fun alternar() {
        val c = controlador ?: return retomar()
        if (sonando) c.transportControls.pause() else { sostener(); c.transportControls.play() }
    }

    /**
     * Retoma la música sin abrir la app: la tele le manda "play" a la última que sonó (la misma tecla que el botón
     * de reproducir del control). Si en un rato no arrancó, abre la app.
     */
    private fun retomar() {
        tecla(KeyEvent.KEYCODE_MEDIA_PLAY)
        val paquete = ultimaApp ?: return
        espera.postDelayed({
            if (!sonando) Apps.intentDe(contexto, paquete)?.let {
                try { contexto.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
            }
        }, 3000)
    }

    private fun tecla(codigo: Int) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, codigo))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, codigo))
    }

    // ---------- Tapas ----------

    /** Busca una tapa en segundo plano y la pone, si para entonces sigue siendo la que hace falta. */
    private fun conTapa(firma: Any, buscar: () -> Bitmap?) = hiloTapas.execute {
        val b = try { buscar() } catch (e: Throwable) { null } ?: return@execute
        espera.post {
            if (firma != firmaTapa) return@post
            tapa = b
            alCambiar.toList().forEach { it() }
        }
    }

    private fun traerTapa(lugar: String, guardarla: Boolean) {
        if (guardarla) guardarTapa(null)
        conTapa(lugar) {
            val entrada = if (lugar.startsWith("http")) URL(lugar).openConnection().apply { connectTimeout = 6000; readTimeout = 6000 }.getInputStream()
            else contexto.contentResolver.openInputStream(Uri.parse(lugar))
            val datos = entrada?.use { it.readBytes() } ?: return@conTapa null
            val medida = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(datos, 0, datos.size, medida)
            var paso = 1
            while (maxOf(medida.outWidth, medida.outHeight) / (paso * 2) >= 512) paso *= 2
            BitmapFactory.decodeByteArray(datos, 0, datos.size, BitmapFactory.Options().apply { inSampleSize = paso })
                ?.let { achicar(it) }?.also { if (guardarla) guardarTapa(it) }
        }
    }

    private fun guardarTapa(b: Bitmap?) = hiloTapas.execute {
        try {
            if (b == null) archivoTapa.delete() else archivoTapa.outputStream().use { achicar(b, 256).compress(Bitmap.CompressFormat.JPEG, 88, it) }
        } catch (e: Exception) {
            // Sin lugar en la tele: queda la nota musical.
        }
    }

    private fun achicar(b: Bitmap, maximo: Int = 512): Bitmap {
        val lado = maxOf(b.width, b.height)
        if (lado <= maximo) return b
        val f = maximo.toFloat() / lado
        return try {
            Bitmap.createScaledBitmap(b, maxOf(1, (b.width * f).toInt()), maxOf(1, (b.height * f).toInt()), true)
        } catch (e: Throwable) {
            b
        }
    }

    private companion object {
        const val GUARDADA = "guardada"
        val LUGARES = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
        /** Solo estas se recuerdan al soltar la sesión: un video o una peli no tiene que quedar en la isla. */
        val DE_MUSICA = setOf(
            "com.spotify.tv.android", "com.spotify.music", "com.google.android.youtube.tvmusic", "com.amazon.mp3",
            "deezer.android.tv", "deezer.android.app", "com.aspiro.tidal", "com.apple.android.music", "com.soundcloud.android", Alunara.PAQUETE,
        )
        val DE_PASO = setOf(
            PlaybackState.STATE_PAUSED, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING,
            PlaybackState.STATE_SKIPPING_TO_NEXT, PlaybackState.STATE_SKIPPING_TO_PREVIOUS, PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM,
        )
    }
}
