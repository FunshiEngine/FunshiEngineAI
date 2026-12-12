package assets.pipeline

import assets.agent.PixelAgentEvent
import assets.agent.PixelAgentRequest
import assets.agent.PixelAgentSession
import assets.agent.PixelArtAgent
import assets.bridge.AssetsClient
import assets.config.AssetsConfig
import assets.config.PixelGenerationMode
import assets.config.PixelSpriteType
import assets.diffusion.DiffusionRequest
import assets.diffusion.DiffusionService
import binarios.PerfilHardware
import java.nio.file.Files
import java.nio.file.Path

data class HybridPipelineRequest(
    val mode: PixelGenerationMode,
    val prompt: String,
    val width: Int = 32,
    val height: Int = 32,
    val palette: List<String>,
    val spriteType: PixelSpriteType = PixelSpriteType.ICON,
    val stylePrompt: String = "",
    val sourceImagePath: Path? = null,
    val isometric: Boolean = false,
    val seed: Long = -1L,
    val removeBackground: String = "none",
    val visionCapable: Boolean = false,
    val useNativeTools: Boolean = true,
    val workDir: Path,
)

data class HybridPipelineResult(
    val pngPath: Path,
    val previewPath: Path?,
    val palette: List<String>,
    val pixels: List<List<Int>>,
    val grid: List<String>,
    val session: PixelAgentSession?,
    val licenseWarning: String?,
)

/** Colores al cuantizar sin paleta: el mismo valor por defecto que usa FunshiAssets. */
internal const val DEFAULT_MAX_COLORS = 16

/**
 * Cantidad de colores para cuantizar. Sin paleta ("extraer de la imagen") antes salía
 * con 4 colores porque `0.coerceIn(4, 32)` da 4.
 */
internal fun maxColorsFor(palette: List<String>): Int =
    if (palette.isEmpty()) DEFAULT_MAX_COLORS else palette.size.coerceIn(4, 32)

/** Resolución para `sd` y si el lienzo pedido sale de dividirla por el factor de la config. */
internal data class SdResolution(val width: Int, val height: Int, val exactFactor: Boolean)

private const val SD_TARGET_AREA = 1024.0 * 1024.0
private const val SD_MIN_SIDE = 512
private const val SD_MAX_SIDE = 2048

/**
 * Elige la resolución de SDXL con la misma relación de aspecto que el lienzo: lados
 * múltiplos de 64 y un área cercana a 1 MP. Antes `sd` generaba siempre 1024×1024 y un
 * pedido de 32×64 se cuantizaba estirado.
 */
internal fun sdResolutionFor(targetWidth: Int, targetHeight: Int, downscaleFactor: Int): SdResolution {
    val w = targetWidth.coerceAtLeast(1)
    val h = targetHeight.coerceAtLeast(1)
    val nativeW = w * downscaleFactor
    val nativeH = h * downscaleFactor
    val nativeArea = nativeW.toDouble() * nativeH
    if (downscaleFactor > 0 && nativeW % 64 == 0 && nativeH % 64 == 0 &&
        nativeW in SD_MIN_SIDE..SD_MAX_SIDE && nativeH in SD_MIN_SIDE..SD_MAX_SIDE &&
        nativeArea in SD_TARGET_AREA * 0.5..SD_TARGET_AREA * 1.6
    ) {
        return SdResolution(nativeW, nativeH, exactFactor = true)
    }
    val aspect = w.toDouble() / h
    fun side(ideal: Double) = (Math.round(ideal / 64.0).toInt() * 64).coerceIn(SD_MIN_SIDE, SD_MAX_SIDE)
    return SdResolution(
        width = side(Math.sqrt(SD_TARGET_AREA * aspect)),
        height = side(Math.sqrt(SD_TARGET_AREA / aspect)),
        exactFactor = false,
    )
}

/**
 * Orquesta los 4 modos de generación de Pixel Art:
 *  - [PixelGenerationMode.AGENT]: agente pintor directo sobre FunshiAssets.
 *  - [PixelGenerationMode.DIFFUSION]: Pixel Art XL (`sd.cpp`) + downscale 8x/cuantización.
 *  - [PixelGenerationMode.HYBRID]: difusión rápida -> paleta + cuantización -> refinado por agente.
 *  - [PixelGenerationMode.FROM_IMAGE]: foto/imagen -> paleta + cuantización -> lienzo editable.
 */
class HybridPixelPipeline(
    private val assets: AssetsClient,
    private val agent: PixelArtAgent?,
    private val diffusion: DiffusionService?,
    private val sdExecutable: Path?,
    private val config: AssetsConfig,
    private val hardware: PerfilHardware? = null,
) {
    suspend fun execute(
        req: HybridPipelineRequest,
        onEvent: suspend (PixelAgentEvent) -> Unit = {},
    ): HybridPipelineResult {
        Files.createDirectories(req.workDir)

        return when (req.mode) {
            PixelGenerationMode.AGENT -> {
                val ag = requireNotNull(agent) { "El agente LLM no está listo." }
                val session = ag.generate(
                    PixelAgentRequest(
                        prompt = req.prompt,
                        width = req.width,
                        height = req.height,
                        palette = req.palette,
                        spriteType = req.spriteType,
                        stylePrompt = req.stylePrompt,
                        referenceImagePath = req.sourceImagePath,
                        visionCapable = req.visionCapable,
                        useNativeTools = req.useNativeTools,
                        maxSteps = config.maxAgentSteps,
                        workDir = req.workDir,
                    ),
                    onEvent = onEvent,
                )
                HybridPipelineResult(
                    pngPath = session.currentPngPath,
                    previewPath = session.currentPreviewPath,
                    palette = session.palette,
                    pixels = session.currentPixels,
                    grid = session.currentGrid,
                    session = session,
                    licenseWarning = null,
                )
            }

            PixelGenerationMode.DIFFUSION -> {
                val diff = requireNotNull(diffusion) { "El motor de difusión no está configurado." }
                val exe = requireNotNull(sdExecutable) { "No se encontró el binario stable-diffusion.cpp." }
                onEvent(PixelAgentEvent.Log(0, "Generando con Pixel Art XL (stable-diffusion.cpp)..."))
                val rawOut = req.workDir.resolve("sdxl_raw.png")
                val pxOut = req.workDir.resolve("sdxl_pixel.png")
                val sd = sdResolutionFor(req.width, req.height, config.downscaleFactor)
                val res = diff.generate(
                    sdExecutable = exe,
                    config = config,
                    request = DiffusionRequest(
                        prompt = req.prompt,
                        seed = req.seed,
                        width = sd.width,
                        height = sd.height,
                        isometric = req.isometric,
                        targetPalette = req.palette.ifEmpty { null },
                        maxColors = maxColorsFor(req.palette),
                        removeBackground = req.removeBackground,
                        downscaleFactor = config.downscaleFactor,
                        // Si el lienzo es justo la imagen de sd dividida por el factor, se
                        // reduce por factor (más nítido); si no, a la medida pedida.
                        targetWidth = if (sd.exactFactor) 0 else req.width,
                        targetHeight = if (sd.exactFactor) 0 else req.height,
                        quantizeMethod = config.quantizeMethod,
                        outputRawPng = rawOut,
                        outputPixelPng = pxOut,
                    ),
                    hardware = hardware,
                )
                val finalPalette = res.quantized.palette.ifEmpty { req.palette }
                onEvent(
                    PixelAgentEvent.CanvasUpdated(
                        step = 1,
                        pixels = res.quantized.pixelData,
                        grid = res.quantized.grid,
                        pngPath = pxOut,
                        previewPath = null,
                    ),
                )
                HybridPipelineResult(
                    pngPath = pxOut,
                    previewPath = rawOut,
                    palette = finalPalette,
                    pixels = res.quantized.pixelData,
                    grid = res.quantized.grid,
                    session = null,
                    licenseWarning = res.licenseWarning,
                )
            }

            PixelGenerationMode.HYBRID -> {
                val diff = requireNotNull(diffusion) { "El motor de difusión no está configurado." }
                val exe = requireNotNull(sdExecutable) { "No se encontró el binario stable-diffusion.cpp." }
                val ag = requireNotNull(agent) { "El agente LLM no está listo." }

                onEvent(PixelAgentEvent.Log(0, "Paso 1/2: generando concepto base con Pixel Art XL..."))
                val rawOut = req.workDir.resolve("hybrid_raw.png")
                val quantOut = req.workDir.resolve("hybrid_quant.png")
                val sd = sdResolutionFor(req.width, req.height, config.downscaleFactor)
                val diffRes = diff.generate(
                    sdExecutable = exe,
                    config = config,
                    request = DiffusionRequest(
                        prompt = req.prompt,
                        seed = req.seed,
                        width = sd.width,
                        height = sd.height,
                        isometric = req.isometric,
                        targetPalette = req.palette.ifEmpty { null },
                        maxColors = maxColorsFor(req.palette),
                        removeBackground = req.removeBackground,
                        downscaleFactor = 0,
                        targetWidth = req.width,
                        targetHeight = req.height,
                        quantizeMethod = config.quantizeMethod,
                        outputRawPng = rawOut,
                        outputPixelPng = quantOut,
                    ),
                    hardware = hardware,
                )
                val usedPalette = diffRes.quantized.palette.ifEmpty { req.palette }
                onEvent(PixelAgentEvent.Log(1, "Paso 2/2: refinando bordes y detalles con el agente pintor..."))
                val session = ag.generate(
                    PixelAgentRequest(
                        prompt = "Refiná y limpiá este sprite base siguiendo el pedido: ${req.prompt}",
                        width = req.width,
                        height = req.height,
                        palette = usedPalette,
                        spriteType = req.spriteType,
                        stylePrompt = req.stylePrompt,
                        referenceImagePath = rawOut,
                        existingPixels = diffRes.quantized.pixelData,
                        visionCapable = req.visionCapable,
                        useNativeTools = req.useNativeTools,
                        maxSteps = (config.maxAgentSteps / 2).coerceAtLeast(12),
                        workDir = req.workDir,
                    ),
                    onEvent = onEvent,
                )
                HybridPipelineResult(
                    pngPath = session.currentPngPath,
                    previewPath = session.currentPreviewPath,
                    palette = session.palette,
                    pixels = session.currentPixels,
                    grid = session.currentGrid,
                    session = session,
                    licenseWarning = diffRes.licenseWarning,
                )
            }

            PixelGenerationMode.FROM_IMAGE -> {
                val src = requireNotNull(req.sourceImagePath) { "Seleccioná una imagen origen." }
                onEvent(PixelAgentEvent.Log(0, "Cuantizando imagen a ${req.width}x${req.height}..."))
                val outPng = req.workDir.resolve("from_image.png")
                val quant = assets.quantizeImage(
                    inputPath = src,
                    outputPng = outPng,
                    targetWidth = req.width,
                    targetHeight = req.height,
                    method = "box",
                    palette = req.palette.ifEmpty { null },
                    maxColors = maxColorsFor(req.palette),
                    removeBackground = req.removeBackground,
                    includeGrid = true,
                    includePixelData = true,
                )
                val finalPalette = quant.palette.ifEmpty { req.palette }
                onEvent(
                    PixelAgentEvent.CanvasUpdated(
                        step = 1,
                        pixels = quant.pixelData,
                        grid = quant.grid,
                        pngPath = outPng,
                        previewPath = null,
                    ),
                )
                HybridPipelineResult(
                    pngPath = outPng,
                    previewPath = null,
                    palette = finalPalette,
                    pixels = quant.pixelData,
                    grid = quant.grid,
                    session = null,
                    licenseWarning = null,
                )
            }
        }
    }
}
