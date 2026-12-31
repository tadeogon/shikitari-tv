package io.github.muntashirakon.adb

import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.Queue
import java.util.concurrent.ConcurrentHashMap

/**
 * Abrir y leer canales de la librería de adb sin quedarse esperando para siempre. La librería tiene dos huecos:
 *
 *  - Al abrir: manda el pedido y recién después se pone a esperar. Si la tele contesta justo en el medio, el aviso se
 *    pierde; y mientras espera, no deja pasar a nadie más (ni al «¿sigue conectada?»).
 *  - Al leer: si la tele cierra el canal justo cuando se está sacando lo último que mandó, tampoco se entera.
 *
 * Cuanto más rápida la red, más seguido pasaba, y se veía como «Reconectando». Está en el paquete de la librería porque
 * usa cosas que ella solo deja tocar desde ahí.
 */
object Canales {
    private fun campo(clase: Class<*>, nombre: String) = clase.getDeclaredField(nombre).apply { isAccessible = true }

    private val ultimoNumero = campo(AdbConnection::class.java, "mLastLocalId")
    private val abiertos = campo(AdbConnection::class.java, "mOpenedStreams")
    private val numeroDeLaTele = campo(AdbStream::class.java, "mRemoteId")
    private val cola = campo(AdbStream::class.java, "mReadQueue")
    private val suelto = campo(AdbStream::class.java, "mReadBuffer")
    private val porCerrar = campo(AdbStream::class.java, "mPendingClose")
    private val laDeAhora = campo(AbsAdbConnectionManager::class.java, "mAdbConnection")
    private val yaSePresento = campo(AdbConnection::class.java, "mSentSignature")

    /**
     * Mientras se conecta: la tele preguntó quién es y sigue sin dejarlo pasar. O sea que no conoce este celular y está
     * mostrando «¿Permitir depuración?». (Se mira por acá porque la librería no contesta nada hasta terminar de conectar.)
     */
    fun pidePermiso(quien: AbsAdbConnectionManager): Boolean = (laDeAhora.get(quien) as AdbConnection?)?.let { yaSePresento.getBoolean(it) } == true

    /** Abre un canal y espera la respuesta como mucho [tope] milisegundos. */
    fun abrir(conexion: AdbConnection, servicio: String, tope: Long): AdbStream {
        val numero = synchronized(this) { (ultimoNumero.getInt(conexion) + 1).also { ultimoNumero.setInt(conexion, it) } }
        val canal = AdbStream(conexion, numero)
        @Suppress("UNCHECKED_CAST")
        val lista = abiertos.get(conexion) as ConcurrentHashMap<Int, AdbStream>
        lista[numero] = canal
        val fin = System.nanoTime() + tope * 1_000_000
        // El pedido sale con el canal tomado: la respuesta no puede entregarse hasta que esto esté esperando.
        synchronized(canal) {
            conexion.sendPacket(AdbProtocol.generateOpen(numero, servicio))
            while (numeroDeLaTele.getInt(canal) == 0 && !canal.isClosed) {
                val falta = (fin - System.nanoTime()) / 1_000_000
                if (falta <= 0) {
                    lista.remove(numero)
                    throw IOException("La tele no contestó.")
                }
                @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
                (canal as Object).wait(falta)
            }
        }
        if (canal.isClosed) {
            lista.remove(numero)
            throw IOException("La tele no aceptó el pedido.")
        }
        return canal
    }

    /** Lo que va mandando la tele por [canal]. Termina (-1) cuando ella lo cierra. */
    fun entrada(canal: AdbStream): InputStream = object : InputStream() {
        private val uno = ByteArray(1)

        override fun read(): Int = if (read(uno, 0, 1) < 0) -1 else uno[0].toInt() and 255

        override fun read(b: ByteArray, desde: Int, largo: Int): Int {
            if (largo == 0) return 0
            if (!(suelto.get(canal) as ByteBuffer).hasRemaining()) {
                val llegado = cola.get(canal) as Queue<*>
                synchronized(llegado) {
                    while (llegado.isEmpty()) {
                        if (canal.isClosed || porCerrar.getBoolean(canal)) return -1
                        @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
                        (llegado as Object).wait(150)
                    }
                }
            }
            return canal.read(b, desde, largo)
        }

        override fun close() = canal.close()
    }
}
