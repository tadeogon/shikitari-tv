package com.shikitari.instalador

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Looper
import java.net.InetAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.function.Consumer
import kotlin.system.exitProcess

/**
 * Dos equipos del mismo Wi-Fi que se mandan mucho (como el video de la tele) pueden pasar a hablarse directo, sin el router
 * en el medio (TDLS). Si ese enlace queda a medio cerrar, dejan de verse entre ellos aunque con el resto anden bien.
 * Esto dice si el equipo lo usa y, con «cortar», pide cerrarlo. Sin instalar nada (ver ProbarVideo):
 *
 *   adb shell CLASSPATH=/data/local/tmp/prueba.apk app_process / com.shikitari.instalador.ProbarWifi 192.168.100.71 [cortar]
 */
object ProbarWifi {
    @JvmStatic
    fun main(a: Array<String>) {
        try { Looper.prepareMainLooper() } catch (e: Throwable) { }
        val clase = Class.forName("android.app.ActivityThread")
        val hilo = clase.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        try { clase.getDeclaredField("sCurrentActivityThread").apply { isAccessible = true }.set(null, hilo) } catch (e: Throwable) { }
        try { // Android 14 en adelante lo necesita para armar el contexto
            val control = Class.forName("android.app.ConfigurationController").getDeclaredConstructor(Class.forName("android.app.ActivityThreadInternal"))
            clase.getDeclaredField("mConfigurationController").apply { isAccessible = true }.set(hilo, control.apply { isAccessible = true }.newInstance(hilo))
        } catch (e: Throwable) { }
        val c = (clase.getMethod("getSystemContext").invoke(hilo) as Context).createPackageContext("com.android.shell", 0)
        val w = c.getSystemService(Context.WIFI_SERVICE) as WifiManager
        println("${Build.MODEL}, Android ${Build.VERSION.RELEASE}. Enlace directo (TDLS): ${if (w.isTdlsSupported) "lo soporta" else "no lo soporta"}")
        contar(w)
        if (a.size > 1) {
            val otro = InetAddress.getByName(a[0])
            if (Build.VERSION.SDK_INT >= 34) {
                val r = LinkedBlockingQueue<Boolean>()
                w.setTdlsEnabled(otro, false, { it.run() }, Consumer { r.add(it) })
                println("cortar el enlace directo con ${a[0]}: ${r.poll(4, TimeUnit.SECONDS)}")
            } else {
                w.setTdlsEnabled(otro, false)
                Thread.sleep(1500)
                println("cortar el enlace directo con ${a[0]}: pedido")
            }
            contar(w)
        }
        exitProcess(0)
    }

    private fun contar(w: WifiManager) {
        if (Build.VERSION.SDK_INT < 34) return
        try {
            val si = LinkedBlockingQueue<Boolean>()
            val n = LinkedBlockingQueue<Int>()
            w.isTdlsOperationCurrentlyAvailable({ it.run() }, Consumer { si.add(it) })
            println("  se puede pedir ahora: ${si.poll(3, TimeUnit.SECONDS)}")
            w.getNumberOfEnabledTdlsSessions({ it.run() }, Consumer { n.add(it) })
            println("  enlaces abiertos: ${n.poll(3, TimeUnit.SECONDS)}")
        } catch (e: Throwable) { println("  $e") }
    }
}
