package rag.assets

import assets.agent.PixelArtAgent
import assets.bridge.AssetsClient
import assets.bridge.JsonlAssetsBridge
import assets.config.PixelGenerationMode
import assets.config.PixelSpriteType
import assets.diffusion.DiffusionService
import assets.pipeline.HybridPipelineRequest
import assets.pipeline.HybridPixelPipeline
import binarios.DescriptorStableDiffusion
import binarios.DetectorHardware
import binarios.GestorBinario
import binarios.Plataforma
import binarios.SistemaReal
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import llm.api.LlmGateway
import llm.provider.CredentialStore
import llm.service.LlmService
import rag.config.AppConfig
import rag.config.AppPaths
import rag.config.FunshiEcosystemRegistry
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * Worker headless JSONL de FunshiEngineAI (`FunshiEngineAI --asset-worker`).
 *
 * Permite que `FunshiEngineCLI` o `FunshiEngineAssets` (compilado con
 * `FUNSHI_ASSETS_ENABLE_AI=ON`) descubran `registry/ai.json` y deleguen
 * generación de pixel art con IA sin levantar Compose/Swing.
 */
object AssetWorkerMain {
    private val compactJson = Json { ignoreUnknownKeys = true; prettyPrint = false }

    fun run(args: Array<String> = emptyArray()): Int {
        val cfg = AppConfig.loadOrCreate()
        val creds = CredentialStore.inHome(AppPaths.home)
        val assetsExe = FunshiEcosystemRegistry.discoverFunshiAssets(
            funshiHome = AppPaths.funshiHome,
            configuredPath = cfg.assets.funshiAssetsPath,
        )
        val assetsBridge = assetsExe?.let {
            AssetsClient(JsonlAssetsBridge(it, funshiHome = AppPaths.funshiHome, noRegister = true))
        }

        val hardware = runCatching { DetectorHardware(SistemaReal, Plataforma.actual()).detectar() }.getOrNull()
        val sdExe = resolveSdExecutable(cfg)
        val modelsRoot = AppPaths.resolve(cfg.assets.imageModelsDir)

        var llmService: LlmService? = null
        var llmGateway: LlmGateway? = null
        val reader = BufferedReader(InputStreamReader(System.`in`, StandardCharsets.UTF_8))

        try {
            while (true) {
                val line = reader.readLine() ?: break
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue

                val req = runCatching { compactJson.parseToJsonElement(trimmed).jsonObject }.getOrNull()
                if (req == null) {
                    emit(errorJson(null, "invalid_json", "No se pudo parsear la solicitud JSONL."))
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
                            assetsClient = assetsBridge,
                            sdExe = sdExe,
                            modelsRoot = modelsRoot,
                            hardware = hardware,
                            ensureGateway = {
                                llmGateway ?: run {
                                    val svc = llmService ?: LlmService({ cfg.llm }, AppPaths.home, creds).also {
                                        llmService = it
                                    }
                                    svc.start(onStatus = {}).also { llmGateway = it }
                                }
                            },
                        )
                    }
                } catch (e: Exception) {
                    errorJson(id, "worker_error", e.message ?: e.javaClass.simpleName)
                }
                emit(response)
            }
        } finally {
            runCatching { assetsBridge?.close() }
            runCatching { llmService?.stop() }
        }
        return 0
    }

    private fun resolveSdExecutable(cfg: AppConfig): Path? {
        cfg.assets.sdBinaryPath.trim().takeIf { it.isNotEmpty() }?.let { raw ->
            val p = runCatching { Path.of(raw) }.getOrNull()
            if (p != null && Files.isRegularFile(p)) return p
        }
        val gestor = GestorBinario(DescriptorStableDiffusion, AppPaths.resolve("bin/sd"))
        return gestor.registro().activa?.let { gestor.ruta(it) }?.takeIf { Files.isRegularFile(it) }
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
                    put("version", "1.2.0")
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

        val workDir = outputPath.parent ?: Files.createTempDirectory("funshi_ai_worker")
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

    private fun emit(obj: JsonObject) {
        println(compactJson.encodeToString(obj))
        System.out.flush()
    }
}
