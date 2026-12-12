package binarios

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Un programa externo con su ciclo de vida completo (P6 del análisis de patrones).
 *
 * Junta en un solo lugar lo que cada lanzador resolvía a su manera: stderr va junto
 * con stdout, la salida se lee en un hilo aparte (un programa que escribe mucho no se
 * traba con el pipe lleno), el texto vuelve por un `Future` (nunca un buffer a
 * medias), y al vencer un plazo o cancelar se mata el proceso con sus hijos.
 */
class ProcesoAdministrado private constructor(private val proceso: Process) : AutoCloseable {

    private val texto = CompletableFuture<String>()

    init {
        Thread({
            texto.complete(runCatching { proceso.inputStream.bufferedReader().use { it.readText() } }.getOrDefault(""))
        }, "proceso-${proceso.pid()}-salida").apply { isDaemon = true; start() }
    }

    val pid: Long get() = proceso.pid()

    val vivo: Boolean get() = proceso.isAlive

    /**
     * Espera a que termine (bloqueante). Si no termina en [timeoutMs], mata el árbol
     * y devuelve null.
     */
    fun esperar(timeoutMs: Long): Salida? {
        if (!proceso.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
            matarArbol()
            return null
        }
        return Salida(proceso.exitValue(), salidaFinal())
    }

    /**
     * Espera a que termine sin bloquear un hilo de más. Si la corrutina se cancela
     * (o vence un `withTimeout` de quien llama), mata el árbol y propaga la
     * cancelación.
     */
    suspend fun esperar(): Salida {
        val codigo = try {
            runInterruptible(Dispatchers.IO) { proceso.waitFor() }
        } catch (e: CancellationException) {
            matarArbol()
            throw e
        }
        return Salida(codigo, salidaFinal())
    }

    /** Mata el proceso y sus descendientes (los hijos primero no quedan huérfanos). */
    fun matarArbol() {
        val hijos = runCatching { proceso.descendants().toList() }.getOrDefault(emptyList())
        runCatching { proceso.destroyForcibly() }
        hijos.forEach { runCatching { it.destroyForcibly() } }
    }

    override fun close() {
        if (proceso.isAlive) matarArbol()
    }

    /**
     * La salida, una vez que el proceso terminó. Si un hijo dejó el pipe abierto,
     * no se espera para siempre: se devuelve vacía.
     */
    private fun salidaFinal(): String =
        runCatching { texto.get(ESPERA_SALIDA_MS, TimeUnit.MILLISECONDS) }.getOrDefault("")

    companion object {
        /** Cuánto se espera el final de la salida después de que el proceso terminó. */
        const val ESPERA_SALIDA_MS = 1_000L

        /**
         * Lanza [comando]. Lanza la excepción de `ProcessBuilder` si el programa no
         * existe o no se puede ejecutar: cada lanzador la traduce a su error.
         */
        fun lanzar(comando: List<String>, carpeta: Path? = null): ProcesoAdministrado {
            val pb = ProcessBuilder(comando).redirectErrorStream(true)
            carpeta?.let { pb.directory(it.toFile()) }
            return ProcesoAdministrado(pb.start())
        }
    }
}
