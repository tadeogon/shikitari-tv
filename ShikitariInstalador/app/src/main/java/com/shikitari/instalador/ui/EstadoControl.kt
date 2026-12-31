package com.shikitari.instalador.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.shikitari.instalador.Bitacora
import com.shikitari.instalador.ConexionTv
import com.shikitari.instalador.ControlActivity
import com.shikitari.instalador.R
import com.shikitari.instalador.SamsungTv
import java.text.Normalizer
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Una app instalada en la tele. */
data class AppTele(val pkg: String, val nombre: String)

/**
 * Lo que hace falta para manejar la tele: su imagen en vivo (y la luz que sale de ella), las teclas del control,
 * el volumen y las apps instaladas. Acá no se dibuja nada.
 */
class EstadoControl(private val app: EstadoApp) {

    private val contexto: Context get() = app.contexto
    private val prefs = contexto.getSharedPreferences("app", Context.MODE_PRIVATE)

    // Cada cosa en su propio hilo: la captura no frena las teclas, y las teclas salen en orden.
    private val hiloCaptura = Executors.newSingleThreadExecutor()
    private val hiloTeclas = Executors.newSingleThreadExecutor()
    private val hiloApps = Executors.newSingleThreadExecutor()
    private val capturando = AtomicBoolean(false)

    /** La luz que sale de la tele, para iluminar la app. */
    val luz = EstadoLuz()
    /** Los dibujos de las apps. */
    val caras = CarasTele(app)
    private val mando = MandoRapido(app.tv, app.contexto)

    var imagen by mutableStateOf<ImageBitmap?>(null)
        private set
    var aviso by mutableStateOf<String?>(null)
        private set
    var pausa by mutableStateOf(false)
        private set

    // Video en vivo. Si la tele no lo manda (las viejas no pueden; una recién prendida, a veces tampoco), van fotos, una
    // por segundo, y cada tanto se vuelve a probar el video por atrás, sin sacarlas.
    var videoFallo by mutableStateOf(false)
    var enVivo by mutableStateOf(false)
        private set
    var probando by mutableStateOf(false)
        private set
    private var pruebas = 0

    fun alVideo(e: VideoTv.Estado) {
        when (e) {
            VideoTv.Estado.CONECTANDO -> enVivo = false
            VideoTv.Estado.EN_VIVO -> {
                enVivo = true
                videoFallo = false
                probando = false
                pruebas = 0
            }
            VideoTv.Estado.FALLO -> {
                enVivo = false
                probando = false
                if (!videoFallo) Bitacora.anotar(contexto, "▸ Vista en vivo: la tele no mandó video, se usan fotos")
                videoFallo = true
            }
        }
    }

    /** Cuánto falta para volver a probar el video, en milisegundos: 10 segundos, 20, 40… hasta 5 minutos. */
    fun esperaVideo() = (10_000L shl minOf(pruebas, 5)).coerceAtMost(300_000)

    fun probarVideo() {
        pruebas++
        probando = true
    }

    var apps by mutableStateOf<List<AppTele>>(emptyList())
        private set
    /** Si no se pudieron leer, por qué. */
    var errorApps by mutableStateOf<String?>(null)
        private set
    var favoritas by mutableStateOf(leerFavoritas())
        private set
    private var instaladasPorVos: Set<String> = emptySet() // las de "-3"; el resto vino de fábrica
    private var appsDe: String? = null

    fun cerrar() {
        despertar()
        dejarDeContar()
        hiloCaptura.shutdownNow()
        hiloTeclas.shutdownNow()
        hiloVolumen.shutdownNow()
        hiloApps.shutdownNow()
        mando.apagar()
        caras.cerrar()
    }

    // ---------- Vista de la TV ----------

    fun alternarPausa() { pausa = !pausa }

    /** Se conectó otra tele: se vuelve a probar el video y se olvida la imagen de la anterior. */
    fun otraTele() {
        videoFallo = false
        probando = false
        pruebas = 0
        pausa = false
        imagen = null
        aviso = null
        abierta = null
        dormida = false
        protegida = false
        dejarDeContar()
        if (app.conectada == null) luz.apagar()
    }

    /** Pide una captura; si la anterior todavía no llegó, saltea esta vuelta para no amontonar pedidos. */
    fun pedirCaptura() {
        if (!capturando.compareAndSet(false, true)) return
        hiloCaptura.execute {
            try {
                val datos = app.tv.leerBinario("screencap -p")
                val opciones = BitmapFactory.Options().apply { inSampleSize = 2 } // la mitad alcanza para el celular
                val foto = BitmapFactory.decodeByteArray(datos, 0, datos.size, opciones)
                val chica = foto?.let { Bitmap.createScaledBitmap(it, EstadoLuz.MEDIO_ANCHO, EstadoLuz.MEDIO_ALTO, true) }
                app.enUi {
                    if (pausa) return@enUi
                    if (foto == null || chica == null) {
                        aviso = "No llegó la imagen. Pruebo de nuevo"
                    } else {
                        imagen = foto.asImageBitmap()
                        aviso = null
                        llegoLuz(chica)
                    }
                }
            } catch (e: Exception) {
                app.enUi { aviso = "No se pudo ver la pantalla" }
            } finally {
                capturando.set(false)
            }
        }
    }

    /** La última imagen del video, para que no quede un hueco cuando se deja de mirar. */
    fun recordarImagen(b: Bitmap) { imagen = b.asImageBitmap() }

    /** Netflix y otras apps protegidas salen negras. Si dura un rato, se avisa y la luz pasa a ser la de la app. */
    var protegida by mutableStateOf(false)
        private set
    private val reloj = Handler(Looper.getMainLooper())
    private var contando = false
    /** Con la tele quieta no llegan más imágenes: que sigue negra lo dice el reloj, no la imagen siguiente. */
    private val sigueNegra = Runnable {
        contando = false
        protegida = true
        luz.apagar()
        mirarAbierta()
    }

    private fun dejarDeContar() {
        reloj.removeCallbacks(sigueNegra)
        contando = false
    }

    /** Llega una imagen chica de la tele (de [EstadoLuz.MEDIO_ANCHO] × [EstadoLuz.MEDIO_ALTO]). Se llama en la pantalla. */
    fun llegoLuz(chica: Bitmap) {
        if (!esNegra(chica)) {
            dejarDeContar()
            protegida = false
            luz.alumbrar(chica)
        } else if (!protegida && !contando) {
            contando = true
            reloj.postDelayed(sigueNegra, 2500)
        }
    }

    private fun esNegra(b: Bitmap): Boolean {
        for (x in 1 until b.width step 6) for (y in 1 until b.height step 6) {
            val p = b.getPixel(x, y)
            if ((p shr 16 and 255) + (p shr 8 and 255) + (p and 255) > 36) return false
        }
        return true
    }

    /** La app que se está viendo en la tele (null si no se sabe). */
    var abierta by mutableStateOf<String?>(null)
        private set

    /** La tele está en reposo: se ve negra porque no hay nada prendido, no porque una app se tape. */
    var dormida by mutableStateOf(false)
        private set

    fun mirarAbierta() {
        if (app.conectada == null) return
        hiloApps.execute {
            val t = app.tv.leerSuave("dumpsys activity activities | grep -m1 -E 'mResumedActivity|topResumedActivity'; dumpsys power | grep -m1 mWakefulness=") ?: return@execute
            val pkg = Regex("u\\d+ ([\\w.]+)/").find(t)?.groupValues?.get(1)
            val reposo = Regex("mWakefulness=(\\w+)").find(t)?.groupValues?.get(1) in setOf("Asleep", "Dozing")
            app.enUi { abierta = pkg; dormida = reposo }
        }
    }

    // ---------- Control remoto ----------

    private val cola = LinkedBlockingQueue<String>()

    /** Abre el camino rápido de las teclas (si la tele tiene Ziota 2). Mientras tanto anda el de siempre. */
    fun prepararMando() {
        val ip = app.conectada?.ip ?: return
        mando.preparar(ip)
    }

    private val espera = Handler(Looper.getMainLooper())

    /** Con la app cerrada, el ayudante de la tele se apaga: allá la memoria es poca. Si vuelve enseguida, sigue abierto. */
    fun descansar() {
        viendoLaTele(false)
        espera.postDelayed({ if (!hiloTeclas.isShutdown) hiloTeclas.execute { mando.cerrar() } }, 20_000)
    }

    fun despertar() = espera.removeCallbacksAndMessages(null)

    /** Empezó o terminó de llegar la imagen de la tele, en video o en fotos. Ver [MandoRapido.viendo]. */
    fun viendoLaTele(si: Boolean) = mando.viendo(if (si) app.conectada?.ip else null)

    /**
     * Manda una tecla. Si se aprietan más rápido de lo que la tele puede, salen juntas en un solo pedido.
     * [repetida] = se está manteniendo apretada: esas no se amontonan, para que al soltar pare enseguida.
     */
    fun mandarTecla(codigo: String, repetida: Boolean = false) {
        val ip = app.conectada?.ip ?: return
        if (repetida && cola.size >= 2) return
        cola.add(codigo)
        hiloTeclas.execute {
            val juntas = ArrayList<String>()
            cola.drainTo(juntas, 8)
            if (juntas.isEmpty()) return@execute
            try {
                if (!mando.mandar(ip, juntas)) {
                    // «Mantener» no se puede mezclar con las demás en un mismo pedido.
                    var i = 0
                    while (i < juntas.size) {
                        val larga = juntas[i].startsWith(LARGA)
                        val hasta = if (larga) i + 1 else (i until juntas.size).firstOrNull { juntas[it].startsWith(LARGA) } ?: juntas.size
                        app.tv.ejecutar("input keyevent " + if (larga) "--longpress " + juntas[i].removePrefix(LARGA) else juntas.subList(i, hasta).joinToString(" "), segundos = 10)
                        i = hasta
                    }
                    mando.preparar(ip) // que la próxima ya vaya por el camino rápido
                }
                // Que la vista muestre enseguida el cambio, sin esperar al próximo segundo.
                app.enUi { if (!pausa && videoFallo) pedirCaptura() }
            } catch (e: Exception) {
                app.enUi { app.cartel.avisar(false, "No llegó a la tele. Fijate que siga prendida.") }
            }
        }
    }

    fun mantenerTecla(codigo: String) = mandarTecla(LARGA + codigo)

    /** Escribe en el campo que esté abierto en la tele. Los acentos no pasan por este camino: van sin tilde. */
    fun escribir(texto: String, entrar: Boolean) {
        val limpio = Normalizer.normalize(texto, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").filter { it.code in 32..126 }
        hiloTeclas.execute {
            try {
                if (limpio.isNotBlank()) app.tv.ejecutar("input text ${ConexionTv.comillas(limpio.replace("%", "").replace(" ", "%s"))}", segundos = 20)
                if (entrar) app.tv.ejecutar("input keyevent KEYCODE_ENTER", segundos = 10)
                app.enUi { if (!pausa && videoFallo) pedirCaptura() }
            } catch (e: Exception) {
                app.enUi { app.cartel.avisar(false, "No llegó a la tele. Fijate que siga prendida.") }
            }
        }
    }

    // ---------- Volumen ----------
    // Por HDMI, el Fire Stick ignora el volumen («fixed volume device»): hay que pedírselo a la tele.
    // Con parlante o auriculares Bluetooth sí lo maneja él.

    private val samsung = SamsungTv(contexto)
    private val hiloVolumen = Executors.newSingleThreadExecutor()
    private var volumenFijo = false
    private var volumenMirado = 0L
    private var volumenDe = ""
    private var teleSamsung: String? = null

    /** Si el control está a la vista, los botones de volumen del celular también manejan el de la tele. */
    @Volatile var alMando = false
    private val volumenEnCola = AtomicInteger()

    fun volumen(codigo: String, teclaSamsung: String, repetida: Boolean = false) {
        val ip = app.conectada?.ip ?: return
        // Manteniendo apretado no se amontonan: al soltar, para enseguida.
        if (repetida && volumenEnCola.get() >= 2) return
        volumenEnCola.incrementAndGet()
        hiloVolumen.execute {
            volumenEnCola.decrementAndGet()
            val ahora = System.currentTimeMillis()
            if (volumenDe != ip || ahora - volumenMirado > 20_000) {
                if (volumenDe != ip) {
                    volumenDe = ip
                    volumenFijo = false
                    teleSamsung = null
                }
                val audio = app.tv.leerSuave("dumpsys audio | grep -E 'mFixedVolumeDevices|STREAM_MUSIC:|Devices:'")
                if (audio != null) {
                    volumenMirado = ahora
                    volumenFijo = sinVolumenPropio(audio)
                }
            }
            if (!volumenFijo) {
                mandarTecla(codigo, repetida)
                return@execute
            }
            try {
                val tele = teleSamsung ?: run {
                    app.enUi { app.cartel.trabajando("Buscando el televisor") }
                    samsung.buscar(ip).also { teleSamsung = it }
                }
                if (tele == null) {
                    app.enUi { app.cartel.avisar(false, "Por HDMI el volumen lo maneja el televisor, y no encontré un Samsung en el Wi-Fi.") }
                    return@execute
                }
                val primera = !samsung.conPermiso(tele)
                if (primera) app.enUi { app.cartel.trabajando("Mirá el televisor y elegí Permitir para «Shikitari Control»") }
                samsung.tecla(tele, teclaSamsung)
                app.enUi { if (primera) app.cartel.avisar(true, "Listo: el volumen ahora va directo al televisor") else app.cartel.cerrar() }
            } catch (e: SamsungTv.SinPermiso) {
                app.enUi { app.cartel.avisar(false, "El televisor no dio permiso. Tocá de nuevo y elegí Permitir en la pantalla.") }
            } catch (e: Exception) {
                teleSamsung = null
                Bitacora.anotar(contexto, "▸ Volumen de la tele — falló\n${e.message}")
                app.enUi { app.cartel.avisar(false, "El televisor no contestó al volumen.") }
            }
        }
    }

    /** ¿La música sale por HDMI y la TV marca ese camino como de volumen fijo? */
    private fun sinVolumenPropio(audio: String): Boolean {
        val lineas = audio.lines().map { it.trim() }
        val fijos = lineas.firstOrNull { it.startsWith("mFixedVolumeDevices") }?.substringAfter('=')?.split(',')?.map { it.trim() }.orEmpty()
        val i = lineas.indexOfFirst { it.contains("STREAM_MUSIC:") }
        val sale = if (i < 0) "" else lineas.drop(i).firstOrNull { it.startsWith("Devices:") }.orEmpty()
        return "0x400" in fijos && sale.substringAfter(':').trim() == "hdmi"
    }

    // ---------- Apps ----------

    /** Lee las apps de la tele conectada (una vez por tele; [forzar] para releer). */
    fun cargarApps(forzar: Boolean = false) {
        val ip = app.conectada?.ip ?: return
        if (!forzar && appsDe == ip && apps.isNotEmpty()) return
        if (appsDe != ip) apps = emptyList()
        appsDe = ip
        errorApps = null
        hiloApps.execute {
            try {
                val terceros = paquetes(app.tv.ejecutar("pm list packages -3"))
                val todas = paquetes(app.tv.ejecutar("pm list packages")).toSet()
                // Ziota ya sabe cuáles se pueden abrir, cómo se llaman y tiene sus dibujos: se los pide.
                val ziota = if ("com.pachi.tv" in todas) caras.preguntar() else null
                // Sin Ziota, las instaladas más las conocidas que vinieron con la tele ("-3" no las lista: YouTube en el Chromecast).
                val quedan = if (ziota != null) ziota.nombres.keys + LAUNCHERS else terceros + ControlActivity.NOMBRES.keys
                val lista = quedan.distinct().filter { it in todas && it !in ControlActivity.OCULTAR }
                    .map { AppTele(it, ziota?.nombres?.get(it) ?: nombreLegible(it)) }
                    .sortedBy { it.nombre.lowercase() }
                app.enUi {
                    instaladasPorVos = terceros.toSet()
                    // La primera vez, las favoritas son las que ya tenías en la tele.
                    if (!prefs.contains(ControlActivity.CLAVE_FAVORITAS)) {
                        guardarFavoritas((ziota?.favoritas?.ifEmpty { null } ?: ControlActivity.FAVORITAS_INICIALES).filter { p -> lista.any { it.pkg == p } }.take(6))
                    }
                    apps = lista
                    errorApps = if (lista.isEmpty()) "No encontré apps en la tele." else null
                }
                if (ziota != null) caras.traer(ziota)
            } catch (e: Exception) {
                app.enUi { errorApps = "No se pudieron leer las apps. ${app.explicarError(e)}" }
            }
        }
    }

    private fun paquetes(salida: String) =
        salida.lines().map { it.trim().removePrefix("package:") }.filter { it.isNotBlank() && !it.contains(" ") }

    fun abrirApp(paquete: String, nombre: String) {
        app.cartel.trabajando("Abriendo $nombre")
        hiloTeclas.execute {
            try {
                var salida = app.tv.ejecutar("monkey -p $paquete 1 2>&1", segundos = 15)
                if (!abrio(salida)) {
                    // Algunas apps de TV solo tienen la entrada de Android TV.
                    salida = app.tv.ejecutar("monkey -p $paquete -c android.intent.category.LEANBACK_LAUNCHER 1 2>&1", segundos = 15)
                }
                val ok = abrio(salida)
                app.enUi {
                    if (ok) abierta = paquete
                    app.cartel.avisar(ok, if (ok) "$nombre está en la tele" else "$nombre no se pudo abrir: no tiene pantalla de inicio.")
                }
            } catch (e: Exception) {
                app.enUi { app.cartel.avisar(false, "No llegó a la tele. ${app.explicarError(e)}") }
            }
        }
    }

    /** monkey siempre avisa "no activities found for category MONKEY"; lo que importa es que haya mandado el evento. */
    private fun abrio(salida: String) =
        salida.contains("Events injected", true) && !salida.contains("monkey aborted", true)

    private fun leerFavoritas(): List<String> =
        (prefs.getString(ControlActivity.CLAVE_FAVORITAS, "") ?: "").split(',').filter { it.isNotBlank() }

    private fun guardarFavoritas(lista: List<String>) {
        prefs.edit().putString(ControlActivity.CLAVE_FAVORITAS, lista.distinct().joinToString(",")).apply()
        favoritas = leerFavoritas()
    }

    fun opcionesApp(paquete: String, nombre: String) {
        val esFavorita = paquete in favoritas
        app.dialogos.hoja = HojaPedida(
            nombre, null,
            listOf(
                Opcion("Abrir en la tele", R.drawable.i_abrir) { abrirApp(paquete, nombre) },
                Opcion(if (esFavorita) "Sacar de arriba" else "Dejar arriba", R.drawable.i_estrella) { alternarFavorita(paquete) },
                Opcion("Cerrar", R.drawable.i_cerrar) { cerrarApp(paquete, nombre) },
                Opcion("Guardar el instalador en el celular", R.drawable.i_bajar) { guardarEnCelular(paquete, nombre) },
                Opcion("Desinstalar", R.drawable.i_basura, peligro = true) { confirmarDesinstalar(paquete, nombre) },
            ),
        )
    }

    fun cerrarApp(paquete: String, nombre: String, listo: () -> Unit = {}) {
        if (paquete in LAUNCHERS) {
            app.cartel.avisar(false, "$nombre es el inicio de la tele: no conviene cerrarlo.")
            return
        }
        app.cartel.trabajando("Cerrando $nombre")
        hiloApps.execute {
            try {
                app.tv.ejecutar("am force-stop $paquete", segundos = 20)
                Bitacora.anotar(contexto, "▸ Cerrar $nombre\n$paquete")
                app.enUi { app.cartel.avisar(true, "$nombre quedó cerrada"); listo() }
            } catch (e: Exception) {
                app.enUi { app.cartel.avisar(false, "No se pudo cerrar $nombre. ${app.explicarError(e)}") }
            }
        }
    }

    /** Cuántas copias se están guardando (mientras tanto, la pantalla del celular no se apaga). */
    var guardando by mutableStateOf(0)
        private set

    private fun guardarEnCelular(paquete: String, nombre: String) {
        app.cartel.trabajando("Guardando $nombre")
        guardando++
        hiloApps.execute {
            var ultimo = 0L
            try {
                val g = Respaldo.guardar(contexto, app.tv, paquete, nombre) { hecho, total ->
                    val ahora = System.currentTimeMillis()
                    if (ahora - ultimo > 500 && total > 0) {
                        ultimo = ahora
                        val parte = (hecho * 100 / total).toInt()
                        app.enUi { app.cartel.trabajando("Guardando $nombre: $parte % de ${EstadoArchivos.tamano(total)}") }
                    }
                }
                Bitacora.anotar(contexto, "▸ Guardar el instalador en el celular\n$nombre ($paquete): ${g.archivo} (${EstadoArchivos.tamano(g.bytes)})")
                app.enUi { app.cartel.avisar(true, "Quedó en Descargas, carpeta ${Respaldo.CARPETA}: ${g.archivo}") }
            } catch (e: Exception) {
                Bitacora.anotar(contexto, "▸ Guardar APK en el celular — falló\n$nombre ($paquete): ${e.message}")
                app.enUi { app.cartel.avisar(false, "No se pudo guardar $nombre: ${e.message}. No salgas de la app mientras se guarda.") }
            } finally {
                app.enUi { guardando-- }
            }
        }
    }

    private fun confirmarDesinstalar(paquete: String, nombre: String) {
        if (paquete in ControlActivity.PROTEGIDAS) {
            app.cartel.avisar(false, "$nombre es parte de la tele: si la sacás, algo deja de andar.")
            return
        }
        val deFabrica = paquete !in instaladasPorVos
        val detalle = if (deFabrica)
            "Vino con la tele: se saca solo para tu usuario y se puede recuperar."
        else
            "Se borra de la tele con sus datos. Si la querés de nuevo, hay que volver a instalarla."
        app.dialogos.confirmacion = ConfirmacionPedida("¿Desinstalar $nombre?", detalle, "Desinstalar", peligro = true) { si ->
            if (si) desinstalar(paquete, nombre, deFabrica)
        }
    }

    private fun desinstalar(paquete: String, nombre: String, deFabrica: Boolean) {
        app.cartel.trabajando("Desinstalando $nombre")
        hiloApps.execute {
            val comando = if (deFabrica) "pm uninstall -k --user 0 $paquete" else "pm uninstall $paquete"
            val salida = try {
                app.tv.ejecutar("$comando 2>&1", segundos = 60)
            } catch (e: Exception) {
                "Error: ${e.message}"
            }
            val ok = salida.contains("Success")
            Bitacora.anotar(contexto, "▸ Desinstalar $nombre ($paquete)\n$ $comando\n$salida")
            app.enUi {
                if (ok) {
                    app.cartel.avisar(true, "$nombre desinstalada")
                    apps = apps.filter { it.pkg != paquete }
                    guardarFavoritas(favoritas - paquete)
                } else {
                    app.cartel.avisar(false, "No se pudo desinstalar $nombre: $salida")
                }
            }
        }
    }

    private fun alternarFavorita(paquete: String) = guardarFavoritas(if (paquete in favoritas) favoritas - paquete else favoritas + paquete)

    /** Nombre para mostrar: los conocidos con su nombre real; el resto, armado a partir del paquete. */
    private fun nombreLegible(paquete: String): String {
        ControlActivity.NOMBRES[paquete]?.let { return it }
        val ignorar = setOf("com", "org", "net", "tv", "android", "app", "apps", "mobile", "google", "atv", "androidtv", "leanback", "ui", "client", "launcher", "release", "player")
        val parte = paquete.split('.').lastOrNull { it.lowercase() !in ignorar && it.length > 1 }
            ?: paquete.substringAfterLast('.')
        return parte.replace('_', ' ').replace(Regex("([a-z])([A-Z])"), "$1 $2")
            .replaceFirstChar { it.uppercase() }
    }

    companion object {
        private const val LARGA = "larga:"
        /** Los inicios de la tele: no se cierran. */
        val LAUNCHERS = setOf("com.pachi.tv", "com.pachi.tv.trabajo", "com.milauncher.tv")
    }
}
