package com.pachi.tv

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Los Ajustes de Ziota: a la izquierda las secciones, a la derecha lo que se puede cambiar en cada una, siempre con una
 * explicación. Al recorrer las secciones ya se ve qué tiene cada una; con OK o derecha se entra.
 */
class Ajustes(casa: MainActivity, inicial: String? = null) : Capa(casa) {

    private class Seccion(val titulo: String, val icono: Int, val armar: (Columna) -> Unit)

    private val prefs = Apps.prefs(casa)
    private val titulo = casa.texto("Ajustes", 26f, Letra.Tipo.TITULO)
    private val izquierda = Columna(casa)
    private var derecha = Columna(casa)
    private var adentro = false
    private val pasa = Vaiven(1f, 0.34f, 1f) {
        derecha.alpha = it.coerceIn(0f, 1f)
        derecha.translationY = (1 - it) * dp(16f)
    }
    private val secciones = listOf(
        Seccion("Fondo", R.drawable.i_fondo, ::fondo),
        Seccion("Inicio", R.drawable.i_inicio, ::inicio),
        Seccion("Recomendación", R.drawable.i_recomendar, ::recomendacion),
        Seccion("Complementos", R.drawable.i_musica, ::complementos),
        Seccion("Esta tele", R.drawable.i_tele, ::tele),
        Seccion("Sobre Ziota", R.drawable.i_info, ::sobre),
    )
    private var mostrada = -1

    init {
        addView(titulo)
        addView(izquierda)
        addView(derecha)
        for (s in secciones) izquierda.sumar(Nombre(s), dp(48), antes = dp(4))
        izquierda.alElegir = { mostrar(izquierda.elegida) }
        izquierda.elegir(secciones.indexOfFirst { it.titulo == inicial }.coerceAtLeast(0), yaMismo = true)
    }

    // ---------- Secciones ----------

    private fun fondo(c: Columna) {
        c.sumarJuntas(Fondo.values().map { Muestra(it) }, dp(142), dp(16), margen = dp(16))
        c.sumar(Fila("Movimiento", "Las animaciones de Ziota. Apagado, todo cambia de una.", llave = { !Motor.quieto }) {
            Motor.quieto = !Motor.quieto
            prefs.edit().putBoolean("sin_animaciones", Motor.quieto).apply()
        }, dp(70), antes = dp(16))
    }

    private fun inicio(c: Columna) {
        val de = if (Sistema.esFireTv) "Amazon" else "Google"
        fila(c, Fila("Abrir Ziota con el botón Inicio", "Sin esto, el botón Inicio abre la pantalla de $de. Prendido, te trae siempre a Ziota.", llave = { casa.sistema.servicioInicioActivo() }) {
            // Apagarlo te deja sin la vuelta a Ziota, y es lo primero que queda elegido al entrar acá: no puede pasar por un OK de más.
            if (!casa.sistema.puedeAjustar() || !casa.sistema.servicioInicioActivo()) {
                casa.sistema.cambiarBotonInicio()
                if (casa.sistema.servicioInicioActivo()) casa.avisos.decir("Listo, el botón Inicio abre Ziota", R.drawable.i_check)
            } else casa.poner(Opciones(casa, null, "¿Apagarlo?", listOf(
                Opcion("No, que siga abriendo Ziota", R.drawable.i_inicio) {},
                Opcion("Sí, que abra la de $de", R.drawable.i_cerrar) { casa.sistema.cambiarBotonInicio(); refrescar() },
            ), "El botón Inicio va a abrir la pantalla de $de. Para volver a Ziota la vas a tener que buscar entre tus apps."))
        })
        fila(c, Fila("Apps ocultas", "Están abajo de todo en el Inicio. OK las devuelve todas a su lugar.", { val n = Apps.ocultas(casa).size; if (n == 0) "Ninguna" else "$n" }) {
            if (Apps.ocultas(casa).isEmpty()) return@Fila
            Apps.guardarLista(casa, Inicio.OCULTAS, emptyList())
            casa.inicio.armar()
            casa.avisos.decir("Volvieron todas a su lugar", R.drawable.i_ojo)
        })
        fila(c, Fila("Orden de fábrica", "Pone las apps en el orden y las categorías con que vienen. Tus favoritas y las ocultas no cambian.") {
            casa.poner(Opciones(casa, null, "¿Volver al orden de fábrica?", listOf(
                Opcion("Sí, volver al orden de fábrica", R.drawable.i_reiniciar) {
                    val e = prefs.edit()
                    for (clave in prefs.all.keys) if (clave.startsWith("cat_") || Categoria.values().any { it.name == clave }) e.remove(clave)
                    e.apply()
                    casa.inicio.armar()
                    casa.avisos.decir("Listo, quedó como de fábrica", R.drawable.i_check)
                },
                Opcion("No, dejarlo como está", R.drawable.i_cerrar) {},
            ), "Se pierde el orden que armaste adentro de cada categoría."))
        })
    }

    private fun recomendacion(c: Columna) {
        fila(c, Fila("Una serie por día", "Aparece en el Inicio, abajo de Recientes, elegida con estos gustos.", llave = { Recomendacion.activa(casa) }) {
            Recomendacion.cambiar(casa) { it.putBoolean("reco_activa", !Recomendacion.activa(casa)) }
            casa.buscarRecomendacion()
        })
        fila(c, Fila("Género", "Qué tipo de serie preferís.", { Recomendacion.nombreGenero(casa) }) {
            elegir("Género", Recomendacion.GENEROS.map { it.second }, Recomendacion.GENEROS.indexOfFirst { it.first == Recomendacion.genero(casa) }) { i ->
                Recomendacion.cambiar(casa) { it.putString("reco_genero", Recomendacion.GENEROS[i].first) }
            }
        })
        fila(c, Fila("Nota mínima", "Solo series con esa nota o más en TVmaze, de 1 a 10.", { nota(Recomendacion.nota(casa)) }) {
            elegir("Nota mínima", Recomendacion.NOTAS.map { "${nota(it)} o más" }, Recomendacion.NOTAS.indexOf(Recomendacion.nota(casa))) { i ->
                Recomendacion.cambiar(casa) { it.putFloat("reco_nota", Recomendacion.NOTAS[i].toFloat()) }
            }
        })
        fila(c, Fila("Años", "Desde cuándo se estrenó.", { Recomendacion.desde(casa).let { if (it == 0) "Todos" else "Desde $it" } }) {
            elegir("Años", Recomendacion.ANIOS.map { if (it == 0) "Todos" else "Desde $it" }, Recomendacion.ANIOS.indexOf(Recomendacion.desde(casa))) { i ->
                Recomendacion.cambiar(casa) { it.putInt("reco_desde", Recomendacion.ANIOS[i]) }
            }
        })
        fila(c, Fila("Mostrar otra", "Cambia la de hoy por la siguiente. Con estos gustos hay unas mil series para ir viendo.", { Recomendacion.estado(casa) }, ahora = ::cuantasHay) { casa.otraRecomendacion() })
    }

    /** Cuántas encajan con lo elegido; si son poquitas, avisa hasta qué nota baja. */
    private fun cuantasHay(): String {
        val e = Recomendacion.cuenta(casa)
        val pedida = Recomendacion.nota(casa)
        if (e.nota >= pedida) return "Cambia la de hoy por la siguiente. Con estos gustos hay ${"%,d".format(Locale("es", "AR"), e.exactas)} series."
        val hay = when (e.exactas) { 0 -> "no hay ninguna"; 1 -> "hay una sola"; else -> "hay solo ${e.exactas}" }
        return "Con nota ${nota(pedida)} o más $hay: se suman las que llegan a ${nota(e.nota)}."
    }

    private fun nota(n: Double) = if (n % 1.0 == 0.0) "${n.toInt()}" else "$n".replace('.', ',')

    private fun complementos(c: Columna) {
        fila(c, Fila("YouTube Music", "Con Alunara, una app libre y gratis de Kh1zZ. Se usa sin cuenta, sigue sonando al salir y la letra se ve en la pantalla de música de Ziota.", {
            if (!Alunara.sirveAca) "No anda en esta tele" else Alunara.version(casa)?.let { "Versión $it" } ?: "Instalar"
        }) { if (Alunara.sirveAca) casa.menuAlunara() })
        fila(c, Fila("Moverse al ritmo", "La pantalla de música late y baila con lo que suena. Pide permiso de audio para escuchar la tele: no graba nada.", llave = { Ritmo.prendido(casa) }) {
            val si = !Ritmo.prendido(casa)
            Ritmo.prender(casa, si)
            if (si && !Ritmo.permitido(casa)) casa.pedirRitmo()
        })
    }

    private fun tele(c: Columna) {
        fila(c, Fila("Ajustes de la tele", "Red, pantalla, sonido y cuentas del Fire Stick o del Google TV.", sigue = true) { casa.sistema.ajustes() })
        fila(c, Fila("Velocidad de la tele", "Qué tan rápido se mueven los menús de todas las apps. En rápida se siente más ágil.", {
            when { casa.sistema.velocidad == 0f -> "Sin animaciones"; casa.sistema.velocidad < 1f -> "Rápida"; else -> "Normal" }
        }) {
            val valores = floatArrayOf(1f, 0.5f, 0f)
            elegir("Velocidad de la tele", listOf("Normal", "Rápida", "Sin animaciones"), valores.indexOfFirst { casa.sistema.velocidad >= it }) { i -> casa.sistema.velocidad = valores[i] }
        })
        fila(c, Fila("Protector de pantalla", "Cuando la tele queda quieta un rato, muestra el logo de Ziota en movimiento.", llave = { casa.sistema.protectorActivo() }) {
            casa.sistema.cambiarProtector(!casa.sistema.protectorActivo())
        })
        fila(c, Fila("Espacio", "Lo que ocupan las apps y los archivos guardados en esta tele.", { Sistema.espacioLibre() }) { casa.sistema.almacenamiento() })
        // Solo aparece donde existe (Fire TV).
        casa.sistema.rayosX()?.let { i ->
            fila(c, Fila("Rayos X", "Una ventanita de Amazon con el uso del procesador, la memoria y la red. También consume: apagala al terminar.", sigue = true) { casa.sistema.abrir(i) })
        }
    }

    private fun sobre(c: Columna) {
        val version = try { casa.packageManager.getPackageInfo(casa.packageName, 0).versionName } catch (e: Exception) { "" }
        c.sumar(object : View(casa) {
            private val logo = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            private val letra = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.TITULO); textSize = dp(30f); color = Tono.TEXTO }
            private val chica = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.TEXTO); textSize = dp(14.5f); color = Tono.SUAVE }
            override fun onDraw(c: Canvas) {
                val e = dp(76f) / Logo.ANCHO
                c.save()
                c.translate(dp(16f), dp(14f))
                c.scale(e, e)
                logo.strokeWidth = 34f
                logo.shader = SweepGradient(Logo.ANCHO / 2, Logo.ALTO / 2, Fondo.actual.luz, null)
                c.drawPath(Logo.trazo(), logo)
                c.restore()
                c.drawText("Ziota", dp(116f), dp(46f), letra)
                c.drawText("Versión $version", dp(116f), dp(70f), chica)
            }
        }, dp(100))
        fila(c, Fila("Actualizar Ziota", "Busca la última versión en internet y la instala. También avisa sola cuando hay una.", {
            Actualizar.guardada(casa)?.let { "Está la ${it.version}" } ?: "Buscar"
        }) { casa.buscarVersion() })
        fila(c, Fila("Pasar tu configuración a otra tele", "Guarda el orden, las categorías, el fondo y tus PCs. Después, la app del celular la copia a la otra tele.") {
            val bien = Configuracion.guardar(casa)
            casa.avisos.decir(if (bien) "Guardada. Ahora copiala desde la app del celular." else "No se pudo guardar", if (bien) R.drawable.i_check else R.drawable.i_aviso)
        })
        fila(c, Fila("Informes de problemas", "Lo que falló últimamente, guardado en esta tele. La app del celular los puede leer. OK los borra.", {
            when (val n = Informes.lista(casa).size) { 0 -> "Ninguno"; 1 -> "1 error"; else -> "$n errores" }
        }) {
            if (Informes.lista(casa).isNotEmpty()) { Informes.borrar(casa); casa.avisos.decir("Informes borrados", R.drawable.i_check) }
        })
    }

    private fun fila(c: Columna, f: Fila) = c.sumar(f, f.alto(anchoDerecha), antes = if (c.altoTotal == 0) 0 else dp(4))

    private fun elegir(titulo: String, nombres: List<String>, actual: Int, hacer: (Int) -> Unit) {
        val r = lugarElegido()
        casa.poner(Opciones(casa, r, titulo, nombres.mapIndexed { i, n -> Opcion(n, marcada = i == actual) { hacer(i); refrescar(); casa.buscarRecomendacion() } }))
    }

    // ---------- Piezas ----------

    /** El nombre de una sección. */
    private inner class Nombre(val s: Seccion) : Pieza(casa) {
        override val clave = s.titulo
        override val radio = dp(12f)
        private val dibujo = casa.getDrawable(s.icono)!!.mutate()
        private val letra = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.MEDIO); textSize = dp(16.5f) }
        init { contentDescription = s.titulo }
        override fun onDraw(c: Canvas) {
            // La sección abierta sigue marcada aunque se esté adentro de ella.
            val f = if (izquierda.piezas.getOrNull(mostrada) === this) 1f else if (adentro) 0.42f else 0.72f
            val l = dp(20)
            dibujo.setTint(conAlfa(Tono.TEXTO, f))
            dibujo.setBounds(dp(14), (height - l) / 2, dp(14) + l, (height + l) / 2)
            dibujo.draw(c)
            letra.color = conAlfa(Tono.TEXTO, f)
            c.drawText(s.titulo, dp(48f), height / 2f + letra.textSize * 0.357f, letra)
        }
    }

    /** Una opción: nombre, explicación y, a la derecha, su valor o su llave. */
    private inner class Fila(
        private val nombre: String,
        private val detalle: String,
        private val valor: (() -> String)? = null,
        private val llave: (() -> Boolean)? = null,
        private val sigue: Boolean = false,
        /** Para los detalles que cambian con lo que se elige; tiene que entrar en el mismo lugar que [detalle]. */
        private val ahora: (() -> String)? = null,
        val hacer: () -> Unit,
    ) : Pieza(casa) {
        override val clave = nombre
        override val radio = dp(14f)
        private val fondo = Paint(Paint.ANTI_ALIAS_FLAG)
        private val letra = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.MEDIO); textSize = dp(16f) }
        private val chica = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.TEXTO); textSize = dp(13.5f) }
        private val dato = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.MEDIO); textSize = dp(14.5f); textAlign = Paint.Align.RIGHT }
        private val punta = if (sigue) casa.getDrawable(R.drawable.i_adelante)!!.mutate() else null
        private var texto: StaticLayout? = null

        /** Cambió algún ajuste: el detalle se vuelve a escribir. */
        fun releer() { if (ahora != null) texto = null; invalidate() }

        private val pasador = Vaiven(if (llave?.invoke() == true) 1f else 0f, 0.28f, 0.9f) { invalidate() }

        /** Lo que queda libre para el texto. */
        private fun anchoTexto(total: Int) = total - dp(16) * 2 - when {
            llave != null -> dp(64)
            valor != null -> dp(186)
            sigue -> dp(30)
            else -> 0
        }

        private fun armar(total: Int) = texto ?: parrafo(ahora?.invoke() ?: detalle, chica, max(dp(80), anchoTexto(total)), 1.14f).also { texto = it }

        fun alto(total: Int) = dp(41) + armar(total).height + dp(12)

        override fun onDraw(c: Canvas) {
            contentDescription = listOfNotNull(nombre, llave?.let { if (it()) "prendido" else "apagado" }, valor?.invoke(), texto?.text ?: detalle).joinToString(". ")
            if (prendida > 0f) {
                fondo.color = conAlfa(Tono.TEXTO, 0.08f * prendida)
                c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radio, radio, fondo)
            }
            letra.color = Tono.TEXTO
            c.drawText(nombre, dp(16f), dp(28f), letra)
            chica.color = conAlfa(Tono.TEXTO, 0.62f)
            c.save()
            c.translate(dp(16f), dp(36f))
            armar(width).draw(c)
            c.restore()
            val der = width - dp(16f)
            val medio = height / 2f
            if (llave != null) {
                pasador.let { if (it.meta != (if (llave.invoke()) 1f else 0f)) it.ir(if (llave.invoke()) 1f else 0f) }
                val p = pasador.valor
                val w = dp(46f)
                val h = dp(27f)
                fondo.color = mezclar(0x33FFFFFF, Fondo.actual.acento, p.coerceIn(0f, 1f))
                c.drawRoundRect(der - w, medio - h / 2, der, medio + h / 2, h / 2, h / 2, fondo)
                fondo.color = mezclar(0xFFFFFFFF.toInt(), 0xFF0B0B0F.toInt(), p.coerceIn(0f, 1f))
                c.drawCircle(mezclar(der - w + h / 2, der - h / 2, p), medio, h / 2 - dp(3.5f), fondo)
            }
            valor?.let {
                dato.color = mezclar(Tono.SUAVE, Tono.TEXTO, prendida)
                val t = TextUtils.ellipsize(it(), dato, dp(170f), TextUtils.TruncateAt.END)
                c.drawText(t, 0, t.length, der, medio + dato.textSize * 0.357f, dato)
            }
            punta?.let {
                val l = dp(18)
                it.setTint(Tono.TENUE)
                it.setBounds((der - l).roundToInt(), (medio - l / 2).roundToInt(), der.roundToInt(), (medio + l / 2).roundToInt())
                it.draw(c)
            }
        }
    }

    /** Un fondo, como quedaría el Inicio con él. Al pasar por encima, toda la pantalla lo prueba. */
    private inner class Muestra(val f: Fondo) : Pieza(casa) {
        override val clave = f.name
        override val radio = dp(12f)
        private var foto: Bitmap? = null
        private val pintura = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val pincel = Paint(Paint.ANTI_ALIAS_FLAG)
        private val aro = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1.4f) }
        private val hora = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.RELOJ); textSize = dp(19f); color = Tono.TEXTO }
        private val letra = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Letra.de(casa, Letra.Tipo.MEDIO); textSize = dp(14.5f) }
        private val tilde = casa.getDrawable(R.drawable.i_check)!!.mutate()
        private val altoFoto get() = width * 9f / 16f

        init {
            contentDescription = "${f.titulo}. ${f.detalle}"
            val w = dp(180)
            Thread({
                val b = try { Escena.enPlaca(Escena.miniatura(casa.applicationContext, f, w, w * 9 / 16, conSombra = true)) } catch (e: Throwable) { null }
                post { foto = b; invalidate() }
            }, "muestra").start()
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = altoFoto
            val r = radio
            val b = foto
            if (b != null) {
                // Las esquinas redondas se recortan con un camino: la imagen vive en la placa de video.
                c.save()
                c.clipPath(android.graphics.Path().apply { addRoundRect(RectF(0f, 0f, w, h), r, r, android.graphics.Path.Direction.CW) })
                c.drawBitmap(b, null, RectF(0f, 0f, w, h), pintura)
                c.restore()
            } else {
                pincel.color = 0x1FFFFFFF
                c.drawRoundRect(0f, 0f, w, h, r, r, pincel)
            }
            // El Inicio en chiquito: la hora, las fichas y la línea con los colores de este fondo.
            c.drawText(Hora.ahora(casa), dp(9f), h * 0.6f, hora)
            val fw = w * 0.155f
            val fh = fw * 0.56f
            for (i in 0..4) {
                val x = dp(9f) + i * (fw + dp(3f)) + if (i > 0) dp(5f) else 0f
                val grande = i == 0
                val caja = RectF(x, h * 0.72f, x + fw + if (grande) dp(5f) else 0f, h * 0.72f + fh + if (grande) dp(3f) else 0f)
                if (grande) caja.offset(0f, -dp(1.5f))
                pincel.color = if (grande) mezclar(f.ficha, Tono.TEXTO, 0.16f) or 0xFF000000.toInt() else f.ficha
                c.drawRoundRect(caja, dp(2.5f), dp(2.5f), pincel)
                if (grande) {
                    caja.inset(-dp(1.6f), -dp(1.6f))
                    aro.shader = SweepGradient(caja.centerX(), caja.centerY(), f.luz, null)
                    c.drawRoundRect(caja, dp(4f), dp(4f), aro)
                }
            }
            val puesto = f == guardado
            letra.color = if (puesto || prendida > 0.5f) Tono.TEXTO else Tono.SUAVE
            val y = h + dp(27f)
            c.drawText(f.titulo, dp(2f), y, letra)
            if (puesto) {
                val l = dp(17)
                val x = (dp(2f) + letra.measureText(f.titulo) + dp(8f)).roundToInt()
                tilde.setTint(f.acento)
                tilde.setBounds(x, (y - dp(13f)).roundToInt(), x + l, (y - dp(13f)).roundToInt() + l)
                tilde.draw(c)
            }
        }
    }

    /** El fondo que está puesto de verdad (el que se está probando puede ser otro). */
    private var guardado = Fondo.actual

    private val cambiar = Runnable { if (Fondo.actual != porProbar) { Fondo.probar(porProbar); casa.cambioElFondo() } }
    private var porProbar = guardado

    /** Con un respiro, para no preparar un fondo por cada tecla si se pasa de largo. */
    private fun probar(f: Fondo, yaMismo: Boolean = false) {
        porProbar = f
        removeCallbacks(cambiar)
        if (yaMismo) cambiar.run() else postDelayed(cambiar, 160)
    }

    // ---------- Lugar de cada cosa ----------

    private val anchoDerecha get() = resources.displayMetrics.widthPixels - dp(DERECHA) - dp(Medida.MARGEN) + dp(16)

    override fun onLayout(cambio: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val m = dp(Medida.MARGEN)
        titulo.measure(0, 0)
        titulo.layout(m, dp(40), m + titulo.measuredWidth, dp(40) + titulo.measuredHeight)
        izquierda.measure(MeasureSpec.makeMeasureSpec(dp(224), MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED)
        izquierda.layout(m - dp(14), dp(ARRIBA - 4), m - dp(14) + dp(224), dp(ARRIBA - 4) + izquierda.measuredHeight)
        ubicar(derecha, b)
    }

    private fun ubicar(c: Columna, b: Int) {
        val alto = b - dp(ARRIBA) - dp(28)
        c.measure(MeasureSpec.makeMeasureSpec(anchoDerecha, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(alto, MeasureSpec.EXACTLY))
        c.layout(dp(DERECHA), dp(ARRIBA), dp(DERECHA) + anchoDerecha, dp(ARRIBA) + alto)
    }

    override val entera = true

    override fun mover(p: Float) {
        alpha = p.coerceIn(0f, 1f)
        translationX = (1 - p) * dp(40f)
        casa.inicio.alejar(p)
    }

    private fun mostrar(i: Int) {
        if (i == mostrada) return
        mostrada = i
        izquierda.piezas.forEach { it.invalidate() }
        removeView(derecha)
        derecha = Columna(casa).apply { aire = dp(30) }
        secciones[i].armar(derecha)
        addView(derecha)
        pasa.poner(if (isAttachedToWindow) 0f else 1f)
        pasa.ir(1f)
    }

    /** Relee los valores (al volver de los ajustes de la tele). */
    fun refrescar() = derecha.piezas.forEach { if (it is Fila) it.releer() else it.invalidate() }

    // ---------- Control ----------

    private fun lugarElegido(): RectF? {
        val c = if (adentro) derecha else izquierda
        return c.lugarFinal()?.apply { offset(c.left.toFloat(), c.top.toFloat()) }
    }

    override fun marcar(saltar: Boolean) {
        val r = lugarElegido() ?: return
        val p = (if (adentro) derecha else izquierda).pieza() ?: return
        if (p is Muestra) casa.linea.ir(r.left, r.top, r.right, r.top + r.width() * 9 / 16, p.radio, saltar = saltar)
        else casa.linea.ir(r.left, r.top, r.right, r.bottom, p.radio, aire = 0f, saltar = saltar)
    }

    override fun tecla(codigo: Int): Boolean {
        val c = if (adentro) derecha else izquierda
        when (codigo) {
            KeyEvent.KEYCODE_DPAD_UP -> if (!c.mover(-1)) { casa.linea.topar(0f, -dp(200f)); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (!c.mover(1)) { casa.linea.topar(0f, dp(200f)); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (!adentro) entrar() else if (!derecha.costado(1)) { casa.linea.topar(dp(200f), 0f); return true }
            KeyEvent.KEYCODE_DPAD_LEFT -> if (!adentro) { casa.linea.topar(-dp(200f), 0f); return true } else if (!derecha.costado(-1)) salir()
        }
        alPasar()
        marcar()
        return true
    }

    /** Pasar por encima de un fondo lo prueba; al irse, vuelve el que estaba. */
    private fun alPasar() {
        val m = (if (adentro) derecha.pieza() else null) as? Muestra
        // Mientras se eligen, el fondo se ve nítido atrás, apenas más oscuro.
        casa.escena.velar(if (m != null) 0f else 1f)
        casa.escena.anochecer(if (m != null) 0.45f else 0f)
        probar(m?.f ?: guardado)
    }

    private fun entrar() {
        adentro = true
        val i = if (mostrada == 0) guardado.ordinal else 0
        derecha.elegir(i)
        izquierda.pieza()?.elegir(false)
        izquierda.piezas.forEach { it.invalidate() }
    }

    private fun salir() {
        adentro = false
        derecha.elegir(-1)
        izquierda.pieza()?.elegir(true)
        izquierda.piezas.forEach { it.invalidate() }
    }

    override fun ok() {
        if (!adentro) {
            entrar()
            alPasar()
            marcar()
            return
        }
        when (val p = derecha.pieza()) {
            is Fila -> { p.hacer(); refrescar() }
            is Muestra -> {
                guardado = p.f
                probar(p.f, yaMismo = true)
                Fondo.poner(casa, p.f)
                refrescar()
                casa.avisos.decir("${p.f.titulo} quedó de fondo", R.drawable.i_fondo)
            }
            else -> {}
        }
    }

    override fun atras(): Boolean {
        if (!adentro) return false
        salir()
        alPasar()
        marcar()
        return true
    }

    override fun alCerrar() {
        probar(guardado, yaMismo = true)
        casa.escena.anochecer(0f)
    }

    private companion object {
        const val DERECHA = 312
        const val ARRIBA = 104
    }
}
