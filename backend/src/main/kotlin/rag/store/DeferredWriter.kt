package rag.store

import java.nio.file.Path
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import rag.util.EscrituraAtomica

/**
 * Escritor diferido (P9): junta los guardados seguidos de un mismo archivo y escribe
 * sólo el último, en segundo plano, cuando pasan [delayMs] sin cambios.
 *
 * Antes la config se guardaba en el hilo de la UI en cada setter (y en cada tecla de
 * algunos campos) y `chats.json` se reescribía entero al final de cada respuesta.
 * [render] se llama en el hilo de escritura: tiene que leer una foto inmutable.
 */
class DeferredWriter(
    private val delayMs: Long = 400,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val writeFile: (path: Path, text: String, backup: Boolean) -> Unit =
        { path, text, backup -> EscrituraAtomica.escribir(path, text, respaldo = backup) },
) {
    private class Pending(val backup: Boolean, val render: () -> String)

    private val pending = HashMap<Path, Pending>()
    private val jobs = HashMap<Path, Job>()

    /** Serializa las escrituras reales: un `flush` espera a la que esté en curso. */
    private val ioLock = Any()

    /** Programa el guardado de [path]; reemplaza al que estuviera esperando. */
    fun schedule(path: Path, backup: Boolean = false, render: () -> String) {
        synchronized(this) {
            pending[path] = Pending(backup, render)
            jobs.remove(path)?.cancel()
            jobs[path] = scope.launch {
                delay(delayMs)
                write(path)
            }
        }
    }

    /**
     * Escribe [path] ahora (y descarta lo que esperaba para ese archivo): un guardado
     * inmediato nunca queda pisado después por uno diferido más viejo.
     */
    fun writeNow(path: Path, backup: Boolean = false, render: () -> String) {
        synchronized(this) {
            pending.remove(path)
            jobs.remove(path)?.cancel()
        }
        synchronized(ioLock) { writeFile(path, render(), backup) }
    }

    /** Escribe ya todo lo pendiente y espera la escritura en curso (al cerrar la app). */
    fun flush() {
        val paths = synchronized(this) {
            jobs.values.forEach { it.cancel() }
            jobs.clear()
            pending.keys.toList()
        }
        paths.forEach { write(it) }
        synchronized(ioLock) { }
    }

    private fun write(path: Path) {
        val p = synchronized(this) {
            jobs.remove(path)
            pending.remove(path)
        } ?: return
        synchronized(ioLock) {
            runCatching { writeFile(path, p.render(), p.backup) }
                .onFailure { System.err.println("No se pudo guardar $path: ${it.message}") }
        }
    }
}

/** El escritor diferido de la app (config y chats). */
object BackgroundWrites {
    val writer = DeferredWriter()

    init {
        // Si la app se cierra sin pasar por la ventana (Ctrl+C, apagado), igual se guarda.
        Runtime.getRuntime().addShutdownHook(Thread({ writer.flush() }, "guardado-diferido"))
    }

    fun flush() = writer.flush()
}
