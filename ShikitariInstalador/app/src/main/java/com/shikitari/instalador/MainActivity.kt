package com.shikitari.instalador

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import com.shikitari.instalador.ui.AppShikitari
import com.shikitari.instalador.ui.EstadoApp
import com.shikitari.instalador.ui.EstadoArchivos
import com.shikitari.instalador.ui.EstadoControl
import com.shikitari.instalador.ui.LocalReducido
import com.shikitari.instalador.ui.TemaShikitari
import java.io.File
import java.security.Security
import org.conscrypt.Conscrypt

/**
 * Shikitari Instalador: desde el celular, conecta con una tele por depuración inalámbrica, la maneja viéndola en vivo,
 * instala Ziota, Shikitari TV o Solari, la aliviana y ofrece ayuda con Claude.
 *
 * Toda la interfaz está en el paquete ui/: la pantalla es un cuarto a oscuras y la luz sale de la imagen de la tele.
 */
class MainActivity : ComponentActivity() {

    private lateinit var app: EstadoApp
    private lateinit var control: EstadoControl
    private lateinit var archivos: EstadoArchivos

    // Portada de Shikitari TV: 1) elegir la foto, 2) encuadrarla, 3) mandarla a la tele.
    private val recortar = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode != RESULT_OK) return@registerForActivityResult
        val ruta = r.data?.getStringExtra(RecorteActivity.EXTRA_RUTA) ?: return@registerForActivityResult
        app.ejecutar("Mandando la foto a la tele") { app.acciones.cambiarPortada(File(ruta).readBytes()) }
    }
    private val elegirFoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) recortar.launch(Intent(this, RecorteActivity::class.java).setData(uri))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // Conscrypt hace posible el emparejamiento seguro (TLS) con la tele.
        Security.insertProviderAt(Conscrypt.newProvider(), 1)

        app = EstadoApp(applicationContext)
        control = EstadoControl(app)
        archivos = EstadoArchivos(app)

        val reducido = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        setContent {
            CompositionLocalProvider(LocalReducido provides reducido) {
                TemaShikitari {
                    AppShikitari(app, control, archivos, elegirPortada = { elegirFoto.launch("image/*") })
                }
            }
        }
        // La app ya pinta toda la pantalla: sin esto el celular la pintaba de negro dos veces por cuadro.
        window.setBackgroundDrawable(null)
    }

    // Al volver a la app revisa enseguida si la tele sigue conectada (y reconecta sola si hace falta).
    override fun onStart() {
        super.onStart()
        app.iniciarVigia()
        control.despertar()
        app.mirarVersion()
    }

    override fun onStop() {
        app.pararVigia()
        control.descansar()
        super.onStop()
    }

    // En la pestaña Control, los botones de volumen del celular son los de la tele.
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val (codigo, samsung) = when (e.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> "KEYCODE_VOLUME_UP" to "KEY_VOLUP"
            KeyEvent.KEYCODE_VOLUME_DOWN -> "KEYCODE_VOLUME_DOWN" to "KEY_VOLDOWN"
            else -> return super.dispatchKeyEvent(e)
        }
        if (!control.alMando) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN) control.volumen(codigo, samsung, repetida = e.repeatCount > 0)
        return true
    }

    override fun onDestroy() {
        if (::app.isInitialized) {
            app.cerrar()
            control.cerrar()
            archivos.cerrar()
        }
        super.onDestroy()
    }
}
