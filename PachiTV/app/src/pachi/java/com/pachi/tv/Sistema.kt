package com.pachi.tv

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.Settings
import java.util.Locale

/** Lo que Ziota lee de la tele, y las pantallas de la tele que sabe abrir. */
class Sistema(private val casa: MainActivity) {

    // ---------- Pantallas de la tele ----------

    /*
     * Fire TV: los atajos comunes de Android no existen ahí o pasan por el inicio de Amazon (y Ziota lo tapa).
     * Estos son los de Amazon que sí abren directo.
     */
    private fun ajustesFire() = Intent().setClassName("com.amazon.tv.launcher", "com.amazon.tv.launcher.ui.MainSettingsActivity")
    private fun bluetoothFire() = Intent("com.amazon.device.settings.action.INPUT_DEVICES")

    /** «System X-Ray» de Amazon; null si esta tele no lo tiene. */
    fun rayosX(): Intent? = Intent().setClassName("com.amazon.ssm", "com.amazon.ssm.ControlPanel")
        .takeIf { casa.packageManager.resolveActivity(it, 0)?.activityInfo?.exported == true }

    fun ajustes() = if (esFireTv) abrir(ajustesFire(), Intent(Settings.ACTION_SETTINGS)) else abrir(Intent(Settings.ACTION_SETTINGS))

    fun wifi() = abrir(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK))

    /** Ventana de «Salida de audio» de la tele; donde no existe, los ajustes de sonido. */
    fun sonido() {
        if (esFireTv) {
            // En Fire TV la pantalla de audio solo la puede abrir Amazon. El sonido se manda a un parlante o
            // auriculares desde la lista de Bluetooth; sin nada conectado, sale por la tele.
            casa.avisos.decir("Elegí el parlante o los auriculares. Sin ninguno, suena por la tele.", R.drawable.i_auriculares)
            abrir(bluetoothFire(), ajustesFire())
            return
        }
        abrir(Intent("com.android.systemui.TV_MEDIA_OUTPUT_DIALOG"), Intent(Settings.ACTION_SOUND_SETTINGS), Intent(Settings.ACTION_SETTINGS))
    }

    /** Algunas teles no tienen pantalla de Bluetooth propia: ahí se va a la de vincular dispositivos. */
    fun bluetooth() {
        val permiso = Manifest.permission.BLUETOOTH_CONNECT
        if (Build.VERSION.SDK_INT >= 31 && casa.checkSelfPermission(permiso) != PackageManager.PERMISSION_GRANTED) {
            casa.requestPermissions(arrayOf(permiso), PEDIDO_BLUETOOTH)
            return
        }
        irABluetooth()
    }

    fun irABluetooth() {
        if (esFireTv) abrir(bluetoothFire(), ajustesFire())
        else abrir(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), Intent("com.google.android.intent.action.CONNECT_INPUT"), Intent(Settings.ACTION_SETTINGS))
    }

    fun almacenamiento() = abrir(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS), Intent(Settings.ACTION_SETTINGS))

    fun informacion(pkg: String) =
        abrir(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK))

    // CLEAR_TASK: si Ajustes ya estaba abierto de antes, Atrás volvía a esa pantalla vieja y no a Ziota.
    fun todasLasApps() = abrir(Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK), Intent(Settings.ACTION_SETTINGS))

    fun desinstalar(pkg: String) = abrir(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")))

    /** Abre la primera pantalla que este equipo permita. */
    fun abrir(vararg opciones: Intent): Boolean {
        for (i in opciones) try {
            casa.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        } catch (e: Exception) {
            // Probar la siguiente.
        }
        casa.avisos.decir("La tele no deja abrir esa pantalla", R.drawable.i_aviso)
        return false
    }

    // ---------- Ajustes que necesitan permiso (se da una sola vez, por ADB) ----------

    private val r get() = casa.contentResolver

    fun puedeAjustar() = casa.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Cambia un ajuste de la tele; si falta el permiso, avisa en vez de cerrarse. */
    fun conPermiso(accion: () -> Unit) {
        try {
            accion()
        } catch (e: SecurityException) {
            casa.avisos.decir("Falta un permiso. Se da una sola vez desde la app del celular.", R.drawable.i_candado)
        }
    }

    private val servicioInicio get() = "${casa.packageName}/${InicioService::class.java.name}"

    private fun servicios() = (Settings.Secure.getString(r, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "").split(':').filter { it.isNotBlank() }

    fun servicioInicioActivo() = servicioInicio in servicios()

    /** El botón Inicio abre una sola pantalla: con dos de la casa prendidas a la vez, una termina tapando a la otra. */
    private fun esDeOtraPantalla(servicio: String) = servicio.substringBefore('/') in OTRAS_PANTALLAS

    /**
     * Si el servicio del botón Inicio se apagó solo, lo vuelve a prender (solo si se había activado y hay permiso).
     * Si lo que pasó es que se eligió otra pantalla de la casa (desde la app del celular), queda esa.
     */
    fun asegurarServicioInicio() {
        despertarServicioInicio()
        if (!Apps.prefs(casa).getBoolean("boton_inicio", false) || !puedeAjustar()) return
        if (!servicioInicioActivo() && servicios().none(::esDeOtraPantalla)) ponerServicio(true)
    }

    private val espera = Handler(Looper.getMainLooper())
    private var despertado = false

    /**
     * Android puede cerrar a Ziota y dejar su servicio anotado como prendido pero sin arrancarlo más (pasa al cambiarle el
     * permiso para instalar): Inicio queda sin abrir Ziota. Si a los 10 segundos no arrancó, se apaga y se vuelve a prender.
     */
    private fun despertarServicioInicio() {
        espera.removeCallbacksAndMessages(null)
        if (despertado || InicioService.funcionando || !puedeAjustar()) return
        espera.postDelayed({
            if (InicioService.funcionando || !servicioInicioActivo()) return@postDelayed
            despertado = true
            ponerServicio(false)
            espera.postDelayed({ ponerServicio(true) }, 800)
        }, 10_000)
    }

    /** Prende o apaga el servicio que trae a Ziota con el botón Inicio. */
    fun cambiarBotonInicio() {
        if (!puedeAjustar()) {
            abrir(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        val prender = !servicioInicioActivo()
        Apps.prefs(casa).edit().putBoolean("boton_inicio", prender).apply()
        conPermiso { ponerServicio(prender) }
    }

    private fun ponerServicio(prender: Boolean) {
        val otros = servicios() - servicioInicio
        val quedan = if (prender) otros.filterNot(::esDeOtraPantalla) + servicioInicio else otros
        Settings.Secure.putString(r, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, quedan.joinToString(":"))
        Settings.Secure.putInt(r, Settings.Secure.ACCESSIBILITY_ENABLED, if (quedan.isEmpty()) 0 else 1)
    }

    private val protector get() = "${casa.packageName}/${ProtectorService::class.java.name}"

    fun protectorActivo() = Settings.Secure.getInt(r, "screensaver_enabled", 0) == 1 && Settings.Secure.getString(r, "screensaver_components") == protector

    fun cambiarProtector(activar: Boolean) = conPermiso {
        Settings.Secure.putString(r, "screensaver_components", protector)
        Settings.Secure.putInt(r, "screensaver_enabled", if (activar) 1 else 0)
        Settings.Secure.putInt(r, "screensaver_activate_on_sleep", if (activar) 1 else 0)
    }

    /** Qué tan rápido va todo lo que se mueve en la tele (1 = como viene). */
    var velocidad: Float
        get() = Settings.Global.getFloat(r, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        set(v) = conPermiso {
            for (clave in listOf(Settings.Global.WINDOW_ANIMATION_SCALE, Settings.Global.TRANSITION_ANIMATION_SCALE, Settings.Global.ANIMATOR_DURATION_SCALE))
                Settings.Global.putFloat(r, clave, v)
        }

    companion object {
        const val PEDIDO_BLUETOOTH = 8
        private val OTRAS_PANTALLAS = setOf("com.milauncher.tv", "com.pachi.tv.trabajo")
        val esFireTv = Build.MANUFACTURER.equals("Amazon", ignoreCase = true)

        // ---------- Estado ----------

        @Suppress("DEPRECATION")
        private fun activa(c: Context) = try {
            (c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).activeNetworkInfo?.takeIf { it.isConnected }
        } catch (e: Exception) { null }

        fun conectado(c: Context) = activa(c) != null

        @Suppress("DEPRECATION")
        fun red(c: Context) = if (activa(c)?.type == ConnectivityManager.TYPE_ETHERNET) "Conectada por cable" else "Conectada"

        /** Se lee del ajuste de la tele: preguntarle al Bluetooth pide un permiso, y sin él decía siempre «Apagado». */
        fun bluetooth(c: Context) = Settings.Global.getInt(c.contentResolver, Settings.Global.BLUETOOTH_ON, 0) != 0

        fun suenaPorBluetooth(audio: AudioManager) =
            Build.VERSION.SDK_INT >= 23 && audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }

        fun memoria(c: Context) = ActivityManager.MemoryInfo().also { (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }

        /** En megas. */
        fun memoriaLibre(c: Context) = memoria(c).availMem / (1024 * 1024)

        fun gigas(bytes: Long): String = String.format(Locale("es", "AR"), "%.1f", bytes / (1024.0 * 1024 * 1024))

        fun espacioLibre() = "${gigas(StatFs(Environment.getDataDirectory().path).availableBytes)} GB libres"
    }
}
