package com.pachi.tv

import android.content.Context

/**
 * Los tres fondos de Ziota. Cada uno trae su propia luz: los colores con los que se dibuja la línea que marca
 * lo elegido (y su resplandor), sacados de la imagen. Los grises de las fichas también se tiñen apenas,
 * para que nada parezca pegado encima.
 */
enum class Fondo(
    val titulo: String,
    val detalle: String,
    val imagen: Int,
    /** Colores de la línea, dando la vuelta completa (el primero y el último son iguales). */
    val luz: IntArray,
    /** Ficha en reposo, sobre el fondo. */
    val ficha: Int,
    /** Superficie de los paneles y menús. */
    val panel: Int,
    /** Un solo color de esa luz, para cosas chicas (barra de avance, interruptor prendido). */
    val acento: Int,
) {
    PRISMA(
        "Prisma", "Luz que se abre en colores sobre negro", R.drawable.fondo_prisma,
        intArrayOf(0xFFFFFFFF.toInt(), 0xFF9DEFFF.toInt(), 0xFF5F7DFF.toInt(), 0xFFB56BFF.toInt(), 0xFFFF5FAE.toInt(), 0xFFFF9B52.toInt(), 0xFFFFE58A.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()),
        0xCC1B1B21.toInt(), 0xF214141A.toInt(), 0xFF9DDCFF.toInt(),
    ),
    SEDA(
        "Seda negra", "Cromo y negro, sin color", R.drawable.fondo_seda,
        intArrayOf(0xFFFFFFFF.toInt(), 0xFFD3D8DF.toInt(), 0xFF7C838D.toInt(), 0xFFF4F6F8.toInt(), 0xFFFFFFFF.toInt(), 0xFF9DA4AD.toInt(), 0xFFE6E9ED.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()),
        0xD11E1F21.toInt(), 0xF2161718.toInt(), 0xFFE9ECF0.toInt(),
    ),
    VINO(
        "Vino líquido", "Vidrio bordó con brillos rosados", R.drawable.fondo_vino,
        intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFC4DF.toInt(), 0xFFFF5FA8.toInt(), 0xFFB3175F.toInt(), 0xFFFF7DB9.toInt(), 0xFFFFD9EA.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFE6F1.toInt(), 0xFFFFFFFF.toInt()),
        0xD128141E.toInt(), 0xF21D0E16.toInt(), 0xFFFF9CC9.toInt(),
    );

    companion object {
        const val CLAVE = "tema"

        /** El que está puesto. Se lee al abrir y cambia desde Ajustes. */
        var actual = PRISMA
            private set

        fun cargar(c: Context) {
            val guardado = prefs(c).getString(CLAVE, null)
            actual = values().find { it.name == guardado } ?: PRISMA
        }

        /** Lo muestra sin guardarlo (al recorrerlos en Ajustes). */
        fun probar(f: Fondo) { actual = f }

        fun poner(c: Context, f: Fondo) {
            actual = f
            prefs(c).edit().putString(CLAVE, f.name).apply()
        }

        private fun prefs(c: Context) = c.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    }
}
