package rag.assets

import assets.bridge.AssetsExecutor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.*
import llm.api.LlmChunk
import llm.api.LlmGateway
import llm.api.ToolSpec
import llm.config.ChatMessage
import java.nio.file.Files
import java.nio.file.Path

/** PNG mínimo válido de 1x1 (lo justo para que "es un PNG" sea cierto). */
internal val PNG_1X1: ByteArray = byteArrayOf(
    0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
)

/**
 * FunshiAssets en memoria: `pixel.render` escribe un PNG en `output` y
 * devuelve una grilla fija; `pixel.palette` devuelve un preset. Guarda cada
 * llamada para poder revisarla.
 */
internal class FunshiAssetsEnMemoria : AssetsExecutor {
    val llamadas = mutableListOf<Pair<String, JsonObject>>()

    override suspend fun call(command: String, args: JsonObject): JsonObject {
        llamadas.add(command to args)
        return when (command) {
            "pixel.render" -> {
                val out = Path.of(args["output"]!!.jsonPrimitive.content)
                out.parent?.let { Files.createDirectories(it) }
                Files.write(out, PNG_1X1)
                buildJsonObject {
                    put("output", out.toString())
                    put("width", args["width"]?.jsonPrimitive?.intOrNull ?: 4)
                    put("height", args["height"]?.jsonPrimitive?.intOrNull ?: 4)
                    put("opsApplied", (args["ops"] as? JsonArray)?.size ?: 0)
                    put("palette", args["palette"] ?: buildJsonArray { add("#000000") })
                    putJsonArray("grid") { listOf("....", ".11.", ".11.", "....").forEach { add(it) } }
                    putJsonArray("pixelData") {
                        repeat(4) { addJsonArray { repeat(4) { add(-1) } } }
                    }
                }
            }
            "pixel.palette" -> buildJsonObject {
                putJsonArray("colors") { add("#181425"); add("#e43b44"); add("#ffffff") }
            }
            else -> buildJsonObject {}
        }
    }
}

/** LLM con guion: cada llamada a [chatStream] entrega el turno siguiente. */
internal class GatewayConGuion(private val turnos: List<List<LlmChunk>>) : LlmGateway {
    var llamadas = 0
        private set

    override fun chatStream(messages: List<ChatMessage>, tools: List<ToolSpec>?): Flow<LlmChunk> = flow {
        val chunks = turnos.getOrElse(llamadas) { listOf(LlmChunk.Text("listo")) }
        llamadas++
        chunks.forEach { emit(it) }
    }
}

/** Guion del agente pintor: dibuja un rectángulo y termina. */
internal fun guionDibujarYTerminar() = GatewayConGuion(
    listOf(
        listOf(
            LlmChunk.ToolCall(
                id = "c1",
                name = "draw_ops",
                argsJson = """{"ops":[{"op":"fill_rect","x1":1,"y1":1,"x2":2,"y2":2,"color":1}]}""",
            ),
        ),
        listOf(LlmChunk.ToolCall(id = "c2", name = "finish", argsJson = """{"notes":"Listo"}""")),
    ),
)
