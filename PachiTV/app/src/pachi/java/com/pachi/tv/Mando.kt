package com.pachi.tv

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import java.lang.reflect.Method

/**
 * El camino rápido del control del celular. «input keyevent» prende una máquina de Java por cada tecla, y en el Fire Stick
 * eso se nota. Esto se prende una sola vez, desde el celular y con los permisos de la consola de adb, y queda escuchando:
 *
 *   CLASSPATH=<apk de Ziota> app_process /system/bin com.pachi.tv.Mando
 *
 * Contesta «listo» y después lee una tecla por renglón: KEYCODE_DPAD_UP, o larga:KEYCODE_DPAD_CENTER para mantenerla.
 * Cuando el celular corta, se apaga solo. No forma parte de la app: corre aparte.
 *
 * Si además le pasan la dirección del celular (… Mando 192.168.100.74), cuida que el Wi-Fi no los deje incomunicados:
 * ver [cuidarEnlace].
 */
object Mando {
    private const val LARGA = "larga:"
    /** A cuántos milisegundos de quedarse sin noticias, y de que el celular se fue, se corta el enlace directo. */
    private val AL_CALLARSE = longArrayOf(10_000, 20_000, 40_000, 90_000)
    private val AL_IRSE = longArrayOf(500, 5_000, 10_000, 20_000)

    private lateinit var gestor: Any
    private lateinit var inyectar: Method

    @JvmStatic
    fun main(args: Array<String>) {
        try {
            gestor = try {
                Class.forName("android.hardware.input.InputManagerGlobal").getMethod("getInstance").invoke(null)!! // Android 14
            } catch (e: ReflectiveOperationException) {
                Class.forName("android.hardware.input.InputManager").getMethod("getInstance").invoke(null)!!
            }
            inyectar = gestor.javaClass.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
        } catch (e: Throwable) {
            println("no: $e")
            System.exit(1)
        }
        println("listo")
        System.out.flush()
        val cuidador = args.firstOrNull { it.isNotEmpty() }?.let { cuidarEnlace(it) }
        try {
            System.`in`.bufferedReader().forEachLine {
                oido = SystemClock.elapsedRealtime()
                renglon(it.trim())
            }
        } catch (e: Exception) {
            // Se cortó la conexión.
        }
        oido = SystemClock.elapsedRealtime()
        seFue = true
        cuidador?.join()
        System.exit(0)
    }

    /** Cuándo se supo algo del celular por última vez, y si ya cortó. */
    @Volatile private var oido = SystemClock.elapsedRealtime()
    @Volatile private var seFue = false

    /**
     * Con el video en vivo, el celular y la tele se pasan tanto que el Wi-Fi les arma un enlace directo, sin el router en el
     * medio (TDLS). En el Fire Stick puede quedar trabado cuando el celular lo suelta, y desde ahí no se ven más entre ellos,
     * aunque con el resto de la casa anden bien. Se destraba cortándolo desde la tele, y para eso el celular manda un renglón
     * cada 4 segundos: si se calla, o cuando se va, se corta. Si no había nada trabado, no pasa nada.
     */
    private fun cuidarEnlace(celular: String) = Thread {
        var cortes = 0
        while (true) {
            Thread.sleep(500)
            val marcas = if (seFue) AL_IRSE else AL_CALLARSE
            val van = SystemClock.elapsedRealtime() - oido
            when {
                van < marcas.first() -> cortes = 0
                cortes < marcas.size -> if (van >= marcas[cortes]) { cortes++; cortarEnlace(celular) }
                seFue -> return@Thread
            }
        }
    }.apply { start() }

    private fun cortarEnlace(celular: String) = try {
        val wifi = sistema("wifi", "android.net.wifi.IWifiManager")
        wifi.javaClass.getMethod("enableTdls", String::class.java, Boolean::class.javaPrimitiveType).invoke(wifi, celular, false)
    } catch (e: Throwable) {
        // Esta tele no lo tiene.
    }

    private fun renglon(texto: String) {
        val larga = texto.startsWith(LARGA)
        val codigo = KeyEvent.keyCodeFromString(texto.removePrefix(LARGA))
        if (codigo == KeyEvent.KEYCODE_UNKNOWN) return
        if (codigo == KeyEvent.KEYCODE_HOME && !larga && traerZiota()) return
        val t = SystemClock.uptimeMillis()
        mandar(t, KeyEvent.ACTION_DOWN, codigo, 0, 0)
        if (larga) {
            Thread.sleep(520)
            mandar(t, KeyEvent.ACTION_DOWN, codigo, 1, KeyEvent.FLAG_LONG_PRESS)
        }
        mandar(t, KeyEvent.ACTION_UP, codigo, 0, 0)
    }

    /**
     * Lo que se aprieta desde el celular entra directo al sistema, sin pasar por [InicioService], y el botón Inicio
     * abriría la pantalla de Google o de Amazon. Si ese servicio está prendido, en vez de apretarlo se trae a Ziota
     * derecho. Con la tele dormida o con el protector puesto no: ahí Inicio la despierta. Si algo de esto no anda en
     * alguna tele, devuelve false y se aprieta el botón como siempre.
     */
    private fun traerZiota() = try {
        servicioPrendido() && !descansando() && abrirZiota()
    } catch (e: Throwable) {
        false
    }

    private fun sistema(nombre: String, clase: String): Any {
        val servicio = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, nombre) as IBinder
        return Class.forName("$clase\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, servicio)!!
    }

    private fun descansando(): Boolean {
        val energia = sistema("power", "android.os.IPowerManager")
        if (energia.javaClass.getMethod("isInteractive").invoke(energia) != true) return true
        val protector = sistema("dreams", "android.service.dreams.IDreamManager")
        return protector.javaClass.getMethod("isDreaming").invoke(protector) == true
    }

    private fun servicioPrendido(): Boolean {
        val accesibilidad = sistema("accessibility", "android.view.accessibility.IAccessibilityManager")
        val entero = Int::class.javaPrimitiveType
        val prendidos = accesibilidad.javaClass.getMethod("getEnabledAccessibilityServiceList", entero, entero)
            .invoke(accesibilidad, AccessibilityServiceInfo.FEEDBACK_ALL_MASK, USUARIO) as List<*>
        return prendidos.any { (it as AccessibilityServiceInfo).id.startsWith("com.pachi.tv/") }
    }

    private fun abrirZiota(): Boolean {
        val actividades = Class.forName("android.app.ActivityManagerNative").getMethod("getDefault").invoke(null)!!
        val entero = Int::class.javaPrimitiveType
        val i = Intent().setClassName("com.pachi.tv", "com.pachi.tv.MainActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            .putExtra(MainActivity.EXTRA_DESDE_HOME, true)
        // De 0 para arriba es que salió; negativo, por qué no.
        return actividades.javaClass.getMethod(
            "startActivityAsUser", Class.forName("android.app.IApplicationThread"), String::class.java, Intent::class.java, String::class.java,
            IBinder::class.java, String::class.java, entero, entero, Class.forName("android.app.ProfilerInfo"), Bundle::class.java, entero,
        ).invoke(actividades, null, "com.android.shell", i, null, null, null, 0, 0, null, null, USUARIO) as Int >= 0
    }

    /** El que está usando la tele. */
    private const val USUARIO = -2

    private fun mandar(apretada: Long, accion: Int, codigo: Int, vez: Int, marcas: Int) {
        val e = KeyEvent(apretada, SystemClock.uptimeMillis(), accion, codigo, vez, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, marcas, InputDevice.SOURCE_KEYBOARD)
        inyectar.invoke(gestor, e, 0) // 0 = no esperar a que la app la termine de procesar
    }
}
