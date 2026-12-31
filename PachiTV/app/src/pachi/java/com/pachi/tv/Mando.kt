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
 */
object Mando {
    private const val LARGA = "larga:"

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
        try {
            System.`in`.bufferedReader().forEachLine { renglon(it.trim()) }
        } catch (e: Exception) {
            // Se cortó la conexión.
        }
        System.exit(0)
    }

    private fun renglon(texto: String) {
        val larga = texto.startsWith(LARGA)
        val codigo = KeyEvent.keyCodeFromString(texto.removePrefix(LARGA))
        if (codigo == KeyEvent.KEYCODE_UNKNOWN) return
        val t = SystemClock.uptimeMillis()
        mandar(t, KeyEvent.ACTION_DOWN, codigo, 0, 0)
        if (larga) {
            Thread.sleep(520)
            mandar(t, KeyEvent.ACTION_DOWN, codigo, 1, KeyEvent.FLAG_LONG_PRESS)
        }
        mandar(t, KeyEvent.ACTION_UP, codigo, 0, 0)
        if (codigo == KeyEvent.KEYCODE_HOME && !larga) traerZiota()
    }

    /**
     * Lo que se aprieta desde el celular entra directo al sistema, sin pasar por [InicioService]. El botón Inicio va a
     * abrir la pantalla de Google o de Amazon: si ese servicio está prendido, acá se hace lo mismo que haría él, salir un
     * instante después para llegar antes de que se dibuje. Si algo de esto no anda en alguna tele, queda el servicio.
     */
    private fun traerZiota() = Thread {
        try {
            Thread.sleep(InicioService.ESPERA)
            if (servicioPrendido()) abrirZiota()
        } catch (e: Throwable) {
        }
    }.start()

    private fun servicioPrendido(): Boolean {
        val servicio = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "accessibility") as IBinder
        val accesibilidad = Class.forName("android.view.accessibility.IAccessibilityManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, servicio)!!
        val entero = Int::class.javaPrimitiveType
        val prendidos = accesibilidad.javaClass.getMethod("getEnabledAccessibilityServiceList", entero, entero)
            .invoke(accesibilidad, AccessibilityServiceInfo.FEEDBACK_ALL_MASK, USUARIO) as List<*>
        return prendidos.any { (it as AccessibilityServiceInfo).id.startsWith("com.pachi.tv/") }
    }

    private fun abrirZiota() {
        val actividades = Class.forName("android.app.ActivityManagerNative").getMethod("getDefault").invoke(null)!!
        val entero = Int::class.javaPrimitiveType
        val i = Intent().setClassName("com.pachi.tv", "com.pachi.tv.MainActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            .putExtra(MainActivity.EXTRA_DESDE_HOME, true)
        actividades.javaClass.getMethod(
            "startActivityAsUser", Class.forName("android.app.IApplicationThread"), String::class.java, Intent::class.java, String::class.java,
            IBinder::class.java, String::class.java, entero, entero, Class.forName("android.app.ProfilerInfo"), Bundle::class.java, entero,
        ).invoke(actividades, null, "com.android.shell", i, null, null, null, 0, 0, null, null, USUARIO)
    }

    /** El que está usando la tele. */
    private const val USUARIO = -2

    private fun mandar(apretada: Long, accion: Int, codigo: Int, vez: Int, marcas: Int) {
        val e = KeyEvent(apretada, SystemClock.uptimeMillis(), accion, codigo, vez, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, marcas, InputDevice.SOURCE_KEYBOARD)
        inyectar.invoke(gestor, e, 0) // 0 = no esperar a que la app la termine de procesar
    }
}
