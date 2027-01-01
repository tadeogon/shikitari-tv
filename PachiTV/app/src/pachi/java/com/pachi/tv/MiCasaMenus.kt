package com.pachi.tv

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.RectF
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** Los menús de «Mi casa»: aparatos de Smart Life y control infrarrojo. Lo que hacen está en [MiCasa]. */
class MiCasaMenus(private val casa: MainActivity, private val ancla: RectF?) {

    fun abrir() {
        var mirando = true
        var menu: Opciones? = null
        fun lista(): List<Opcion> {
            val l = ArrayList<Opcion>()
            val aparatos = MiCasa.lista(casa)
            for (a in aparatos) {
                val si = MiCasa.prendido(a)
                val detalle = when { si != null -> if (si) "Prendido" else "Apagado"; mirando && MiCasa.estado(a) == null -> "Mirando…"; else -> "Sin conexión" }
                l += Opcion(a.nombre, if (a.esFoco) R.drawable.i_foco else R.drawable.i_enchufe, detalle, queda = !a.esFoco && !a.deCuidado) {
                    when {
                        si == null -> casa.avisos.decir(if (mirando) "Todavía estoy mirando cómo está" else "${a.nombre} no contesta. Fijate si tiene corriente y Wi-Fi.", R.drawable.i_info)
                        a.esFoco -> foco(a)
                        a.deCuidado -> confirmar(a, !si)
                        else -> ordenar(a, mapOf(a.llave to !si), a.nombre + if (si) ", apagado" else ", prendido") { refrescar(menu, ::lista) }
                    }
                }
            }
            if (aparatos.isEmpty()) l += Opcion("Conectar Smart Life", R.drawable.i_casa) { pedirCodigo() }
            l += Opcion("Control infrarrojo", R.drawable.i_control) { infrarrojo() }
            if (aparatos.isNotEmpty()) l += Opcion("Configurar", R.drawable.i_ajustes) { configurar() }
            return l
        }
        val m = Opciones(casa, ancla, "Mi casa", lista(), if (MiCasa.lista(casa).isEmpty()) "Para manejar desde acá el foco y los enchufes, conectá tu cuenta de Smart Life." else null, ancho = 400)
        menu = m
        casa.poner(m)
        atras("casa-mirar") {
            MiCasa.mirar(casa) { casa.runOnUiThread { refrescar(m, ::lista) } }
            mirando = false
            casa.runOnUiThread { refrescar(m, ::lista) }
        }
    }

    private fun refrescar(m: Opciones?, lista: () -> List<Opcion>) { if (m != null && casa.arribaDeTodo(m)) m.actualizar(lista()) }

    private fun atras(nombre: String, hacer: () -> Unit) = Thread(hacer, nombre).start()

    private fun ordenar(a: Aparato, valores: Map<String, Any>, bien: String, despues: () -> Unit = {}) = atras("casa-orden") {
        val ok = try { MiCasa.poner(casa, a, valores); true } catch (e: Exception) { false }
        casa.runOnUiThread {
            casa.avisos.decir(if (ok) bien else "${a.nombre} no contestó", if (ok) R.drawable.i_check else R.drawable.i_aviso)
            if (ok) despues()
        }
    }

    private fun confirmar(a: Aparato, si: Boolean) = casa.poner(Opciones(casa, ancla, a.nombre, listOf(
        // Primero la que no cambia nada: así dos OK seguidos no lo prenden.
        Opcion("Dejarlo como está", R.drawable.i_cerrar) {},
        Opcion(if (si) "Prender" else "Apagar", R.drawable.i_enchufe) { ordenar(a, mapOf(a.llave to si), a.nombre + if (si) ", prendido" else ", apagado") },
    ), if (si) "Está apagado." else "Está prendido."))

    private fun foco(a: Aparato) {
        val si = MiCasa.prendido(a) == true
        val l = ArrayList<Opcion>()
        l += Opcion(if (si) "Apagar" else "Prender", R.drawable.i_foco) { ordenar(a, mapOf(a.llave to !si), a.nombre + if (si) ", apagada" else ", prendida") }
        fun opcion(texto: String, valores: () -> Map<String, Any>) = Opcion(texto, queda = true) { ordenar(a, valores(), "${a.nombre}: ${texto.lowercase()}") }
        val m = Opciones(casa, ancla, a.nombre, emptyList())
        if (a.brillo != null) l += Opcion("Brillo", R.drawable.i_sol, sigue = true) {
            m.seguir("Brillo", listOf("Al máximo" to 1f, "Alto" to 0.7f, "Medio" to 0.4f, "Bajo" to 0.1f, "Mínimo" to 0.01f).map { (t, n) -> opcion(t) { MiCasa.deBrillo(a, n) } })
        }
        if (a.calidez != null) l += Opcion("Luz blanca", R.drawable.i_foco, sigue = true) {
            m.seguir("Luz blanca", listOf("Cálida" to 0f, "Neutra" to 0.5f, "Fría" to 1f).map { (t, n) -> opcion(t) { MiCasa.deBlanco(a, n) } })
        }
        if (a.color != null) l += Opcion("Color", R.drawable.i_fondo, sigue = true) {
            m.seguir("Color", listOf("Rojo" to 0, "Naranja" to 25, "Amarillo" to 50, "Verde" to 120, "Celeste" to 185, "Azul" to 235, "Violeta" to 275, "Rosa" to 320).map { (t, h) -> opcion(t) { MiCasa.deColor(a, h) } })
        }
        m.actualizar(l)
        casa.poner(m)
    }

    // ---------- Smart Life ----------

    private fun configurar() = casa.poner(Opciones(casa, ancla, "Configurar", listOf(
        Opcion("Actualizar los aparatos", R.drawable.i_reiniciar) { traer() },
        Opcion("Volver a conectar Smart Life", R.drawable.i_casa) { pedirCodigo() },
        Opcion("Olvidar Smart Life", R.drawable.i_basura, peligro = true) { MiCasa.olvidar(casa); casa.avisos.decir("Listo, esta tele ya no maneja tus aparatos", R.drawable.i_check) },
    )))

    private fun traer() {
        casa.avisos.decir("Buscando tus aparatos…", R.drawable.i_casa)
        atras("casa-traer") {
            val n = try { MiCasa.traer(casa) } catch (e: Exception) { -1 }
            casa.runOnUiThread {
                casa.avisos.decir(when (n) { -1 -> "No pude hablar con Smart Life"; 0 -> "No encontré aparatos para prender o apagar"; 1 -> "Listo, 1 aparato"; else -> "Listo, $n aparatos" }, if (n > 0) R.drawable.i_check else R.drawable.i_aviso)
                if (n > 0) abrir()
            }
        }
    }

    private fun pedirCodigo() = escribir("Código de usuario", "En la app Smart Life del celular: Yo, la ruedita de arriba, Cuenta y seguridad, Código de usuario.") { codigo ->
        casa.avisos.decir("Pidiendo el QR…", R.drawable.i_casa)
        atras("casa-qr") {
            val r = try { Result.success(TuyaNube.pedirQr(codigo)) } catch (e: Exception) { Result.failure(e) }
            casa.runOnUiThread {
                r.onSuccess { casa.poner(PantallaQr(casa, it, codigo) { traer() }) }
                r.onFailure { casa.avisos.decir(if (it is TuyaNube.Error) "Smart Life no aceptó ese código. Revisalo." else "No hay internet", R.drawable.i_aviso) }
            }
        }
    }

    /** Un cuadro para escribir, con el teclado de la tele. */
    private fun escribir(titulo: String, ayuda: String, listo: (String) -> Unit) {
        val campo = EditText(casa).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            isSingleLine = true
        }
        val caja = FrameLayout(casa).apply { setPadding(casa.dp(24), casa.dp(8), casa.dp(24), 0); addView(campo) }
        fun aceptar() = campo.text.toString().trim().let { if (it.isNotEmpty()) listo(it) }
        val d = AlertDialog.Builder(casa, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(titulo).setMessage(ayuda).setView(caja)
            .setPositiveButton("Listo") { _, _ -> aceptar() }.setNegativeButton("Cancelar", null).create()
        campo.setOnEditorActionListener { _, _, _ -> d.dismiss(); aceptar(); true }
        d.show()
        campo.requestFocus()
        campo.postDelayed({ (casa.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(campo, 0) }, 200)
    }

    // ---------- Infrarrojo ----------

    private fun infrarrojo() {
        val compartir = Compartir.de(casa)
        var menu: Opciones? = null
        fun lista(): List<Opcion> {
            val botones = MiCasa.botones(casa)
            val l = botones.mapTo(ArrayList()) { b ->
                Opcion(b.nombre, R.drawable.i_control, queda = true) {
                    atras("casa-ir") { if (!MiCasa.apretar(b)) casa.runOnUiThread { casa.avisos.decir("No encuentro el BroadLink. Fijate si está enchufado y en el mismo Wi-Fi.", R.drawable.i_aviso) } }
                }
            }
            l += Opcion("Agregar un botón", R.drawable.i_mover) { escribir("Nombre del botón", "Por ejemplo: Aire frío 24, Tele prender.", ::aprender) }
            if (botones.isNotEmpty()) l += Opcion("Borrar un botón", R.drawable.i_basura, sigue = true) {
                menu?.seguir("¿Cuál borro?", MiCasa.botones(casa).map { b -> Opcion(b.nombre, R.drawable.i_basura, peligro = true) { MiCasa.borrarBoton(casa, b.nombre); casa.avisos.decir("Borrado: ${b.nombre}", R.drawable.i_check); infrarrojo() } }, "Se borra en todas tus teles.")
            }
            return l
        }
        val m = Opciones(casa, ancla, "Control infrarrojo", lista(), if (MiCasa.botones(casa).isEmpty()) "El BroadLink aprende los botones de tus controles y después los repite desde cualquiera de tus teles." else null)
        menu = m
        casa.poner(m)
        // Trae lo que se haya agregado o borrado en la otra tele, y le pasa lo de esta.
        compartir.alCambiar = { casa.runOnUiThread { refrescar(m, ::lista) } }
        compartir.saludar()
    }

    private fun aprender(nombre: String) {
        casa.avisos.fijar("Buscando el BroadLink…", R.drawable.i_control)
        atras("casa-aprender") {
            val e = try { MiCasa.emisor() } catch (x: Exception) { null }
            val (texto, bien) = when {
                e == null -> "No encuentro el BroadLink. Fijate si está enchufado y en el mismo Wi-Fi." to false
                e.bloqueado -> "En la app de BroadLink, apagá «Bloquear dispositivo»." to false
                else -> {
                    casa.runOnUiThread { casa.avisos.fijar("Apuntá el control al BroadLink y apretá el botón una vez", R.drawable.i_control) }
                    val b = try { BroadLink.aprender(e, 25_000) { !casa.isFinishing } } catch (x: Exception) { null }
                    if (b == null) "No me llegó ningún botón. Probá más cerca." to false
                    else { MiCasa.agregarBoton(casa, nombre, b); "Aprendido: $nombre" to true }
                }
            }
            casa.runOnUiThread { casa.avisos.soltar(); casa.avisos.decir(texto, if (bien) R.drawable.i_check else R.drawable.i_aviso); if (bien) infrarrojo() }
        }
    }
}

/** El QR que se escanea con la app Smart Life. Se cierra solo cuando lo aceptan. */
class PantallaQr(casa: MainActivity, private val pase: String, private val usuario: String, private val listo: () -> Unit) : Capa(casa) {
    @Volatile private var abierta = true

    init {
        val q = ImageView(casa).apply { setImageBitmap(dibujar(TuyaNube.textoQr(pase), dp(250))); contentDescription = "Código QR para Smart Life" }
        val textos = LinearLayout(casa).apply {
            orientation = LinearLayout.VERTICAL
            addView(casa.texto("Conectá Smart Life", 26f, Letra.Tipo.TITULO))
            addView(casa.texto("1. En el celular abrí Smart Life.\n2. Tocá el + de arriba y elegí Escanear.\n3. Apuntá a este código y tocá Confirmar.", 16f, color = Tono.SUAVE, renglones = 6).apply { setPadding(0, dp(14), 0, dp(14)); setLineSpacing(dp(6f), 1f) })
            addView(casa.texto("Se cierra solo cuando lo aceptes.", 14f, color = Tono.TENUE))
        }
        val fila = LinearLayout(casa).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(28), dp(28), dp(36), dp(28))
            background = pastilla(Fondo.actual.panel or 0xFF000000.toInt(), dp(18f))
            addView(q, LinearLayout.LayoutParams(dp(250), dp(250)).apply { marginEnd = dp(32) })
            addView(textos, LinearLayout.LayoutParams(dp(340), LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        addView(fila, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    override fun alAbrir() {
        Thread({
            val ok = esperarQr(casa, pase, usuario) { abierta }
            casa.runOnUiThread {
                if (!abierta) return@runOnUiThread
                casa.sacar(this)
                if (ok) listo() else casa.avisos.decir("El código venció. Probá de nuevo.", R.drawable.i_aviso)
            }
        }, "casa-esperar").start()
    }

    override fun alCerrar() { abierta = false }
    override fun tecla(codigo: Int) = codigo != KeyEvent.KEYCODE_BACK
    override fun ok() {}
    override fun marcar(saltar: Boolean) = casa.linea.apagar()

    companion object {
        /** Pregunta cada 2 segundos si ya lo escanearon. false si pasaron 5 minutos o [sigue] dice que no. */
        fun esperarQr(c: android.content.Context, pase: String, usuario: String, sigue: () -> Boolean): Boolean {
            val fin = System.currentTimeMillis() + 300_000
            while (sigue() && System.currentTimeMillis() < fin) {
                if (try { TuyaNube.escaneado(c, pase, usuario) } catch (e: Exception) { false }) return true
                Thread.sleep(2_000)
            }
            return false
        }

        fun dibujar(texto: String, lado: Int): Bitmap {
            val m = QRCodeWriter().encode(texto, BarcodeFormat.QR_CODE, lado, lado, mapOf(EncodeHintType.MARGIN to 2, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
            val p = IntArray(lado * lado) { if (m.get(it % lado, it / lado)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
            return Bitmap.createBitmap(p, lado, lado, Bitmap.Config.ARGB_8888)
        }
    }
}
