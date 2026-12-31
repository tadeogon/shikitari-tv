package com.pachi.tv

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import java.io.File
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
 * Si además le pasan la dirección del celular (… Mando 192.168.100.74), cuida que el Wi-Fi no los deje incomunicados
 * (ver [cuidarEnlace]). El celular le manda un punto cada unos segundos para que sepa que sigue ahí.
 */
object Mando {
    private const val LARGA = "larga:"
    /** A cuántos milisegundos de la última noticia del celular se mira si todavía contesta. */
    private val MIRADAS = longArrayOf(8_000, 20_000, 34_000, 50_000, 70_000, 95_000, 130_000)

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
        celular = args.firstOrNull().orEmpty()
        val cuidador = if (celular.isEmpty()) null else { apagarAnteriores(); cuidarEnlace() }
        try {
            System.`in`.bufferedReader().forEachLine {
                oido = SystemClock.elapsedRealtime()
                renglon(it.trim())
            }
        } catch (e: Exception) {
            // Se cortó la conexión.
        }
        seFue = true
        cuidador?.join()
        System.exit(0)
    }

    private var celular = ""
    /** Cuándo se supo algo del celular por última vez, y si ya cortó. */
    @Volatile private var oido = SystemClock.elapsedRealtime()
    @Volatile private var seFue = false

    /**
     * Con la imagen en vivo, el celular arma con la tele un enlace directo de Wi-Fi, sin el router en el medio (TDLS). A los
     * 10 segundos, más o menos, de que no se mandan nada lo suelta, y el Fire Stick no se entera: le sigue hablando por ahí y
     * no se ven más entre ellos, aunque con el resto de la casa anden bien. Por eso, apenas no se sabe nada del celular, se
     * mira si contesta y, si no, se suelta también de este lado: vuelven en un segundo.
     *
     * Si contesta puede ser que todavía no lo haya soltado (y soltarlo antes que él también los corta): se vuelve a mirar
     * más tarde. Con aire entre una vez y otra, porque los pings también son hablarse y le estiran la vida.
     */
    private fun cuidarEnlace() = Thread {
        var miradas = 0
        var suelto = false
        while (true) {
            Thread.sleep(500)
            val van = SystemClock.elapsedRealtime() - oido
            when {
                van < MIRADAS.first() -> { miradas = 0; suelto = false }
                miradas == MIRADAS.size -> System.exit(0) // no vuelve: si se abre la app de nuevo, prende otro
                van >= MIRADAS[miradas] -> {
                    miradas++
                    val contesta = contesta()
                    Log.i("Mando", "Sin noticias del celular hace ${van / 1000} s, ${if (contesta) "contesta" else "no contesta"}")
                    if (!contesta) { soltarEnlace(); suelto = true } else if (suelto && seFue) System.exit(0)
                }
            }
        }
    }.apply { start() }

    /** De cada celular alcanza con uno: si volvió enseguida, el de antes todavía está esperando para mirar. */
    private fun apagarAnteriores() = File("/proc").listFiles()?.forEach {
        val pid = it.name.toIntOrNull()
        if (pid == null || pid == Process.myPid()) return@forEach
        val partes = try { File(it, "cmdline").readText().split('\u0000') } catch (e: Exception) { return@forEach }
        if (Mando::class.java.name in partes && celular in partes) Process.killProcess(pid)
    }

    private fun contesta() = try {
        ProcessBuilder("ping", "-c", "4", "-i", "0.4", "-W", "2", celular).redirectErrorStream(true).start().run {
            inputStream.readBytes()
            waitFor() == 0
        }
    } catch (e: Exception) {
        true // Esta tele no tiene ping: mejor no tocar nada.
    }

    private fun soltarEnlace() = try {
        val wifi = sistema("wifi", "android.net.wifi.IWifiManager")
        wifi.javaClass.getMethod("enableTdls", String::class.java, Boolean::class.javaPrimitiveType).invoke(wifi, celular, false)
        Log.i("Mando", "Enlace directo con $celular: suelto")
    } catch (e: Throwable) {
        Log.w("Mando", "No se pudo soltar el enlace directo", e.cause ?: e)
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
