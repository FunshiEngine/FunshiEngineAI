package llm.local

import binarios.AccionFallo
import binarios.BinarioNoDisponibleException
import binarios.GestorBinario
import java.io.IOException
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import llm.config.LlmConfig
import llm.error.LlmErrorCode
import llm.error.LlmException

/**
 * Levanta/baja `llama-server` (llama.cpp) en localhost.
 *
 * Mejoras sobre un servidor básico:
 *  - Si el puerto configurado está ocupado, escanea los siguientes (rango de 20)
 *    hasta encontrar uno libre (B-11) — en vez de morir con "address in use".
 *  - Binario oficial gestionado por [GestorBinario] (variante según el
 *    hardware, actualización en el siguiente arranque, reversión de versiones
 *    rotas). Si falla al arrancar, el gestor decide si se reintenta con la
 *    versión anterior, otra variante o una versión más vieja.
 *  - Incluye el *tail* del log del proceso en los errores (últimas líneas visibles).
 *  - Espera graceful: `destroy()` + espera de 3 s antes de `destroyForcibly()`.
 *  - Poll de salud cada 300 ms y timeout de carga configurable (`loadTimeoutMs`).
 */
class LocalServerManager(
    private val cfg: LlmConfig,
    private val logDir: Path,
    /** Gestor del binario oficial; se ignora si `llm.llamaServerPath` está fijada. */
    private val gestor: GestorBinario = gestorLlama(logDir.parent ?: Path.of("."), { cfg }),
) {

    @Volatile private var process: Process? = null

    /** Un solo hook por gestor: antes se sumaba uno por cada arranque y nunca se quitaban. */
    private val hookRegistrado = java.util.concurrent.atomic.AtomicBoolean(false)
    /** Proyector de visión del arranque en curso (null = sólo texto). */
    private var mmproj: Path? = null
    /** Puerto efectivamente usado (puede diferir del configurado si estaba ocupado). */
    var boundPort: Int = cfg.localPort
        private set

    private fun healthy(): Boolean = try {
        val c = URI("http://127.0.0.1:$boundPort/health").toURL().openConnection() as HttpURLConnection
        c.connectTimeout = 800
        c.readTimeout = 800
        c.responseCode == 200 // 503 mientras carga el modelo
    } catch (_: Exception) {
        false
    }

    /**
     * true si hay un servidor sano y además sirve [model] (comprueba
     * `/v1/models`). Sin esta comprobación, un llama-server que quedó de otra
     * sesión/modelo se reutilizaba y el cambio de modelo no tenía efecto.
     */
    private fun healthyFor(model: Path?): Boolean {
        if (!healthy()) return false
        if (model == null) return true
        return try {
            val c = URI("http://127.0.0.1:$boundPort/v1/models").toURL().openConnection() as HttpURLConnection
            c.connectTimeout = 1500
            c.readTimeout = 1500
            if (c.responseCode != 200) return false
            val body = c.inputStream.bufferedReader().use { it.readText() }
            body.contains(model.fileName.toString()) || body.contains(model.toString())
        } catch (_: Exception) {
            false
        }
    }

    suspend fun start(
        model: Path,
        onStatus: (String) -> Unit,
        onSetup: (LlamaSetupProgress) -> Unit = { onStatus(it.message) },
        /** Proyector de visión (`--mmproj`) si el modelo entiende imágenes (P4). */
        mmproj: Path? = null,
    ) = withContext(Dispatchers.IO) {
        this@LocalServerManager.mmproj = mmproj
        if (healthyFor(model)) {
            onStatus("Servidor local ya activo en :$boundPort")
            onSetup(LlamaSetupProgress(LlamaSetupStage.START, 100, "Servidor local ya activo en :$boundPort"))
            return@withContext
        }
        // Sano pero con OTRO modelo y además es nuestro proceso: se reinicia.
        if (healthy() && process != null) stop()
        Files.createDirectories(logDir)
        val log = logDir.resolve("llama-server.log")

        // B-11: escanea puertos libres si el configurado está tomado.
        val port = findFreePort(cfg.localPort, PORT_SCAN_SPAN)
            ?: throw LlmException(
                LlmErrorCode.SERVIDOR_CAIDO,
                "No hay puertos libres en ${cfg.localPort}..${cfg.localPort + PORT_SCAN_SPAN - 1}.",
                retryable = false,
            )
        boundPort = port
        if (port != cfg.localPort) {
            onStatus("Puerto ${cfg.localPort} ocupado; usando $port")
        }

        var binario = resolveBinary(onSetup)
        repeat(MAX_INTENTOS) {
            when (val r = lanzar(binario, model, port, log, onStatus, onSetup)) {
                is Lanzamiento.Listo -> {
                    if (binario.gestionado) gestor.reportarExito(binario.ruta)
                    return@withContext
                }
                is Lanzamiento.Fallo -> {
                    if (!binario.gestionado) throw r.error
                    when (val accion = gestor.reportarFallo(binario.ruta, r.codigo, r.log) { onSetup(it.comoSetup()) }) {
                        is AccionFallo.Reintentar -> {
                            onStatus(accion.motivo)
                            binario = Binario(accion.ejecutable, gestionado = true)
                        }
                        is AccionFallo.Rendirse -> throw LlmException(
                            LlmErrorCode.SERVIDOR_CAIDO,
                            "llama-server no arrancó: ${accion.mensaje}.\nLog (${log.fileName}):\n${logTail(log)}",
                            retryable = false,
                        )
                    }
                }
            }
        }
        throw LlmException(
            LlmErrorCode.SERVIDOR_CAIDO,
            "llama-server no arrancó tras $MAX_INTENTOS intentos. Log (${log.fileName}):\n${logTail(log)}",
            retryable = false,
        )
    }

    /** Ejecutable a lanzar y si sus versiones las gestiona [gestor]. */
    private data class Binario(val ruta: Path, val gestionado: Boolean)

    private sealed interface Lanzamiento {
        data object Listo : Lanzamiento
        /** Murió antes de quedar sano: código de salida (null = no se pudo ejecutar) y cola del log. */
        data class Fallo(val codigo: Int?, val log: String, val error: LlmException) : Lanzamiento
    }

    /** Lanza [binario] y espera a que sirva [model]; un timeout de carga se lanza como excepción. */
    private suspend fun lanzar(
        binario: Binario,
        model: Path,
        port: Int,
        log: Path,
        onStatus: (String) -> Unit,
        onSetup: (LlamaSetupProgress) -> Unit,
    ): Lanzamiento {
        val cmd = listOf(
            binario.ruta.toString(),
            "-m", model.toString(),
            "--host", "127.0.0.1",
            "--port", port.toString(),
            "-c", cfg.contextSize.toString(),
            "-ngl", cfg.gpuLayers.toString(),
            "--jinja"
        ) + (mmproj?.let { listOf("--mmproj", it.toString()) } ?: emptyList())
        onStatus("Arrancando llama-server en :$port…")
        val pb = ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log.toFile())
        // Las librerías del binario oficial van al lado del ejecutable: se buscan por
        // LD_LIBRARY_PATH / PATH, así mover la carpeta del proyecto no rompe nada.
        if (binario.gestionado) pb.environment().putAll(gestor.entorno(binario.ruta))
        val p = try {
            pb.start()
        } catch (e: IOException) {
            return Lanzamiento.Fallo(
                null, e.message.orEmpty(),
                LlmException(
                    LlmErrorCode.NO_CONFIGURADO,
                    "No pude ejecutar '${binario.ruta}'. Revisa llm.llamaServerPath o déjala vacía " +
                        "para usar el llama-server oficial que descarga la app. (${e.message})",
                    retryable = false,
                    cause = e,
                ),
            )
        }
        process = p
        if (hookRegistrado.compareAndSet(false, true)) {
            Runtime.getRuntime().addShutdownHook(Thread({ process?.destroy() }, "llama-server-shutdown"))
        }

        val deadline = System.currentTimeMillis() + cfg.loadTimeoutMs
        var lastStatus = ""
        while (System.currentTimeMillis() < deadline) {
            if (!p.isAlive) {
                process = null
                val codigo = p.exitValue()
                val cola = logTail(log, maxLines = 60, maxBytes = 16_384)
                return Lanzamiento.Fallo(
                    codigo, cola,
                    LlmException(
                        LlmErrorCode.SERVIDOR_CAIDO,
                        "llama-server terminó (código $codigo). Log (${log.fileName}):\n${logTail(log)}",
                        retryable = false,
                    ),
                )
            }
            if (healthyFor(model)) {
                onStatus("Modelo cargado")
                onSetup(LlamaSetupProgress(LlamaSetupStage.START, 100, "Modelo cargado"))
                return Lanzamiento.Listo
            }
            // Refleja el avance real del log (porcentaje de carga) si cambió.
            val pct = logPercent(log)
            val s = pct?.let { "Cargando modelo en memoria… $it%" } ?: "Cargando modelo en memoria…"
            if (s != lastStatus) {
                onStatus(s)
                onSetup(LlamaSetupProgress(LlamaSetupStage.START, pct, s))
                lastStatus = s
            }
            delay(300) // poll de salud cada 300 ms
        }
        throw LlmException(
            LlmErrorCode.MODELO_NO_DISPONIBLE,
            "Timeout de carga (${cfg.loadTimeoutMs} ms) esperando a llama-server. Log (${log.fileName}):\n${logTail(log)}",
            retryable = true,
        )
    }

    fun stop() {
        val p = process ?: return
        process = null
        // Espera graceful: destruir y esperar antes de forzar.
        p.destroy()
        try {
            if (!p.waitFor(3, TimeUnit.SECONDS)) {
                killTree(p)
                if (!p.waitFor(2, TimeUnit.SECONDS)) {
                    p.destroyForcibly()
                    p.waitFor(2, TimeUnit.SECONDS)
                }
            }
        } catch (_: InterruptedException) {
            killTree(p)
            Thread.currentThread().interrupt()
        }
    }

    /**
     * Mata el árbol de procesos (en Windows `destroy()` no alcanza
     * a los hijos que cuelgan del servidor — se usa `taskkill /T /F`).
     */
    private fun killTree(p: Process) {
        try {
            val isWindows = System.getProperty("os.name").lowercase().contains("win")
            if (isWindows) {
                ProcessBuilder("taskkill", "/PID", p.pid().toString(), "/T", "/F")
                    .redirectErrorStream(true)
                    .start()
                    .waitFor(5, TimeUnit.SECONDS)
            } else {
                p.descendants().forEach { it.destroy() }
                p.destroyForcibly()
            }
        } catch (_: Exception) {
            p.destroyForcibly()
        }
    }

    /** Devuelve el primer puerto libre en [start, start+span) o null si no hay ninguno. */
    private fun findFreePort(start: Int, span: Int): Int? {
        for (candidate in start until start + span) {
            if (candidate !in 1..65535) continue
            try {
                ServerSocket(candidate).use { return candidate }
            } catch (_: IOException) {
                // ocupado → siguiente
            }
        }
        return null
    }

    /**
     * Binario a ejecutar:
     * 1. `llm.llamaServerPath` explícita (binario propio: no se gestionan versiones).
     * 2. El oficial gestionado (promueve la actualización pendiente; si no hay
     *    ninguno, descarga la última versión en la variante del hardware).
     * 3. `llama-server` del PATH, sólo si no hay red para descargar el oficial.
     */
    private suspend fun resolveBinary(onSetup: (LlamaSetupProgress) -> Unit): Binario {
        val explicit = cfg.llamaServerPath.trim()
        if (explicit.isNotEmpty()) {
            val windows = gestor.plataforma.so == binarios.So.WINDOWS
            val conExe = if (windows && !explicit.endsWith(".exe", ignoreCase = true) &&
                Files.isRegularFile(Path.of("$explicit.exe"))
            ) "$explicit.exe" else explicit
            return Binario(Path.of(conExe), gestionado = false)
        }
        return try {
            Binario(gestor.prepararArranque { onSetup(it.comoSetup()) }, gestionado = true)
        } catch (e: BinarioNoDisponibleException) {
            enPath()?.let { return Binario(it, gestionado = false) }
            throw LlmException(
                LlmErrorCode.NO_CONFIGURADO,
                (e.message ?: "No hay llama-server.") +
                    " También puedes indicar un binario propio en llm.llamaServerPath.",
                retryable = e.sinConexion,
                cause = e,
            )
        }
    }

    /** `llama-server[.exe]` en el PATH, si existe. */
    private fun enPath(): Path? {
        val nombre = "llama-server" + gestor.plataforma.sufijoEjecutable
        return System.getenv("PATH").orEmpty().split(java.io.File.pathSeparatorChar)
            .filter { it.isNotBlank() }
            .map { Path.of(it, nombre) }
            .firstOrNull { Files.isRegularFile(it) && Files.isExecutable(it) }
    }


    /** Extrae el mayor porcentaje visible en las últimas líneas del log (ej. "45.2%"). */
    private fun logPercent(log: Path): Int? {
        val tail = logTail(log, maxLines = 40, maxBytes = 2048)
        return Regex("""(\d{1,3})(?:\.\d+)?%""").findAll(tail)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .filter { it in 0..100 }
            .maxOrNull()
    }

    companion object {
        /**
         * Últimas líneas del log para incluir en errores (tail). Lee los últimos
         * [maxBytes] **bytes**: antes `skip` salteaba caracteres y con UTF-8 multibyte
         * se comía parte de las líneas finales.
         */
        internal fun logTail(log: Path, maxLines: Int = 12, maxBytes: Long = 4096): String = try {
            if (!Files.exists(log)) {
                "(log vacío)"
            } else {
                Files.newByteChannel(log).use { ch ->
                    val size = ch.size()
                    val desde = (size - maxBytes).coerceAtLeast(0)
                    val buf = java.nio.ByteBuffer.allocate((size - desde).toInt())
                    ch.position(desde)
                    while (buf.hasRemaining() && ch.read(buf) >= 0) Unit
                    var texto = String(buf.array(), 0, buf.position(), Charsets.UTF_8)
                    // Si se cortó a mitad de línea, esa primera línea queda incompleta.
                    if (desde > 0) texto = texto.substringAfter('\n', "")
                    texto.lines().dropLastWhile { it.isEmpty() }.takeLast(maxLines).joinToString("\n")
                }
            }
        } catch (_: Exception) {
            "(no se pudo leer el log)"
        }

        /** Cuántos puertos consecutivos se prueban desde el configurado (B-11). */
        const val PORT_SCAN_SPAN = 20

        /** Arranques como máximo (reversión, cambio de variante, versiones más viejas). */
        const val MAX_INTENTOS = 8
    }
}
