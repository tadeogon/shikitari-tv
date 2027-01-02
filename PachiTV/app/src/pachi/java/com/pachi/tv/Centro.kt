package com.pachi.tv

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.KeyEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * El Centro de Control. Baja desde arriba: las filas del Inicio se van, la hora sube a encabezarlo, y abajo de ella
 * quedan los avisos de la tele; a la derecha, los módulos. Lo prendido va con el ícono relleno de color; lo elegido lo
 * marca la línea. Son dos cosas distintas y se ven distintas.
 */
class Centro(casa: MainActivity) : Capa(casa) {

    private class Puesto(val pieza: Pieza, val fila: Int, val columna: Int, val ancho: Int)

    private val audio = casa.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val puestos = ArrayList<Puesto>()
    private val clima = casa.texto("", 14f, color = Tono.TENUE)
    private val rotulo = casa.texto("Avisos", 14f, Letra.Tipo.MEDIO, Tono.TENUE)
    private val vacio = casa.texto("", 14f, color = Tono.TENUE, renglones = 4)
    private val avisos = Columna(casa).apply { aire = dp(18) }
    private var elegido = 0
    private var enAvisos = false
    private val alSonar: () -> Unit = { armar() }

    init {
        clipChildren = false // el aviso elegido crece un poco más que su columna
        for (v in listOf(clima, rotulo, vacio, avisos)) addView(v)
        Clima.guardado(casa)?.let { clima.text = "${it.estado.ifBlank { "Ahora" }}, ${it.grados}°. Máxima ${it.maxima}° y mínima ${it.minima}°." }
        armar()
        leerAvisos()
    }

    // ---------- Módulos ----------

    private fun armar() {
        val antes = puestos.getOrNull(elegido)?.pieza?.clave
        val hayMusica = casa.musica.hay
        if (puestos.isNotEmpty() && hayMusica == puestos.any { it.pieza is Sonando }) {
            puestos.forEach { it.pieza.invalidate() }
            return
        }
        puestos.forEach { removeView(it.pieza) }
        puestos.clear()
        var f = 0
        fun poner(fila: Int, columna: Int, ancho: Int, p: Pieza) { puestos += Puesto(p, fila, columna, ancho); addView(p) }
        if (hayMusica) poner(f++, 0, 4, Sonando())
        poner(f, 0, 2, Modulo("Wi-Fi", R.drawable.i_wifi_lleno, { Sistema.conectado(casa) }, { if (Sistema.conectado(casa)) Sistema.red(casa) else "Sin conexión" }) { casa.sistema.wifi() })
        poner(f++, 2, 2, Modulo("Bluetooth", R.drawable.i_bluetooth_lleno, { Sistema.bluetooth(casa) }, { if (Sistema.bluetooth(casa)) "Prendido" else "Apagado" }) { casa.sistema.bluetooth() })
        poner(f, 0, 3, Volumen())
        poner(f++, 3, 1, Modulo("Salida", R.drawable.i_auriculares, { false }, null) { casa.sistema.sonido() })
        poner(f, 0, 2, Modulo("Mi casa", R.drawable.i_casa, { false }, { cuantosAparatos() }) { casa.abrirCasa(desdeElCentro = true) })
        poner(f, 2, 1, Modulo("PC", R.drawable.i_pc, { false }, null) { casa.menuPcs(lugarDelElegido()) })
        poner(f++, 3, 1, Modulo("Memoria", R.drawable.i_memoria_lleno, { false }, null) { casa.abrirAbiertas() })
        poner(f, 0, 1, Modulo("Dormir", R.drawable.i_dormir_lleno, { Dormir.activo }, null, { if (Dormir.activo) Dormir.falta() else "Dormir" }) { casa.menuDormir(lugarDelElegido()) })
        poner(f, 1, 1, Modulo("Apagar", R.drawable.i_apagar_pantalla, { false }, null) { casa.poner(PantallaNegra(casa)) })
        poner(f, 2, 1, Modulo("Protector", R.drawable.i_protector, { false }, null) { casa.verProtector() })
        poner(f, 3, 1, Modulo("Ajustes", R.drawable.i_ajustes, { false }, null) { casa.abrirAjustes() })
        val n = puestos.indexOfFirst { it.pieza.clave == antes }.takeIf { it >= 0 } ?: 0
        elegido = n
        if (!enAvisos) puestos[n].pieza.elegir(true)
        requestLayout()
        if (isAttachedToWindow) post { if (casa.arribaDeTodo(this)) marcar() }
    }

    private fun cuantosAparatos() = if (Aire.prendido(context)) "Aire en ${Aire.puesto(context)}°" else when (val n = MiCasa.lista(context).size) { 0 -> "Luces, aire y más"; 1 -> "1 aparato"; else -> "$n aparatos" }

    /** Un botón del centro. Ancho: ícono y dos textos; angosto: ícono y nombre abajo. */
    private inner class Modulo(
        nombre: String,
        icono: Int,
        private val prendido: () -> Boolean,
        private val detalle: (() -> String)?,
        private val etiqueta: () -> String = { nombre },
        val hacer: () -> Unit,
    ) : Base(nombre) {
        private val dibujo = casa.getDrawable(icono)!!.mutate()

        override fun onDraw(c: Canvas) {
            super.onDraw(c)
            val si = prendido()
            contentDescription = listOfNotNull(etiqueta(), detalle?.invoke()).joinToString(", ")
            val ancho = width > height * 1.5f
            val lado = dp(if (ancho) 38f else 34f)
            val x = if (ancho) dp(14f) else (width - lado) / 2
            val y = if (ancho) (height - lado) / 2 else dp(11f)
            if (si || ancho) {
                pincel.color = if (si) Fondo.actual.acento else 0x1FFFFFFF
                c.drawCircle(x + lado / 2, y + lado / 2, lado / 2, pincel)
            }
            icono(c, dibujo, x + lado / 2, y + lado / 2, if (ancho) 20f else 23f, if (si) 0xFF0B0B0F.toInt() else Tono.TEXTO)
            if (ancho) {
                val tx = x + lado + dp(12f)
                renglones(c, tx, width - tx - dp(10f), etiqueta(), detalle?.invoke())
            } else {
                chica.textAlign = Paint.Align.CENTER
                chica.color = Tono.SUAVE
                val t = TextUtils.ellipsize(etiqueta(), chica, width - dp(8f), TextUtils.TruncateAt.END)
                c.drawText(t, 0, t.length, width / 2f, height - dp(12f), chica)
                chica.textAlign = Paint.Align.LEFT
            }
        }
    }

    /** El volumen: el módulo entero es la barra. Con izquierda y derecha se cambia. */
    private inner class Volumen : Base("Volumen") {
        private val samsung = SamsungTv.de(casa)
        private val dibujo = casa.getDrawable(R.drawable.i_volumen_lleno)!!.mutate()
        private val mudo = casa.getDrawable(R.drawable.i_silencio)!!.mutate()
        private val tope = max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
        private val nivel = Vaiven(leer() / tope.toFloat(), 0.26f, 1f) { invalidate() }
        private val recorte = android.graphics.Path()

        private fun leer() = audio.getStreamVolume(AudioManager.STREAM_MUSIC)

        /**
         * El volumen lo maneja la tele: acá no hay número para mostrar. Un Fire Stick que suena por la tele deja el suyo
         * clavado en el máximo, y no es el que se escucha.
         */
        private var ajeno = Sistema.esFireTv && leer() == tope && !Sistema.suenaPorBluetooth(audio)

        /** Por Bluetooth y al arrancar, el número tarda un instante en ser el verdadero. */
        fun releer() = nivel.ir(leer() / tope.toFloat())

        /** true si se ocupó de la flecha. */
        fun cambiar(paso: Int): Boolean {
            if (audio.isVolumeFixed && !samsung.sirve()) return false
            val antes = leer()
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (paso > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)
            if (leer() != antes) ajeno = false // cambió: el número sí es el que se escucha
            else if (!Sistema.suenaPorBluetooth(audio)) {
                // Había lugar para cambiar y no cambió: el número no es el que se escucha, así que no se muestra.
                if (antes != if (paso > 0) tope else 0) ajeno = true
                if (samsung.sirve()) { porWifi(paso); return true }
                // Con el sonido saliendo por la tele (HDMI), Android no deja tocar su volumen: se manda la tecla de
                // volumen como si fuera el control, y el Fire Stick se la pasa a la tele.
                comoElControl(paso)
            }
            releer()
            postDelayed({ releer() }, 250)
            return true
        }

        private fun comoElControl(paso: Int) {
            val tecla = if (paso > 0) KeyEvent.KEYCODE_VOLUME_UP else KeyEvent.KEYCODE_VOLUME_DOWN
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, tecla))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, tecla))
        }

        /** Derecho a la tele Samsung. Si no hay una en casa, como siempre. */
        private fun porWifi(paso: Int) {
            val primera = !samsung.yaDioPermiso()
            if (primera) casa.avisos.fijar("Buscando tu tele…", R.drawable.i_tele)
            samsung.apretar(if (paso > 0) "KEY_VOLUP" else "KEY_VOLDOWN", alPedir = {
                casa.runOnUiThread { casa.avisos.fijar("Mirá la tele: elegí Permitir para «Ziota»", R.drawable.i_tele) }
            }) { fin ->
                casa.runOnUiThread {
                    if (primera) casa.avisos.soltar()
                    invalidate()
                    when (fin) {
                        SamsungTv.Fin.BIEN -> if (primera) casa.avisos.decir("Listo, el volumen va derecho a la tele", R.drawable.i_check)
                        SamsungTv.Fin.SIN_PERMISO -> casa.avisos.decir("La tele no dio permiso. Probá de nuevo y elegí Permitir.", R.drawable.i_aviso)
                        else -> { comoElControl(paso); if (!primera) casa.avisos.decir("La tele no contestó por el Wi-Fi", R.drawable.i_aviso) }
                    }
                }
            }
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            super.onSizeChanged(w, h, ow, oh)
            recorte.reset()
            // Queda un borde alrededor: aun llena se nota que es una barra y no un módulo prendido.
            val borde = dp(4f)
            recorte.addRoundRect(borde, borde, w - borde, h - borde, radio - borde, radio - borde, android.graphics.Path.Direction.CW)
        }

        override fun onDraw(c: Canvas) {
            super.onDraw(c)
            val fijo = audio.isVolumeFixed || ajeno
            if (!fijo) {
                c.save()
                c.clipPath(recorte)
                pincel.color = mezclar(0x33FFFFFF, conAlfa(Fondo.actual.acento, 0.5f), prendida)
                c.drawRect(0f, 0f, mezclar(dp(4f), width - dp(4f), nivel.valor.coerceIn(0f, 1f)), height.toFloat(), pincel)
                c.restore()
            }
            val n = leer()
            contentDescription = if (audio.isVolumeFixed) "Volumen: lo maneja la tele" else if (ajeno) "Volumen de la tele. Izquierda y derecha lo cambian." else "Volumen $n de $tope. Izquierda y derecha lo cambian."
            icono(c, if (n == 0 && !fijo) mudo else dibujo, dp(33f), height / 2f, 22f, Tono.TEXTO)
            renglones(c, dp(64f), width - dp(130f), "Volumen", if (fijo) "Lo maneja la tele" else if (n == 0) "En silencio" else if (n == tope) "Al máximo" else null)
            if (!fijo && n > 0) {
                numero.color = Tono.TEXTO
                c.drawText(n.toString(), width - dp(18f), height / 2f + numero.textSize * 0.357f, numero)
            }
        }
        private val numero = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Letra.de(casa, Letra.Tipo.TITULO); textSize = dp(24f); textAlign = Paint.Align.RIGHT
        }
    }

    /** Lo que está sonando, con sus controles (igual que en la isla). */
    private inner class Sonando : Base("Música") {
        private val controles = arrayOf(R.drawable.i_anterior_lleno, R.drawable.i_pausa_lleno, R.drawable.i_siguiente_lleno, R.drawable.i_play_lleno, R.drawable.i_musica_lleno).map { casa.getDrawable(it)!!.mutate() }
        private val pinturaTapa = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private var pulsado = -1
        private val pulso = Vaiven(0f, 0.3f, 1f) { invalidate() }
        fun marcar(i: Int) { pulsado = i; pulso.poner(1f); pulso.ir(0f) }

        override fun onDraw(c: Canvas) {
            super.onDraw(c)
            val m = casa.musica
            contentDescription = "Música: ${m.titulo}, ${m.artista}. OK pausa, izquierda y derecha cambian de tema. Mantené OK para verla en pantalla completa."
            val l = height - dp(20f)
            val marco = RectF(dp(10f), dp(10f), dp(10f) + l, dp(10f) + l)
            val t = m.tapa
            if (t != null) {
                val e = l / min(t.width, t.height)
                val s = android.graphics.BitmapShader(t, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
                s.setLocalMatrix(android.graphics.Matrix().apply { setScale(e, e); postTranslate(marco.centerX() - t.width * e / 2, marco.centerY() - t.height * e / 2) })
                pinturaTapa.shader = s
                c.drawRoundRect(marco, dp(10f), dp(10f), pinturaTapa)
            } else {
                pincel.color = 0x1FFFFFFF
                c.drawRoundRect(marco, dp(10f), dp(10f), pincel)
                icono(c, controles[4], marco.centerX(), marco.centerY(), 24f, Tono.SUAVE)
            }
            val x = marco.right + dp(14f)
            renglones(c, x, width - x - dp(132f), m.titulo, m.artista.ifBlank { m.nombreDeLaApp() })
            for (i in 0..2) {
                val g = if (i == pulsado) pulso.valor else 0f
                val d = if (i == 1 && !m.sonando) controles[3] else controles[i]
                icono(c, d, width - dp(28f) - dp(38f) * (2 - i), height / 2f, 21f * (1 + 0.25f * g), conAlfa(Tono.TEXTO, if (i == 1) 1f else mezclar(0.7f, 1f, g)))
            }
        }
    }

    /** El fondo y las letras de todos los módulos. */
    private abstract inner class Base(override val clave: String) : Pieza(casa) {
        override val radio = dp(18f)
        protected val pincel = Paint(Paint.ANTI_ALIAS_FLAG)
        protected val caja = RectF()
        protected val fuerte = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.MEDIO); textSize = dp(14.5f) }
        protected val chica = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.TEXTO); textSize = dp(12.5f) }
        private val crece = Vaiven(1f, 0.3f, 0.86f) { scaleX = it; scaleY = it }

        override fun elegir(si: Boolean) {
            super.elegir(si)
            crece.ir(if (si) CRECE else 1f)
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = caja.set(0f, 0f, w.toFloat(), h.toFloat())

        override fun onDraw(c: Canvas) {
            pincel.color = mezclar(Fondo.actual.ficha, mezclar(Fondo.actual.ficha, 0xFFFFFFFF.toInt(), 0.12f), prendida)
            c.drawRoundRect(caja, radio, radio, pincel)
        }

        protected fun icono(c: Canvas, d: Drawable, cx: Float, cy: Float, lado: Float, color: Int) {
            val l = dp(lado) / 2
            d.setTint(color)
            d.setBounds((cx - l).roundToInt(), (cy - l).roundToInt(), (cx + l).roundToInt(), (cy + l).roundToInt())
            d.draw(c)
        }

        protected fun renglones(c: Canvas, x: Float, ancho: Float, uno: String, dos: String?) {
            fuerte.color = Tono.TEXTO
            chica.color = conAlfa(Tono.TEXTO, 0.62f)
            val a = TextUtils.ellipsize(uno, fuerte, max(1f, ancho), TextUtils.TruncateAt.END)
            if (dos.isNullOrBlank()) {
                c.drawText(a, 0, a.length, x, height / 2f + fuerte.textSize * 0.357f, fuerte)
            } else {
                val b = TextUtils.ellipsize(dos, chica, max(1f, ancho), TextUtils.TruncateAt.END)
                c.drawText(a, 0, a.length, x, height / 2f - dp(3.5f), fuerte)
                c.drawText(b, 0, b.length, x, height / 2f + dp(13.5f), chica)
            }
        }
    }

    // ---------- Avisos de la tele ----------

    private fun leerAvisos() {
        val servicio = MusicaListener.activo
        val lista = try { servicio?.activeNotifications?.filter(::sirve)?.sortedByDescending { it.postTime }?.take(12) } catch (e: Exception) { null } ?: emptyList()
        val antes = avisos.elegida
        avisos.vaciar()
        vacio.text = when {
            servicio == null -> "Para ver acá los avisos de la tele, dale permiso a Ziota desde la app del celular."
            lista.isEmpty() -> "No hay nada nuevo."
            else -> ""
        }
        for (n in lista) avisos.sumar(Aviso(n), dp(66), antes = if (n === lista.first()) 0 else dp(8))
        if (lista.size > 1) avisos.sumar(Limpiar(), dp(40), antes = dp(8), ancho = dp(150))
        if (enAvisos) {
            if (lista.isEmpty()) { enAvisos = false; puestos.getOrNull(elegido)?.pieza?.elegir(true) } else avisos.elegir(antes.coerceIn(0, avisos.piezas.lastIndex), true)
        }
        requestLayout()
        if (isAttachedToWindow) post { if (casa.arribaDeTodo(this)) marcar() }
    }

    /** Solo lo que una persona querría leer: sin las fijas (música, descargas en curso) ni las de Ziota. */
    private fun sirve(n: StatusBarNotification): Boolean {
        if (n.isOngoing || n.packageName == context.packageName) return false
        // Los "resúmenes" de grupo no traen texto propio.
        if (n.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        // Las "recomendaciones" (Netflix las manda así) son propaganda, no avisos.
        if (n.notification.category == Notification.CATEGORY_RECOMMENDATION) return false
        return primero(n.notification.extras, "android.title", "android.bigText", "android.text").isNotBlank()
    }

    /** El primer texto con algo escrito: hay apps que mandan uno vacío y el real en otro lugar. */
    private fun primero(extras: Bundle, vararg claves: String): String = claves.firstNotNullOfOrNull { clave ->
        extras.getCharSequence(clave)?.toString()?.replace(Regex("\\s+"), " ")?.trim()?.takeIf(String::isNotBlank)
    }.orEmpty()

    private inner class Aviso(val n: StatusBarNotification) : Base(n.key) {
        private val app = Apps.buscar(n.packageName)?.nombre ?: try {
            context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(n.packageName, 0)).toString()
        } catch (e: Exception) { n.packageName }
        private val largo = primero(n.notification.extras, "android.bigText", "android.text")
        private val titulo = primero(n.notification.extras, "android.title").ifBlank { largo }
        private val cuando = DateUtils.getRelativeTimeSpanString(n.postTime, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString().lowercase()
        /** El ícono de la app. Hay cosas del sistema que lo traen invisible: ahí va el del propio aviso, en blanco. */
        private val propio = try { context.packageManager.getApplicationIcon(n.packageName).takeIf(::seVe) } catch (e: Exception) { null }
        private val icono = propio ?: delAviso()

        init { contentDescription = "$app, $titulo. $largo. OK lo abre, mantener OK lo borra." }

        private fun delAviso(): Drawable? {
            val suyo = try { if (Build.VERSION.SDK_INT >= 23) n.notification.smallIcon?.loadDrawable(context) else null } catch (e: Exception) { null }
            return (suyo ?: context.getDrawable(R.drawable.i_info))?.mutate()?.apply { setTint(Tono.TEXTO) }
        }

        private fun seVe(d: Drawable): Boolean {
            val chico = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, 16, 16)
            d.draw(Canvas(chico))
            val puntos = IntArray(256).also { chico.getPixels(it, 0, 16, 0, 0, 16, 16) }
            return puntos.count { Color.alpha(it) > 40 } > 12
        }

        override fun onDraw(c: Canvas) {
            super.onDraw(c)
            val lado = dp(if (propio != null) 34 else 24)
            icono?.let { it.setBounds(dp(31) - lado / 2, (height - lado) / 2, dp(31) + lado / 2, (height + lado) / 2); it.draw(c) }
            val x = dp(60f)
            chica.textAlign = Paint.Align.RIGHT
            chica.color = conAlfa(Tono.TEXTO, 0.5f)
            c.drawText(cuando, width - dp(14f), height / 2f - dp(4f), chica)
            val ocupa = chica.measureText(cuando)
            chica.textAlign = Paint.Align.LEFT
            fuerte.color = Tono.TEXTO
            val t = TextUtils.ellipsize(titulo, fuerte, width - x - ocupa - dp(26f), TextUtils.TruncateAt.END)
            c.drawText(t, 0, t.length, x, height / 2f - dp(3.5f), fuerte)
            chica.color = conAlfa(Tono.TEXTO, 0.62f)
            val b = TextUtils.ellipsize(if (largo == titulo || largo.isBlank()) app else largo, chica, width - x - dp(14f), TextUtils.TruncateAt.END)
            c.drawText(b, 0, b.length, x, height / 2f + dp(14f), chica)
        }
    }

    private inner class Limpiar : Base("limpiar") {
        override fun onDraw(c: Canvas) {
            super.onDraw(c)
            renglones(c, dp(16f), width - dp(20f), "Borrar todos", null)
        }
    }

    // ---------- Lugar de cada cosa ----------

    private val izquierda = dp(504)
    private val anchoModulos get() = width - izquierda - dp(Medida.MARGEN)

    override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
        // Arrancan a la altura de los números de la hora.
        val alto = dp(ALTO)
        val arriba = dp(57)
        val celda = (anchoModulos - dp(ESPACIO) * 3) / 4f
        for (p in puestos) {
            val x = izquierda + p.columna * (celda + dp(ESPACIO))
            val w = p.ancho * celda + (p.ancho - 1) * dp(ESPACIO)
            // La música va un poco separada: es otra cosa, y su luz no pisa a los de abajo.
            val aire = if (p.fila > 0 && puestos[0].pieza is Sonando) dp(6) else 0
            val y = arriba + p.fila * (alto + dp(ESPACIO)) + aire
            p.pieza.layout(x.roundToInt(), y, (x + w).roundToInt(), y + alto)
        }
        val m = dp(Medida.MARGEN)
        val anchoIzq = dp(392)
        fun medir(v: View, y: Int, ancho: Int = anchoIzq) {
            v.measure(MeasureSpec.makeMeasureSpec(ancho, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
            v.layout(m + dp(1), y, m + dp(1) + v.measuredWidth, y + v.measuredHeight)
        }
        medir(clima, dp(172))
        medir(rotulo, dp(226))
        medir(vacio, dp(254), dp(340))
        avisos.measure(MeasureSpec.makeMeasureSpec(anchoIzq, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(b - dp(254) - dp(28), MeasureSpec.EXACTLY))
        avisos.layout(m, dp(254), m + anchoIzq, b - dp(28))
    }

    override fun mover(p: Float) {
        casa.inicio.subirHora(p)
        val a = p.coerceIn(0f, 1f)
        for (x in puestos) {
            // Los de más abajo salen un poquito después: se desenrolla.
            val q = tramo(a, x.fila * 0.07f, 0.72f + x.fila * 0.07f)
            x.pieza.alpha = q
            x.pieza.translationY = (1 - mezclar(q, p, q)) * -dp(46f)
        }
        for (v in listOf(clima, rotulo, vacio, avisos)) {
            v.alpha = tramo(a, 0.62f, 1f)
            v.translationY = (1 - a) * dp(24f)
        }
    }

    override fun alAbrir() {
        casa.musica.alCambiar += alSonar
        MusicaListener.alCambiar = { leerAvisos() }
        postDelayed({ (puestos.find { it.pieza is Volumen }?.pieza as? Volumen)?.releer() }, 300)
    }

    override fun alCerrar() {
        casa.musica.alCambiar -= alSonar
        MusicaListener.alCambiar = null
    }

    /** Vuelve a leer todo (al volver de los ajustes de la tele, por ejemplo). */
    fun refrescar() { puestos.forEach { it.pieza.invalidate() } }

    // ---------- Control ----------

    private fun lugarDelElegido(): RectF {
        val v = puestos[elegido].pieza
        val r = RectF(v.left.toFloat(), v.top.toFloat(), v.right.toFloat(), v.bottom.toFloat())
        r.inset(-v.width * (CRECE - 1) / 2, -v.height * (CRECE - 1) / 2)
        return r
    }

    override fun marcar(saltar: Boolean) {
        if (enAvisos) {
            val r = avisos.lugarFinal() ?: return
            r.offset(avisos.left.toFloat(), avisos.top.toFloat())
            r.inset(-r.width() * (CRECE - 1) / 2, -r.height() * (CRECE - 1) / 2)
            casa.linea.ir(r, dp(18f), saltar)
        } else if (puestos.isNotEmpty()) {
            casa.linea.ir(lugarDelElegido(), dp(18f) * CRECE, saltar)
        }
    }

    override fun tecla(codigo: Int): Boolean {
        if (enAvisos) {
            when (codigo) {
                KeyEvent.KEYCODE_DPAD_UP -> if (!avisos.mover(-1)) { casa.linea.topar(0f, -dp(200f)); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> if (!avisos.mover(1)) { casa.linea.topar(0f, dp(200f)); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { casa.linea.topar(-dp(200f), 0f); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { avisos.elegir(-1); enAvisos = false; puestos[elegido].pieza.elegir(true) }
            }
            marcar()
            return true
        }
        val yo = puestos[elegido]
        val lado = when (codigo) { KeyEvent.KEYCODE_DPAD_LEFT -> -1; KeyEvent.KEYCODE_DPAD_RIGHT -> 1; else -> 0 }
        if (lado != 0) {
            // En el volumen y en la música, los costados son para usarlos.
            when (val p = yo.pieza) {
                is Volumen -> if (p.cambiar(lado)) return true
                is Sonando -> { if (lado < 0) casa.musica.anterior() else casa.musica.siguiente(); p.marcar(if (lado < 0) 0 else 2); return true }
                else -> {}
            }
            val otro = puestos.filter { it.fila == yo.fila && if (lado > 0) it.columna > yo.columna else it.columna < yo.columna }.minByOrNull { abs(it.columna - yo.columna) }
            if (otro != null) elegir(otro) else if (lado < 0 && avisos.piezas.isNotEmpty()) {
                yo.pieza.elegir(false)
                enAvisos = true
                avisos.elegir(0)
            } else { casa.linea.topar(lado * dp(200f), 0f); return true }
        } else {
            val paso = if (codigo == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1
            val centro = yo.columna + yo.ancho / 2f
            val otro = puestos.filter { it.fila == yo.fila + paso }.minByOrNull { abs(it.columna + it.ancho / 2f - centro) }
            if (otro == null) { casa.linea.topar(0f, paso * dp(200f)); return true }
            elegir(otro)
        }
        marcar()
        return true
    }

    private fun elegir(p: Puesto) {
        puestos[elegido].pieza.elegir(false)
        elegido = puestos.indexOf(p)
        p.pieza.elegir(true)
    }

    override fun ok() {
        if (enAvisos) {
            when (val p = avisos.pieza()) {
                is Aviso -> try { p.n.notification.contentIntent?.send() } catch (e: Exception) { casa.avisos.decir("Ese aviso ya no se puede abrir", R.drawable.i_aviso) }
                is Limpiar -> { try { MusicaListener.activo?.cancelAllNotifications() } catch (e: Exception) {}; postDelayed({ leerAvisos() }, 300) }
                else -> {}
            }
            return
        }
        when (val p = puestos[elegido].pieza) {
            is Modulo -> p.hacer()
            is Sonando -> { casa.musica.alternar(); p.marcar(1) }
            else -> {}
        }
    }

    override fun larga(): Boolean {
        if (!enAvisos && puestos.getOrNull(elegido)?.pieza is Sonando) { casa.abrirMusica(); return true }
        val p = avisos.pieza() as? Aviso
        if (!enAvisos || p == null) return false
        try { MusicaListener.activo?.cancelNotification(p.n.key) } catch (e: Exception) {}
        postDelayed({ leerAvisos() }, 300)
        return true
    }

    private companion object {
        const val ALTO = 78
        const val ESPACIO = 12
        const val CRECE = 1.03f
    }
}

/** La pantalla negra con el sonido andando. Cualquier botón la saca. */
class PantallaNegra(casa: MainActivity) : Capa(casa) {
    init {
        setBackgroundColor(0xFF000000.toInt())
        contentDescription = "Pantalla apagada. Cualquier botón la prende."
    }
    override fun tecla(codigo: Int): Boolean { casa.sacar(this); return true }
    override fun ok() = casa.sacar(this)
    override fun otra(codigo: Int): Boolean { casa.sacar(this); return true }
    override fun marcar(saltar: Boolean) = casa.linea.apagar()
    override fun alAbrir() = casa.avisos.decir("Cualquier botón la vuelve a prender", R.drawable.i_apagar_pantalla)
}
