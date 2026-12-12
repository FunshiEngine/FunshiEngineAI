package rag.assets

import assets.agent.PixelArtAgent
import assets.bridge.AssetsClient
import assets.config.PixelGenerationMode
import assets.config.PixelSpriteType
import assets.diffusion.DiffusionService
import assets.pipeline.HybridPipelineRequest
import assets.pipeline.HybridPixelPipeline
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import llm.api.LlmGateway
import rag.config.AppConfig
import rag.config.AppPaths
import rag.config.AppVersion
import java.io.BufferedReader
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * Protocolo JSONL del worker de assets (`FunshiEngineAI --asset-worker`).
 *
 * Una línea JSON por pedido (`{"id":…,"command":…,"args":{…}}`) y una línea
 * JSON por respuesta (`{"id":…,"ok":true,"result":{…}}` o
 * `{"id":…,"ok":false,"error":{"code":…,"message":…}}`). Las líneas vacías se
 * ignoran, una línea rota responde `invalid_json` y el bucle sigue, y el
 * worker termina cuando se cierra la entrada.
 *
 * FunshiEngineAssets lo usa así: escribe una sola línea, cierra stdin y lee
 * la primera línea de stdout. Por eso **solo** las respuestas pueden salir por
 * [salida]: cualquier otro texto rompería al que llama.
 *
 * Las dependencias llegan armadas ([AssetWorkerMain] arma las reales) para
 * poder probar el protocolo sin procesos, red ni modelos.
 */
class AssetWorker(
    private val cfg: AppConfig,
    private val assetsClient: AssetsClient?,
    private val sdExe: Path?,
    private val modelsRoot: Path,
    private val hardware: binarios.PerfilHardware?,
    private val ensureGateway: suspend () -> LlmGateway,
    /**
     * Dónde se crean las carpetas de trabajo de cada pedido (los PNG
     * intermedios de la difusión y del agente). Nada de eso va a la carpeta
     * de `output`, que suele ser la del juego del usuario.
     */
    private val workRoot: Path = AppPaths.resolve("cache/asset-worker"),
) {
    private val compactJson = Json { ignoreUnknownKeys = true; prettyPrint = false }

    /**
     * Atiende pedidos de [entrada] hasta que se cierre, respondiendo en [salida].
     *
     * Las respuestas se escriben como bytes UTF-8 terminados en `\n`, sin
     * pasar por la codificación ni el fin de línea del sistema: en Windows
     * `System.out` usa la página de códigos (p. ej. Cp1252) y `println` pone
     * `\r\n`, y FunshiEngineAssets rechaza una línea que no es UTF-8.
     */
    fun serve(entrada: BufferedReader, salida: OutputStream) {
        while (true) {
            val line = entrada.readLine() ?: break
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            val req = runCatching { compactJson.parseToJsonElement(trimmed).jsonObject }.getOrNull()
            if (req == null) {
                emit(salida, errorJson(null, "invalid_json", "No se pudo parsear la solicitud JSONL."))
                continue
            }
            val id = req["id"]
            val cmd = req["command"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val reqArgs = (req["args"] as? JsonObject) ?: buildJsonObject {}

            val response = try {
                runBlocking {
                    handleCommand(
                        id = id,
                        command = cmd,
                        args = reqArgs,
                        cfg = cfg,
                        assetsClient = assetsClient,
                        sdExe = sdExe,
                        modelsRoot = modelsRoot,
                        hardware = hardware,
                        ensureGateway = ensureGateway,
                    )
                }
            } catch (e: Exception) {
                errorJson(id, "worker_error", e.message ?: e.javaClass.simpleName)
            }
            emit(salida, response)
        }
    }

    private suspend fun handleCommand(
        id: JsonElement?,
        command: String,
        args: JsonObject,
        cfg: AppConfig,
        assetsClient: AssetsClient?,
        sdExe: Path?,
        modelsRoot: Path,
        hardware: binarios.PerfilHardware?,
        ensureGateway: suspend () -> LlmGateway,
    ): JsonObject {
        if (command == "worker.capabilities" || command == "version") {
            return okJson(
                id,
                buildJsonObject {
                    put("worker", "FunshiEngineAI")
                    put("version", AppVersion.actual)
                    put("assetsBridgeAvailable", assetsClient != null)
                    put("sdBinaryAvailable", sdExe != null)
                    putJsonArray("capabilities") {
                        add("pixel.agent")
                        add("pixel.diffusion")
                        add("pixel.hybrid")
                    }
                },
            )
        }

        val client = assetsClient
            ?: return errorJson(id, "missing_funshi_assets", "FunshiAssets no está disponible en registry/assets.json.")

        val mode = when (command) {
            "pixel.generate_agent" -> PixelGenerationMode.AGENT
            "pixel.generate_diffusion" -> PixelGenerationMode.DIFFUSION
            "pixel.generate_hybrid" -> PixelGenerationMode.HYBRID
            else -> return errorJson(id, "unknown_command", "Comando desconocido: $command")
        }

        val prompt = args["prompt"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val outputStr = args["output"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (prompt.isEmpty() || outputStr.isEmpty()) {
            return errorJson(id, "invalid_request", "Se requieren 'prompt' y 'output'.")
        }
        val outputPath = Path.of(outputStr).toAbsolutePath().normalize()
        val width = (args["width"]?.jsonPrimitive?.intOrNull ?: cfg.assets.defaultSize).coerceIn(8, 256)
        val height = (args["height"]?.jsonPrimitive?.intOrNull ?: width).coerceIn(8, 256)
        val palette = args["palette"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
            .ifEmpty {
                val preset = args["palettePreset"]?.jsonPrimitive?.contentOrNull ?: cfg.assets.defaultPalettePreset
                client.getPresetPalette(preset).colors
            }
        val spriteType = args["spriteType"]?.jsonPrimitive?.contentOrNull
            ?.let { raw -> PixelSpriteType.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } }
            ?: PixelSpriteType.ICON

        val needsLlm = mode == PixelGenerationMode.AGENT || mode == PixelGenerationMode.HYBRID
        val agent = if (needsLlm) {
            PixelArtAgent(ensureGateway(), client)
        } else null
        val diffusion = if (mode == PixelGenerationMode.DIFFUSION || mode == PixelGenerationMode.HYBRID) {
            DiffusionService(modelsRoot, client)
        } else null

        // Carpeta propia por pedido: los intermedios tienen nombres fijos
        // (sdxl_raw.png, canvas.png…), así dos pedidos no se pisan y la
        // carpeta del usuario queda sólo con el PNG pedido.
        Files.createDirectories(workRoot)
        val workDir = Files.createTempDirectory(workRoot, "pedido-")
        try {
            return generar(id, mode, prompt, outputPath, width, height, palette, spriteType, args, cfg, client, agent, diffusion, sdExe, hardware, workDir)
        } finally {
            borrarCarpeta(workDir)
        }
    }

    private suspend fun generar(
        id: JsonElement?,
        mode: PixelGenerationMode,
        prompt: String,
        outputPath: Path,
        width: Int,
        height: Int,
        palette: List<String>,
        spriteType: PixelSpriteType,
        args: JsonObject,
        cfg: AppConfig,
        client: AssetsClient,
        agent: PixelArtAgent?,
        diffusion: DiffusionService?,
        sdExe: Path?,
        hardware: binarios.PerfilHardware?,
        workDir: Path,
    ): JsonObject {
        val pipeline = HybridPixelPipeline(
            assets = client,
            agent = agent,
            diffusion = diffusion,
            sdExecutable = sdExe,
            config = cfg.assets,
            hardware = hardware,
        )
        val res = pipeline.execute(
            HybridPipelineRequest(
                mode = mode,
                prompt = prompt,
                width = width,
                height = height,
                palette = palette,
                spriteType = spriteType,
                isometric = args["isometric"]?.jsonPrimitive?.booleanOrNull ?: false,
                seed = args["seed"]?.jsonPrimitive?.longOrNull ?: -1L,
                removeBackground = args["removeBackground"]?.jsonPrimitive?.contentOrNull ?: "none",
                visionCapable = cfg.llm.mode == llm.config.LlmMode.REMOTE || cfg.llm.hfMmproj.isNotBlank(),
                useNativeTools = cfg.llm.mode == llm.config.LlmMode.REMOTE,
                workDir = workDir,
            ),
        )
        if (res.pngPath != outputPath) {
            outputPath.parent?.let { Files.createDirectories(it) }
            Files.copy(res.pngPath, outputPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
        return okJson(
            id,
            buildJsonObject {
                put("output", outputPath.toString())
                put("mode", mode.name.lowercase())
                put("width", width)
                put("height", height)
                putJsonArray("palette") { res.palette.forEach { add(it) } }
                res.licenseWarning?.let { put("licenseWarning", it) }
            },
        )
    }

    /** Borra la carpeta de trabajo de un pedido; si algo queda tomado, no es motivo para fallar. */
    private fun borrarCarpeta(dir: Path) {
        runCatching {
            Files.walk(dir).use { s -> s.sorted(Comparator.reverseOrder()).forEach { runCatching { Files.deleteIfExists(it) } } }
        }
    }

    private fun okJson(id: JsonElement?, result: JsonObject): JsonObject = buildJsonObject {
        if (id != null) put("id", id)
        put("ok", true)
        put("result", result)
    }

    private fun errorJson(id: JsonElement?, code: String, message: String): JsonObject = buildJsonObject {
        if (id != null) put("id", id)
        put("ok", false)
        putJsonObject("error") {
            put("code", code)
            put("message", message)
        }
    }

    private fun emit(salida: OutputStream, obj: JsonObject) {
        salida.write((compactJson.encodeToString(obj) + "\n").toByteArray(StandardCharsets.UTF_8))
        salida.flush()
    }
}
