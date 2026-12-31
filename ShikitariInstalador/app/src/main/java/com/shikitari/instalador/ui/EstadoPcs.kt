package com.shikitari.instalador.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shikitari.instalador.AccionesTv
import com.shikitari.instalador.ConexionTv
import com.shikitari.instalador.MisPcs
import com.shikitari.instalador.Pc
import java.util.concurrent.Executors

/** Las computadoras: la lista del celular, si están prendidas, y pasarlas a la tele o traerlas de ahí. */
class EstadoPcs(private val app: EstadoApp) {

    enum class Como { MIRANDO, PRENDIDA, APAGADA, PRENDIENDO }

    var lista by mutableStateOf(MisPcs.cargar(app.contexto))
        private set
    /** La clave y el secreto de Sinric Pro. */
    var claves by mutableStateOf(MisPcs.claves(app.contexto))
        private set
    /** Cómo está cada una, por su dirección de placa. */
    val como = mutableStateMapOf<String, Como>()
    var buscando by mutableStateOf(false)
        private set
    /** Lo que apareció en la última búsqueda y todavía no está en la lista. null si no se buscó. */
    var halladas by mutableStateOf<List<MisPcs.Hallada>?>(null)
        private set

    private val hilos = Executors.newCachedThreadPool()
    @Volatile private var cerrado = false

    fun cerrar() {
        cerrado = true
        hilos.shutdownNow()
    }

    private fun atras(f: () -> Unit) {
        if (!cerrado) hilos.execute { try { f() } catch (e: InterruptedException) { /* se cerró la pantalla */ } }
    }

    private fun poner(nueva: List<Pc>) {
        lista = nueva
        MisPcs.guardar(app.contexto, nueva)
        halladas = halladas?.filter { h -> nueva.none { it.mac == h.mac } }
    }

    /** Guarda una computadora; [antes] es la que se está cambiando. Si la placa ya estaba, la reemplaza. */
    fun guardar(pc: Pc, antes: Pc? = null) {
        val sin = lista.filter { it.mac != pc.mac || it.mac == antes?.mac }
        poner(if (antes != null && antes in sin) sin.map { if (it == antes) pc else it } else sin + pc)
        mirar(pc)
    }

    fun guardarClaves(clave: String, secreto: String) {
        MisPcs.guardarClaves(app.contexto, clave, secreto)
        claves = clave to secreto
    }

    fun borrar(pc: Pc) = poner(lista - pc)

    fun mirarTodas() = lista.forEach { mirar(it) }

    private fun mirar(pc: Pc) {
        if (pc.ip.isBlank()) { como.remove(pc.mac); return }
        if (como[pc.mac] == Como.PRENDIENDO) return
        if (como[pc.mac] == null) como[pc.mac] = Como.MIRANDO
        atras {
            val si = MisPcs.prendida(pc.ip)
            app.enUi { if (como[pc.mac] != Como.PRENDIENDO) como[pc.mac] = if (si) Como.PRENDIDA else Como.APAGADA }
        }
    }

    /** La señal se manda siempre: si ya estaba prendida no le hace nada. */
    fun prender(pc: Pc) {
        val estaba = como[pc.mac] == Como.PRENDIDA
        if (!estaba && pc.ip.isNotBlank()) como[pc.mac] = Como.PRENDIENDO
        app.cartel.avisar(true, if (estaba) "${pc.nombre} parece prendida. Igual le mando la señal." else "Le mando la señal a ${pc.nombre}.")
        atras {
            val salio = try { MisPcs.prender(pc) } catch (e: java.io.IOException) { false }
            if (!salio) {
                app.enUi { como.remove(pc.mac); app.cartel.avisar(false, "No se pudo mandar la señal a ${pc.nombre}. Fijate que el celular esté en el Wi-Fi de casa."); mirar(pc) }
                return@atras
            }
            if (estaba || pc.ip.isBlank()) return@atras
            // Hasta un minuto y medio, para avisar que ya arrancó.
            repeat(18) {
                Thread.sleep(5000)
                if (MisPcs.prendida(pc.ip)) {
                    app.enUi { como[pc.mac] = Como.PRENDIDA; app.cartel.avisar(true, "${pc.nombre} ya está prendida.") }
                    return@atras
                }
            }
            app.enUi { como[pc.mac] = Como.APAGADA; app.cartel.avisar(false, "${pc.nombre} todavía no contesta.") }
        }
    }

    fun buscar() {
        if (buscando) return
        buscando = true
        atras {
            val todas = try { MisPcs.buscar() } catch (e: java.io.IOException) { emptyList() }
            val mudas = todas.filter { it.mac == null }.map { it.ip }
            // A las que no dijeron su placa se la preguntamos a la tele, si hay una conectada.
            val placas = if (mudas.isEmpty() || app.conectada == null) emptyMap() else
                MisPcs.vecinos(app.tv.leerSuave(mudas.joinToString(" & ") { "ping -c 1 -W 1 $it >/dev/null 2>&1" } + " & wait; ip neigh", 8).orEmpty())
            val completas = todas.map { if (it.mac == null) it.copy(mac = placas[it.ip]) else it }
            app.enUi {
                buscando = false
                halladas = completas.filter { h -> lista.none { it.mac == h.mac || (h.mac == null && it.ip == h.ip) } }
            }
        }
    }

    // ---------- Con la tele ----------

    /** La lista que tiene la tele, o null si no se puede saber (Ziota no está, o es anterior a la 2.0.10). */
    private fun enLaTele(): List<Pc>? = app.tv.leerSuave("content read --uri content://com.pachi.tv.puente/pcs 2>/dev/null", 8)?.let { MisPcs.leer(it.trim()) }

    /** Suma a la lista del celular las que tiene la tele. */
    fun traer() = app.ejecutar("Trayendo las computadoras de la tele") {
        val suyas = enLaTele() ?: return@ejecutar "No se pudo leer la lista de la tele. Hace falta Ziota 2.0.10 o más nueva."
        val faltan = suyas.filter { s -> lista.none { it.mac == s.mac } }
        app.enUi { poner(lista + faltan.filter { s -> lista.none { it.mac == s.mac } }); mirarTodas() }
        when {
            suyas.isEmpty() -> "La tele no tiene computadoras cargadas."
            faltan.isEmpty() -> "Ya tenías todas las de la tele."
            else -> "Traje ${faltan.joinToString(" y ") { it.nombre }}."
        }
    }

    /** Deja en la tele la misma lista que en el celular. Pregunta antes: la de la tele se reemplaza. */
    fun pasar() {
        val tele = app.conectada
        if (tele == null) { app.hayTv(); return }
        val mias = lista
        atras {
            val suyas = enLaTele()
            val sePierden = suyas?.filter { s -> mias.none { it.mac == s.mac } }.orEmpty()
            app.enUi {
                app.dialogos.confirmacion = ConfirmacionPedida(
                    "Pasar a ${tele.nombre}",
                    when {
                        suyas == null -> "La lista de la tele se reemplaza por esta. Si allá tenés alguna que acá no está, se borra."
                        sePierden.isEmpty() -> "En «Prender PC» de la tele van a quedar estas mismas computadoras."
                        else -> "La tele tiene ${sePierden.joinToString(" y ") { it.nombre }}, que acá no está. Se va a borrar de la tele."
                    } + if (suyas == null) " Se abre la pantalla de inicio de la tele, así que corta lo que estén viendo." else "",
                    "Pasar", peligro = sePierden.isNotEmpty(),
                ) { si -> if (si) mandar(mias, tele.ip) }
            }
        }
    }

    private fun mandar(cuales: List<Pc>, ip: String) = app.ejecutar("Pasando las computadoras a la tele") {
        if (app.conectada?.ip != ip) return@ejecutar "Se perdió la conexión con esa tele. Probá de nuevo."
        val pedido = org.json.JSONObject().put("pcs", org.json.JSONArray(MisPcs.escribir(cuales))).put("clave", claves.first).put("secreto", claves.second)
        if ("respuesta=ok" in puente("pcs", pedido.toString())) return@ejecutar listo(cuales) + comoQuedoLaVoz(cuales)
        // Una Ziota anterior a la 2.0.10, o Solari: solo saben recibir la lista, y abriéndose.
        val instalados = app.tv.ejecutar("pm list packages com.pachi.tv").lines().map { it.trim().removePrefix("package:") }
        val conInicio = app.conInicio()
        val puestas = listOf(Launcher.ZIOTA to AccionesTv.PACHI, Launcher.SOLARI to AccionesTv.SOLARI).filter { it.second.paquete in instalados }
        val (_, modelo) = puestas.firstOrNull { it.first in conInicio } ?: puestas.firstOrNull()
            ?: return@ejecutar "Primero instalá Ziota o Solari en esta tele."
        val r = app.tv.ejecutar("am start -n ${modelo.paquete}/com.pachi.tv.MainActivity --es pcs ${ConexionTv.comillas(MisPcs.escribir(cuales))} 2>&1")
        if ("Error" in r || "Exception" in r) "No se pudo pasar la lista a ${modelo.nombre}: $r"
        else listo(cuales) + if (usaVoz(cuales)) "\nPrimero actualizá Ziota en la tele: esta todavía no sabe escuchar a Google Home." else ""
    }

    private fun listo(cuales: List<Pc>) =
        if (cuales.size == 1) "Listo: ${cuales[0].nombre} ya está en la tele ✓" else "Listo: las ${cuales.size} computadoras ya están en la tele ✓"

    private fun usaVoz(cuales: List<Pc>) = claves.first.isNotBlank() && cuales.any { it.voz.isNotBlank() }

    /** Le habla a Ziota sin abrirla. Vacío si no contesta (no está, o es una versión vieja). */
    private fun puente(que: String, dato: String? = null): String =
        app.tv.leerSuave("content call --uri content://com.pachi.tv.puente --method $que" + (dato?.let { " --arg " + ConexionTv.comillas(it) } ?: "") + " 2>&1", 10).orEmpty()

    /** Espera a que la tele se conecte con Sinric Pro, y dice cómo le fue. */
    private fun comoQuedoLaVoz(cuales: List<Pc>): String {
        if (!usaVoz(cuales)) return ""
        var r = ""
        repeat(8) {
            r = puente("voz")
            if ("conectada" in r) return "\nYa escucha a Google Home ✓"
            if ("rechazada" in r) return "\nError: Sinric Pro no aceptó las claves. Revisá que estén bien copiadas."
            if ("sin servicio" in r) return "\nPrimero activá el botón Inicio de Ziota en esta tele: es lo que la mantiene escuchando."
            Thread.sleep(1500)
        }
        return "\nNo se pudo conectar todavía con Sinric Pro. La tele sigue intentando sola."
    }
}
