package assets.agent

import assets.bridge.AssetsClient
import assets.config.PixelSpriteType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.serialization.json.*
import llm.api.LlmChunk
import llm.api.LlmGateway
import llm.api.ToolSpec
import llm.config.ChatMessage
import llm.vision.ImagePrep
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

data class PixelAgentRequest(
    val prompt: String,
    val width: Int = 16,
    val height: Int = 16,
    val palette: List<String>,
    val spriteType: PixelSpriteType = PixelSpriteType.ICON,
    val stylePrompt: String = "",
    val referenceImagePath: Path? = null,
    val existingPixels: List<List<Int>>? = null,
    val visionCapable: Boolean = false,
    val useNativeTools: Boolean = true,
    val maxSteps: Int = 48,
    val workDir: Path,
)

sealed class PixelAgentEvent {
    data class Log(val step: Int, val message: String) : PixelAgentEvent()
    data class ToolCall(val step: Int, val toolName: String, val summary: String) : PixelAgentEvent()
    data class CanvasUpdated(
        val step: Int,
        val pixels: List<List<Int>>,
        val grid: List<String>,
        val pngPath: Path,
        val previewPath: Path?,
    ) : PixelAgentEvent()

    data class Finished(
        val step: Int,
        val session: PixelAgentSession,
        val pngPath: Path,
        val previewPath: Path?,
        val pixels: List<List<Int>>,
        val grid: List<String>,
    ) : PixelAgentEvent()

    data class Error(val message: String) : PixelAgentEvent()
}

data class PixelAgentSession(
    val id: String,
    val width: Int,
    val height: Int,
    val palette: List<String>,
    val spriteType: PixelSpriteType,
    val visionCapable: Boolean,
    val useNativeTools: Boolean,
    val workDir: Path,
    val messages: MutableList<ChatMessage>,
    var currentPixels: List<List<Int>>,
    var currentGrid: List<String>,
    var currentPngPath: Path,
    var currentPreviewPath: Path?,
)

/** Respuesta para las llamadas de una ronda que se cortó antes de ejecutarlas. */
internal const val LLAMADA_OMITIDA = "Omitida: la ronda terminó antes de ejecutarla."

/**
 * Agente pintor de pixel art en Kotlin puro (paradigma de dibujo por herramientas
 * sobre lienzo indexado con paleta fija).
 *
 * Delega todas las operaciones de dibujo y renderizado a [AssetsClient] (`FunshiAssets`),
 * garantizando paridad exacta con `FunshiEngineAssets` y `FunshiEngineCLI`.
 */
class PixelArtAgent(
    private val gateway: LlmGateway,
    private val assets: AssetsClient,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun generate(
        request: PixelAgentRequest,
        onEvent: suspend (PixelAgentEvent) -> Unit = {},
    ): PixelAgentSession {
        Files.createDirectories(request.workDir)
        val sessionId = UUID.randomUUID().toString().substring(0, 8)
        val outPng = request.workDir.resolve("sprite_${sessionId}.png")
        val previewPng = request.workDir.resolve("sprite_${sessionId}_preview.png")

        // Inicializar lienzo vacío o desde píxeles existentes vía FunshiAssets.
        val initial = assets.renderCanvas(
            outputPng = outPng,
            width = request.width,
            height = request.height,
            palette = request.palette,
            ops = buildJsonArray {},
            pixelData = request.existingPixels,
            previewOutput = previewPng,
            previewSize = 384,
            previewGrid = true,
            includeGrid = true,
            includePixelData = true,
        )

        val sysPrompt = buildSystemPrompt(request)
        val userImages = buildList<String> {
            if (request.visionCapable && request.referenceImagePath != null && Files.isRegularFile(request.referenceImagePath)) {
                runCatching { ImagePrep.dataUrl(ImagePrep.preparar(Files.readAllBytes(request.referenceImagePath))) }
                    .getOrNull()
                    ?.let { add(it) }
            }
        }
        val userIntro = buildString {
            appendLine("Pintá el siguiente sprite de pixel art: ${request.prompt}")
            if (request.existingPixels != null) {
                appendLine("\nLIENZO INICIAL (podés modificarlo o completarlo):")
                initial.grid.forEach { appendLine(it) }
            }
            appendLine("\nEmpezá bloqueando la silueta principal con formas o draw_ops, inspeccioná con view_canvas y llamá a finish al terminar.")
        }

        val session = PixelAgentSession(
            id = sessionId,
            width = request.width,
            height = request.height,
            palette = request.palette,
            spriteType = request.spriteType,
            visionCapable = request.visionCapable,
            useNativeTools = request.useNativeTools,
            workDir = request.workDir,
            messages = mutableListOf(
                ChatMessage("system", sysPrompt),
                ChatMessage("user", userIntro, images = userImages),
            ),
            currentPixels = initial.pixelData,
            currentGrid = initial.grid,
            currentPngPath = outPng,
            currentPreviewPath = previewPng,
        )

        runLoop(session, request.maxSteps, onEvent)
        return session
    }

    suspend fun refine(
        session: PixelAgentSession,
        instruction: String,
        maxSteps: Int = 24,
        onEvent: suspend (PixelAgentEvent) -> Unit = {},
    ): PixelAgentSession {
        val followUp = buildString {
            appendLine("El usuario pide modificar el sprite actual.")
            appendLine("\nESTADO ACTUAL DEL LIENZO (${session.width}x${session.height}):")
            session.currentGrid.forEach { appendLine(it) }
            appendLine("\nPEDIDO DEL USUARIO: $instruction")
            appendLine("Usá las herramientas de dibujo para aplicar los cambios y llamá a finish al terminar.")
        }
        val imgs = buildList<String> {
            val prev = session.currentPreviewPath
            if (session.visionCapable && prev != null && Files.isRegularFile(prev)) {
                runCatching { ImagePrep.dataUrl(ImagePrep.preparar(Files.readAllBytes(prev))) }.getOrNull()?.let { add(it) }
            }
        }
        session.messages.add(ChatMessage("user", followUp, images = imgs))
        runLoop(session, maxSteps, onEvent)
        return session
    }

    private suspend fun runLoop(
        session: PixelAgentSession,
        maxSteps: Int,
        onEvent: suspend (PixelAgentEvent) -> Unit,
    ) {
        val specs = buildToolSpecs(fullToolset = session.visionCapable)
        val clampedMax = maxSteps.coerceIn(4, 80)
        var step = 0
        var consecutiveErrors = 0

        onEvent(PixelAgentEvent.Log(0, "Agente iniciado (${session.width}x${session.height}, ${session.palette.size} colores)."))

        while (step < clampedMax) {
            step++
            val textBuf = StringBuilder()
            val toolCalls = mutableListOf<LlmChunk.ToolCall>()

            try {
                val toolsArg = if (session.useNativeTools) specs else null
                gateway.chatStream(session.messages, toolsArg).collect { chunk ->
                    when (chunk) {
                        is LlmChunk.Text -> textBuf.append(chunk.delta)
                        is LlmChunk.ToolCall -> toolCalls.add(chunk)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                onEvent(PixelAgentEvent.Error("Error del modelo: $msg"))
                throw e
            }

            val visibleText = textBuf.toString().trim()
            if (toolCalls.isEmpty() && !session.useNativeTools) {
                toolCalls.addAll(parsePromptToolCalls(visibleText))
            }

            if (toolCalls.isEmpty()) {
                if (visibleText.isNotEmpty()) {
                    session.messages.add(ChatMessage("assistant", visibleText))
                    onEvent(PixelAgentEvent.Log(step, visibleText.take(200)))
                }
                if (visibleText.contains("FINISH", ignoreCase = true) || step >= 3 && session.currentPixels.any { row -> row.any { it >= 0 } }) {
                    break
                }
                consecutiveErrors++
                if (consecutiveErrors >= 3) break
                session.messages.add(
                    ChatMessage(
                        "user",
                        "No invocaste ninguna herramienta de dibujo. Llamá a draw_ops, fill_rect, line, circle, outline o finish.",
                    ),
                )
                continue
            }

            // Registrar turno del asistente en historial.
            if (session.useNativeTools) {
                val tcJson = buildJsonArray {
                    toolCalls.forEach { tc ->
                        addJsonObject {
                            put("id", tc.id)
                            put("type", "function")
                            putJsonObject("function") {
                                put("name", tc.name)
                                put("arguments", tc.argsJson)
                            }
                        }
                    }
                }
                session.messages.add(ChatMessage("assistant", visibleText, toolCalls = tcJson))
            } else {
                session.messages.add(ChatMessage("assistant", visibleText))
            }

            var finished = false
            for ((index, tc) in toolCalls.withIndex()) {
                onEvent(PixelAgentEvent.ToolCall(step, tc.name, tc.argsJson.take(180)))
                val argsObj = parseArgsSafe(tc.argsJson)
                if (argsObj == null) {
                    consecutiveErrors++
                    val errText = "Error: argumentos JSON inválidos para ${tc.name}."
                    appendToolFeedback(session, tc, errText)
                    onEvent(PixelAgentEvent.Log(step, errText))
                    continue
                }

                when (tc.name) {
                    "finish" -> {
                        val note = argsObj["notes"]?.jsonPrimitive?.contentOrNull ?: "Sprite terminado."
                        appendToolFeedback(session, tc, "FINISHED: $note")
                        onEvent(PixelAgentEvent.Log(step, "Terminado: $note"))
                        finished = true
                    }

                    "view_canvas" -> {
                        val gridText = session.currentGrid.joinToString("\n")
                        appendToolFeedback(session, tc, "Lienzo actual (${session.width}x${session.height}):\n$gridText")
                        if (session.visionCapable) {
                            val prev = session.currentPreviewPath
                            if (prev != null && Files.isRegularFile(prev)) {
                                runCatching { ImagePrep.dataUrl(ImagePrep.preparar(Files.readAllBytes(prev))) }.getOrNull()?.let { url ->
                                    session.messages.add(
                                        ChatMessage(
                                            role = "user",
                                            content = "Vista previa ampliada del lienzo actual con grilla:",
                                            images = listOf(url),
                                        ),
                                    )
                                }
                            }
                        }
                        consecutiveErrors = 0
                    }

                    else -> {
                        val opsArray = toolCallToOps(tc.name, argsObj)
                        if (opsArray == null) {
                            consecutiveErrors++
                            val errText = "Error: herramienta desconocida '${tc.name}'."
                            appendToolFeedback(session, tc, errText)
                            onEvent(PixelAgentEvent.Log(step, errText))
                        } else {
                            try {
                                val rendered = assets.renderCanvas(
                                    outputPng = session.currentPngPath,
                                    width = session.width,
                                    height = session.height,
                                    palette = session.palette,
                                    ops = opsArray,
                                    pixelData = session.currentPixels,
                                    previewOutput = session.currentPreviewPath,
                                    previewSize = 384,
                                    previewGrid = true,
                                    includeGrid = true,
                                    includePixelData = true,
                                )
                                session.currentPixels = rendered.pixelData
                                session.currentGrid = rendered.grid
                                consecutiveErrors = 0
                                val okMsg = "Aplicadas ${rendered.opsApplied} operaciones en el lienzo."
                                appendToolFeedback(session, tc, okMsg)
                                onEvent(
                                    PixelAgentEvent.CanvasUpdated(
                                        step = step,
                                        pixels = rendered.pixelData,
                                        grid = rendered.grid,
                                        pngPath = session.currentPngPath,
                                        previewPath = session.currentPreviewPath,
                                    ),
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                consecutiveErrors++
                                val errText = "Error aplicando ${tc.name}: ${e.message}"
                                appendToolFeedback(session, tc, errText)
                                onEvent(PixelAgentEvent.Log(step, errText))
                            }
                        }
                    }
                }
                if (finished || consecutiveErrors >= 5) {
                    // En el protocolo nativo toda tool_call necesita su respuesta:
                    // si quedan llamadas sin atender, la API rechaza la petición
                    // siguiente, y refine() sigue con este mismo historial.
                    toolCalls.drop(index + 1).forEach { pendiente ->
                        if (session.useNativeTools) appendToolFeedback(session, pendiente, LLAMADA_OMITIDA)
                    }
                    break
                }
            }

            if (finished || consecutiveErrors >= 5) break
        }

        onEvent(
            PixelAgentEvent.Finished(
                step = step,
                session = session,
                pngPath = session.currentPngPath,
                previewPath = session.currentPreviewPath,
                pixels = session.currentPixels,
                grid = session.currentGrid,
            ),
        )
    }

    private fun appendToolFeedback(session: PixelAgentSession, tc: LlmChunk.ToolCall, text: String) {
        if (session.useNativeTools) {
            session.messages.add(
                ChatMessage(
                    role = "tool",
                    content = text,
                    toolCallId = tc.id,
                    toolName = tc.name,
                ),
            )
        } else {
            session.messages.add(ChatMessage("user", "Resultado de ${tc.name}: $text"))
        }
    }

    private fun parseArgsSafe(raw: String): JsonObject? = runCatching {
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        json.parseToJsonElement(cleaned).jsonObject
    }.getOrNull()

    internal fun parsePromptToolCalls(text: String): List<LlmChunk.ToolCall> {
        val out = mutableListOf<LlmChunk.ToolCall>()
        val regex = Regex("""```(?:tool_call|json)\s*(\{[\s\S]*?\})\s*```""")
        val matches = regex.findAll(text).toList()
        val candidates = if (matches.isNotEmpty()) {
            matches.map { it.groupValues[1] }
        } else {
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start >= 0 && end > start) listOf(text.substring(start, end + 1)) else emptyList()
        }
        candidates.forEachIndexed { idx, raw ->
            runCatching {
                val obj = json.parseToJsonElement(raw).jsonObject
                val name = (obj["tool"] ?: obj["name"])?.jsonPrimitive?.contentOrNull ?: return@runCatching
                val args = (obj["arguments"] ?: obj["args"])?.let { it.toString() } ?: "{}"
                out.add(LlmChunk.ToolCall(id = "prompt_$idx", name = name, argsJson = args))
            }
        }
        return out
    }

    internal fun toolCallToOps(name: String, args: JsonObject): JsonArray? = when (name) {
        "draw_ops" -> args["ops"] as? JsonArray ?: buildJsonArray {}
        "draw_pixel", "draw_pixels", "fill_rect", "fill_row", "fill_column",
        "draw_line", "draw_circle", "draw_ellipse", "draw_triangle",
        "draw_rotated_rect", "flood_fill", "noise_fill_rect", "noise_fill_circle",
        "voronoi_fill", "outline", "mirror" -> buildJsonArray {
            addJsonObject {
                put("op", name)
                args.forEach { (k, v) -> put(k, v) }
            }
        }
        else -> null
    }

    internal fun buildSystemPrompt(req: PixelAgentRequest): String {
        val typeHint = when (req.spriteType) {
            PixelSpriteType.BLOCK -> "BLOQUE / TILE: rellená TODOS los píxeles sin transparencia (-1). Debe quedar tileable."
            PixelSpriteType.ICON -> "ÍCONO DE ÍTEM: dibujá el objeto centrado sobre fondo transparente (-1), silueta clara y contorno nítido."
            PixelSpriteType.CHARACTER -> "PERSONAJE: silueta reconocible sobre fondo transparente (-1), con margen transparente en los bordes."
            PixelSpriteType.FREEFORM -> "LIBRE: usá fondo transparente (-1) para objetos/personajes o lienzo completo para escenas/texturas."
        }
        val paletteText = req.palette.mapIndexed { i, hex -> "  $i: $hex" }.joinToString("\n")
        return buildString {
            appendLine("Sos un artista de pixel art para videojuegos 2D. Pintás usando herramientas deterministas sobre un lienzo discreto.")
            if (req.stylePrompt.isNotBlank()) appendLine("Estilo: ${req.stylePrompt}")
            appendLine("Lienzo: ${req.width}x${req.height} píxeles (x=0..${req.width - 1}, y=0..${req.height - 1}, y=0 arriba).")
            appendLine("Tipo de sprite: $typeHint")
            appendLine("Paleta (usá sólo estos índices; -1 = transparente):")
            appendLine(paletteText)
            appendLine("Consejos: usá draw_ops para enviar varias primitivas juntas en un paso, aprovechá mirror/outline cuando convenga, inspeccioná con view_canvas y cerrá llamando a finish.")
            if (!req.useNativeTools) {
                appendLine("Formato de llamada a herramienta (un bloque por llamada):")
                appendLine("```tool_call")
                appendLine("""{"tool":"draw_ops","arguments":{"ops":[{"op":"fill_rect","x1":2,"y1":2,"x2":13,"y2":13,"color":1}]}}""")
                appendLine("```")
            }
        }
    }

    internal fun buildToolSpecs(fullToolset: Boolean): List<ToolSpec> {
        val base = mutableListOf(
            ToolSpec(
                name = "draw_ops",
                description = "Aplica un lote ordenado de operaciones de dibujo en el lienzo (pixel, pixels, fill_rect, fill_row, fill_column, line, circle, ellipse, triangle, rotated_rect, flood_fill, noise_rect, noise_circle, voronoi, outline, mirror).",
                parametersSchema = """{"type":"object","properties":{"ops":{"type":"array","items":{"type":"object"}}},"required":["ops"]}""",
            ),
            ToolSpec(
                name = "fill_rect",
                description = "Rellena un rectángulo (x1,y1)-(x2,y2) con el índice de color.",
                parametersSchema = """{"type":"object","properties":{"x1":{"type":"integer"},"y1":{"type":"integer"},"x2":{"type":"integer"},"y2":{"type":"integer"},"color":{"type":"integer"}},"required":["x1","y1","x2","y2","color"]}""",
            ),
            ToolSpec(
                name = "draw_line",
                description = "Dibuja una línea Bresenham de 1 px entre (x1,y1) y (x2,y2).",
                parametersSchema = """{"type":"object","properties":{"x1":{"type":"integer"},"y1":{"type":"integer"},"x2":{"type":"integer"},"y2":{"type":"integer"},"color":{"type":"integer"}},"required":["x1","y1","x2","y2","color"]}""",
            ),
            ToolSpec(
                name = "draw_pixels",
                description = "Pinta una lista de píxeles individuales [{x,y,color}].",
                parametersSchema = """{"type":"object","properties":{"points":{"type":"array","items":{"type":"object","properties":{"x":{"type":"integer"},"y":{"type":"integer"},"color":{"type":"integer"}},"required":["x","y","color"]}}},"required":["points"]}""",
            ),
            ToolSpec(
                name = "outline",
                description = "Agrega un contorno automático de 1 px alrededor de los píxeles opacos.",
                parametersSchema = """{"type":"object","properties":{"color":{"type":"integer"},"diagonals":{"type":"boolean"}},"required":["color"]}""",
            ),
            ToolSpec(
                name = "view_canvas",
                description = "Inspecciona el estado actual del lienzo (grilla ASCII y vista previa con grilla si el modelo tiene visión).",
                parametersSchema = """{"type":"object","properties":{}}""",
            ),
            ToolSpec(
                name = "finish",
                description = "Marca el sprite como terminado.",
                parametersSchema = """{"type":"object","properties":{"notes":{"type":"string"}}}""",
            ),
        )
        if (fullToolset) {
            base.addAll(
                listOf(
                    ToolSpec(
                        name = "draw_circle",
                        description = "Dibuja un círculo relleno o de contorno.",
                        parametersSchema = """{"type":"object","properties":{"cx":{"type":"integer"},"cy":{"type":"integer"},"radius":{"type":"integer"},"color":{"type":"integer"},"fill":{"type":"boolean"}},"required":["cx","cy","radius","color"]}""",
                    ),
                    ToolSpec(
                        name = "draw_ellipse",
                        description = "Dibuja una elipse rellena o de contorno.",
                        parametersSchema = """{"type":"object","properties":{"cx":{"type":"integer"},"cy":{"type":"integer"},"rx":{"type":"integer"},"ry":{"type":"integer"},"color":{"type":"integer"},"fill":{"type":"boolean"}},"required":["cx","cy","rx","ry","color"]}""",
                    ),
                    ToolSpec(
                        name = "draw_triangle",
                        description = "Dibuja un triángulo relleno.",
                        parametersSchema = """{"type":"object","properties":{"x1":{"type":"integer"},"y1":{"type":"integer"},"x2":{"type":"integer"},"y2":{"type":"integer"},"x3":{"type":"integer"},"y3":{"type":"integer"},"color":{"type":"integer"}},"required":["x1","y1","x2","y2","x3","y3","color"]}""",
                    ),
                    ToolSpec(
                        name = "noise_fill_rect",
                        description = "Rellena un rectángulo con ruido determinista entre varios colores de paleta.",
                        parametersSchema = """{"type":"object","properties":{"x1":{"type":"integer"},"y1":{"type":"integer"},"x2":{"type":"integer"},"y2":{"type":"integer"},"colors":{"type":"array","items":{"type":"integer"}},"seed":{"type":"integer"},"scale":{"type":"number"}},"required":["x1","y1","x2","y2","colors"]}""",
                    ),
                    ToolSpec(
                        name = "voronoi_fill",
                        description = "Rellena un rectángulo con celdas de Voronoi (piedra, adoquines, texturas orgánicas).",
                        parametersSchema = """{"type":"object","properties":{"x1":{"type":"integer"},"y1":{"type":"integer"},"x2":{"type":"integer"},"y2":{"type":"integer"},"colors":{"type":"array","items":{"type":"integer"}},"numPoints":{"type":"integer"},"seed":{"type":"integer"}},"required":["x1","y1","x2","y2","colors"]}""",
                    ),
                    ToolSpec(
                        name = "mirror",
                        description = "Espeja la mitad izquierda/superior sobre la otra mitad (axis: horizontal|vertical).",
                        parametersSchema = """{"type":"object","properties":{"axis":{"type":"string"},"onlyEmpty":{"type":"boolean"}},"required":["axis"]}""",
                    ),
                ),
            )
        }
        return base
    }
}
