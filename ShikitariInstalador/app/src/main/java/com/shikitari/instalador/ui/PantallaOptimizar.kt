package com.shikitari.instalador.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shikitari.instalador.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Una línea de «lo último que se hizo» mientras limpia. */
data class Linea(val id: Int, val texto: String)

sealed interface Estado {
    data class Analizando(val perfil: String? = null) : Estado
    data class Mostrando(val plan: PlanUi) : Estado
    data class Limpiando(
        val plan: PlanUi,
        val progreso: Float,
        val hechos: Int,
        val total: Int,
        val narracion: String,
        val ultimas: List<Linea>,
    ) : Estado
    data class Listo(val plan: PlanUi, val resumen: Resumen, val segundos: Int, val ejecutados: List<String>) : Estado
    data class Fallo(val plan: PlanUi?, val mensaje: String) : Estado
}

private val GuardarSeleccion = Saver<MutableState<Set<String>?>, ArrayList<String>>(
    save = { estado -> estado.value?.let { ArrayList(it) } },
    restore = { mutableStateOf(it.toSet()) },
)

/** Al empezar quedan elegidos solo los grupos recomendados (lo de «Todo» se elige a mano). */
private fun recomendadas(plan: PlanUi): Set<String> =
    plan.grupos.filter { it.recomendado }.flatMap { g -> g.entradas.map { it.paquete } }.toSet()

/** Los paquetes a apagar, en el orden del plan. */
private fun ordenados(plan: PlanUi, apagar: Set<String>): List<String> =
    (plan.todos() + plan.seQuedan).map { it.paquete }.filter { it in apagar }.distinct()

private fun scriptDe(plan: PlanUi, paquetes: List<String>): String = buildString {
    appendLine("# Shikitari, lo que se apagó en ${plan.modelo}")
    appendLine("# Sirve para repetirlo o deshacerlo desde una PC con adb.")
    appendLine()
    appendLine("# Apagar")
    paquetes.forEach { appendLine("adb shell pm disable-user --user 0 $it") }
    appendLine()
    appendLine("# Deshacer")
    paquetes.forEach { appendLine("adb shell pm enable $it") }
}

/** Elegir qué cosas de la tele apagar, apagarlas y poder volver atrás. Todo lo que toca la tele pasa por [proveedor]. */
@Composable
fun PantallaOptimizar(proveedor: ProveedorPlan, luz: Color, alSalir: () -> Unit, avisar: (Boolean, String) -> Unit, alGuardarLista: (String) -> Unit) {
    val reducido = LocalReducido.current
    val alcance = rememberCoroutineScope()
    var estado by remember { mutableStateOf<Estado>(Estado.Analizando()) }
    var seleccion by rememberSaveable(saver = GuardarSeleccion) { mutableStateOf<Set<String>?>(null) }
    var filtroTodo by rememberSaveable { mutableStateOf(false) }
    // Nada de esto se aplica hasta tocar «Apagar».
    var apagarAlexa by rememberSaveable { mutableStateOf(false) }
    var animRapidas by rememberSaveable { mutableStateOf(false) }
    var trabajo by remember { mutableStateOf<Job?>(null) }
    var deshaciendo by remember { mutableStateOf(false) }
    var prendiendo by remember { mutableStateOf<String?>(null) }
    var ultimoPlan by remember { mutableStateOf<PlanUi?>(null) }
    var ultimaLista by remember { mutableStateOf(emptyList<String>()) }
    var inicioLimpieza by remember { mutableLongStateOf(0L) }

    fun analizar() {
        estado = Estado.Analizando()
        alcance.launch {
            val inicio = SystemClock.elapsedRealtime()
            when (val r = proveedor.analizar()) {
                is Resultado.Ok -> {
                    val plan = r.valor
                    ultimoPlan = plan
                    estado = Estado.Analizando(plan.modelo)
                    // Al menos 0,6 s en «Analizando», aunque responda antes.
                    delay(maxOf(600 - (SystemClock.elapsedRealtime() - inicio), 250))
                    if (seleccion == null) seleccion = recomendadas(plan)
                    estado = Estado.Mostrando(plan)
                }
                is Resultado.Error -> estado = Estado.Fallo(ultimoPlan, r.mensaje)
            }
        }
    }

    fun limpiar(plan: PlanUi) {
        val apagar = (seleccion ?: emptySet()) + if (apagarAlexa) setOf(PAQUETE_VOZ_ALEXA) else emptySet()
        if (apagar.isEmpty() && !animRapidas) {
            avisar(false, "No elegiste nada para apagar.")
            return
        }
        ultimaLista = ordenados(plan, apagar)
        inicioLimpieza = SystemClock.elapsedRealtime()
        var lineas = emptyList<Linea>()
        var hechos = 0
        estado = Estado.Limpiando(plan, 0f, 0, apagar.size, "Preparando…", emptyList())
        trabajo = alcance.launch {
            val r = proveedor.ejecutar(apagar, OpcionesUi(animacionesRapidas = animRapidas)) { h, t, n ->
                if (h > hechos) lineas = (lineas + Linea(h, n.removePrefix("Apagando ").substringAfter(": ").replaceFirstChar { it.uppercase() })).takeLast(5)
                hechos = h
                estado = Estado.Limpiando(plan, if (t == 0) 1f else h.toFloat() / t, h, t, n, lineas)
            }
            val segundos = ((SystemClock.elapsedRealtime() - inicioLimpieza) / 1000).toInt().coerceAtLeast(1)
            when (r) {
                is Resultado.Ok -> {
                    (estado as? Estado.Limpiando)?.let { estado = it.copy(progreso = 1f, narracion = "Listo.") }
                    delay(260)
                    estado = Estado.Listo(plan, r.valor, segundos, ultimaLista)
                }
                is Resultado.Error -> estado = Estado.Fallo(plan, r.mensaje)
            }
        }
    }

    fun parar() {
        val actual = estado as? Estado.Limpiando ?: return
        trabajo?.cancel()
        val segundos = ((SystemClock.elapsedRealtime() - inicioLimpieza) / 1000).toInt().coerceAtLeast(1)
        val hechos = ultimaLista.take(actual.hechos)
        estado = Estado.Listo(
            actual.plan,
            Resumen(apagadas = hechos.size, protegidas = 0, seQuedan = actual.plan.seQuedan.count { it.paquete !in hechos }),
            segundos,
            hechos,
        )
        avisar(true, "Paraste. Lo que se apagó se puede volver a prender.")
    }

    fun deshacer(plan: PlanUi?) {
        deshaciendo = true
        alcance.launch {
            val r = proveedor.deshacerTodo()
            deshaciendo = false
            when (r) {
                is Resultado.Ok -> {
                    val p = plan ?: ultimoPlan
                    seleccion = p?.let { recomendadas(it) }
                    apagarAlexa = false
                    animRapidas = false
                    if (p != null) estado = Estado.Mostrando(p) else analizar()
                    avisar(true, "Todo volvió a como estaba")
                }
                is Resultado.Error -> estado = Estado.Fallo(plan, r.mensaje)
            }
        }
    }

    /** Prende una sola de las ya apagadas y vuelve a leer la TV para mostrar cómo quedó. */
    fun prender(en: EntradaUi) {
        prendiendo = en.paquete
        alcance.launch {
            when (val r = proveedor.prender(en.paquete)) {
                is Resultado.Ok -> {
                    (proveedor.analizar() as? Resultado.Ok)?.let {
                        ultimoPlan = it.valor
                        estado = Estado.Mostrando(it.valor)
                    }
                    avisar(true, "${en.nombre} está prendida de nuevo")
                }
                is Resultado.Error -> avisar(false, r.mensaje)
            }
            prendiendo = null
        }
    }

    LaunchedEffect(Unit) { analizar() }
    val limpiando = estado is Estado.Limpiando
    BackHandler(enabled = limpiando) { avisar(false, "Para salir, primero tocá Parar.") }
    val salir = { if (limpiando) avisar(false, "Para salir, primero tocá Parar.") else alSalir() }

    AnimatedContent(
        estado, contentKey = { it::class },
        transitionSpec = { fadeIn(tween(if (reducido) 130 else 240, delayMillis = if (reducido) 0 else 80)) togetherWith fadeOut(tween(120)) },
        label = "etapa",
    ) { e ->
        when (e) {
            is Estado.Analizando -> VistaAnalizando(e, luz, salir)
            is Estado.Mostrando -> {
                val sel = seleccion ?: emptySet()
                VistaPlan(
                    plan = e.plan, seleccion = sel, todo = filtroTodo, alFiltrar = { filtroTodo = it },
                    alCambiar = { p -> seleccion = if (p in sel) sel - p else sel + p },
                    alexa = !apagarAlexa, alCambiarAlexa = { apagarAlexa = !it },
                    rapidas = animRapidas, alCambiarRapidas = { animRapidas = it },
                    prendiendo = prendiendo, alPrender = { prender(it) },
                    alApagar = { limpiar(e.plan) }, alSalir = salir,
                )
            }
            is Estado.Limpiando -> VistaLimpiando(e, luz) { parar() }
            is Estado.Listo -> VistaListo(e, luz, deshaciendo, salir, { deshacer(e.plan) }, { alGuardarLista(scriptDe(e.plan, e.ejecutados)) })
            is Estado.Fallo -> VistaFallo(e, deshaciendo, salir, { analizar() }, { deshacer(e.plan) })
        }
    }
}

// ---------- 1. Leyendo la tele ----------

@Composable
private fun VistaAnalizando(e: Estado.Analizando, luz: Color, salir: () -> Unit) {
    MarcoPagina("Qué apagar", false, salir) {
        Column(Modifier.fillMaxSize().padding(horizontal = Espacio.borde)) {
            TituloPagina("Qué apagar", e.perfil)
            Esperando("Mirando qué tiene prendido la tele", luz, Modifier.padding(top = 22.dp))
        }
    }
}

// ---------- 2. Elegir ----------

@Composable
private fun VistaPlan(
    plan: PlanUi, seleccion: Set<String>, todo: Boolean, alFiltrar: (Boolean) -> Unit, alCambiar: (String) -> Unit,
    alexa: Boolean, alCambiarAlexa: (Boolean) -> Unit, rapidas: Boolean, alCambiarRapidas: (Boolean) -> Unit,
    prendiendo: String?, alPrender: (EntradaUi) -> Unit, alApagar: () -> Unit, alSalir: () -> Unit,
) {
    val lista = rememberLazyListState()
    var verApagadas by rememberSaveable { mutableStateOf(false) }
    // Filtrar no cambia lo elegido: el número cuenta también lo que está oculto.
    val cuenta = seleccion.size + if (!alexa) 1 else 0
    val visibles = if (todo) plan.grupos else plan.grupos.filter { it.recomendado }
    MarcoPagina(
        "Qué apagar", lista.firstVisibleItemIndex > 0, alSalir,
        pie = {
            Boton(
                when {
                    cuenta == 1 -> "Apagar 1"
                    cuenta > 1 -> "Apagar $cuenta"
                    rapidas -> "Aplicar"
                    else -> "No elegiste nada"
                },
                alApagar, activo = cuenta > 0 || rapidas,
            )
        },
    ) {
        LazyColumn(
            Modifier.fillMaxSize().desvanecerArriba { if (lista.firstVisibleItemIndex > 0) 1f else (lista.firstVisibleItemScrollOffset / 60f).coerceIn(0f, 1f) },
            lista, PaddingValues(start = Espacio.borde, end = Espacio.borde, bottom = 24.dp),
        ) {
            item("cabeza") {
                Column {
                    TituloPagina("Qué apagar", plan.modelo)
                    Text(
                        if (plan.grupos.isEmpty()) "Tu tele ya está liviana: no queda nada de la lista para apagar."
                        else "Todo esto vino con la tele y gasta memoria. Lo que quede sin luz se apaga; nada se borra y se puede volver a prender.",
                        style = Letras.cuerpo, color = Colores.texto2, modifier = Modifier.padding(top = 14.dp),
                    )
                    if (plan.grupos.any { !it.recomendado }) Selector(listOf("Lo recomendado", "Todo"), if (todo) 1 else 0, Modifier.padding(top = 20.dp)) { alFiltrar(it == 1) }
                }
            }
            visibles.forEach { g ->
                item("g" + g.titulo) {
                    val apagan = g.entradas.count { it.paquete in seleccion }
                    Seccion(g.titulo, Modifier.animateItem(), when (apagan) { 0 -> "Se quedan"; g.entradas.size -> "Se apagan"; else -> "Se apagan $apagan de ${g.entradas.size}" })
                }
                items(g.entradas, key = { it.paquete }) { en ->
                    val queda = en.paquete !in seleccion
                    FilaLlave(en.nombre, null, queda, Modifier.animateItem()) { alCambiar(en.paquete) }
                }
            }
            if (plan.yaApagadas.isNotEmpty()) {
                item("ya") {
                    Column(Modifier.animateItem()) {
                        Seccion("Ya apagadas", extra = "${plan.yaApagadas.size}")
                        Fila(
                            if (verApagadas) "Esconder la lista" else "Ver cuáles son", detalle = "Tocá una para prenderla de nuevo",
                            icono = if (verApagadas) R.drawable.i_arriba else R.drawable.i_abajo,
                        ) { verApagadas = !verApagadas }
                    }
                }
                if (verApagadas) items(plan.yaApagadas, key = { "ya" + it.paquete }) { en ->
                    FilaLlave(en.nombre, if (prendiendo == en.paquete) "Prendiendo" else en.motivo, prendiendo == en.paquete, Modifier.animateItem()) { if (prendiendo == null) alPrender(en) }
                }
            }
            item("quedan") { Seccion("Se quedan prendidas", Modifier.animateItem()) }
            items(plan.seQuedan, key = { "q" + it.paquete }) { en ->
                if (en.paquete == PAQUETE_VOZ_ALEXA) FilaLlave(en.nombre, en.motivo, alexa, Modifier.animateItem()) { alCambiarAlexa(!alexa) }
                else Fila(en.nombre, Modifier.animateItem(), detalle = en.motivo, derecha = { Icono(R.drawable.i_candado, tamano = 20.dp, color = Colores.texto3) })
            }
            item("ademas") {
                Column(Modifier.animateItem()) {
                    Seccion("Además")
                    FilaLlave("Animaciones más rápidas", "Los menús de la tele abren en la mitad de tiempo", rapidas) { alCambiarRapidas(!rapidas) }
                }
            }
        }
    }
}

/** Una cosa de la tele con su llave de luz: prendida se queda, apagada se apaga. */
@Composable
private fun FilaLlave(nombre: String, detalle: String?, prendida: Boolean, modifier: Modifier = Modifier, alTocar: () -> Unit) {
    val a by animateFloatAsState(if (prendida) 1f else 0.62f, tween(200), label = "prendida")
    Fila(nombre, modifier.alpha(a), detalle = detalle, derecha = { Interruptor(prendida, null) }, alTocar = alTocar)
}

// ---------- 3. Apagando ----------

@Composable
private fun VistaLimpiando(e: Estado.Limpiando, luz: Color, parar: () -> Unit) {
    val reducido = LocalReducido.current
    val vista = LocalView.current
    DisposableEffect(Unit) {
        vista.keepScreenOn = true
        onDispose { vista.keepScreenOn = false }
    }
    // El avance es el logo dibujándose: cuando se cierra el trazo, terminó.
    val p by animateFloatAsState(e.progreso, if (reducido) snap() else tween(420, easing = LinearEasing), label = "avance")
    MarcoPagina("Apagando", false, parar, pie = { Boton("Parar", parar, peso = Peso.SUAVE) }) {
        Column(Modifier.fillMaxSize().padding(horizontal = Espacio.borde)) {
            Spacer(Modifier.weight(0.6f))
            LogoLinea({ p }, Modifier.size(196.dp, 171.dp), color = luz)
            Text(e.narracion.substringBefore(": "), style = Letras.titulo, modifier = Modifier.padding(top = 30.dp), maxLines = 2)
            Text("${e.hechos} de ${e.total}. Si algo no te convence, se puede deshacer entero.", style = Letras.detalle, modifier = Modifier.padding(top = 6.dp))
            Column(Modifier.padding(top = 20.dp).height(140.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                e.ultimas.reversed().forEachIndexed { i, l ->
                    key(l.id) { Text(l.texto, style = Letras.cuerpo, color = Colores.texto2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.alpha(1f - i * 0.2f)) }
                }
            }
            Spacer(Modifier.weight(1f))
        }
    }
}

// ---------- 4. Listo ----------

@Composable
private fun VistaListo(e: Estado.Listo, luz: Color, deshaciendo: Boolean, salir: () -> Unit, deshacer: () -> Unit, guardar: () -> Unit) {
    val brilla = remember { Animatable(0f) }
    LaunchedEffect(Unit) { brilla.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
    MarcoPagina(
        "Listo", false, salir,
        pie = {
            Boton("Listo", salir)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Boton("Deshacer", deshacer, Modifier.weight(1f), Peso.SUAVE, cargando = deshaciendo, activo = e.ejecutados.isNotEmpty())
                Boton("Guardar lista", guardar, Modifier.weight(1f), Peso.SUAVE, activo = e.ejecutados.isNotEmpty())
            }
        },
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = Espacio.borde)) {
            Spacer(Modifier.weight(0.6f))
            LogoLinea({ 1f }, Modifier.size(196.dp, 171.dp), color = luz.con(Color.White, 1f - brilla.value))
            val n = e.resumen.apagadas
            Text(if (n == 0) "La tele quedó al día" else if (n == 1) "Se apagó 1 cosa" else "Se apagaron $n cosas", style = Letras.titulo, modifier = Modifier.padding(top = 30.dp))
            Text("Tardó ${e.segundos} segundos. Reiniciá la tele una vez para que se note del todo.", style = Letras.detalle, modifier = Modifier.padding(top = 6.dp))
            Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                e.resumen.avisos.take(6).forEach { t ->
                    val mal = t.startsWith("No se pudo") || t.startsWith("Ojo")
                    Row {
                        Icono(if (mal) R.drawable.i_aviso else R.drawable.i_check, tamano = 18.dp, color = if (mal) Colores.error else Colores.texto2)
                        Spacer(Modifier.width(10.dp))
                        Text(t, style = Letras.detalle)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
        }
    }
}

// ---------- 5. Falló ----------

@Composable
private fun VistaFallo(e: Estado.Fallo, deshaciendo: Boolean, salir: () -> Unit, reintentar: () -> Unit, deshacer: () -> Unit) {
    Pagina(
        "Se cortó la conexión", salir,
        pie = {
            Boton("Probar de nuevo", reintentar)
            if (e.plan != null) Boton("Deshacer lo que se apagó", deshacer, peso = Peso.SUAVE, cargando = deshaciendo)
        },
    ) {
        Text(e.mensaje, style = Letras.cuerpo, color = Colores.texto2, modifier = Modifier.padding(top = 12.dp))
        if (e.plan != null) Nota("Lo que ya se apagó quedó anotado: lo podés deshacer cuando la tele vuelva a contestar.", Modifier.padding(top = 12.dp))
    }
}
