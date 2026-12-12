package assets.bridge

import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.BufferedReader
import java.io.BufferedWriter

/**
 * Petición y respuesta por `id` sobre un canal de líneas JSON (P12 del análisis de
 * patrones).
 *
 * Un hilo lector dedicado lee cada línea y se la entrega al pedido que espera ese
 * `id`. Quien pide escribe su línea y espera su respuesta; el plazo y la
 * cancelación quedan del lado de quien llama, porque ya no hay una lectura
 * bloqueante en su camino.
 *
 * - Una línea que no es un objeto JSON (un aviso de una librería que se coló en
 *   stdout) o una respuesta con un `id` que nadie espera se descarta. Con pedidos en
 *   espera, más de [maxDescartadas] seguidas hacen fallar a esos pedidos.
 * - Un objeto sin `id` es la respuesta del pedido más viejo (así contestan los
 *   errores que el otro lado no pudo asociar a un pedido).
 * - Si la entrada se termina, todos los pedidos en espera fallan con [alTerminar].
 */
internal class JsonlChannel(
    private val entrada: BufferedReader,
    private val salida: BufferedWriter,
    nombreHilo: String,
    private val maxDescartadas: Int,
    /** Error para los pedidos en espera cuando la entrada se termina (corre en el hilo lector). */
    private val alTerminar: () -> Exception,
    /** Error cuando se descartaron demasiadas líneas para un pedido. */
    private val demasiadoRuido: (comando: String, descartadas: Int, ultima: String) -> Exception,
) {
    private class Pedido(val comando: String, val respuesta: CompletableDeferred<JsonObject>)

    private val json = Json { ignoreUnknownKeys = true }

    /** Pedidos en espera, en orden de llegada (el primero es el más viejo). */
    private val pendientes = LinkedHashMap<Long, Pedido>()
    private var descartadas = 0
    private var terminado: Exception? = null

    init {
        Thread({ leer() }, nombreHilo).apply { isDaemon = true; start() }
    }

    /**
     * Escribe [linea] y devuelve la respuesta con [id]. Escribir es bloqueante: quien
     * llama decide en qué hilo y con qué plazo. Si la espera se cancela, el pedido
     * se olvida (una respuesta tardía se descarta).
     */
    fun enviar(id: Long, comando: String, linea: String): CompletableDeferred<JsonObject> {
        val respuesta = CompletableDeferred<JsonObject>()
        synchronized(pendientes) {
            terminado?.let { respuesta.completeExceptionally(it); return respuesta }
            pendientes[id] = Pedido(comando, respuesta)
            descartadas = 0
        }
        respuesta.invokeOnCompletion { synchronized(pendientes) { pendientes.remove(id) } }
        try {
            synchronized(salida) {
                salida.write(linea)
                salida.newLine()
                salida.flush()
            }
        } catch (e: Exception) {
            respuesta.completeExceptionally(e)
        }
        return respuesta
    }

    private fun leer() {
        while (true) {
            val linea = try {
                entrada.readLine()
            } catch (_: Exception) {
                null // el stream se cerró (proceso terminado): es el fin de la entrada
            } ?: break
            entregar(linea)
        }
        val error = alTerminar()
        val esperando = synchronized(pendientes) {
            terminado = error
            pendientes.values.toList().also { pendientes.clear() }
        }
        esperando.forEach { it.respuesta.completeExceptionally(error) }
    }

    private fun entregar(linea: String) {
        val objeto = if (linea.isBlank()) null else runCatching { json.parseToJsonElement(linea) as? JsonObject }.getOrNull()
        val id = objeto?.get("id")?.let { (it as? JsonPrimitive)?.longOrNull }
        val (pedido, error) = synchronized(pendientes) {
            val destino = when {
                objeto == null -> null
                objeto["id"] == null -> pendientes.keys.firstOrNull()
                else -> id?.takeIf { it in pendientes }
            }
            if (destino != null) {
                pendientes.remove(destino) to null
            } else if (pendientes.isNotEmpty() && ++descartadas > maxDescartadas) {
                val viejo = pendientes.values.first()
                viejo to demasiadoRuido(viejo.comando, descartadas, linea)
            } else {
                null to null
            }
        }
        when {
            pedido == null -> Unit
            error != null -> pedido.respuesta.completeExceptionally(error)
            else -> pedido.respuesta.complete(objeto!!)
        }
    }
}
