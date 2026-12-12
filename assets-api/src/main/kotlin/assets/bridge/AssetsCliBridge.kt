package assets.bridge

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Path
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
    private val compactJson = Json { ignoreUnknownKeys = true; prettyPrint = false }

    private var proc: Process? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null

    private fun ensureProcessLocked() {
        val current = proc
        if (current != null && current.isAlive && writer != null && reader != null) return
        closeLocked()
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
        proc = started
        writer = BufferedWriter(OutputStreamWriter(started.outputStream, StandardCharsets.UTF_8))
        reader = BufferedReader(InputStreamReader(started.inputStream, StandardCharsets.UTF_8))
    }

    private fun closeLocked() {
        runCatching { writer?.close() }
        runCatching { reader?.close() }
        proc?.let { p ->
            runCatching { p.destroy() }
            if (p.isAlive) runCatching { p.destroyForcibly() }
        }
        proc = null
        writer = null
        reader = null
    }

    private fun sendOnceLocked(command: String, args: JsonObject): JsonObject {
        ensureProcessLocked()
        val id = nextId.getAndIncrement()
        val req = buildJsonObject {
            put("id", id)
            put("command", command)
            put("args", args)
        }
        val line = compactJson.encodeToString(req)
        val w = writer!!
        val r = reader!!
        w.write(line)
        w.newLine()
        w.flush()
        val respLine = r.readLine()
            ?: throw AssetsBridgeException("assets_eof", "FunshiAssets cerró la conexión inesperadamente.", retryable = true)
        val parsed = try {
            compactJson.parseToJsonElement(respLine).jsonObject
        } catch (e: Exception) {
            throw AssetsBridgeException("assets_invalid_json", "Respuesta no válida de FunshiAssets: $respLine", retryable = false, cause = e)
        }
        val ok = parsed["ok"]?.jsonPrimitive?.booleanOrNull == true
        if (!ok) {
            val errObj = parsed["error"] as? JsonObject
            val code = errObj?.get("code")?.jsonPrimitive?.contentOrNull ?: "assets_error"
            val msg = errObj?.get("message")?.jsonPrimitive?.contentOrNull ?: respLine
            throw AssetsBridgeException(code, msg, retryable = false)
        }
        return (parsed["result"] as? JsonObject) ?: buildJsonObject {}
    }

    override suspend fun call(command: String, args: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        mutex.withLock {
            withTimeout(timeoutMs) {
                try {
                    sendOnceLocked(command, args)
                } catch (e: CancellationException) {
                    closeLocked()
                    throw e
                } catch (e: AssetsBridgeException) {
                    if (!e.retryable) throw e
                    // Un reintento tras reinicio limpio si el proceso cayó.
                    closeLocked()
                    sendOnceLocked(command, args)
                } catch (e: Exception) {
                    closeLocked()
                    throw AssetsBridgeException("assets_io", "Error de E/S con FunshiAssets: ${e.message}", retryable = true, cause = e)
                }
            }
        }
    }

    override fun close() {
        closeLocked()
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
