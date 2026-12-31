package com.shikitari.instalador.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shikitari.instalador.Bitacora
import com.shikitari.instalador.ConexionTv
import com.shikitari.instalador.R
import java.util.concurrent.Executors

/**
 * Los archivos de la tele (su almacenamiento interno, la carpeta /sdcard): entrar a las carpetas, borrar,
 * traer archivos al celular, pasar archivos del celular a la tele e instalar APKs.
 */
class EstadoArchivos(private val app: EstadoApp) {

    data class Archivo(val nombre: String, val carpeta: Boolean, val tamano: Long)

    private val contexto: Context get() = app.contexto
    private val hilo = Executors.newSingleThreadExecutor()

    var ruta by mutableStateOf(RAIZ)
        private set
    var cosas by mutableStateOf<List<Archivo>?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var espacio by mutableStateOf("")
        private set

    // Lo que se está pasando
    var ocupado by mutableStateOf(false)
        private set
    var textoProgreso by mutableStateOf("")
        private set
    var detalleProgreso by mutableStateOf("")
        private set
    var fraccion by mutableStateOf<Float?>(0f)
        private set
    var resultado by mutableStateOf<Boolean?>(null) // null = todavía pasando
        private set

    /** Para que la pantalla no se apague mientras pasa algo. */
    var alCambiarOcupado: (Boolean) -> Unit = {}

    fun cerrar() = hilo.shutdownNow()

    val enRaiz get() = ruta == RAIZ

    fun titulo(): String = nombreDe(ruta)

    /** Las carpetas de fábrica vienen en inglés: acá se llaman como las nombraría cualquiera. */
    fun nombreDe(r: String): String = if (r == RAIZ) "Archivos" else r.substringAfterLast('/').let { if (r.substringBeforeLast('/') == RAIZ) CARPETAS[it] ?: it else it }

    /** Aclaración del título: adentro de qué está, o cómo figura en la tele si acá tiene otro nombre. */
    fun aclaracion(r: String): String {
        val nombre = r.substringAfterLast('/')
        val madre = r.substringBeforeLast('/')
        return when {
            r == RAIZ -> espacio
            madre != RAIZ -> "Adentro de ${nombreDe(madre)}"
            nombreDe(r) != nombre -> "En la tele se llama $nombre"
            else -> espacio
        }
    }

    fun subir() {
        if (!enRaiz) abrir(ruta.substringBeforeLast('/'))
    }

    fun abrir(nueva: String) {
        // Al volver a leer la misma carpeta, la lista queda a la vista hasta que llega la nueva.
        if (nueva != ruta) cosas = null
        ruta = nueva
        error = null
        hilo.execute {
            try {
                // Una línea por cosa: "directory|4096|/sdcard/Movies"
                val salida = app.tv.ejecutar("stat -c '%F|%s|%n' ${ConexionTv.comillas(nueva)}/* 2>/dev/null", segundos = 30)
                val lista = salida.lines().mapNotNull { linea ->
                    val partes = linea.trim().split('|', limit = 3)
                    if (partes.size < 3) return@mapNotNull null
                    Archivo(partes[2].substringAfterLast('/'), partes[0] == "directory", partes[1].toLongOrNull() ?: 0)
                }.sortedWith(compareBy({ !it.carpeta }, { nombreDe("$nueva/${it.nombre}").lowercase() }))
                val libre = app.tv.ejecutar("df -h $RAIZ | tail -1", segundos = 10).trim().split(Regex("\\s+"))
                app.enUi {
                    if (libre.size >= 4) espacio = "${enCriollo(libre[3])} libres de ${enCriollo(libre[1])}"
                    if (ruta == nueva) cosas = lista
                }
            } catch (e: Exception) {
                app.enUi { if (ruta == nueva) error = "No se pudo leer la carpeta. ${e.message ?: "La tele no contesta."}" }
            }
        }
    }

    // ---------- Opciones de un archivo ----------

    fun opciones(a: Archivo, guardar: (Archivo) -> Unit) {
        if (ocupado) {
            app.cartel.avisar(false, "Esperá a que termine lo que se está pasando.")
            return
        }
        val esApk = a.nombre.endsWith(".apk", ignoreCase = true)
        val items = mutableListOf<Opcion>()
        if (a.carpeta) {
            items += Opcion("Abrir", R.drawable.i_carpeta) { abrir("$ruta/${a.nombre}") }
        } else {
            items += Opcion("Guardar en el celular", R.drawable.i_bajar) { guardar(a) }
            if (esApk) items += Opcion("Instalar en la tele", R.drawable.i_paquete) { instalarApk(a) }
        }
        val protegida = a.carpeta && enRaiz && a.nombre == "Android"
        if (!protegida) items += Opcion("Borrar", R.drawable.i_basura, peligro = true) { confirmarBorrar(a) }
        app.dialogos.hoja = HojaPedida(nombreDe("$ruta/${a.nombre}"), if (a.carpeta) "Carpeta" else tamano(a.tamano), items)
    }

    private fun confirmarBorrar(a: Archivo) {
        val mensaje = if (a.carpeta) "Se borra la carpeta con todo lo que tiene adentro. No se puede deshacer."
        else "Se borra de la tele (${tamano(a.tamano)}). No se puede deshacer."
        app.dialogos.confirmacion = ConfirmacionPedida("¿Borrar ${nombreDe("$ruta/${a.nombre}")}?", mensaje, "Borrar", peligro = true) { si -> if (si) borrar(a) }
    }

    private fun borrar(a: Archivo) {
        val completa = "$ruta/${a.nombre}"
        app.cartel.trabajando("Borrando ${a.nombre}")
        hilo.execute {
            val comando = "rm -rf ${ConexionTv.comillas(completa)}"
            val salida = try {
                app.tv.ejecutar("$comando 2>&1; echo FIN:\$?", segundos = 120)
            } catch (e: Exception) {
                "Error: ${e.message}"
            }
            val ok = salida.contains("FIN:0")
            Bitacora.anotar(contexto, "▸ Borrar un archivo de la tele\n$ $comando\n${salida.replace(Regex("FIN:\\d+"), "").trim().ifEmpty { "OK" }}")
            app.enUi {
                app.cartel.avisar(ok, if (ok) "Se borró ${a.nombre}" else "No se pudo borrar. $salida")
                abrir(ruta)
            }
        }
    }

    private fun instalarApk(a: Archivo) {
        app.cartel.trabajando("Instalando ${a.nombre}")
        hilo.execute {
            val comando = "pm install -r ${ConexionTv.comillas("$ruta/${a.nombre}")}"
            val salida = try {
                app.tv.ejecutar("$comando 2>&1", segundos = 180)
            } catch (e: Exception) {
                "Error: ${e.message}"
            }
            Bitacora.anotar(contexto, "▸ Instalar una app desde los archivos\n$ $comando\n$salida")
            val ok = salida.contains("Success")
            app.enUi { app.cartel.avisar(ok, if (ok) "Quedó instalada en la tele" else "No se pudo instalar: ${motivoError(salida)}") }
        }
    }

    // ---------- Traer de la tele al celular ----------

    fun traer(a: Archivo, destino: Uri) {
        val origen = "$ruta/${a.nombre}"
        empezar("Trayendo ${a.nombre}")
        hilo.execute {
            try {
                val salida = contexto.contentResolver.openOutputStream(destino) ?: throw Exception("no se pudo crear el archivo en el celular")
                salida.use { s -> app.tv.recibirArchivo(origen, s) { hecho -> progreso(hecho, a.tamano) } }
                terminar(true, "${a.nombre} quedó guardado en el celular")
            } catch (e: Exception) {
                terminar(false, "No se pudo traer ${a.nombre}: ${e.message}")
            }
        }
    }

    // ---------- Pasar del celular a la tele ----------

    fun subirArchivos(elegidos: List<Uri>) {
        if (elegidos.isEmpty()) return
        val destino = ruta
        empezar("Preparando")
        hilo.execute {
            var bien = 0
            val errores = mutableListOf<String>()
            elegidos.forEachIndexed { i, uri ->
                val (nombre, tam) = datosDe(uri)
                val donde = "$destino/$nombre"
                val cual = if (elegidos.size > 1) " (${i + 1} de ${elegidos.size})" else ""
                app.enUi { textoProgreso = "Pasando $nombre$cual" }
                try {
                    val entrada = contexto.contentResolver.openInputStream(uri) ?: throw Exception("no se pudo abrir")
                    entrada.use { e -> app.tv.enviarArchivo(donde, e) { hecho -> progreso(hecho, tam) } }
                    // Se confirma que llegó entero. La tele termina de escribir unos segundos después de recibir,
                    // así que se espera mientras el archivo siga creciendo.
                    if (tam > 0) {
                        app.enUi { textoProgreso = "La tele está terminando de guardar $nombre" }
                        var enTv = -1L
                        var anterior = -2L
                        var quietos = 0
                        while (enTv != tam && quietos < 6) {
                            Thread.sleep(500)
                            enTv = app.tv.ejecutar("stat -c %s ${ConexionTv.comillas(donde)}", segundos = 15).trim().toLongOrNull() ?: -1
                            if (enTv == anterior) quietos++ else quietos = 0
                            anterior = enTv
                        }
                        if (enTv != tam) throw Exception("llegó incompleto (${tamano(enTv)} de ${tamano(tam)})")
                    }
                    bien++
                    Bitacora.anotar(contexto, "▸ Pasar un archivo a la tele\n$donde (${tamano(tam)})")
                } catch (ex: Exception) {
                    errores += "$nombre: ${ex.message}"
                    Bitacora.anotar(contexto, "▸ Pasar un archivo a la tele\nNo se pudo pasar $nombre: ${ex.message}")
                }
            }
            val ok = errores.isEmpty()
            terminar(
                ok,
                if (ok) (if (bien == 1) "El archivo ya está en la tele" else "Los $bien archivos ya están en la tele")
                else "Pasaron $bien de ${elegidos.size}.\n" + errores.joinToString("\n"),
            )
            app.enUi { if (ruta == destino) abrir(destino) }
        }
    }

    // ---------- Instalar un APK que está en el celular ----------

    fun instalarDelCelular(elegidos: List<Uri>) {
        if (elegidos.isEmpty()) return
        empezar("Preparando")
        hilo.execute {
            var bien = 0
            val errores = mutableListOf<String>()
            elegidos.forEachIndexed { i, uri ->
                val (nombre, tam) = datosDe(uri)
                val cual = if (elegidos.size > 1) " (${i + 1} de ${elegidos.size})" else ""
                try {
                    val partida = nombre.endsWith(".apks", ignoreCase = true) // copia de una app que viene en pedazos
                    if (!partida && !nombre.endsWith(".apk", ignoreCase = true)) {
                        throw Exception(
                            if (nombre.endsWith(".xapk", true) || nombre.endsWith(".apkm", true))
                                "es un paquete dividido (.xapk/.apkm); hace falta el .apk común"
                            else "no es un APK",
                        )
                    }
                    if (tam <= 0) throw Exception("no se pudo saber cuánto pesa")
                    app.enUi { textoProgreso = "Instalando $nombre$cual" }
                    val salida = contexto.contentResolver.openInputStream(uri)?.use { e ->
                        val avance = { hecho: Long, total: Long ->
                            progreso(hecho, total)
                            if (hecho >= total) app.enUi { textoProgreso = "La tele está instalando $nombre" }
                        }
                        if (partida) Respaldo.instalarPartida(contexto, app.tv, e, avance)
                        else app.tv.instalarApk(e, tam) { hecho -> avance(hecho, tam) }
                    } ?: throw Exception("no se pudo abrir")
                    Bitacora.anotar(contexto, "▸ Instalar una app del celular en la tele\n$nombre (${tamano(tam)})\n$salida")
                    if (!salida.contains("Success")) throw Exception(motivoError(salida))
                    bien++
                } catch (ex: Exception) {
                    errores += "$nombre: ${ex.message}"
                }
            }
            val ok = errores.isEmpty()
            terminar(
                ok,
                if (ok) (if (bien == 1) "La app quedó instalada en la tele" else "Las $bien apps quedaron instaladas en la tele")
                else "Se instalaron $bien de ${elegidos.size}.\n" + errores.joinToString("\n"),
            )
        }
    }

    /** Traduce los errores más comunes de Android a algo entendible. */
    private fun motivoError(salida: String): String = when {
        "INSTALL_FAILED_NO_MATCHING_ABIS" in salida -> "esa versión no es para el procesador de esta tele (buscá la de 32 bits, armeabi-v7a)"
        "INSTALL_FAILED_UPDATE_INCOMPATIBLE" in salida -> "ya hay otra versión instalada con distinta firma: desinstalala primero"
        "INSTALL_FAILED_VERSION_DOWNGRADE" in salida -> "la tele ya tiene una versión más nueva"
        "INSTALL_FAILED_OLDER_SDK" in salida -> "la app pide un Android más nuevo que el de la tele"
        "INSTALL_FAILED_INSUFFICIENT_STORAGE" in salida -> "no hay espacio en la tele"
        "INSTALL_PARSE_FAILED" in salida -> "el archivo está dañado o incompleto"
        else -> salida.lines().lastOrNull { it.isNotBlank() } ?: "error desconocido"
    }

    private fun datosDe(uri: Uri): Pair<String, Long> {
        var nombre = "archivo"
        var tam = -1L
        contexto.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { nombre = it }
                if (!c.isNull(1)) tam = c.getLong(1)
            }
        }
        return nombre.replace('/', '_') to tam
    }

    // ---------- Progreso ----------

    private fun empezar(texto: String) {
        ocupado = true
        resultado = null
        textoProgreso = texto
        detalleProgreso = ""
        fraccion = 0f
        alCambiarOcupado(true)
    }

    private var ultimoAviso = 0L

    private fun progreso(hecho: Long, total: Long) {
        val ahora = System.currentTimeMillis()
        if (ahora - ultimoAviso < 150) return // no hace falta redibujar en cada pedacito
        ultimoAviso = ahora
        app.enUi {
            fraccion = if (total > 0) (hecho.toFloat() / total).coerceIn(0f, 1f) else null
            detalleProgreso = tamano(hecho) + (if (total > 0) " de " + tamano(total) else "")
        }
    }

    private fun terminar(ok: Boolean, texto: String) = app.enUi {
        ocupado = false
        resultado = ok
        if (ok) fraccion = 1f
        textoProgreso = texto
        detalleProgreso = ""
        alCambiarOcupado(false)
    }

    fun olvidarResultado() {
        if (!ocupado) resultado = null
    }

    companion object {
        const val RAIZ = "/sdcard"

        private val AR = java.util.Locale("es", "AR")

        private val CARPETAS = mapOf(
            "Download" to "Descargas", "Movies" to "Videos", "Pictures" to "Imágenes", "Music" to "Música", "DCIM" to "Cámara",
            "Documents" to "Documentos", "Recordings" to "Grabaciones", "Audiobooks" to "Audiolibros", "Alarms" to "Alarmas",
            "Ringtones" to "Tonos", "Notifications" to "Sonidos de avisos", "Android" to "Datos de las apps",
        )

        fun tamano(bytes: Long): String = when {
            bytes < 0 -> ""
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> String.format(AR, "%.0f KB", bytes / 1024.0)
            bytes < 1024L * 1024 * 1024 -> String.format(AR, "%.1f MB", bytes / 1048576.0)
            else -> String.format(AR, "%.1f GB", bytes / 1073741824.0)
        }

        /** «3.9G», como lo dice la tele, queda «3,9 GB». */
        fun enCriollo(t: String): String = Regex("([\\d.]+)([KMGT])i?B?").matchEntire(t)?.let { "${it.groupValues[1].replace('.', ',')} ${it.groupValues[2]}B" } ?: t
    }
}
