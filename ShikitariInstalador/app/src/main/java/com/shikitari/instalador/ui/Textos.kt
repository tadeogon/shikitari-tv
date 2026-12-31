package com.shikitari.instalador.ui

/** El nombre de la caja para los modelos que solo dicen un código («AFTKRT»). */
private val MODELOS = mapOf(
    "AFTKRT" to "Fire TV Stick 4K Max",
    "AFTKM" to "Fire TV Stick 4K",
    "AFTKA" to "Fire TV Stick 4K Max (2021)",
    "AFTMM" to "Fire TV Stick 4K (2018)",
    "AFTSSS" to "Fire TV Stick",
    "AFTSS" to "Fire TV Stick Lite",
    "AFTT" to "Fire TV Stick (2016)",
    "AFTGAZL" to "Fire TV Cube",
    "AFTR" to "Fire TV Cube (2019)",
)

fun modeloDeTele(codigo: String): String = MODELOS[codigo] ?: if (codigo.startsWith("AFT")) "Fire TV ($codigo)" else codigo

private val SIN_VUELTAS = listOf(
    Regex("\\s*✓") to "",
    Regex("Memoria libre: (\\d+) MB → (\\d+) MB") to "Había $1 MB libres y ahora hay $2 MB",
    Regex(" → ") to ": ",
    Regex("(?m)^Success$") to "Listo",
    Regex("\\s*\\([a-z]\\w*(\\.\\w+){2,}\\)") to "",
    Regex("\\b([Ll]a|[Uu]na|[Ee]sta|[Tt]u) TV\\b") to "$1 tele",
    Regex("\\b([Ll]as|[Mm]is|[Tt]us) TVs\\b") to "$1 teles",
)

/** Los comandos y los nombres internos de las apps («com.spotify.tv.android»), solos en su renglón. */
private val PARA_REVISAR = Regex("\\s*(\\$ .*|[a-z]\\w*(\\.\\w+){2,})\\s*")

/** Un resultado listo para leer: sin lo que se guarda solo para revisar si algo falla. */
fun paraLeer(resultado: String): String =
    SIN_VUELTAS.fold(resultado.lineSequence().filterNot { PARA_REVISAR.matches(it) }.joinToString("\n")) { t, (que, por) -> que.replace(t, por) }.trim()
