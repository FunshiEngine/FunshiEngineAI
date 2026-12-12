package assets.diffusion

import assets.bridge.AssetsClient
import assets.bridge.PixelQuantizeResult
import assets.config.AssetsConfig
import binarios.PerfilHardware
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

/** Error tipado del motor local de difusión. */
class DiffusionException(
    val code: String,
    override val message: String,
    val retryable: Boolean = false,
    cause: Throwable? = null,
) : Exception(message, cause)

data class SdProcessResult(
    val exitCode: Int,
    val output: String,
)

/** Seam para ejecutar `stable-diffusion.cpp` (permite tests sin binario ni GPU real). */
interface SdProcessRunner {
    suspend fun run(executable: Path, args: List<String>, workDir: Path): SdProcessResult
}

/** Ejecutor real en proceso aislado (nunca JNI: un OOM o crash nativo no cierra la app). */
class JvmSdProcessRunner : SdProcessRunner {
    override suspend fun run(executable: Path, args: List<String>, workDir: Path): SdProcessResult =
        withContext(Dispatchers.IO) {
            Files.createDirectories(workDir)
            val cmd = listOf(executable.toAbsolutePath().normalize().toString()) + args
            val pb = ProcessBuilder(cmd).directory(workDir.toFile()).redirectErrorStream(true)
            val proc = try {
                pb.start()
            } catch (e: Exception) {
                throw DiffusionException("sd_spawn_failed", "No se pudo lanzar stable-diffusion.cpp: ${e.message}", cause = e)
            }
            // La salida se lee en otra corrutina: una lectura bloqueante no se entera
            // de la cancelación, así que cancelar el pedido no frenaba el proceso y
            // dejaba la GPU ocupada hasta que terminara solo.
            coroutineScope {
                val salida = async(Dispatchers.IO) {
                    proc.inputStream.bufferedReader().use { it.readText() }
                }
                try {
                    val out = salida.await()
                    val exit = runInterruptible { proc.waitFor() }
                    SdProcessResult(exit, out)
                } catch (e: CancellationException) {
                    // Al matar el proceso se cierra su salida y la lectura termina.
                    runCatching { proc.descendants().forEach { it.destroyForcibly() } }
                    runCatching { proc.destroyForcibly() }
                    throw e
                }
            }
        }
}

data class DiffusionRequest(
    val prompt: String,
    val negativePrompt: String = "3d render, realistic, blurry, smooth gradients, watermark",
    val seed: Long = -1L,
    val width: Int = 1024,
    val height: Int = 1024,
    val isometric: Boolean = false,
    val targetPalette: List<String>? = null,
    val maxColors: Int = 16,
    val removeBackground: String = "none",
    val downscaleFactor: Int = 8,
    val targetWidth: Int = 0,
    val targetHeight: Int = 0,
    val quantizeMethod: String = "cell_mode",
    val outputRawPng: Path,
    val outputPixelPng: Path,
)

data class DiffusionResult(
    val rawPng: Path,
    val pixelPng: Path,
    val quantized: PixelQuantizeResult,
    val commandArgs: List<String>,
    val licenseWarning: String?,
)

/** Regex del armado del prompt: se compilan una vez y no en cada generación. */
private val PIXEL_ART_TRIGGER = Regex("""(?i)\bpixel\s*art\b""")
private val ESPACIOS = Regex("""\s+""")

/**
 * Orquestador local de `Pixel Art XL` (SDXL 1.0 + VAE fp16-fix + LoRA + LCM opcional)
 * vía `stable-diffusion.cpp`, encadenado al post-procesado pixel-perfect de `FunshiEngineAssets`.
 */
class DiffusionService(
    private val modelsRoot: Path,
    private val assets: AssetsClient,
    private val runner: SdProcessRunner = JvmSdProcessRunner(),
) {

    /**
     * Construye los argumentos exactos de `sd` validando de forma fail-fast la presencia
     * del modelo base, el VAE fp16-fix obligatorio y el LoRA Pixel Art XL.
     */
    fun buildCommandArgs(
        config: AssetsConfig,
        request: DiffusionRequest,
        hardware: PerfilHardware? = null,
    ): Pair<List<String>, String?> {
        val baseFile = ImageModelCatalog.roleDir(modelsRoot, ImageModelRole.BASE).resolve(config.sdBaseModel)
        val vaeFile = ImageModelCatalog.roleDir(modelsRoot, ImageModelRole.VAE).resolve(config.sdVaeModel)
        val lorasDir = ImageModelCatalog.roleDir(modelsRoot, ImageModelRole.LORA)
        val loraFile = lorasDir.resolve(config.sdLoraModel)

        if (!Files.isRegularFile(baseFile)) {
            throw DiffusionException("missing_base_model", "Falta el modelo base SDXL: $baseFile")
        }
        if (!Files.isRegularFile(vaeFile)) {
            throw DiffusionException(
                "missing_vae",
                "Falta el VAE fijo ($vaeFile). Es obligatorio con SDXL Pixel Art XL para evitar imágenes negras en fp16.",
            )
        }
        if (!Files.isRegularFile(loraFile)) {
            throw DiffusionException("missing_lora", "Falta el LoRA Pixel Art XL: $loraFile")
        }

        val loraMeta = ImageModelCatalog.readLoraMetadata(lorasDir, config.sdLoraModel)
        val isV11 = loraMeta?.omitPixelArtTrigger == true || config.sdLoraModel.contains("v1.1", ignoreCase = true)
        val loraStem = config.sdLoraModel.removeSuffix(".safetensors")

        val lcmFile = lorasDir.resolve(config.sdLcmLoraModel)
        val lcmActivo = config.useLcm && Files.isRegularFile(lcmFile)
        val lcmStem = config.sdLcmLoraModel.removeSuffix(".safetensors")

        val cleanPrompt = request.prompt.trim().let { p ->
            if (isV11) p.replace(PIXEL_ART_TRIGGER, "").replace(ESPACIOS, " ").trim()
            else p
        }
        val isoPrefix = if (request.isometric) "isometric, " else ""
        val lcmTag = if (lcmActivo) " <lora:$lcmStem:1.0>" else ""
        val fullPrompt = "$isoPrefix$cleanPrompt <lora:$loraStem:${config.sdLoraStrength}>$lcmTag".trim()

        val steps = if (lcmActivo) config.sdSteps.coerceAtMost(12) else config.sdSteps.coerceAtLeast(16)
        val cfgScale = if (lcmActivo) config.sdCfgScale.coerceAtMost(2.5) else config.sdCfgScale

        val args = mutableListOf(
            "-m", baseFile.toAbsolutePath().normalize().toString(),
            "--vae", vaeFile.toAbsolutePath().normalize().toString(),
            "--lora-model-dir", lorasDir.toAbsolutePath().normalize().toString(),
            "-p", fullPrompt,
            "-n", request.negativePrompt,
            "-W", request.width.toString(),
            "-H", request.height.toString(),
            "--steps", steps.toString(),
            "--cfg-scale", cfgScale.toString(),
            "-o", request.outputRawPng.toAbsolutePath().normalize().toString(),
        )
        if (lcmActivo) {
            args.addAll(listOf("--sampling-method", "lcm"))
        }
        if (request.seed >= 0L) {
            args.addAll(listOf("-s", request.seed.toString()))
        }
        // Activar --vae-tiling si no hay GPU dedicada (integrada o CPU).
        val needsTiling = hardware == null ||
            hardware.gpus.isEmpty() ||
            hardware.gpus.all { it.integrada }
        if (needsTiling) {
            args.add("--vae-tiling")
        }

        val licenseWarn = if (loraMeta != null && !loraMeta.commercialUseAllowed) {
            "Aviso de licencia: ${loraMeta.fileName} (${loraMeta.license})."
        } else null
        return args to licenseWarn
    }

    suspend fun generate(
        sdExecutable: Path,
        config: AssetsConfig,
        request: DiffusionRequest,
        hardware: PerfilHardware? = null,
    ): DiffusionResult {
        if (!Files.isRegularFile(sdExecutable)) {
            throw DiffusionException("missing_sd_binary", "No se encontró el binario stable-diffusion.cpp en $sdExecutable")
        }
        val (args, licenseWarn) = buildCommandArgs(config, request, hardware)
        request.outputRawPng.parent?.let { Files.createDirectories(it) }
        request.outputPixelPng.parent?.let { Files.createDirectories(it) }

        val res = runner.run(sdExecutable, args, request.outputRawPng.parent ?: modelsRoot)
        if (res.exitCode != 0) {
            val outLower = res.output.lowercase()
            val code = if ("out of memory" in outLower || "cuda_error_out_of_memory" in outLower || "vram" in outLower) {
                "oom_vram"
            } else {
                "sd_failed"
            }
            throw DiffusionException(
                code = code,
                message = "stable-diffusion.cpp falló (código ${res.exitCode}): ${res.output.takeLast(400)}",
                retryable = code != "oom_vram",
            )
        }
        if (!Files.isRegularFile(request.outputRawPng)) {
            throw DiffusionException("missing_raw_output", "stable-diffusion.cpp terminó sin escribir ${request.outputRawPng}")
        }

        // Post-procesado pixel-perfect determinista vía FunshiEngineAssets (8x Nearest / CellMode).
        val quantized = assets.quantizeImage(
            inputPath = request.outputRawPng,
            outputPng = request.outputPixelPng,
            scaleFactor = if (request.targetWidth > 0 || request.targetHeight > 0) 0 else request.downscaleFactor,
            targetWidth = request.targetWidth,
            targetHeight = request.targetHeight,
            method = request.quantizeMethod,
            palette = request.targetPalette,
            maxColors = request.maxColors,
            removeBackground = request.removeBackground,
            includeGrid = true,
            includePixelData = true,
            overwrite = true,
        )
        return DiffusionResult(
            rawPng = request.outputRawPng,
            pixelPng = request.outputPixelPng,
            quantized = quantized,
            commandArgs = args,
            licenseWarning = licenseWarn,
        )
    }
}
