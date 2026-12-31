package com.pachi.tv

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
    }

    private fun mandar(apretada: Long, accion: Int, codigo: Int, vez: Int, marcas: Int) {
        val e = KeyEvent(apretada, SystemClock.uptimeMillis(), accion, codigo, vez, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, marcas, InputDevice.SOURCE_KEYBOARD)
        inyectar.invoke(gestor, e, 0) // 0 = no esperar a que la app la termine de procesar
    }
}
