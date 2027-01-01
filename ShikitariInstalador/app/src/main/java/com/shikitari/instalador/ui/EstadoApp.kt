package com.shikitari.instalador.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shikitari.instalador.AccionesTv
import com.shikitari.instalador.Actualizar
import com.shikitari.instalador.AyudaClaude
import com.shikitari.instalador.Bitacora
import com.shikitari.instalador.BuscadorTvs
import com.shikitari.instalador.ConexionTv
import com.shikitari.instalador.ControlActivity
import com.shikitari.instalador.MisTvs
import com.shikitari.instalador.R
import com.shikitari.instalador.TvGuardada
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/**
 * Todo lo que la app sabe y hace, separado de cómo se dibuja: la TV conectada, Mis TVs,
 * el cartel de abajo, los botones del control y la charla con Claude.
 * Es la misma lógica que tenía la pantalla vieja, pasada en limpio.
 */
class EstadoApp(contextoActividad: Context) {

    val contexto: Context = contextoActividad
    private val prefs = contexto.getSharedPreferences("app", Context.MODE_PRIVATE)
    val tv: ConexionTv by lazy { ConexionTv.obtener(contexto) }
    val acciones by lazy { AccionesTv(contexto, tv) }
    val cartel = EstadoCartel()
    val dialogos = Dialogos()
    private val trabajo = Executors.newSingleThreadExecutor()
    private val principal = Handler(Looper.getMainLooper())

    var conectada by mutableStateOf<TvGuardada?>(null)
        private set
    var infoConectada by mutableStateOf("")
        private set
    var tvs by mutableStateOf(MisTvs.cargar(contexto))
        private set
    /** TVs que aparecieron en la búsqueda y todavía no están guardadas (IP → puerto). */
    var nuevas by mutableStateOf<Map<String, Int>>(emptyMap())
        private set

    /** A qué tele se está conectando ahora (para mostrarlo en la imagen, no solo en el cartel). */
    var conectandoCon by mutableStateOf<TvGuardada?>(null)
        private set
    /** La última que no contestó, para ofrecer probar de nuevo. */
    var noContesto by mutableStateOf<TvGuardada?>(null)
        private set
    /** La tele atiende pero espera que alguien acepte «¿Permitir depuración?» (o se fue el tiempo sin que lo acepten). */
    var pidePermiso by mutableStateOf(false)
        private set
    var buscando by mutableStateOf(false)
        private set
    /** Alguna pantalla pidió ir a «Agregar una tele» (la raíz la abre). */
    var pedirAgregar by mutableStateOf(false)

    fun enUi(f: () -> Unit) {
        principal.post(f)
    }

    fun cerrar() {
        pararVigia()
        tv.alFallar = null
        trabajo.shutdownNow()
        vigia.shutdownNow()
    }

    // ---------- Vigía de la conexión ----------
    // La conexión con la TV a veces queda «colgada» (la TV entró en reposo, el celular se bloqueó,
    // la TV cambió de puerto). Antes la app se quedaba esperando sin avisar. Ahora:
    // 1) cada 20 segundos, y al volver a la app, prueba si la TV contesta;
    // 2) si un pedido falla, prueba enseguida;
    // 3) si no contesta, reconecta sola (buscando el puerto nuevo si cambió);
    // 4) si tampoco puede, muestra arriba «Se desconectó» con un botón para volver a conectar.

    enum class Enlace { BIEN, RECONECTANDO, PERDIDO }

    companion object {
        /** Lo que se le da a la persona para ir a la tele, leer «¿Permitir depuración?» y aceptar, en segundos. */
        private const val PARA_ACEPTAR = 60L
    }

    var enlace by mutableStateOf(Enlace.BIEN)
        private set

    private val vigia = Executors.newSingleThreadExecutor()
    private val revisando = java.util.concurrent.atomic.AtomicBoolean(false)
    private val candado = Any()
    private var vigiaPrendido = false
    @Volatile
    private var ultimaRevision = 0L
    private val vuelta = object : Runnable {
        override fun run() {
            revisarConexion()
            principal.postDelayed(this, if (enlace == Enlace.PERDIDO || noContesto != null) 4_000 else 20_000)
        }
    }

    init {
        tv.alFallar = { revisarConexion() }
    }

    /** Se llama al volver a la app: revisa enseguida y después cada 20 s (cada 4 mientras no conecta). */
    fun iniciarVigia() {
        if (vigiaPrendido) return
        vigiaPrendido = true
        principal.post(vuelta)
    }

    /** Se llama al salir de la app (no tiene sentido revisar con la pantalla apagada). */
    fun pararVigia() {
        vigiaPrendido = false
        principal.removeCallbacks(vuelta)
    }

    /** Revisa la conexión en segundo plano (si ya se está revisando, no hace nada). */
    fun revisarConexion() {
        if (conectada == null) return mirarSiVolvio()
        // Si ya está perdida, se mira seguido si volvió, pero buscarla por toda la casa es solo una vez cada 15 s.
        val ahora = System.currentTimeMillis()
        val soloMirar = enlace == Enlace.PERDIDO && ahora - ultimaRevision < 15_000
        if (!revisando.compareAndSet(false, true)) return
        if (!soloMirar) ultimaRevision = ahora
        try {
            vigia.execute {
                try {
                    if (!soloMirar || conectada?.let { tv.atiende(it.ip, it.puerto) } == true) tvLista()
                } finally {
                    revisando.set(false)
                }
            }
        } catch (e: Exception) {
            revisando.set(false)
        }
    }

    /**
     * La que elegiste no contestó: se mira por atrás si volvió, y ahí se conecta sola. Solo si nadie atendió: si lo que falta
     * es tu permiso o el código, insistir no arregla nada. Y si atiende pero no conecta, cada vez se espera más.
     */
    private fun mirarSiVolvio() {
        val t = noContesto ?: return
        val ahora = System.currentTimeMillis()
        if (!nadieAtendio || conectandoCon != null || ahora < proximaSola || !revisando.compareAndSet(false, true)) return
        try {
            vigia.execute {
                try {
                    if (tv.atiende(t.ip, t.puerto) || tv.atiende(t.ip, 5555) || buscarla(ahora, t.ip)) enUi {
                        if (noContesto === t && conectandoCon == null) {
                            proximaSola = System.currentTimeMillis() + (30_000L shl minOf(vecesSola++, 4))
                            conectar(t, avisar = false, sola = true)
                        }
                    }
                } catch (e: Exception) {
                    // Seguirá sin contestar: se mira de nuevo en la próxima vuelta.
                } finally {
                    revisando.set(false)
                }
            }
        } catch (e: Exception) {
            revisando.set(false)
        }
    }
    /** Puede haber cambiado de puerto: se la busca en el Wi-Fi, pero una vez cada 20 segundos. */
    private fun buscarla(ahora: Long, ip: String): Boolean {
        if (ahora - ultimaBusqueda < 20_000) return false
        ultimaBusqueda = ahora
        return BuscadorTvs.buscar(contexto, segundos = 3, ip = ip).isNotEmpty()
    }
    @Volatile private var ultimaBusqueda = 0L
    @Volatile private var nadieAtendio = false
    private var vecesSola = 0
    private var proximaSola = 0L

    /**
     * Devuelve true si la TV contesta; si no, intenta reconectar sola. Se llama desde un hilo de fondo.
     * Si no hay forma, deja el aviso de «Se desconectó» y devuelve false.
     */
    private fun tvLista(): Boolean = synchronized(candado) {
        val t = conectada ?: return false
        val sigue = { conectada?.ip == t.ip }
        // Dos intentos: si la TV está cargada puede tardar, y cortar una conexión sana es peor que esperar.
        if (tv.responde(6) || (sigue() && tv.responde(8))) {
            if (enlace != Enlace.BIEN) enUi { enlace = Enlace.BIEN }
            return true
        }
        if (enlace != Enlace.PERDIDO) enUi { enlace = Enlace.RECONECTANDO }
        if (tv.isConnected) tv.soltar() // quedó colgada
        // Camino corto: misma IP y mismo puerto, sin volver a leer todo lo de la TV. Es lo que pasa al volver
        // a la app: Android le corta la red a los 5 segundos de salir.
        val corto = { try { tv.conectarSiHaceFalta(t.ip, t.puerto, sigue) { enUi { if (sigue()) pidePermiso = true } } } catch (e: Exception) { false } }
        // El celular y la tele pueden estar unos segundos sin verse después de cerrar la app (ver Mando.kt): se insiste un rato.
        val enSeguida = t.puerto > 0 && (corto() || (!pidePermiso && tv.esperarQueAtienda(t.ip, t.puerto, 10_000, sigue) && corto()))
        if (enSeguida) {
            enUi { enlace = Enlace.BIEN; pidePermiso = false }
            return true
        }
        val r = try {
            conectarA(t.ip, t.puerto, valer = sigue)
        } catch (e: Exception) {
            ""
        }
        if (!sigue()) return false
        val ok = r.contains("✓")
        Bitacora.anotar(contexto, "▸ Se cortó la conexión con ${t.nombre}\n" + if (ok) "Reconectada sola ✓" else "No se pudo reconectar sola.")
        enUi { enlace = if (ok) Enlace.BIEN else Enlace.PERDIDO }
        ok
    }

    /** Botón «Volver a conectar» del aviso. */
    fun volverAConectar() {
        val t = conectada ?: return
        conectar(t)
    }

    // ---------- Hacer cosas en segundo plano con el cartel ----------

    /** Si no hay TV conectada, avisa y devuelve false. */
    fun hayTv(): Boolean {
        if (conectada != null) return true
        cartel.avisar(false, "Primero conectá una tele: tocá su nombre arriba.")
        return false
    }

    /**
     * Hace algo en segundo plano mostrando el cartel, y guarda el resultado completo en el Historial.
     * Si [requiereTv] y no hay TV conectada, avisa en vez de intentarlo.
     */
    fun ejecutar(titulo: String, requiereTv: Boolean = true, alTerminar: ((String) -> Unit)? = null, accion: () -> String) {
        if (requiereTv && !hayTv()) return
        cartel.trabajando(titulo)
        trabajo.execute {
            val resultado = try {
                // Antes de mandar algo, confirmo que la TV contesta (si no, reconecto sola).
                if (requiereTv && !tvLista()) {
                    "Se perdió la conexión con la tele y no pude reconectar. Fijate que esté prendida y en el mismo Wi-Fi."
                } else {
                    accion()
                }
            } catch (e: Exception) {
                explicarError(e)
            }
            Bitacora.anotar(contexto, "▸ $titulo\n$resultado")
            // En el cartel va un resumen (si algo falló, eso); el detalle completo queda en el Historial.
            val mal = Regex("No se pudo|Error|Primero|No encontré|No apareció|rechazó|No hubo|Se perdió")
            val fallo = mal.containsMatchIn(resultado)
            val lineas = resultado.lines().filter { it.isNotBlank() }
            val resumen = when {
                lineas.size <= 1 -> resultado
                fallo -> lineas.filter { mal.containsMatchIn(it) }.take(2).joinToString("\n") + "\nEl detalle está en Historial."
                lineas.size <= 3 -> lineas.joinToString("\n")
                else -> "Listo. El detalle está en Historial."
            }
            enUi {
                cartel.avisar(!fallo, resumen.ifBlank { "Listo" })
                alTerminar?.invoke(resultado)
            }
        }
    }

    /** Traduce los errores más comunes de la conexión a algo entendible. */
    fun explicarError(e: Exception): String {
        val m = e.message.orEmpty()
        return when {
            m.contains("pairing is required", true) -> "La tele todavía no conoce este celular: agregala con el código."
            m.contains("connect() must be called", true) || m.contains("Se perdió la conexión", true) ->
                "Se perdió la conexión con la tele."
            m.contains("Primero tocá Conectar", true) -> "Primero conectá una tele: tocá su nombre arriba."
            m.contains("refused", true) || m.contains("ECONNREFUSED", true) -> "La tele rechazó la conexión. Probá conectarla de nuevo."
            m.contains("timed out", true) || m.contains("timeout", true) -> "No hubo respuesta: revisá que el celular esté en el mismo Wi-Fi que la tele."
            e is NumberFormatException -> "Completá los números."
            else -> "Error: ${m.ifBlank { e.javaClass.simpleName }}"
        }
    }

    // ---------- Mis TVs ----------

    /** Busca teles en el Wi-Fi. Se ve en la misma lista donde van apareciendo; el cartel sale solo si no hay ninguna. */
    fun buscarTvs() {
        if (buscando) return
        buscando = true
        trabajo.execute {
            val halladas = try {
                // Las nuevas se anuncian solas; Fire TV y las viejas (puerto 5555) hay que buscarlas una por una.
                // (si una tele aparece de las dos formas, gana el 5555: no pide código)
                val propias = try {
                    java.net.NetworkInterface.getNetworkInterfaces().toList()
                        .flatMap { it.inetAddresses.toList() }.mapNotNull { it.hostAddress }.toSet()
                } catch (e: Exception) { emptySet() }
                // (el propio celular también se anuncia si tiene la depuración prendida: no es una tele)
                (BuscadorTvs.buscar(contexto) + BuscadorTvs.buscarViejas(contexto)).filterKeys { it !in propias }
            } catch (e: Exception) {
                emptyMap()
            }
            val guardadas = MisTvs.cargar(contexto).map { it.ip }.toSet()
            enUi {
                buscando = false
                nuevas = halladas.filterKeys { it !in guardadas }
                if (halladas.isEmpty()) cartel.avisar(false, "No apareció ninguna tele. Fijate que esté prendida, en el mismo Wi-Fi y con la depuración activada.")
                else if (nuevas.isEmpty()) cartel.avisar(true, "No hay teles nuevas: las que encontré ya las tenés.")
            }
        }
    }

    /** Al abrir la app se conecta sola con la última tele que usaste. */
    fun conectarUltima() {
        if (conectada != null || conectandoCon != null) return
        val ip = ipGuardada()
        val t = tvs.find { it.ip == ip } ?: tvs.singleOrNull() ?: return
        conectar(t, avisar = false)
    }

    fun conectar(t: TvGuardada, avisar: Boolean = true, sola: Boolean = false) {
        if (conectandoCon == t) return
        if (!sola) { vecesSola = 0; proximaSola = 0 }
        conectandoCon = t
        noContesto = null
        pidePermiso = false
        // La que elegís manda: si no contesta, se queda en ella y lo dice. No vuelve callada a la anterior.
        if (conectada?.ip != t.ip) conectada = null
        trabajo.execute {
            val elegida = { conectandoCon === t }
            val r = try { conectarA(t.ip, t.puerto, PARA_ACEPTAR, elegida) } catch (e: Exception) { explicarError(e) }
            val ok = r.contains("✓")
            if (elegida()) Bitacora.anotar(contexto, "▸ Conectar con ${t.nombre}\n$r")
            enUi {
                if (!elegida()) return@enUi
                conectandoCon = null
                if (!ok) {
                    noContesto = t
                    if (avisar && !pidePermiso) cartel.avisar(false, r)
                }
            }
        }
    }

    fun conectarNueva(ip: String, puerto: Int) = conectar(TvGuardada("la tele nueva", ip, puerto, ""))

    /**
     * Conecta con la TV. Si con el puerto guardado no anda (cambia cada vez que la TV se reinicia),
     * lo busca en el Wi-Fi y prueba de nuevo. Al conectar, la TV queda guardada en "Mis TVs".
     * Se llama desde un hilo de fondo.
     */
    /**
     * De a una conexión por vez (la del vigía y la que pedís vos hacen fila). Así, si tocás otra TV
     * mientras se reconecta la anterior, la que elegiste vos se conecta última y queda.
     */
    private fun conectarA(hostGuardado: String, puertoGuardado: Int, paraAceptar: Long = 20, valer: () -> Boolean = { true }): String =
        synchronized(candado) { conectarEnFila(hostGuardado, puertoGuardado, paraAceptar, valer) }

    private fun conectarEnFila(hostGuardado: String, puertoGuardado: Int, paraAceptar: Long, valer: () -> Boolean): String {
        if (hostGuardado.isBlank()) return "Escribí la IP de la tele."
        var host = hostGuardado
        var puerto = puertoGuardado
        var esperaPermiso = false
        var sinVincular = false
        enUi { if (valer()) pidePermiso = false }
        fun intentar(host: String, puerto: Int): Boolean {
            if (!valer() || esperaPermiso) return false
            return try {
                tv.reconectar(host, puerto, paraAceptar, valer) { esperaPermiso = true; enUi { if (valer()) pidePermiso = true } }
            } catch (e: Exception) {
                if (e.message.orEmpty().contains("pairing is required", true)) sinVincular = true
                false
            }
        }
        var ok = puerto > 0 && intentar(host, puerto)
        // Primero la puerta de siempre (5555, sin código): Fire TV y TVs viejas. Si está cerrada
        // se sabe en un instante. Antes se probaba primero la «inalámbrica con código» que el Fire
        // también anuncia, y como pide vincular, fallaba siempre y había que borrar la TV.
        if (!ok && puerto != 5555) {
            ok = intentar(host, 5555)
            if (ok) puerto = 5555
        }
        if (!ok && valer() && !esperaPermiso) {
            val nuevo = BuscadorTvs.buscar(contexto, ip = host)[host]
            if (nuevo != null && nuevo != puerto) {
                puerto = nuevo
                ok = intentar(host, puerto)
            }
        }
        if (!ok && puertoGuardado == 5555 && valer() && !esperaPermiso) {
            // Fire TV / TV vieja: puede que el router le haya dado otra IP. La busco en la red
            // y confirmo que sea la misma (mismo modelo) antes de mover el guardado.
            val guardadas = MisTvs.cargar(contexto)
            val esta = guardadas.firstOrNull { it.ip == hostGuardado }
            val ocupadas = guardadas.map { it.ip }.toSet()
            for (ip in BuscadorTvs.buscarViejas(contexto).keys - ocupadas) {
                if (!intentar(ip, 5555)) continue
                val modelo = try { tv.ejecutar("getprop ro.product.model", segundos = 8).trim() } catch (e: Exception) { "" }
                if (esta == null || esta.modelo.isBlank() || modelo == esta.modelo) {
                    MisTvs.mudar(contexto, hostGuardado, ip)
                    Bitacora.anotar(contexto, "▸ ${esta?.nombre ?: "La tele"} cambió de dirección: $hostGuardado → $ip")
                    host = ip
                    puerto = 5555
                    ok = true
                    break
                }
            }
        }
        nadieAtendio = !ok && !esperaPermiso && !(sinVincular && puertoGuardado != 5555)
        if (!ok) return when {
            esperaPermiso -> "No se pudo conectar: falta tu permiso en la tele. Cuando pregunte «¿Permitir depuración?», marcá «Permitir siempre» y aceptá."
            sinVincular && puertoGuardado != 5555 -> "No se pudo conectar: la tele ya no conoce este celular. Agregala de nuevo con el código."
            else -> "No se pudo conectar. Fijate que la tele esté prendida y con la depuración activada."
        }
        prefs.edit().putString("ip", host).putString("puerto", puerto.toString()).apply()
        // Una sola pregunta y con tope: antes eran cuatro de hasta un minuto cada una.
        val datos = tv.leerSuave("getprop ro.product.model; getprop ro.build.version.release; df -h /data | tail -n 1", 8)
            ?.lines()?.map { it.trim() }.orEmpty()
        val modelo = datos.getOrElse(0) { "" }
        val guardada = MisTvs.recordar(contexto, host, puerto, modelo)
        val info = if (datos.size < 3) "" else
            "Conectada, ${EstadoArchivos.enCriollo(datos[2].split(Regex("\\s+")).getOrElse(3) { "?" })} libres"
        enUi {
            if (!valer()) return@enUi
            conectada = guardada
            pidePermiso = false
            enlace = Enlace.BIEN
            infoConectada = info
            tvs = MisTvs.cargar(contexto)
            nuevas = nuevas - host
        }
        return "Conectado a ${guardada.nombre} ✓"
    }

    /** Mantener apretada una TV: cambiarle el nombre o sacarla de la lista. */
    fun opcionesTv(t: TvGuardada) {
        dialogos.hoja = HojaPedida(
            t.nombre, listOf(modeloDeTele(t.modelo), t.ip).filter { it.isNotBlank() }.joinToString(", "),
            listOf(
                Opcion("Cambiar el nombre", R.drawable.i_lapiz) {
                    dialogos.texto = TextoPedido("Nombre de la tele", t.nombre, "Por ejemplo, Living") { nombre ->
                        if (nombre.isNotBlank()) {
                            MisTvs.renombrar(contexto, t.ip, nombre)
                            if (conectada?.ip == t.ip) conectada = conectada?.copy(nombre = nombre)
                            tvs = MisTvs.cargar(contexto)
                        }
                    }
                },
                Opcion("Sacar de la lista", R.drawable.i_basura, peligro = true) {
                    MisTvs.borrar(contexto, t.ip)
                    tvs = MisTvs.cargar(contexto)
                },
            ),
        )
    }

    fun ipGuardada(): String = prefs.getString("ip", "") ?: ""

    /** Vincula con el código de 6 números y conecta. [alListo] corre en pantalla si quedó conectada. */
    fun vincular(ip: String, codigo: String, alListo: () -> Unit) {
        val host = ip.trim()
        prefs.edit().putString("ip", host).apply()
        ejecutar("Vinculando con $host", requiereTv = false, alTerminar = { if (it.contains("✓")) alListo() }) {
            // La TV anuncia el puerto de vinculación mientras muestra el código.
            val puertoV = BuscadorTvs.buscar(contexto, BuscadorTvs.VINCULACION)[host]
                ?: return@ejecutar "No encontré la pantalla del código en $host. Fijate que el código siga en la tele."
            if (!tv.pair(host, puertoV, codigo.trim())) return@ejecutar "No se pudo vincular. Revisá el código."
            val r = conectarA(host, 0)
            if (r.contains("✓")) "Vinculada ✓ $r" else r
        }
    }

    /** Si alguna tele está mostrando el código para vincular, devuelve su IP. Tarda unos segundos: llamar desde atrás. */
    fun teleConCodigo(): String? = try {
        BuscadorTvs.buscar(contexto, BuscadorTvs.VINCULACION, 3).keys.firstOrNull()
    } catch (e: Exception) {
        null
    }

    /** TVs viejas con "Depuración por red": IP y puerto (0 = 5555 o lo busco solo). */
    fun conectarManual(ip: String, puerto: Int, alListo: () -> Unit) {
        ejecutar("Conectando con ${ip.trim()}", requiereTv = false, alTerminar = { if (it.contains("✓")) alListo() }) {
            conectarA(ip.trim(), puerto)
        }
    }

    // ---------- Versión nueva de esta app ----------

    /** La versión nueva que está publicada en GitHub, si hay. */
    var nueva by mutableStateOf(Actualizar.guardada(contexto))
        private set

    /** Al abrir la app: mira cada tanto y, si apareció una versión nueva, la ofrece una sola vez. */
    fun mirarVersion() {
        nueva = Actualizar.guardada(contexto)
        nueva?.let { if (Actualizar.ofrecer(contexto, it)) preguntarVersion(it) }
        Actualizar.revisar(contexto) { _, n ->
            if (n == null) return@revisar
            nueva = n
            if (Actualizar.ofrecer(contexto, n)) preguntarVersion(n)
        }
    }

    /** Desde la pestaña Más: mira ya mismo y cuenta qué encontró. */
    fun buscarVersion() {
        cartel.trabajando("Buscando una versión nueva")
        Actualizar.revisar(contexto, pide = true) { estado, n ->
            cartel.cerrar()
            nueva = n ?: Actualizar.guardada(contexto)
            if (n != null) return@revisar preguntarVersion(n)
            cartel.avisar(estado != Actualizar.Estado.SIN_INTERNET, when (estado) {
                Actualizar.Estado.SIN_INTERNET -> "No se pudo mirar. Revisá internet."
                Actualizar.Estado.SIN_PUBLICAR -> "Todavía no hay versiones publicadas."
                else -> "Ya tenés la última versión."
            })
        }
    }

    private fun preguntarVersion(n: Actualizar.Nueva) {
        dialogos.confirmacion = ConfirmacionPedida("Shikitari ${n.version}", n.novedades.ifBlank { "Hay una versión nueva de esta app. Tus teles y ajustes quedan como están." }, "Actualizar", no = "Más tarde") { si ->
            if (!si) return@ConfirmacionPedida
            cartel.trabajando("Bajando la ${n.version}")
            Actualizar.instalar(contexto, n, avance = { cartel.trabajando(if (it < 100) "Bajando la ${n.version}: $it %" else "Instalando. La app se cierra sola; después volvé a abrirla.") }, falla = { cartel.avisar(false, it) })
        }
    }

    // ---------- Pantallas de inicio: versión y puesta a punto ----------

    /**
     * Deja una pantalla de inicio recién instalada ya traducida para el procesador de la tele. Si no, la tele lo hace sola
     * alguna noche, y hasta entonces se mueve a los tirones. No cambia nada más.
     */
    fun afinar(paquete: String): String {
        val r = tv.leerSuave("cmd package compile -m speed -f $paquete", 90).orEmpty()
        return if ("Success" in r) "Puesta a punto para esta tele ✓" else ""
    }

    /**
     * En un Fire TV, Ziota se entera del botón Inicio por el registro del sistema, y así llega antes de que se vea la
     * pantalla de Amazon. Este permiso vale desde que la app arranca: por eso se da antes de actualizarla y, si es nueva,
     * antes de prenderle el botón Inicio.
     */
    private fun darRegistro() = tv.leerSuave("[ \"$(getprop ro.product.manufacturer)\" = Amazon ] && pm grant ${AccionesTv.PACHI.paquete} android.permission.READ_LOGS", 10)

    /**
     * Para que Ziota se pueda actualizar sola desde la tele, sin que haya que buscar el permiso en los ajustes.
     * Al cambiarlo Android cierra a Ziota y deja sordo su servicio de Inicio: va antes de instalarla (que lo rearma) o,
     * si es nueva, antes de prenderle el botón Inicio.
     */
    private fun dejarActualizarse() = tv.leerSuave("appops set ${AccionesTv.PACHI.paquete} REQUEST_INSTALL_PACKAGES allow", 10)

    fun todoZiota(): String {
        darRegistro()
        dejarActualizarse()
        return listOf(acciones.instalarModelo(AccionesTv.PACHI), acciones.prepararModelo(AccionesTv.PACHI).also { dejarActualizarse() }, inicioZiota()).joinToString("\n")
    }

    /** El botón Inicio abre Ziota. */
    fun inicioZiota(): String {
        darRegistro()
        return acciones.usarModeloConInicio(AccionesTv.PACHI)
    }

    /** Cuáles de nuestras pantallas abre el botón Inicio de la tele (tendría que ser una sola). Tarda un poco: llamar desde atrás. */
    fun conInicio(): Set<Launcher> {
        if (conectada == null) return emptySet()
        val servicios = tv.leerSuave("settings get secure enabled_accessibility_services", 6)?.trim()?.split(':') ?: return emptySet()
        return Launcher.entries.filter { it.servicio in servicios }.toSet()
    }

    /** Qué versión de una pantalla de inicio tiene la tele y cuál trae esta app. Tarda un poco: llamar desde atrás. */
    fun notaDeVersion(paquete: String, archivo: String): String? {
        if (conectada == null) return null
        val dicho = tv.leerSuave("dumpsys package $paquete | grep -m1 versionName", 8) ?: return null
        val enTele = dicho.substringAfter("versionName=", "").trim().ifBlank { null } ?: return "Esta tele todavía no la tiene."
        val copia = File(contexto.cacheDir, "version-$archivo")
        val aca = try {
            contexto.assets.open(archivo).use { e -> copia.outputStream().use { e.copyTo(it) } }
            contexto.packageManager.getPackageArchiveInfo(copia.path, 0)?.versionName
        } catch (e: Exception) {
            null
        } finally {
            copia.delete()
        }
        return when (aca) {
            null -> "La tele tiene la $enTele."
            enTele -> "La tele ya tiene la última, la $aca."
            else -> "La tele tiene la $enTele. Acá está la $aca."
        }
    }

    // ---------- Botones del control ----------

    /** Botones del control que se pueden cambiar (los de apps del Fire TV se llaman APP_1..APP_4 en el sistema). */
    val botonesControl = listOf(
        "KEYCODE_APP_1" to "Botón Prime Video",
        "KEYCODE_APP_2" to "Botón Netflix",
        "KEYCODE_APP_3" to "Botón Disney+",
        "KEYCODE_APP_4" to "Botón Peacock",
        "KEYCODE_LIVE_TV" to "Guía de TV",
        "KEYCODE_CHANNEL_UP" to "Canal más",
        "KEYCODE_CHANNEL_DOWN" to "Canal menos",
    )

    private fun claveBotones() = "botones_${conectada?.ip}"

    fun mapaBotones(): Map<String, String> =
        (prefs.getString(claveBotones(), "") ?: "").split(';').mapNotNull {
            it.split('=', limit = 2).takeIf { p -> p.size == 2 }?.let { p -> p[0] to p[1] }
        }.toMap()

    fun nombreDeApp(paquete: String) =
        ControlActivity.NOMBRES[paquete] ?: paquete.split('.').last { it.length > 2 }.replaceFirstChar { it.uppercase() }

    /** Lo que esté configurado en la TV manda (puede haberse cambiado desde otro celular o la PC). */
    fun leerBotonesDeTv(alLeer: (Map<String, String>) -> Unit) {
        if (conectada == null) return
        trabajo.execute {
            try {
                val salida = tv.ejecutar("am broadcast -n ${AccionesTv.PACHI.paquete}/com.pachi.tv.ReceptorBotones")
                val enTv = Regex("data=\"([^\"]*)\"").find(salida)?.groupValues?.get(1) ?: return@execute
                prefs.edit().putString(claveBotones(), enTv).apply()
                val mapa = enTv.split(';').mapNotNull { par -> par.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
                enUi { alLeer(mapa) }
            } catch (_: Exception) {
            }
        }
    }

    fun guardarBotones(mapa: Map<String, String>) {
        ejecutar("Guardar los botones") {
            val texto = mapa.entries.joinToString(";") { "${it.key}=${it.value}" }
            prefs.edit().putString(claveBotones(), texto).apply()
            val instalados = tv.ejecutar("pm list packages").lines().map { it.trim().removePrefix("package:") }.toSet()
            val launchers = listOf(AccionesTv.PACHI, AccionesTv.SOLARI).filter { it.paquete in instalados }
            if (launchers.isEmpty()) return@ejecutar "Primero instalá Ziota o Solari en esta tele."
            val res = StringBuilder()
            // En Fire TV, Amazon se queda con esos botones: Ziota los reconoce leyendo el registro del sistema.
            val esFire = tv.ejecutar("getprop ro.product.manufacturer").trim().equals("Amazon", ignoreCase = true)
            launchers.forEach { m ->
                if (esFire) tv.ejecutar("pm grant ${m.paquete} android.permission.READ_LOGS")
                val r = tv.ejecutar("am broadcast -n ${m.paquete}/com.pachi.tv.ReceptorBotones --es mapa ${ConexionTv.comillas(texto)}")
                val activo = tv.ejecutar("settings get secure enabled_accessibility_services").contains(m.servicioInicio)
                res.append(if (r.contains("data=\"ok\"")) "Botones guardados en ${m.nombre} ✓" else "No se pudo guardar en ${m.nombre}: $r").append('\n')
                if (!activo) res.append("Ojo: el botón Inicio de ${m.nombre} no está activado; activalo en su pantalla para que los botones funcionen.\n")
            }
            res.append(if (mapa.isEmpty()) "Todos los botones quedaron como vienen." else mapa.entries.joinToString("\n") { (t, p) ->
                "${botonesControl.first { it.first == t }.second}: ${nombreDeApp(p)}"
            })
            res.toString().trim()
        }
    }

    // ---------- Ayuda con Claude ----------

    data class Mensaje(val deClaude: Boolean, val texto: String)

    val chat = mutableStateListOf<Mensaje>()
    var pensando by mutableStateOf(false)
        private set
    private var ayuda: AyudaClaude? = null

    fun claveGuardada(): String = prefs.getString("clave", "") ?: ""

    fun guardarClave(clave: String) {
        prefs.edit().putString("clave", clave.trim()).apply()
        ayuda = null
    }

    fun preguntarAClaude(texto: String, clave: String) {
        if (!hayTv()) return
        if (texto.isBlank() || clave.isBlank()) {
            cartel.avisar(false, "Escribí tu clave de API y la pregunta.")
            return
        }
        if (clave != claveGuardada()) ayuda = null
        prefs.edit().putString("clave", clave).apply()
        chat += Mensaje(false, texto)
        pensando = true
        trabajo.execute {
            try {
                val asistente = ayuda ?: AyudaClaude(clave, tv, { r -> enUi { chat += Mensaje(true, r) } }, ::confirmarComando).also { ayuda = it }
                asistente.preguntar(texto)
            } catch (e: Exception) {
                enUi { chat += Mensaje(true, "No pude contestar. ${e.message}") }
            } finally {
                enUi { pensando = false }
            }
        }
    }

    /** Muestra el comando que Claude quiere ejecutar y espera tu respuesta (bloquea el hilo de fondo). */
    private fun confirmarComando(comando: String, motivo: String): Boolean {
        val respuesta = CountDownLatch(1)
        var aprobado = false
        enUi {
            dialogos.confirmacion = ConfirmacionPedida(
                "Claude quiere cambiar algo", "$motivo\n\nComando: $comando", "Dejar", no = "No",
            ) { si ->
                aprobado = si
                respuesta.countDown()
            }
        }
        respuesta.await()
        return aprobado
    }
}
