package com.pachi.tv

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/**
 * Tres trabajos:
 *  1. El botón Inicio trae a Ziota, sin reemplazar la pantalla de la tele. Hay tres caminos, del mejor al último:
 *     - Quedarse con el botón: Ziota sale sola y la pantalla de la tele ni se entera (Google TV).
 *     - Adelantarse: el sistema abre la suya y Ziota sale un instante después, antes de que llegue a dibujarse
 *       (Fire TV, donde el botón no llega hasta acá pero el registro del sistema lo cuenta).
 *     - El de siempre: esperar a ver la pantalla de Google o de Amazon y taparla.
 *  2. Botones remapeados: si un botón del control está asignado a otra app, se atrapa antes de que llegue al sistema.
 *  3. El volumen del control del Fire Stick va a la tele Samsung por el Wi-Fi, sin apuntarle ([SamsungTv]).
 */
class InicioService : AccessibilityService() {

    private val principal = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        vivo = true
        funcionando = true
        // Se anota que estaba prendido, para volver a prenderlo si una actualización lo apaga (ReceptorActualizacion).
        getSharedPreferences("launcher", MODE_PRIVATE).edit().putBoolean("servicio_antes", true).apply()
        val sueño = IntentFilter(Intent.ACTION_DREAMING_STARTED).apply { addAction(Intent.ACTION_DREAMING_STOPPED) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(protector, sueño, RECEIVER_NOT_EXPORTED) else registerReceiver(protector, sueño)
        Voz.conServicio = true
        Voz.arrancar(this)
        Compartir.de(this).saludar()
        SamsungTv.de(this).preparar()
        // Ziota se acaba de actualizar sola y Android la cerró: se vuelve a mostrar.
        if (Actualizar.hayQueVolver(this)) volver.run()
        // Solo en Fire TV: ahí los botones de apps no pasan por onKeyEvent (ver Botones.destinoFire).
        if (Build.MANUFACTURER.equals("Amazon", ignoreCase = true)) Thread({ vigilarFire() }, "botones-fire").start()
    }

    /**
     * Recién conectado, el sistema puede no haber habilitado todavía al servicio y frenar la apertura sin avisar: se
     * insiste unas pocas veces, hasta que Ziota se vea o la persona toque un botón.
     */
    private var intentosVolver = 5
    private val volver = object : Runnable {
        override fun run() {
            if (MainActivity.alInicio != null || intentosVolver-- <= 0) return
            salir(comoInicio = true)
            principal.postDelayed(this, 2000)
        }
    }

    /** Lo apagaron a propósito (una actualización corta el proceso y no pasa por acá): no se vuelve a prender solo. */
    override fun onUnbind(intent: Intent?): Boolean {
        getSharedPreferences("launcher", MODE_PRIVATE).edit().putBoolean("servicio_antes", false).apply()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        vivo = false
        funcionando = false
        Voz.conServicio = false
        Voz.parar()
        lector?.destroy()
        principal.removeCallbacksAndMessages(null)
        try { unregisterReceiver(protector) } catch (e: Exception) {}
        super.onDestroy()
    }

    override fun onInterrupt() {}

    // ---------- Botón Inicio: quedarse con él o adelantarse ----------

    /** Con el protector de pantalla puesto, Inicio solo lo saca y la tele sigue donde estaba: ahí no se trae a Ziota. */
    private var conProtector = false
    private val protector = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { conProtector = i.action == Intent.ACTION_DREAMING_STARTED }
    }

    private val adelantarse = Runnable { if (SystemClock.uptimeMillis() >= silencioHasta) salir(comoInicio = true) }

    /** En esta tele la tecla Inicio llega hasta acá: entonces no hace falta leer el registro (ver [vigilarFire]). */
    @Volatile private var llegaInicio = false

    /** Cómo viene de fábrica esta tele (-1 = no lo dice). */
    private fun deFabrica(ajuste: String): Int {
        val r = Resources.getSystem()
        return r.getIdentifier(ajuste, "integer", "android").let { if (it == 0) -1 else r.getInteger(it) }
    }

    /** Lo que hace la tele al mantener el botón: 0 = nada, 1 = todas las apps, 2 = el asistente, 3 = su panel. */
    private val alMantener by lazy { deFabrica("config_longPressOnHomeBehavior") }

    /**
     * Ziota se queda con el botón solo si no se pierde nada: lo de mantenerlo tiene que poder hacerse desde acá, y el doble
     * toque no tiene que servir para nada (1 = apps recientes; 2 = el menú de la ventana flotante, si la tele la tiene).
     * Si no, la tecla sigue de largo hacia el sistema.
     */
    private val puedeQuedarse by lazy {
        val doble = deFabrica("config_doubleTapOnHomeBehavior")
        (alMantener == 0 || alMantener == 3) &&
            (doble <= 0 || doble == 2 && !packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE))
    }
    private var quedarse = false
    private var mantenida = false
    private val panel = Runnable {
        mantenida = true
        if (alMantener == 3) performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    }

    /** Devuelve si Ziota se queda con la tecla. Lo que se decide al apretarla vale también al soltarla. */
    private fun botonInicio(e: KeyEvent): Boolean {
        llegaInicio = true
        principal.removeCallbacks(adelantarse)
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
            quedarse = !conProtector && puedeQuedarse
            mantenida = false
            if (quedarse) principal.postDelayed(panel, ViewConfiguration.getLongPressTimeout().toLong())
        }
        if (e.action != KeyEvent.ACTION_UP) return quedarse
        principal.removeCallbacks(panel)
        val corta = !e.isCanceled && !mantenida && e.eventTime - e.downTime < ViewConfiguration.getLongPressTimeout()
        if (!corta || conProtector) return quedarse
        principal.post { MainActivity.alInicio?.invoke() }
        if (!quedarse) principal.postDelayed(adelantarse, ESPERA)
        else if (!MainActivity.adelante) principal.post(adelantarse)
        return quedarse
    }

    // ---------- Botón Inicio: el camino de siempre ----------

    /** La última pantalla de un launcher que se abrió (null = todavía no se vio ninguna). */
    private var ultimaClase: String? = null
    private var ultimoRescate = 0L
    private var ultimoTraer = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.packageName !in LAUNCHERS) return
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
            // Ya estás en la pantalla de Amazon (o de Google) y te movés por ella: pasa cuando quedó arriba
            // y apretar Inicio otra vez no la cambia (ahí el sistema no avisa nada más). Se trae Ziota.
            // En los ajustes de la tele (otra pantalla del mismo launcher) no se hace nada.
            if (!esInicio(ultimaClase ?: "Home") || MainActivity.adelante) return
            val ahora = SystemClock.uptimeMillis()
            if (ahora - ultimoRescate < 1500) return
            ultimoRescate = ahora
            traerZiota(comoInicio = false)
            return
        }
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val clase = event.className?.toString() ?: return
        // Los cambios de ventana que no son pantallas (menús, avisos) no cambian dónde estás.
        if (clase.startsWith("android.widget") || clase.startsWith("android.app.Dialog")) return
        ultimaClase = clase
        if (!esInicio(clase)) return
        // El aviso llega tarde y Ziota ya está en pantalla: se adelantó.
        if (MainActivity.adelante && SystemClock.uptimeMillis() - MainActivity.traidaPorInicio < 5000) return
        traerZiota()
    }

    private fun esInicio(clase: String) = clase.contains("Home") || clase.contains("MainActivity")

    /** Hasta cuándo no traer Ziota: un botón remapeado está abriendo su app y no hay que taparla. */
    @Volatile private var silencioHasta = 0L

    // Nunca se trae Ziota "por las dudas" un rato después (así era en 1.44-1.46): este servicio solo ve los
    // launchers, no sabe si mientras tanto se abrió otra app, y la terminaba tapando.
    private fun traerZiota(comoInicio: Boolean = true) {
        val ahora = SystemClock.uptimeMillis()
        if (ahora < silencioHasta) return
        // El Fire Stick avisa dos veces por cada Inicio: alcanza con una.
        if (ahora - ultimoTraer < 200) return
        ultimoTraer = ahora
        salir(comoInicio)
    }

    private fun salir(comoInicio: Boolean) = startActivity(
        Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            // Si ya se está viendo, sin la animación de abrir: sería un parpadeo.
            .addFlags(if (MainActivity.alInicio != null) Intent.FLAG_ACTIVITY_NO_ANIMATION else 0)
            .putExtra(MainActivity.EXTRA_DESDE_HOME, comoInicio),
    )

    // ---------- Botones remapeados ----------

    override fun onKeyEvent(event: KeyEvent): Boolean {
        principal.removeCallbacks(volver)
        if (event.keyCode == KeyEvent.KEYCODE_HOME) return botonInicio(event)
        val destino = Botones.destino(this, event.keyCode) ?: return volumen(event)
        // Se atrapan el "apretar" y el "soltar"; la app se abre al soltar, una sola vez.
        if (event.action == KeyEvent.ACTION_UP && event.repeatCount == 0) abrir(destino)
        return true
    }

    // ---------- El volumen de la tele Samsung, por el Wi-Fi ----------

    private var teclaVolumen: String? = null
    private val repetir = object : Runnable {
        override fun run() {
            SamsungTv.de(this@InicioService).apretar(teclaVolumen ?: return)
            principal.postDelayed(this, 130)
        }
    }

    /** Devuelve si Ziota se queda con la tecla. Si la tele no dio permiso o no contesta, sigue su camino de siempre (infrarrojo). */
    private fun volumen(e: KeyEvent): Boolean {
        val tecla = when (e.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> "KEY_VOLUP"
            KeyEvent.KEYCODE_VOLUME_DOWN -> "KEY_VOLDOWN"
            KeyEvent.KEYCODE_VOLUME_MUTE -> "KEY_MUTE"
            else -> return false
        }
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
            principal.removeCallbacks(repetir)
            val s = SamsungTv.de(this)
            teclaVolumen = if (s.lista()) tecla else { s.preparar(); null }
            if (teclaVolumen != null) {
                s.apretar(tecla)
                if (tecla != "KEY_MUTE") principal.postDelayed(repetir, 420)
            }
        }
        // Lo que se decide al apretarla vale también al soltarla.
        val mia = teclaVolumen != null
        if (e.action == KeyEvent.ACTION_UP) { principal.removeCallbacks(repetir); teclaVolumen = null }
        return mia
    }

    private fun abrir(paquete: String) {
        val pm = packageManager
        val intento = pm.getLeanbackLaunchIntentForPackage(paquete) ?: pm.getLaunchIntentForPackage(paquete)
        if (intento == null) {
            Toast.makeText(this, "La app de este botón no está instalada", Toast.LENGTH_LONG).show()
            return
        }
        startActivity(intento.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    @Volatile private var vivo = false
    private var lector: Process? = null

    /**
     * Fire TV: Amazon se queda con varios botones antes de que lleguen a onKeyEvent, pero el registro del sistema cuenta
     * qué pantalla pidió cada uno. De ahí salen el botón Inicio (para salir antes de que se dibuje la de Amazon) y los
     * botones remapeados (para abrir encima la app elegida). Si no hace falta para nada de eso, no se lee.
     */
    private fun vigilarFire() {
        fun haceFalta() = !llegaInicio || Botones.hayAlgoRemapeado(this)
        while (vivo) {
            // El permiso lo da el instalador del celular; hasta entonces, se espera.
            if (checkSelfPermission(Manifest.permission.READ_LOGS) != PackageManager.PERMISSION_GRANTED || !haceFalta()) {
                Thread.sleep(15_000)
                continue
            }
            try {
                val p = ProcessBuilder("logcat", "-b", "system", "-v", "brief", "-T", "1", "ActivityTaskManager:I", "*:S").redirectErrorStream(true).start()
                lector = p
                p.inputStream.bufferedReader().useLines { lineas ->
                    for (linea in lineas) {
                        if (!vivo || !haceFalta()) break
                        if (esElInicioDeLaTele(linea)) {
                            principal.removeCallbacks(adelantarse)
                            principal.post { MainActivity.alInicio?.invoke(); adelantarse.run() }
                            continue
                        }
                        val destino = Botones.destinoFire(this, linea) ?: continue
                        silencioHasta = SystemClock.uptimeMillis() + 2500
                        // Amazon abre su pantalla un instante después; se abre la elegida al rato y otra vez por las dudas.
                        principal.postDelayed({ abrir(destino) }, 450)
                        principal.postDelayed({ abrir(destino) }, 1400)
                    }
                }
                p.destroy()
            } catch (e: Exception) {
                Thread.sleep(5_000)
            }
        }
    }

    companion object {
        /** El sistema lo arrancó de verdad (en los ajustes puede figurar prendido y no estar andando). */
        @Volatile var funcionando = false

        /** Si el botón siguió de largo: lo que tarda el sistema en pedir su pantalla. Antes de eso, Ziota quedaría abajo. */
        const val ESPERA = 40L

        // Google TV, Android TV viejo y Fire TV (Amazon)
        private val LAUNCHERS = setOf("com.google.android.apps.tv.launcherx", "com.google.android.tvlauncher", "com.amazon.tv.launcher")

        /**
         * El sistema acaba de pedir la pantalla de inicio de la tele:
         *   START u0 {act=android.intent.action.MAIN cat=[android.intent.category.HOME] ... cmp=com.amazon.tv.launcher/.ui.HomeActivity ...} from uid 1000
         */
        fun esElInicioDeLaTele(linea: String) =
            linea.contains("START u0") && linea.contains("android.intent.category.HOME") && LAUNCHERS.any { linea.contains("cmp=$it/") }
    }
}
