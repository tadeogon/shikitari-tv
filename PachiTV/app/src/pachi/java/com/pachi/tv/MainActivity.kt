package com.pachi.tv

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout

/**
 * Ziota. Esta clase solo junta las piezas: el fondo ([Escena]), el Inicio, las capas que se abren encima ([Capa]),
 * la línea que marca lo elegido y los avisos; y reparte los botones del control a la que esté arriba de todo.
 */
class MainActivity : Activity() {

    lateinit var raiz: Raiz
        private set
    lateinit var escena: Escena
        private set
    lateinit var inicio: Inicio
        private set
    lateinit var linea: Linea
        private set
    lateinit var avisos: Avisos
        private set
    lateinit var despegue: Despegue
        private set
    val musica by lazy { Musica(this) }
    val sistema by lazy { Sistema(this) }
    private lateinit var lugarDeCapas: FrameLayout
    private val capas = ArrayList<Capa>()
    private val espera = Handler(Looper.getMainLooper())

    /** La línea se dibuja encima de todo y se acomoda sola, sin que nadie la mida. */
    class Raiz(c: Context) : FrameLayout(c) {
        var linea: Linea? = null
        override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(cambio, l, t, r, b)
            linea?.acomodar()
        }
    }

    // ---------- Vida de la pantalla ----------

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        Informes.instalar(this)
        Motor.quieto = Apps.prefs(this).getBoolean("sin_animaciones", false)
        Fondo.cargar(this)
        Apps.recordar(this)

        escena = Escena(this)
        inicio = Inicio(this)
        linea = Linea(this)
        avisos = Avisos(this)
        despegue = Despegue(this)
        lugarDeCapas = FrameLayout(this)
        raiz = Raiz(this).apply {
            isFocusable = true
            clipChildren = false
            addView(escena, llenar())
            addView(inicio, llenar())
            addView(lugarDeCapas, llenar())
            addView(this@MainActivity.linea)
            addView(avisos, llenar())
            addView(despegue, llenar())
            linea = this@MainActivity.linea
        }
        setContentView(raiz)
        // Sin el fondo del sistema (después de poner la vista; antes no hace efecto): [Escena] ya tapa toda la pantalla.
        window.setBackgroundDrawable(null)
        escena.preparar()
        musica.alCambiar += { inicio.musicaCambio(); if (!esperando || !musica.sonando) esperarQuieto() }
        registrar()
        presentar()
        if (Apps.lista.isNotEmpty()) arrancar()
        recibir(intent)
        if (intent.getBooleanExtra(EXTRA_DESDE_HOME, false)) {
            traidaPorInicio = SystemClock.uptimeMillis()
            inicioAtendido = traidaPorInicio + 1500
        }
    }

    private var arrancado = false
    private var presentacion: Arranque? = null

    /**
     * La presentación va una sola vez por encendido: si la tele cerró a Ziota para darle memoria a otra app, al volver
     * tiene que estar todo ahí, sin esperas.
     */
    private fun presentar() {
        val encendido = if (Build.VERSION.SDK_INT >= 24) Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, 0) else 0
        val p = Apps.prefs(this)
        if (Motor.quieto || p.getInt("presentado", -1) == encendido) return
        p.edit().putInt("presentado", encendido).apply()
        presentacion = Arranque(this) { raiz.removeView(presentacion); presentacion = null }
        raiz.addView(presentacion, raiz.indexOfChild(linea), llenar())
    }

    /** Primera vez que hay algo para mostrar: aparece lo de arriba y, un instante después, el resto de las filas. */
    private fun arrancar() {
        arrancado = true
        inicio.armar(completo = false)
        inicio.volverArriba(yaMismo = true)
        if (presentacion != null) linea.apagar(yaMismo = true)
        espera.postDelayed({ if (!isFinishing) { inicio.armar(); buscarRecomendacion() } }, if (presentacion != null) 1500 else 350)
    }

    override fun onResume() {
        super.onResume()
        adelante = true
        despegue.soltar()
        inicio.actualizarHora(false)
        registerReceiver(minutos, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        escena.preparar()
        if (arrancado && presentacion == null) {
            if (inicio.vacio && Apps.lista.isNotEmpty()) arrancar() else if (!inicio.vacio) inicio.armar()
            if (capas.isEmpty()) inicio.marcar(saltar = tapada)
        }
        tapada = false
        alInicio = ::inicioApretado
        when (val c = capas.lastOrNull()) { is Centro -> c.refrescar(); is Ajustes -> c.refrescar(); else -> {} }
        alVolver?.let { alVolver = null; cerrarCapas(yaMismo = true); it() }
        sistema.asegurarServicioInicio()
        Apps.revisar(this) { cambio ->
            if (!arrancado) arrancar() else if (cambio) { inicio.armar(); if (capas.isEmpty()) inicio.marcar() }
        }
        Clima.guardado(this)?.let { inicio.ponerClima(it) }
        traer()
        espera.postDelayed(traerDeNuevo, 8000)
        musica.iniciar()
        esperarQuieto()
    }

    override fun onPause() {
        adelante = false
        try { unregisterReceiver(minutos) } catch (e: Exception) {}
        musica.detener()
        espera.removeCallbacks(quieto)
        espera.removeCallbacks(traerDeNuevo)
        super.onPause()
    }

    /** Otra app la tapa: lo que se acomoda mientras tanto se acomoda de golpe. */
    private var tapada = true

    override fun onStop() {
        super.onStop()
        tapada = true
        alInicio = null
        despegue.soltar()
        // Se fue a otra app: al volver, el Inicio. Si fue a un ajuste de la tele, vuelve adonde estaba.
        if (seAbrioUnaApp || capas.lastOrNull() is MusicaPantalla) cerrarCapas(yaMismo = true)
        seAbrioUnaApp = false
    }

    override fun onDestroy() {
        alInicio = null
        try { unregisterReceiver(appsCambiaron) } catch (e: Exception) {}
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(nivel: Int) {
        super.onTrimMemory(nivel)
        // Ziota está atrás y la tele se está quedando sin memoria: se suelta todo. Con el servicio del botón Inicio
        // prendido, Android la cuenta como «en uso» y avisa con los niveles RUNNING_LOW y RUNNING_CRITICAL.
        if (!adelante && (nivel >= TRIM_MEMORY_BACKGROUND || nivel in TRIM_MEMORY_RUNNING_LOW..TRIM_MEMORY_RUNNING_CRITICAL)) {
            inicio.vaciar()
            Caras.soltar()
            escena.soltar()
        }
    }

    private val minutos = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { inicio.actualizarHora(); traer() }
    }

    private val traerDeNuevo = Runnable { traer() }

    /**
     * Lo que viene de internet: el clima y la recomendación. Al despertar, la tele tarda unos segundos en tener Wi-Fi, y
     * puede quedarse horas en el Inicio: por eso se prueba de nuevo a los 8 segundos y cada minuto. Si ya está, no hace nada.
     */
    private fun traer() {
        Clima.actualizar(this) { inicio.ponerClima(it) }
        if (arrancado && presentacion == null) buscarRecomendacion()
        Actualizar.revisar(this) { _, n -> if (n != null) ofrecerVersion() }
        ofrecerVersion()
    }

    // ---------- Versión nueva de Ziota ----------

    /** Ofrece la versión nueva una sola vez, y solo si la persona está quieta en el Inicio. Después queda en el menú. */
    private fun ofrecerVersion() {
        if (!adelante || !arrancado || presentacion != null || capas.isNotEmpty() || inicio.moviendo) return
        if (SystemClock.uptimeMillis() - ultimaTecla < 4000) return
        if (Alunara.quedoCortada(this)) return menuAlunara()
        val n = Actualizar.guardada(this) ?: return
        if (Actualizar.ofrecer(this, n)) preguntarVersion(n)
    }

    fun preguntarVersion(n: Actualizar.Nueva) = poner(Opciones(this, null, "Ziota ${n.version}", listOf(
        Opcion("Actualizar ahora", R.drawable.i_reiniciar) { actualizarZiota(n) },
        Opcion("Más tarde", R.drawable.i_reloj) { avisos.decir("La tenés en el menú cuando quieras", R.drawable.i_info) },
    ), n.novedades.ifBlank { "Hay una versión nueva. Tus favoritas y ajustes quedan como están." }))

    private fun actualizarZiota(n: Actualizar.Nueva) {
        avisos.fijar("Bajando Ziota ${n.version}…", R.drawable.i_reiniciar)
        Actualizar.instalar(this, n, avance = {
            if (!isDestroyed) avisos.fijar(if (it < 100) "Bajando Ziota ${n.version}… $it %" else "Instalando. Ziota se cierra y vuelve sola.", R.drawable.i_reiniciar)
        }, falla = {
            if (!isDestroyed) { avisos.soltar(); avisos.decir(it, R.drawable.i_aviso) }
        })
    }

    /** Desde Ajustes: mira ya mismo y cuenta qué encontró. */
    fun buscarVersion() {
        avisos.fijar("Buscando una versión nueva…", R.drawable.i_reiniciar)
        Actualizar.revisar(this, pide = true) { estado, n ->
            if (isDestroyed) return@revisar
            avisos.soltar()
            (capas.lastOrNull() as? Ajustes)?.refrescar()
            if (n != null) return@revisar preguntarVersion(n)
            avisos.decir(when (estado) {
                Actualizar.Estado.SIN_INTERNET -> "No se pudo mirar. Revisá internet."
                Actualizar.Estado.SIN_PUBLICAR -> "Todavía no hay versiones publicadas"
                else -> "Ya tenés la última versión"
            }, if (estado == Actualizar.Estado.SIN_INTERNET) R.drawable.i_aviso else R.drawable.i_check)
        }
    }

    // ---------- YouTube Music ----------

    /** Instalar Alunara o, si ya está, abrirla o ponerla al día. */
    fun menuAlunara() {
        val puesta = Apps.buscar(Alunara.PAQUETE).takeIf { Alunara.version(this) != null }
        if (puesta == null) return poner(Opciones(this, null, "YouTube Music con Alunara", listOf(
            Opcion("Instalar", R.drawable.i_musica) { instalarAlunara() },
            Opcion("Ahora no", R.drawable.i_cerrar) {},
        ), "Son unos 22 MB, de la página de su autor. La tele te va a pedir permiso para instalarla."))
        poner(Opciones(this, null, "YouTube Music con Alunara", listOf(
            Opcion("Abrir", R.drawable.i_musica) { abrirApp(puesta, RectF(), null, 0f) },
            Opcion("Buscar una versión nueva", R.drawable.i_reiniciar) { instalarAlunara() },
        )))
    }

    private fun instalarAlunara() = Alunara.instalar(this, cuenta = { if (!isDestroyed) avisos.fijar(it, R.drawable.i_musica) }) { problema ->
        if (isDestroyed) return@instalar
        avisos.soltar()
        (capas.lastOrNull() as? Ajustes)?.refrescar()
        avisos.decir(problema ?: "Listo, Alunara está en Música", if (problema == null) R.drawable.i_check else R.drawable.i_info)
    }

    private val appsCambiaron = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            Apps.alDia = false
            i.data?.schemeSpecificPart?.let { Caras.olvidar(it) }
            if (adelante) Apps.revisar(this@MainActivity) { cambio -> if (cambio) { inicio.armar(animar = true); if (capas.isEmpty()) inicio.marcar() } }
        }
    }

    private fun registrar() {
        val cambios = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(appsCambiaron, cambios, RECEIVER_EXPORTED) else registerReceiver(appsCambiaron, cambios)
    }

    /** Lo que llega de afuera: el botón Inicio, la lista de PC y la configuración de otra tele. */
    private fun recibir(i: Intent?) {
        i?.getStringExtra("pcs")?.let {
            i.removeExtra("pcs")
            if (Pcs.guardar(this, it)) avisos.decir("Computadoras cargadas: ${Pcs.lista(this).size}", R.drawable.i_pc)
        }
        i?.getStringExtra("configuracion")?.let {
            i.removeExtra("configuracion")
            if (Configuracion.cargar(this, it)) recreate() else avisos.decir("Esa configuración no se pudo leer", R.drawable.i_aviso)
        }
    }

    /** Hasta cuándo el mismo Inicio ya está atendido: el sistema lo avisa más de una vez. */
    private var inicioAtendido = 0L

    /** Se apretó Inicio con Ziota a la vista: responde en el acto, sin esperar a que el sistema abra su pantalla y vuelva. */
    private fun inicioApretado() {
        if (presentacion != null) return // Todavía se está presentando: ya va a terminar en el Inicio.
        inicioAtendido = SystemClock.uptimeMillis() + 1500
        alVolver = null
        cerrarCapas()
        inicio.volverArriba()
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        intent = i
        recibir(i)
        if (!i.getBooleanExtra(EXTRA_DESDE_HOME, false) && !i.hasCategory(Intent.CATEGORY_HOME)) return
        // El Fire Stick avisa dos veces por cada Inicio, con unos 50 ms de diferencia: eso es una sola apretada.
        val ahora = SystemClock.uptimeMillis()
        traidaPorInicio = ahora
        if (ahora < inicioAtendido || presentacion != null) return
        inicioAtendido = ahora + 400
        alVolver = null
        cerrarCapas(yaMismo = tapada)
        inicio.volverArriba(yaMismo = tapada)
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(pedido: Int, permisos: Array<out String>, resultado: IntArray) {
        if (pedido == Sistema.PEDIDO_BLUETOOTH) sistema.irABluetooth()
        if (pedido == MusicaPantalla.PEDIDO_RITMO) {
            pidiendoRitmo = false
            if (!Ritmo.permitido(this)) {
                Ritmo.prender(this, false)
                avisos.decir(if (SystemClock.uptimeMillis() - pedidoRitmo < 500) "Esta tele no deja pedir el permiso de audio" else "Sin ese permiso no puedo seguir el ritmo", R.drawable.i_info)
            }
            capas.firstNotNullOfOrNull { it as? MusicaPantalla }?.contestaronPermiso()
            (capas.lastOrNull() as? Ajustes)?.refrescar()
        }
    }

    /** Cuándo se pidió: el Fire Stick contesta que no en una décima de segundo, sin mostrar el cartel. */
    private var pedidoRitmo = 0L
    private var pidiendoRitmo = false

    /** El cartel del permiso de audio lo contesta la persona; la respuesta llega a [onRequestPermissionsResult]. */
    fun pedirRitmo() {
        // Con un pedido en camino, Android contesta que no al segundo.
        if (pidiendoRitmo) return
        pidiendoRitmo = true
        pedidoRitmo = SystemClock.uptimeMillis()
        requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), MusicaPantalla.PEDIDO_RITMO)
    }

    // ---------- Música en pantalla ----------

    /** Ya está contando los 10 segundos. Hay apps que avisan por dónde va el tema a cada rato: eso no es tocar el control. */
    private var esperando = false
    private val quieto = Runnable {
        esperando = false
        if (adelante && enfocada && musica.sonando && capas.isEmpty() && !inicio.moviendo) poner(MusicaPantalla(this))
    }

    /** false si la tele abrió algo encima (un cartel del sistema, por ejemplo). */
    private var enfocada = false
    override fun onWindowFocusChanged(si: Boolean) {
        super.onWindowFocusChanged(si)
        enfocada = si
    }

    /** Si suena música y no se toca el control por 10 segundos, el tema ocupa la pantalla. */
    private fun esperarQuieto() {
        espera.removeCallbacks(quieto)
        esperando = adelante && musica.sonando
        if (esperando) espera.postDelayed(quieto, 10_000)
    }

    /** La música a pantalla completa, sin esperar. */
    fun abrirMusica() = poner(MusicaPantalla(this))

    // ---------- Capas ----------

    fun arribaDeTodo(v: View) = if (capas.isEmpty()) v === inicio else capas.last() === v

    fun poner(c: Capa) {
        if (c.entera) for (x in capas.toList()) {
            capas.remove(x)
            x.cerrar { lugarDeCapas.removeView(x) }
        }
        capas.add(c)
        lugarDeCapas.addView(c, llenar())
        c.velo?.let { escena.velar(it) }
        c.abrir()
        c.post { if (capas.lastOrNull() === c) c.marcar() }
    }

    fun sacar(c: Capa) {
        if (!capas.remove(c)) return
        c.cerrar { lugarDeCapas.removeView(c) }
        val arriba = capas.lastOrNull()
        if (arriba != null) {
            arriba.velo?.let { escena.velar(it) }
            arriba.marcar()
        } else {
            inicio.alVolver()
        }
    }

    fun cerrarCapas(yaMismo: Boolean = false) {
        for (c in capas.toList().asReversed()) {
            capas.remove(c)
            if (yaMismo) { c.alCerrar(); c.terminar(); lugarDeCapas.removeView(c) } else c.cerrar { lugarDeCapas.removeView(c) }
        }
        inicio.alVolver()
    }

    fun abrirMenu() {
        val secciones = ArrayList<Pair<String, String>>()
        secciones += "" to "Inicio"
        // Los juegos no van en el menú: están igual en el Inicio, bajando.
        Categoria.values().filter { it != Categoria.JUEGOS && Apps.de(this, it).isNotEmpty() }.forEach { secciones += it.name to it.titulo }
        val nueva = Actualizar.guardada(this)?.let { n -> Opcion("Actualizar Ziota", R.drawable.i_reiniciar) { preguntarVersion(n) } }
        poner(Menu(this, secciones, inicio.seccionElegida(), listOfNotNull(
            nueva,
            if (musica.hay) Opcion("Música en pantalla", R.drawable.i_musica) { abrirMusica() } else null,
            Opcion("Centro de control", R.drawable.i_control) { abrirCentro() },
            Opcion("Mi casa", R.drawable.i_casa) { abrirCasa() },
            Opcion("Computadoras", R.drawable.i_pc) { menuPcs(null) },
            Opcion("Ajustes", R.drawable.i_ajustes) { abrirAjustes() },
        )))
    }

    fun abrirCentro() = poner(Centro(this))
    fun abrirCasa(desdeElCentro: Boolean = false) = poner(CasaPantalla(this, desdeElCentro))
    fun abrirAjustes(seccion: String? = null) = poner(Ajustes(this, seccion))
    fun abrirAbiertas() = poner(Abiertas(this))
    fun verProtector() = startActivity(Intent(this, ProtectorActivity::class.java))

    private var alVolver: (() -> Unit)? = null

    /** Abre una pantalla de la tele para cerrar algo; al volver, las apps abiertas se muestran de nuevo, al día. */
    fun irYVolver(ir: () -> Unit) {
        alVolver = { abrirAbiertas() }
        ir()
    }

    /** Se eligió otro fondo, o se lo está probando desde Ajustes. */
    fun cambioElFondo() {
        escena.preparar()
        linea.cambiarLuz()
        inicio.repintar()
    }

    // ---------- Control remoto ----------

    private var okApretado = false
    private var fueLarga = false
    private var ultimoPaso = 0L
    private var ultimaTecla = 0L
    private val mantenido = Runnable {
        fueLarga = true
        apretar(false)
        capas.lastOrNull()?.larga() ?: if (inicio.enLaMusica) abrirMusica() else opcionesDeApp()
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val baja = e.action == KeyEvent.ACTION_DOWN
        if (baja) presentacion?.terminar()
        ultimaTecla = SystemClock.uptimeMillis()
        esperarQuieto()
        // Mientras una app se abre, los botones ya son para ella (salvo Atrás, que se arrepiente).
        if (despegue.volando && e.keyCode != KeyEvent.KEYCODE_BACK) return e.keyCode in FLECHAS_Y_OK || super.dispatchKeyEvent(e)
        val capa = capas.lastOrNull()
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!baja) return true
                // Con la flecha apretada se avanza parejo, no tan rápido como manda el control.
                val ahora = SystemClock.uptimeMillis()
                if (e.repeatCount > 0 && ahora - ultimoPaso < 95) return true
                ultimoPaso = ahora
                if (capa != null) capa.tecla(e.keyCode) else inicio.tecla(e.keyCode)
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                if (baja && e.repeatCount == 0) {
                    okApretado = true
                    fueLarga = false
                    apretar(true)
                    espera.postDelayed(mantenido, 480)
                } else if (baja && e.isLongPress && okApretado && !fueLarga) {
                    // El control ya avisa que es una apretada larga: no hay nada que esperar.
                    espera.removeCallbacks(mantenido)
                    mantenido.run()
                } else if (!baja && okApretado) {
                    okApretado = false
                    espera.removeCallbacks(mantenido)
                    if (!fueLarga) {
                        apretar(false)
                        if (capa != null) capa.ok() else inicio.ok()
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_B -> {
                if (!baja) if (capa != null) { if (!capa.atras()) sacar(capa) } else inicio.atras()
                return true
            }
            KeyEvent.KEYCODE_MENU -> {
                if (baja && e.repeatCount == 0) if (capa != null) capa.otra(e.keyCode) else if (inicio.enLaMusica) abrirMusica() else opcionesDeApp()
                return true
            }
        }
        return super.dispatchKeyEvent(e)
    }

    private fun apretar(si: Boolean) {
        val capa = capas.lastOrNull()
        if (capa != null) capa.apretar(si) else inicio.apretar(si)
    }

    // ---------- Acciones ----------

    /** Mantener OK (o el botón de menú) sobre una app. */
    private fun opcionesDeApp() {
        inicio.recomendadaElegida()?.let { return opcionesDeHoy() }
        val a = inicio.appElegida() ?: return
        val seccion = inicio.seccionElegida()
        val oculta = a.pkg in Apps.ocultas(this)
        val lista = ArrayList<Opcion>()
        var menu: Opciones? = null
        if (oculta) {
            lista += Opcion("Volver a mostrar", R.drawable.i_ojo) { mostrarOculta(a) }
        } else {
            val fav = Apps.esFavorita(this, a.pkg)
            lista += Opcion(if (fav) "Quitar de favoritas" else "Agregar a favoritas", if (fav) R.drawable.i_estrella_lleno else R.drawable.i_estrella) { alternarFavorita(a) }
            if (seccion != Apps.RECIENTES) lista += Opcion("Mover de lugar", R.drawable.i_mover) { inicio.empezarAMover() }
            lista += Opcion("Cambiar categoría", R.drawable.i_etiqueta, sigue = true) { menu?.seguir("¿Dónde va ${a.nombre}?", categorias(a)) }
            lista += Opcion("Ocultar", R.drawable.i_ojo_no) { ocultar(a) }
        }
        // Donde la tele no deja que una app cierre a otra, se cierra desde su pantalla de información.
        val cierra = Cerrador.sePuedeCerrar(this, a.pkg)
        if (cierra && !Cerrador.SOLO_DESDE_AJUSTES) lista += Opcion("Cerrar", R.drawable.i_cerrar) {
            Cerrador.cerrar(this, listOf(a.pkg))
            avisos.decir("${a.nombre} se cerró", R.drawable.i_check)
        }
        lista += Opcion(if (cierra && Cerrador.SOLO_DESDE_AJUSTES) "Cerrar o ver información" else "Información de la app", R.drawable.i_info) { sistema.informacion(a.pkg) }
        if (!a.sistema) lista += Opcion("Desinstalar", R.drawable.i_basura, peligro = true) { sistema.desinstalar(a.pkg) }
        menu = Opciones(this, inicio.lugarElegido(), null, lista)
        poner(menu)
    }

    private fun categorias(a: App) = Categoria.values().map { cat ->
        Opcion(cat.titulo, cat.icono, marcada = cat == Apps.categoriaDe(this, a)) {
            Apps.cambiarCategoria(this, a, cat)
            inicio.armar(animar = true)
            avisos.decir("${a.nombre} ahora está en ${cat.titulo}", cat.icono)
        }
    }

    private fun alternarFavorita(a: App) {
        val si = Apps.alternarFavorita(this, a.pkg)
        inicio.armar(animar = true)
        inicio.marcar()
        avisos.decir(if (si) "${a.nombre} ya está arriba, con tus favoritas" else "${a.nombre} salió de favoritas", if (si) R.drawable.i_estrella_lleno else R.drawable.i_estrella)
    }

    private fun ocultar(a: App) {
        Apps.ocultar(this, a.pkg, true)
        inicio.armar(animar = true)
        inicio.marcar()
        avisos.decir("${a.nombre} quedó oculta. La encontrás abajo de todo.", R.drawable.i_ojo_no)
    }

    private fun mostrarOculta(a: App) {
        Apps.ocultar(this, a.pkg, false)
        inicio.armar(animar = true)
        inicio.marcar()
        avisos.decir("${a.nombre} volvió a su lugar", R.drawable.i_ojo)
    }

    private var seAbrioUnaApp = false

    /** Abre una app; mientras carga, su ficha ([desde]) crece hasta llenar la pantalla con su color. */
    fun abrirApp(a: App, desde: RectF, cara: Cara?, radio: Float, vararg intentos: Intent) {
        val normal = Apps.intentDe(this, a.pkg)
        if (normal == null) {
            avisos.decir("${a.nombre} no se puede abrir", R.drawable.i_aviso)
            return
        }
        Apps.anotarReciente(this, a.pkg)
        Cerrador.seAbrio(this, a.pkg)
        cara?.let { despegue.salir(it, desde, radio) }
        for (i in intentos.toList() + normal) try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            seAbrioUnaApp = true
            return
        } catch (e: Exception) {
            // Probar de la manera que sigue.
        }
        despegue.aterrizar()
        avisos.decir("No se pudo abrir ${a.nombre}", R.drawable.i_aviso)
    }

    // ---------- La recomendación de hoy ----------

    /** Busca la de hoy si todavía no está; cuando aparece, se suma al Inicio. */
    fun buscarRecomendacion(avisar: Boolean = false) = Recomendacion.buscar(this) {
        if (isFinishing) return@buscar
        if (!inicio.vacio) inicio.armar()
        (capas.lastOrNull() as? Ajustes)?.refrescar()
        if (avisar) {
            val s = Recomendacion.guardada(this)
            avisos.soltar()
            avisos.decir(if (s != null) "Para hoy: ${s.titulo}" else "No encontré ninguna. ${Recomendacion.estado(this)}.", if (s != null) R.drawable.i_recomendar else R.drawable.i_aviso)
        }
    }

    fun otraRecomendacion() {
        if (Recomendacion.buscando) return
        Recomendacion.saltar(this)
        avisos.fijar("Buscando otra serie…", R.drawable.i_recomendar)
        buscarRecomendacion(avisar = true)
        (capas.lastOrNull() as? Ajustes)?.refrescar()
    }

    private fun opcionesDeHoy() = poner(Opciones(this, null, "Para hoy", listOf(
        Opcion("Mostrar otra", R.drawable.i_reiniciar) { otraRecomendacion() },
        Opcion("Elegir qué recomienda", R.drawable.i_ajustes) { abrirAjustes("Recomendación") },
        Opcion("No mostrarla más", R.drawable.i_ojo_no) {
            Recomendacion.cambiar(this) { it.putBoolean("reco_activa", false) }
            inicio.armar(animar = true)
            avisos.decir("Listo. La podés volver a prender en Ajustes.", R.drawable.i_ojo_no)
        },
    )))

    /** Abre la app donde está la serie; si es de un canal de televisión, busca el tráiler en YouTube. */
    fun abrirRecomendada(p: ParaHoy) {
        val desde = inicio.lugarElegido()
        val app = p.plataforma?.second
        if (app != null) return abrirApp(app, desde, Caras.lista(app.pkg), p.radio)
        val youtube = Recomendacion.YOUTUBE.firstNotNullOfOrNull { Apps.buscar(it) }
        if (p.plataforma != null || youtube == null) {
            avisos.decir(if (p.plataforma != null) "${p.plataforma.first} no está instalada en esta tele" else "Buscá «${p.serie.titulo}» en tus apps", R.drawable.i_info)
            return
        }
        val busca = "${p.serie.titulo} serie tráiler"
        abrirApp(youtube, desde, Caras.lista(youtube.pkg), p.radio,
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(busca)}")).setPackage(youtube.pkg),
            Intent(Intent.ACTION_SEARCH).setPackage(youtube.pkg).putExtra("query", busca))
    }

    // ---------- Computadoras y dormir ----------

    /** Las computadoras de la casa. Se abre al toque; si están prendidas o no aparece apenas contestan. */
    fun menuPcs(ancla: RectF?) {
        val pcs = Pcs.lista(this)
        if (pcs.isEmpty()) {
            avisos.decir("Cargá las computadoras desde la app del celular", R.drawable.i_pc)
            return
        }
        val estados = arrayOfNulls<Boolean>(pcs.size)
        val codigos = Apagar.codigos(this)
        fun lista() = pcs.mapIndexed { i, pc ->
            Opcion(pc.nombre, R.drawable.i_pc, when { pc.ip.isBlank() -> null; estados[i] == null -> "Mirando…"; estados[i] == true -> "Prendida"; else -> "Apagada" }) { if (estados[i] == true && pc.mac in codigos) menuPrendida(pc, codigos.getValue(pc.mac), ancla) else prenderPc(pc, estados[i] == true) }
        }
        val menu = Opciones(this, ancla, "Computadoras", lista())
        poner(menu)
        pcs.forEachIndexed { i, pc ->
            if (pc.ip.isNotBlank()) Thread({
                val si = Pcs.prendida(pc)
                runOnUiThread { estados[i] = si; if (capas.lastOrNull() === menu) menu.actualizar(lista()) }
            }, "mirar-pc").start()
        }
    }

    private fun menuPrendida(pc: Pcs.Pc, codigo: String, ancla: RectF?) = poner(Opciones(this, ancla, pc.nombre, listOf(
        // Primero la que no hace daño: así dos OK seguidos no apagan nada.
        Opcion("Dejarla prendida", R.drawable.i_cerrar) { ordenarPc(pc, codigo, "cancel") },
        Opcion("Apagar", R.drawable.i_pc, "En 30 segundos") { ordenarPc(pc, codigo, "shutdown") },
    )))

    private fun ordenarPc(pc: Pcs.Pc, codigo: String, orden: String) {
        val apaga = orden == "shutdown"
        avisos.decir(if (apaga) "Apagando ${pc.nombre}…" else "Cancelando…", R.drawable.i_pc)
        Thread({
            val r = Apagar.mandar(codigo, orden)
            val (texto, icono) = when (r) {
                Apagar.Respuesta.BIEN -> (if (apaga) "${pc.nombre} se apaga en 30 segundos" else "${pc.nombre} sigue prendida") to R.drawable.i_check
                Apagar.Respuesta.MAL -> "${pc.nombre} no pudo hacerlo" to R.drawable.i_aviso
                Apagar.Respuesta.CALLADA -> "${pc.nombre} no contesta" to R.drawable.i_aviso
                Apagar.Respuesta.SIN_INTERNET -> "No se pudo mandar la orden. Revisá internet." to R.drawable.i_aviso
            }
            runOnUiThread { if (!isDestroyed) avisos.decir(texto, icono) }
        }, "apagar-pc").start()
    }

    private fun prenderPc(pc: Pcs.Pc, yaPrendida: Boolean) {
        // La señal se manda siempre: si ya estaba prendida no le hace nada, y si el estado se equivocó, la prende.
        avisos.decir(if (yaPrendida) "${pc.nombre} parece prendida; igual le mando la señal" else "Prendiendo ${pc.nombre}…", R.drawable.i_pc)
        Thread({
            fun decir(t: String, i: Int) = runOnUiThread { if (!isDestroyed) avisos.decir(t, i) }
            val salio = try { Pcs.prender(pc) } catch (e: Exception) { false }
            if (!salio) {
                decir("No se pudo mandar la señal a ${pc.nombre}. Revisá el Wi-Fi.", R.drawable.i_aviso)
                return@Thread
            }
            if (pc.ip.isBlank() || yaPrendida) return@Thread
            // Hasta un minuto y medio, para avisar que ya arrancó.
            repeat(18) {
                Thread.sleep(5000)
                if (Pcs.prendida(pc)) {
                    decir("${pc.nombre} ya está prendida", R.drawable.i_check)
                    return@Thread
                }
            }
            decir("${pc.nombre} todavía no contesta", R.drawable.i_aviso)
        }, "prender-pc").start()
    }

    fun menuDormir(ancla: RectF?) {
        val lista = ArrayList<Opcion>()
        for (m in Dormir.MINUTOS) lista += Opcion(Dormir.nombre(m), R.drawable.i_reloj) {
            Dormir.poner(this, m)
            (capas.lastOrNull() as? Centro)?.refrescar()
            avisos.decir("Lo que suene se apaga ${Dormir.nombre(m).lowercase()}", R.drawable.i_dormir_lleno)
        }
        if (Dormir.activo) lista.add(0, Opcion("No apagar", R.drawable.i_cerrar, "Faltan ${Dormir.falta()}") {
            Dormir.poner(this, 0)
            (capas.lastOrNull() as? Centro)?.refrescar()
        })
        poner(Opciones(this, ancla, "Dormir", lista))
    }

    companion object {
        const val EXTRA_DESDE_HOME = "desde_home"
        private val FLECHAS_Y_OK = setOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A)
        /** Si Ziota está en pantalla ahora (lo mira el servicio de Inicio). */
        @Volatile var adelante = false
        /** Cuándo la trajo por última vez el botón Inicio. */
        @Volatile var traidaPorInicio = 0L
        /** Qué hacer si se aprieta Inicio con Ziota a la vista (null si no se ve). Lo llama el servicio de Inicio. */
        var alInicio: (() -> Unit)? = null
    }
}
