package com.shikitari.instalador.ui

import com.shikitari.instalador.ConexionTv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Memoria de la tele, en MB. «Libre» es lo que Android puede darle a una app sin trabarse (MemAvailable). */
data class Memoria(val total: Int, val libre: Int) {
    val usada: Int get() = (total - libre).coerceAtLeast(0)
}

/** Una app que está abierta en la tele (aunque no se vea) y cuánta memoria ocupa. */
data class Abierta(val app: AppTele, val mb: Int)

/** Lee la memoria de la tele: no cambia nada. Devuelve null si no se pudo. */
suspend fun leerMemoria(tv: ConexionTv): Memoria? = withContext(Dispatchers.IO) {
    runCatching {
        val texto = tv.leerSuave("cat /proc/meminfo") ?: return@runCatching null
        fun mb(clave: String) = Regex("$clave:\\s+(\\d+)").find(texto)!!.groupValues[1].toLong().div(1024).toInt()
        Memoria(mb("MemTotal"), mb("MemAvailable"))
    }.getOrNull()
}

/** Cuáles de [apps] están abiertas, de la que más ocupa a la que menos. No incluye los inicios (Ziota y compañía). */
suspend fun leerAbiertas(tv: ConexionTv, apps: List<AppTele>): List<Abierta>? = withContext(Dispatchers.IO) {
    runCatching {
        val texto = tv.leerSuave("ps -A -o RSS,NAME", 8) ?: return@runCatching null
        val kb = HashMap<String, Long>()
        texto.lines().forEach { l ->
            val p = l.trim().split(Regex("\\s+"), limit = 2)
            val n = p.getOrNull(0)?.toLongOrNull() ?: return@forEach
            val pkg = p.getOrNull(1)?.substringBefore(':') ?: return@forEach
            kb[pkg] = (kb[pkg] ?: 0) + n
        }
        apps.filter { it.pkg !in EstadoControl.LAUNCHERS }
            .mapNotNull { a -> kb[a.pkg]?.let { Abierta(a, (it / 1024).toInt()) } }
            .filter { it.mb > 0 }.sortedByDescending { it.mb }
    }.getOrNull()
}

/** El número y su unidad por separado: «405» «MB» o «1,2» «GB». */
fun partes(mb: Int): Pair<String, String> =
    if (mb < 1000) "$mb" to "MB" else String.format(java.util.Locale("es", "AR"), "%.1f", mb / 1024f) to "GB"

/** «405 MB» o «1,2 GB». */
fun enTexto(mb: Int): String = partes(mb).let { "${it.first} ${it.second}" }
