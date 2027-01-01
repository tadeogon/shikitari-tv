package com.shikitari.instalador.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.shikitari.instalador.Apagar
import com.shikitari.instalador.MisPcs
import com.shikitari.instalador.Pc
import com.shikitari.instalador.R

/** Las computadoras de la casa: prenderlas desde el celular, cargarlas y pasarlas a la tele. */
@Composable
fun PantallaPcs(app: EstadoApp, volver: () -> Unit) {
    val pcs = remember { EstadoPcs(app) }
    DisposableEffect(Unit) { onDispose { pcs.cerrar() } }
    LaunchedEffect(Unit) { pcs.mirarTodas() }
    val hojas = LocalHojas.current
    val editar = { pc: Pc?, propuesta: Pc -> hojas.abrir { cerrar -> HojaPc(pc, propuesta, { pcs.guardar(it, pc) }, cerrar) } }
    Pagina(
        "Computadoras", volver, detalle = "Manejalas desde el celular, la tele o con la voz",
        pie = if (pcs.lista.isEmpty()) null else ({ Boton("Pasar a la tele", { pcs.pasar() }) }),
    ) {
        Hueco(14)
        if (pcs.lista.isEmpty()) Nota("Todavía no cargaste ninguna. Prendé la computadora y buscala acá abajo.", Modifier.padding(vertical = 10.dp))
        pcs.lista.forEach { pc ->
            Fila(
                pc.nombre, icono = R.drawable.i_pc,
                detalle = when (pcs.como[pc.mac]) {
                    EstadoPcs.Como.MIRANDO -> "Mirando si está prendida"
                    EstadoPcs.Como.PRENDIDA -> "Prendida"
                    EstadoPcs.Como.APAGADA -> "Apagada"
                    EstadoPcs.Como.PRENDIENDO -> "Prendiendo"
                    EstadoPcs.Como.APAGANDO -> "Se está por apagar"
                    null -> "Tocá el botón para prenderla"
                },
                derecha = {
                    when {
                        pcs.como[pc.mac] == EstadoPcs.Como.APAGANDO -> BotonRedondo(R.drawable.i_cerrar, "No apagar ${pc.nombre}", { pcs.cancelarApagado(pc) })
                        pcs.como[pc.mac] == EstadoPcs.Como.PRENDIDA && pc.codigo.isNotBlank() -> BotonRedondo(R.drawable.i_encendido, "Apagar ${pc.nombre}", { pcs.apagar(pc) })
                        else -> BotonRedondo(R.drawable.i_encendido, "Prender ${pc.nombre}", { pcs.prender(pc) })
                    }
                },
            ) {
                app.dialogos.hoja = HojaPedida(pc.nombre, opciones = listOfNotNull(
                    Opcion("Prender", R.drawable.i_encendido) { pcs.prender(pc) },
                    if (pc.codigo.isBlank()) null else Opcion("Apagar", R.drawable.i_encendido) { pcs.apagar(pc) },
                    Opcion("Cambiar los datos", R.drawable.i_lapiz) { editar(pc, pc) },
                    Opcion("Sacarla de la lista", R.drawable.i_basura, peligro = true) { pcs.borrar(pc) },
                ))
            }
        }

        Seccion("Agregar")
        Boton(if (pcs.buscando) "Buscando en el Wi-Fi" else "Buscar computadoras", { pcs.buscar() }, Modifier.padding(top = 8.dp, bottom = 8.dp), Peso.SUAVE, cargando = pcs.buscando)
        pcs.halladas?.let { h ->
            if (h.isEmpty()) Nota("No apareció ninguna nueva. Fijate que esté prendida y en la misma red, o cargala a mano.", Modifier.padding(vertical = 10.dp))
            h.forEach { x ->
                Fila(
                    x.nombre ?: "Computadora", icono = R.drawable.i_pc,
                    detalle = if (x.mac != null) x.ip else "${x.ip}. Falta la dirección de su placa de red",
                    derecha = { Text("Agregar", style = Letras.fuerte) },
                ) { editar(null, Pc(x.nombre.orEmpty(), x.mac.orEmpty(), x.ip)) }
            }
        }
        Fila("Cargarla a mano", detalle = "Con los datos de su placa de red", icono = R.drawable.i_teclado) { editar(null, Pc("", "", "")) }
        Fila("Traer las de la tele", detalle = "Las que ya cargaste en Ziota", icono = R.drawable.i_bajar) { pcs.traer() }

        Seccion("Con la voz")
        val conVoz = pcs.lista.filter { it.voz.isNotBlank() }
        val hayClaves = pcs.claves.first.isNotBlank()
        Fila(
            "Google Home y Alexa", icono = R.drawable.i_chat,
            detalle = when {
                !hayClaves -> "Para prenderla y apagarla hablando"
                conVoz.isEmpty() -> "Falta elegir qué computadora maneja"
                else -> "Maneja ${conVoz.joinToString(" y ") { it.nombre }}"
            },
        ) { hojas.abrir { cerrar -> HojaVoz(pcs, cerrar) } }
        Nota("Para que se prenda sola, la computadora tiene que estar enchufada, conectada por cable y con «Wake on LAN» activado.", Modifier.padding(top = 20.dp))
    }
}

@Composable
private fun HojaPc(antes: Pc?, propuesta: Pc, guardar: (Pc) -> Unit, cerrar: () -> Unit) {
    var nombre by rememberSaveable { mutableStateOf(propuesta.nombre) }
    var placa by rememberSaveable { mutableStateOf(propuesta.mac) }
    var ip by rememberSaveable { mutableStateOf(propuesta.ip) }
    var codigo by rememberSaveable { mutableStateOf(propuesta.codigo) }
    val mac = MisPcs.mac(placa)
    val codigoBien = codigo.isBlank() || Apagar.codigo(codigo) != null
    val ipBien = ip.isBlank() || MisPcs.ipValida(ip.trim())
    TituloHoja(if (antes == null) "Agregar computadora" else "Cambiar los datos")
    Hueco(16)
    Campo(nombre, { nombre = it }, "Nombre, por ejemplo Mi PC", accion = ImeAction.Next)
    Hueco(10)
    Campo(placa, { placa = it }, "Dirección física (AA-BB-CC-DD-EE-FF)", accion = ImeAction.Next)
    Hueco(10)
    Campo(ip, { ip = it }, "Dirección IP (192.168.100.50)", teclado = KeyboardType.Phone, accion = ImeAction.Next)
    Hueco(10)
    Campo(codigo, { codigo = it }, "Código de apagado (opcional)", accion = ImeAction.Done)
    Nota(
        when {
            placa.isNotBlank() && mac == null -> "A la dirección física le falta o le sobra algo: son 12 letras y números."
            !ipBien -> "La dirección IP son cuatro números separados por puntos."
            !codigoBien -> "El código de apagado son 16 letras y números. Está en WoL Puente, en Editar."
            else -> "Están en la computadora: abrí el símbolo del sistema y escribí ipconfig /all. La IP es opcional: sirve para saber si está prendida."
        },
        Modifier.padding(top = 12.dp, bottom = 16.dp),
    )
    Boton("Guardar", {
        cerrar()
        guardar(Pc(nombre.trim().ifBlank { "Mi PC" }, mac!!, ip.trim(), propuesta.voz, Apagar.codigo(codigo).orEmpty()))
    }, activo = mac != null && ipBien && codigoBien)
}

/** Las dos claves de la cuenta de Sinric Pro y el número de cada computadora. Se copian de sinric.pro. */
@Composable
private fun HojaVoz(pcs: EstadoPcs, cerrar: () -> Unit) {
    var clave by rememberSaveable { mutableStateOf(pcs.claves.first) }
    var secreto by rememberSaveable { mutableStateOf(pcs.claves.second) }
    val numeros = remember { mutableStateMapOf<String, String>().apply { pcs.lista.forEach { put(it.mac, it.voz) } } }
    val vacio = clave.isBlank() && secreto.isBlank()
    val clavesBien = vacio || (MisPcs.claveBien(clave.trim()) && MisPcs.secretoBien(secreto.trim()))
    val numerosBien = numeros.values.all { it.isBlank() || MisPcs.numeroBien(it.trim()) }
    TituloHoja("Google Home y Alexa", "Los datos se copian de sinric.pro, donde creaste la cuenta")
    Hueco(16)
    Campo(clave, { clave = it }, "App Key", accion = ImeAction.Next)
    Hueco(10)
    Campo(secreto, { secreto = it }, "App Secret", accion = ImeAction.Next, oculto = true)
    pcs.lista.forEach { pc ->
        Nota("Número de ${pc.nombre} en Sinric Pro", Modifier.padding(top = 14.dp, bottom = 6.dp))
        Campo(numeros[pc.mac].orEmpty(), { numeros[pc.mac] = it }, "Device ID", accion = ImeAction.Done)
    }
    Nota(
        when {
            pcs.lista.isEmpty() -> "Primero agregá la computadora."
            !clavesBien -> "Las claves no están completas. Copialas enteras."
            !numerosBien -> "El Device ID son 24 letras y números."
            else -> "Después de guardar, tocá «Pasar a la tele»."
        },
        Modifier.padding(top = 12.dp, bottom = 16.dp),
    )
    Boton("Guardar", {
        cerrar()
        pcs.guardarClaves(clave.trim(), secreto.trim())
        pcs.lista.forEach { pc -> numeros[pc.mac]?.trim()?.let { if (it != pc.voz) pcs.guardar(pc.copy(voz = it), pc) } }
    }, activo = clavesBien && numerosBien && pcs.lista.isNotEmpty())
}
