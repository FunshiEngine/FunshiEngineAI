package assets.bridge

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.await
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Error tipado del puente con FunshiEngineAssets. */
class AssetsBridgeException(
    val code: String,
    override val message: String,
    val retryable: Boolean = false,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Seam de ejecución de comandos JSON hacia `FunshiAssets` (permite tests
 * deterministas sin proceso externo).
 */
interface AssetsExecutor {
    suspend fun call(command: String, args: JsonObject = buildJsonObject {}): JsonObject
    fun close() {}
}

/** Resultado tipado de `pixel.render`. */
data class PixelRenderResult(
    val output: String,
    val width: Int,
    val height: Int,
    val palette: List<String>,
    val opsApplied: Int,
    val previewOutput: String?,
    val grid: List<String>,
    val pixelData: List<List<Int>>,
)

/** Resultado tipado de `pixel.quantize`. */
data class PixelQuantizeResult(
    val input: String,
    val output: String,
    val width: Int,
    val height: Int,
    val palette: List<String>,
    val grid: List<String>,
    val pixelData: List<List<Int>>,
)

/** Resultado tipado de `pixel.palette`. */
data class PixelPaletteResult(
    val colors: List<String>,
    val source: String,
)

/** Resultado tipado de `pixel.tileset`. */
data class AutotileResult(
    val tileWidth: Int,
    val tileHeight: Int,
    val variantCount: Int,
    val spritesheet: String?,
    val tilesetJson: String?,
    val files: List<String>,
)

/**
 * Cliente persistente sobre `FunshiAssets --serve-jsonl` (stdio línea a línea).
 * Mantiene vivo el proceso para que las operaciones del agente pintor tengan
 * latencia sub-milisegundo, reiniciándolo automáticamente si se corta.
 *
 * La lectura de la respuesta es bloqueante y una corrutina cancelada no la
 * interrumpe, así que corre en un hilo aparte y la llamada espera ese
 * resultado de forma cancelable. Si vence [timeoutMs] o se cancela la
 * llamada, se termina el proceso (eso libera la lectura) y la próxima llamada
 * arranca uno nuevo.
 *
 * stderr de FunshiAssets se lee todo el tiempo en otro hilo (si nadie lo lee,
 * el pipe se llena y el proceso se traba escribiendo). Se guardan las últimas
 * líneas para sumarlas a los errores: suelen explicar por qué se cayó.
 */
class JsonlAssetsBridge internal constructor(
    /** Línea de comando completa (ejecutable y argumentos). */
    private val commandLine: List<String>,
    /** Cómo se nombra el ejecutable en los errores. */
    private val executableLabel: String,
    private val funshiHome: Path?,
    private val timeoutMs: Long,
    private val noRegister: Boolean,
) : AssetsExecutor {

    constructor(
        executable: Path,
        funshiHome: Path? = null,
        timeoutMs: Long = 30_000L,
        noRegister: Boolean = false,
    ) : this(
        commandLine = listOf(executable.toAbsolutePath().normalize().toString(), "--serve-jsonl"),
        executableLabel = executable.toString(),
        funshiHome = funshiHome,
        timeoutMs = timeoutMs,
        noRegister = noRegister,
    )

    private val mutex = Mutex()
    private val nextId = AtomicLong(1L)
    /** Cuántas veces se llamó a [close]: una llamada en curso no reintenta si cambió. */
    private val cierres = AtomicLong(0L)
    private val compactJson = Json { ignoreUnknownKeys = true; prettyPrint = false }

    /** Todo lo de un proceso lanzado: se reemplaza entero al reiniciar. */
    private class Proceso(
        val process: Process,
        val writer: BufferedWriter,
        val reader: BufferedReader,
        val stderr: StderrTail,
        val canal: JsonlChannel,
    )

    @Volatile
    private var actual: Proceso? = null

    private fun ensureProcess(): Proceso {
        val current = actual
        if (current != null && current.process.isAlive) return current
        cerrar(fuerte = true)
        val pb = ProcessBuilder(commandLine)
        pb.redirectErrorStream(false)
        funshiHome?.let { pb.environment()["FUNSHI_HOME"] = it.toAbsolutePath().normalize().toString() }
        if (noRegister) pb.environment()["FUNSHI_ASSETS_NO_REGISTER"] = "1"
        val started = try {
            pb.start()
        } catch (e: Exception) {
            throw AssetsBridgeException(
                code = "assets_spawn_failed",
                message = "No se pudo iniciar FunshiAssets ($executableLabel): ${e.message}",
                retryable = false,
                cause = e,
            )
        }
        val writer = BufferedWriter(OutputStreamWriter(started.outputStream, StandardCharsets.UTF_8))
        val reader = BufferedReader(InputStreamReader(started.inputStream, StandardCharsets.UTF_8))
        val stderr = StderrTail.drenar(started.errorStream, "funshiassets-stderr-${started.pid()}")
        val nuevo = Proceso(
            process = started,
            writer = writer,
            reader = reader,
            stderr = stderr,
            canal = JsonlChannel(
                entrada = reader,
                salida = writer,
                nombreHilo = "funshiassets-stdout-${started.pid()}",
                maxDescartadas = MAX_LINEAS_DESCARTADAS,
                alTerminar = {
                    // stdout y stderr se cierran casi juntos: se espera un momento a que
                    // el lector de stderr termine para no perder la última línea.
                    stderr.esperarFin(1_000L)
                    AssetsBridgeException(
                        "assets_eof",
                        "FunshiAssets cerró la conexión inesperadamente." + stderr.comoDetalle(),
                        retryable = true,
                    )
                },
                demasiadoRuido = { comando, descartadas, ultima ->
                    AssetsBridgeException(
                        "assets_invalid_json",
                        "FunshiAssets mandó $descartadas líneas sin una respuesta válida a '$comando'. Última: $ultima",
                        retryable = false,
                    )
                },
            ),
        )
        actual = nuevo
        return nuevo
    }

    /**
     * Termina el proceso actual sin bloquear a quien llama más de lo necesario.
     *
     * Primero el proceso y después los streams: cerrar un stream mientras otro
     * hilo está leyendo o escribiendo en él espera a ese hilo, y ese hilo
     * espera al proceso. Con [fuerte] (timeout o cancelación: el proceso está
     * trabado) se mata enseguida; si no, se le da un momento para terminar.
     */
    private fun cerrar(fuerte: Boolean) {
        val p = actual ?: return
        actual = null
        val proceso = p.process
        val hijos = runCatching { proceso.descendants().toList() }.getOrDefault(emptyList())
        if (fuerte) {
            runCatching { proceso.destroyForcibly() }
        } else {
            runCatching { proceso.destroy() }
            val termino = runCatching { proceso.waitFor(2, TimeUnit.SECONDS) }.getOrDefault(false)
            if (!termino) runCatching { proceso.destroyForcibly() }
        }
        hijos.forEach { h -> runCatching { h.destroyForcibly() } }
        // Los streams se cierran en otro hilo: si el lector sigue adentro de
        // readLine, cerrar el reader acá esperaría a que termine.
        LECTORES.execute {
            runCatching { proceso.waitFor(5, TimeUnit.SECONDS) }
            runCatching { p.writer.close() }
            runCatching { p.reader.close() }
        }
    }

    /**
     * Un pedido y su respuesta. [JsonlChannel] reparte las líneas por `id` (descarta
     * el ruido de stdout y las respuestas de otro pedido); acá sólo se arma el pedido
     * y se traduce la respuesta.
     */
    private suspend fun pedir(p: Proceso, command: String, args: JsonObject): JsonObject {
        val id = nextId.getAndIncrement()
        val req = buildJsonObject {
            put("id", id)
            put("command", command)
            put("args", args)
        }
        val linea = compactJson.encodeToString(req)
        // Escribir puede trabarse si FunshiAssets no lee: va en otro hilo y la espera
        // es cancelable (al vencer el plazo se mata el proceso y la escritura falla).
        val respuesta = CompletableFuture.supplyAsync({ p.canal.enviar(id, command, linea) }, LECTORES).await()
        val parsed = try {
            respuesta.await()
        } catch (e: CancellationException) {
            respuesta.cancel()
            throw e
        }
        val ok = parsed["ok"]?.jsonPrimitive?.booleanOrNull == true
        if (!ok) {
            val errObj = parsed["error"] as? JsonObject
            val code = errObj?.get("code")?.jsonPrimitive?.contentOrNull ?: "assets_error"
            val msg = errObj?.get("message")?.jsonPrimitive?.contentOrNull ?: parsed.toString()
            throw AssetsBridgeException(code, msg, retryable = false)
        }
        return (parsed["result"] as? JsonObject) ?: buildJsonObject {}
    }

    /** Un intento con su propio timeout. Lo que no es un error de FunshiAssets reinicia el proceso. */
    private suspend fun intento(command: String, args: JsonObject): JsonObject {
        val res = try {
            // withTimeoutOrNull y no withTimeout: así un timeout de quien llama
            // (que también es TimeoutCancellationException) no se confunde con este.
            // Lanzar el proceso y escribir son bloqueantes: van en un hilo de IO.
            withTimeoutOrNull(timeoutMs) {
                val p = runInterruptible(Dispatchers.IO) { ensureProcess() }
                pedir(p, command, args)
            }
        } catch (e: CancellationException) {
            cerrar(fuerte = true)
            throw e
        } catch (e: AssetsBridgeException) {
            if (e.retryable) cerrar(fuerte = true)
            throw e
        } catch (e: Exception) {
            cerrar(fuerte = true)
            throw AssetsBridgeException("assets_io", "Error de E/S con FunshiAssets: ${e.message}", retryable = true, cause = e)
        }
        if (res == null) {
            val detalle = actual?.stderr?.comoDetalle().orEmpty()
            cerrar(fuerte = true)
            throw AssetsBridgeException(
                "assets_timeout",
                "FunshiAssets no respondió a '$command' en $timeoutMs ms.$detalle",
                retryable = false,
            )
        }
        return res
    }

    override suspend fun call(command: String, args: JsonObject): JsonObject = mutex.withLock {
        val gen = cierres.get()
        try {
            intento(command, args)
        } catch (e: AssetsBridgeException) {
            // Un reintento tras reinicio limpio si el proceso cayó, salvo que
            // lo haya cerrado close(): eso no es una caída.
            if (!e.retryable || cierres.get() != gen) throw e
            intento(command, args)
        }
    }

    override fun close() {
        cierres.incrementAndGet()
        cerrar(fuerte = false)
    }

    private companion object {
        /** Líneas que no son la respuesta (ruido u otro id) que se toleran por pedido. */
        const val MAX_LINEAS_DESCARTADAS = 100

        /** Hilos para las escrituras y los cierres; daemon para no frenar la salida de la app. */
        val LECTORES: ExecutorService = Executors.newCachedThreadPool { r ->
            Thread(r, "funshiassets-puente").apply { isDaemon = true }
        }
    }
}

/**
 * Lee un stderr hasta el final en un hilo daemon y se queda con las últimas
 * [maxLineas] líneas (las demás se descartan: sólo se leen para que el pipe no
 * se llene).
 */
internal class StderrTail private constructor(private val maxLineas: Int) {
    private val lineas = ArrayDeque<String>()
    private val fin = CountDownLatch(1)

    /** Espera hasta [ms] a que stderr llegue al final (el proceso terminó). */
    fun esperarFin(ms: Long) {
        runCatching { fin.await(ms, TimeUnit.MILLISECONDS) }
    }

    private fun agregar(linea: String) = synchronized(lineas) {
        lineas.addLast(if (linea.length > 500) linea.take(500) + "…" else linea)
        while (lineas.size > maxLineas) lineas.removeFirst()
    }

    fun ultimas(): List<String> = synchronized(lineas) { lineas.toList() }

    /** Texto para sumar a un mensaje de error, o vacío si no hubo nada. */
    fun comoDetalle(): String {
        val ult = ultimas().filter { it.isNotBlank() }
        return if (ult.isEmpty()) "" else " Últimas líneas de stderr:\n" + ult.joinToString("\n")
    }

    companion object {
        fun drenar(stream: InputStream, nombreHilo: String, maxLineas: Int = 20): StderrTail {
            val tail = StderrTail(maxLineas)
            Thread({
                runCatching {
                    BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { r ->
                        while (true) tail.agregar(r.readLine() ?: break)
                    }
                }
                tail.fin.countDown()
            }, nombreHilo).apply { isDaemon = true; start() }
            return tail
        }
    }
}

/**
 * Fachada tipada de alto nivel sobre [AssetsExecutor] para operaciones de Pixel Art
 * y consultas de `FunshiEngineAssets`.
 */
class AssetsClient(private val executor: AssetsExecutor) {

    suspend fun version(): String {
        val res = executor.call("version")
        return res["version"]?.jsonPrimitive?.contentOrNull ?: "unknown"
    }

    suspend fun listPalettePresets(): List<String> {
        val res = executor.call("pixel.palette", buildJsonObject { put("listPresets", true) })
        return res["presets"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
    }

    suspend fun getPresetPalette(preset: String): PixelPaletteResult {
        val res = executor.call("pixel.palette", buildJsonObject { put("preset", preset) })
        val colors = res["colors"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
        return PixelPaletteResult(colors = colors, source = preset)
    }

    suspend fun extractPalette(imagePath: Path, maxColors: Int = 16): PixelPaletteResult {
        val res = executor.call(
            "pixel.palette",
            buildJsonObject {
                put("input", imagePath.toAbsolutePath().normalize().toString())
                put("maxColors", maxColors)
            },
        )
        val colors = res["colors"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
        return PixelPaletteResult(colors = colors, source = imagePath.toString())
    }

    suspend fun renderCanvas(
        outputPng: Path,
        width: Int,
        height: Int,
        palette: List<String>,
        ops: JsonArray = buildJsonArray {},
        baseImage: Path? = null,
        pixelData: List<List<Int>>? = null,
        previewOutput: Path? = null,
        previewSize: Int = 512,
        previewGrid: Boolean = true,
        includeGrid: Boolean = true,
        includePixelData: Boolean = true,
        overwrite: Boolean = true,
    ): PixelRenderResult {
        val args = buildJsonObject {
            put("output", outputPng.toAbsolutePath().normalize().toString())
            put("width", width)
            put("height", height)
            putJsonArray("palette") { palette.forEach { add(it) } }
            put("ops", ops)
            if (baseImage != null) put("baseImage", baseImage.toAbsolutePath().normalize().toString())
            if (pixelData != null) {
                putJsonArray("pixelData") {
                    pixelData.forEach { row ->
                        addJsonArray { row.forEach { add(it) } }
                    }
                }
            }
            if (previewOutput != null) {
                put("previewOutput", previewOutput.toAbsolutePath().normalize().toString())
                put("previewSize", previewSize)
                put("previewGrid", previewGrid)
            }
            put("includeGrid", includeGrid)
            put("includePixelData", includePixelData)
            put("overwrite", overwrite)
        }
        val res = executor.call("pixel.render", args)
        return PixelRenderResult(
            output = res["output"]?.jsonPrimitive?.contentOrNull ?: outputPng.toString(),
            width = res["width"]?.jsonPrimitive?.intOrNull ?: width,
            height = res["height"]?.jsonPrimitive?.intOrNull ?: height,
            palette = res["palette"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: palette,
            opsApplied = res["opsApplied"]?.jsonPrimitive?.intOrNull ?: 0,
            previewOutput = res["previewOutput"]?.jsonPrimitive?.contentOrNull,
            grid = res["grid"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList(),
            pixelData = parsePixelData(res["pixelData"]),
        )
    }

    suspend fun quantizeImage(
        inputPath: Path,
        outputPng: Path,
        scaleFactor: Int = 0,
        targetWidth: Int = 0,
        targetHeight: Int = 0,
        method: String = "cell_mode",
        palette: List<String>? = null,
        maxColors: Int = 16,
        distance: String = "redmean",
        dither: String = "none",
        removeBackground: String = "none",
        bgTolerance: Int = 24,
        includeGrid: Boolean = true,
        includePixelData: Boolean = true,
        overwrite: Boolean = true,
    ): PixelQuantizeResult {
        val args = buildJsonObject {
            put("input", inputPath.toAbsolutePath().normalize().toString())
            put("output", outputPng.toAbsolutePath().normalize().toString())
            if (scaleFactor > 0) put("scaleFactor", scaleFactor)
            if (targetWidth > 0) put("targetWidth", targetWidth)
            if (targetHeight > 0) put("targetHeight", targetHeight)
            put("method", method)
            if (!palette.isNullOrEmpty()) {
                putJsonArray("palette") { palette.forEach { add(it) } }
            }
            put("maxColors", maxColors)
            put("distance", distance)
            put("dither", dither)
            put("removeBackground", removeBackground)
            put("bgTolerance", bgTolerance)
            put("includeGrid", includeGrid)
            put("includePixelData", includePixelData)
            put("overwrite", overwrite)
        }
        val res = executor.call("pixel.quantize", args)
        return PixelQuantizeResult(
            input = res["input"]?.jsonPrimitive?.contentOrNull ?: inputPath.toString(),
            output = res["output"]?.jsonPrimitive?.contentOrNull ?: outputPng.toString(),
            width = res["width"]?.jsonPrimitive?.intOrNull ?: targetWidth,
            height = res["height"]?.jsonPrimitive?.intOrNull ?: targetHeight,
            palette = res["palette"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList(),
            grid = res["grid"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList(),
            pixelData = parsePixelData(res["pixelData"]),
        )
    }

    suspend fun generateAutotiles16(
        tileBasePng: Path,
        spritesheetOut: Path? = null,
        tilesetJsonOut: Path? = null,
        individualDir: Path? = null,
        prefix: String = "tile",
        name: String = prefix,
        roundedCorners: Boolean = true,
        overwrite: Boolean = true,
    ): AutotileResult {
        val args = buildJsonObject {
            put("input", tileBasePng.toAbsolutePath().normalize().toString())
            if (spritesheetOut != null) put("spritesheet", spritesheetOut.toAbsolutePath().normalize().toString())
            if (tilesetJsonOut != null) put("tilesetJson", tilesetJsonOut.toAbsolutePath().normalize().toString())
            if (individualDir != null) put("outputDir", individualDir.toAbsolutePath().normalize().toString())
            put("prefix", prefix)
            put("name", name)
            put("roundedCorners", roundedCorners)
            put("overwrite", overwrite)
        }
        val res = executor.call("pixel.tileset", args)
        return AutotileResult(
            tileWidth = res["tileWidth"]?.jsonPrimitive?.intOrNull ?: 0,
            tileHeight = res["tileHeight"]?.jsonPrimitive?.intOrNull ?: 0,
            variantCount = res["variantCount"]?.jsonPrimitive?.intOrNull ?: 16,
            spritesheet = res["spritesheet"]?.jsonPrimitive?.contentOrNull,
            tilesetJson = res["tilesetJson"]?.jsonPrimitive?.contentOrNull,
            files = res["files"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList(),
        )
    }

    fun close() = executor.close()

    private fun parsePixelData(el: JsonElement?): List<List<Int>> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { rowEl ->
            (rowEl as? JsonArray)?.map { cell -> cell.jsonPrimitive.intOrNull ?: -1 }
        }
    }
}
