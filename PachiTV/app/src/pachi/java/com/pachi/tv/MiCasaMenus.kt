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

/** Los menús de «Mi casa»: aparatos de Smart Life, botones del BroadLink y el aire. Se abren desde [CasaPantalla]; lo que hacen está en [MiCasa] y [Aire]. */
class MiCasaMenus(private val casa: MainActivity, private val ancla: RectF?) {

    private fun atras(nombre: String, hacer: () -> Unit) = Thread(hacer, nombre).start()

    fun ordenar(a: Aparato, valores: Map<String, Any>, bien: String) = atras("casa-orden") {
        val ok = try { MiCasa.poner(casa, a, valores); true } catch (e: Exception) { false }
        casa.runOnUiThread {
            casa.avisos.decir(if (ok) bien else "${a.nombre} no contestó", if (ok) R.drawable.i_check else R.drawable.i_aviso)
            cambio()
        }
    }

    fun confirmar(a: Aparato, si: Boolean) = casa.poner(Opciones(casa, ancla, a.nombre, listOf(
        // Primero la que no cambia nada: así dos OK seguidos no lo prenden.
        Opcion("Dejarlo como está", R.drawable.i_cerrar) {},
        Opcion(if (si) "Prender" else "Apagar", R.drawable.i_enchufe) { ordenar(a, mapOf(a.llave to si), a.nombre + if (si) ", prendido" else ", apagado") },
    ), if (si) "Está apagado." else "Está prendido."))

    fun foco(a: Aparato) {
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

    fun configurar() = casa.poner(Opciones(casa, ancla, "Configurar", listOfNotNull(
        Opcion("Aire", R.drawable.i_nieve) { delAire() },
        if (!Sistema.esFireTv) null else SamsungTv.de(casa).let { s ->
            Opcion("Volumen de la tele por Wi-Fi", R.drawable.i_volumen_lleno, if (s.usar) "Sí" else "No") {
                s.usar = !s.usar
                casa.avisos.decir(if (s.usar) "El volumen va a la tele por el Wi-Fi" else "El volumen va por el control, como siempre", R.drawable.i_volumen_lleno)
            }
        },
        Opcion("Actualizar los aparatos", R.drawable.i_reiniciar) { traer() },
        Opcion("Volver a conectar Smart Life", R.drawable.i_casa) { pedirCodigo() },
        Opcion("Olvidar Smart Life", R.drawable.i_basura, peligro = true) { MiCasa.olvidar(casa); casa.avisos.decir("Listo, esta tele ya no maneja tus aparatos", R.drawable.i_check); cambio() },
    )))

    private fun traer() {
        casa.avisos.decir("Buscando tus aparatos…", R.drawable.i_casa)
        atras("casa-traer") {
            val n = try { MiCasa.traer(casa) } catch (e: Exception) { -1 }
            casa.runOnUiThread {
                casa.avisos.decir(when (n) { -1 -> "No pude hablar con Smart Life"; 0 -> "No encontré aparatos para prender o apagar"; 1 -> "Listo, 1 aparato"; else -> "Listo, $n aparatos" }, if (n > 0) R.drawable.i_check else R.drawable.i_aviso)
                if (n > 0) cambio()
            }
        }
    }

    fun pedirCodigo() = escribir("Código de usuario", "En la app Smart Life del celular: Yo, la ruedita de arriba, Cuenta y seguridad, Código de usuario.") { codigo ->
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

    fun agregar() = escribir("Nombre del botón", "Por ejemplo: Tele prender, Ventilador velocidad.", ::aprender)

    fun apretar(b: BotonIr) = atras("casa-ir") { if (!MiCasa.apretar(b)) casa.runOnUiThread { casa.avisos.decir(SIN_EMISOR, R.drawable.i_aviso) } }

    /** Lo que se puede hacer con un botón al mantener OK. [mover] lo agarra para cambiarlo de lugar. */
    fun delBoton(b: BotonIr, mover: () -> Unit) = casa.poner(Opciones(casa, ancla, b.nombre, listOf(
        Opcion("Cambiar de lugar", R.drawable.i_mover) { mover() },
        Opcion("Cambiar el nombre", R.drawable.i_etiqueta) {
            escribir("Nombre nuevo", "Ahora se llama ${b.nombre}.") { n ->
                if (MiCasa.botones(casa).any { it.nombre == n }) casa.avisos.decir("Ya hay uno que se llama así", R.drawable.i_aviso)
                else { MiCasa.agregarBoton(casa, n, b.datos); MiCasa.borrarBoton(casa, b.nombre); cambio() }
            }
        },
        Opcion("Borrar", R.drawable.i_basura, peligro = true) { MiCasa.borrarBoton(casa, b.nombre); casa.avisos.decir("Borrado de todas tus teles: ${b.nombre}", R.drawable.i_check); cambio() },
    )))

    private fun aprender(nombre: String) {
        casa.avisos.fijar("Buscando el BroadLink…", R.drawable.i_control)
        atras("casa-aprender") {
            val e = try { MiCasa.emisor() } catch (x: Exception) { null }
            val (texto, bien) = when {
                e == null -> SIN_EMISOR to false
                e.bloqueado -> "En la app de BroadLink, apagá «Bloquear dispositivo»." to false
                else -> {
                    casa.runOnUiThread { casa.avisos.fijar("Apuntá el control al BroadLink y apretá el botón una vez", R.drawable.i_control) }
                    val b = try { BroadLink.aprender(e, 25_000) { !casa.isFinishing } } catch (x: Exception) { null }
                    if (b == null) "No me llegó ningún botón. Probá más cerca." to false
                    else { MiCasa.agregarBoton(casa, nombre, b); "Aprendido: $nombre" to true }
                }
            }
            casa.runOnUiThread { casa.avisos.soltar(); casa.avisos.decir(texto, if (bien) R.drawable.i_check else R.drawable.i_aviso); if (bien) cambio() }
        }
    }

    // ---------- El aire ----------

    fun delAire() {
        val sabe = Aire.grados(casa).isNotEmpty()
        val l = ArrayList<Opcion>()
        if (sabe) {
            l += Opcion("Prender en ${Aire.puesto(casa)}°", R.drawable.i_nieve) { pedirAire(Aire.puesto(casa)!!) }
            if (Aire.sabeApagar(casa)) l += Opcion("Apagar", R.drawable.i_cerrar) { apagarAire() }
        }
        if (MiCasa.botones(casa).isNotEmpty()) l += Opcion(if (sabe) "Reconocerlo de nuevo" else "Reconocer mi aire", R.drawable.i_reiniciar) { reconocer() }
        l += Opcion("Enseñarle las temperaturas", R.drawable.i_control) { ensenar() }
        if (sabe) l += Opcion("Olvidar este aire", R.drawable.i_basura, peligro = true) { Aire.olvidar(casa); cambio() }
        casa.poner(Opciones(casa, ancla, "Aire", l, if (sabe) null else "Ziota puede reconocer tu aire por los botones que ya le enseñaste al BroadLink, o aprender cada temperatura de tu control.", ancho = 360))
    }

    fun pedirAire(n: Int) = atras("casa-aire") { contarAire(Aire.pedir(casa, n)) }
    fun apagarAire() = atras("casa-aire") { contarAire(Aire.apagar(casa)) }
    private fun contarAire(ok: Boolean) = casa.runOnUiThread { if (!ok) casa.avisos.decir(SIN_EMISOR, R.drawable.i_aviso); cambio() }

    /** [callado]: lo intenta sola al abrir la pantalla, y si no lo encuentra no molesta. */
    fun reconocer(callado: Boolean = false) {
        if (!callado) casa.avisos.fijar("Buscando tu aire…", R.drawable.i_nieve)
        atras("casa-reconocer") {
            val r = try { Result.success(Aire.reconocer(casa, MiCasa.botones(casa))) } catch (e: Exception) { Result.failure(e) }
            val m = r.getOrNull()
            if (m != null) Aire.guardar(casa, m.codigos)
            casa.runOnUiThread {
                if (!callado) casa.avisos.soltar()
                when {
                    m != null -> { casa.avisos.decir("Reconocí tu aire: ${m.marca}. Probá cambiar la temperatura.", R.drawable.i_check); cambio() }
                    callado -> {}
                    r.isFailure -> casa.avisos.decir("No pude buscarlo. Revisá internet y probá de nuevo.", R.drawable.i_aviso)
                    else -> casa.avisos.decir("No lo conozco. Elegí «Enseñarle las temperaturas».", R.drawable.i_info)
                }
            }
        }
    }

    /** Aprende las temperaturas de a una, subiendo con el control del aire. Lo aprendido hasta que se corta sirve igual. */
    private fun ensenar() = casa.poner(Opciones(casa, null, "Enseñarle las temperaturas", listOf(
        Opcion("Ya está, empezar", R.drawable.i_check) { casa.poner(PantallaAprender(casa) { cambio() }) },
        Opcion("Ahora no", R.drawable.i_cerrar) {},
    ), "Andá con el control del aire cerca del BroadLink. Prendelo en frío y dejalo en ${PantallaAprender.DESDE - 1}°. Después vas a ir subiendo de a un grado, hasta ${PantallaAprender.HASTA}°.", ancho = 420))

    private fun cambio() = casa.runOnUiThread { CasaPantalla.abierta?.armar() }

    private companion object { const val SIN_EMISOR = "No encuentro el BroadLink. Fijate si está enchufado y en el mismo Wi-Fi." }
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
