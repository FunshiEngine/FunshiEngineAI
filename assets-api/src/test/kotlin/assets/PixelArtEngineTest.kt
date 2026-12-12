package assets

import assets.agent.PixelAgentEvent
import assets.agent.PixelAgentRequest
import assets.agent.PixelArtAgent
import assets.bridge.AssetsClient
import assets.bridge.AssetsExecutor
import assets.config.AssetsConfig
import assets.config.PixelGenerationMode
import assets.config.PixelSpriteType
import assets.diffusion.DiffusionException
import assets.diffusion.DiffusionRequest
import assets.diffusion.DiffusionService
import assets.diffusion.ImageModelCatalog
import assets.diffusion.ImageModelRole
import assets.diffusion.SdProcessResult
import assets.diffusion.SdProcessRunner
import assets.pipeline.HybridPipelineRequest
import assets.pipeline.HybridPixelPipeline
import assets.pipeline.SdResolution
import assets.pipeline.maxColorsFor
import assets.pipeline.sdResolutionFor
import binarios.Gpu
import binarios.PerfilHardware
import binarios.VendorGpu
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import llm.api.LlmChunk
import llm.api.LlmGateway
import llm.api.ToolSpec
import llm.config.ChatMessage
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class PixelArtEngineTest {

    private class FakeAssetsExecutor : AssetsExecutor {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        var lastGrid = listOf("....", ".11.", ".11.", "....")
        var lastPixels = listOf(
            listOf(-1, -1, -1, -1),
            listOf(-1, 1, 1, -1),
            listOf(-1, 1, 1, -1),
            listOf(-1, -1, -1, -1),
        )

        override suspend fun call(command: String, args: JsonObject): JsonObject {
            calls.add(command to args)
            return when (command) {
                "pixel.render" -> {
                    val out = Path.of(args["output"]!!.jsonPrimitive.content)
                    out.parent?.let { Files.createDirectories(it) }
                    Files.write(out, byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
                    buildJsonObject {
                        put("output", out.toString())
                        put("width", args["width"]?.jsonPrimitive?.intOrNull ?: 4)
                        put("height", args["height"]?.jsonPrimitive?.intOrNull ?: 4)
                        put("opsApplied", (args["ops"] as? JsonArray)?.size ?: 0)
                        put("palette", args["palette"] ?: buildJsonArray { add("#000000"); add("#ffffff") })
                        putJsonArray("grid") { lastGrid.forEach { add(it) } }
                        putJsonArray("pixelData") {
                            lastPixels.forEach { r -> addJsonArray { r.forEach { add(it) } } }
                        }
                    }
                }
                "pixel.quantize" -> {
                    val out = Path.of(args["output"]!!.jsonPrimitive.content)
                    out.parent?.let { Files.createDirectories(it) }
                    Files.write(out, byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
                    buildJsonObject {
                        put("input", args["input"]!!.jsonPrimitive.content)
                        put("output", out.toString())
                        put("width", 16)
                        put("height", 16)
                        putJsonArray("palette") { add("#181425"); add("#e43b44") }
                        putJsonArray("grid") { lastGrid.forEach { add(it) } }
                        putJsonArray("pixelData") {
                            lastPixels.forEach { r -> addJsonArray { r.forEach { add(it) } } }
                        }
                    }
                }
                else -> buildJsonObject {}
            }
        }
    }

    private class ScriptedGateway(private val turns: List<List<LlmChunk>>) : LlmGateway {
        private var idx = 0
        override fun chatStream(messages: List<ChatMessage>, tools: List<ToolSpec>?): Flow<LlmChunk> = flow {
            val chunks = turns.getOrElse(idx) { listOf(LlmChunk.Text("done")) }
            idx++
            chunks.forEach { emit(it) }
        }
    }

    private fun writeFakeSafetensors(file: Path) {
        file.parent?.let { Files.createDirectories(it) }
        val header = """{"__metadata__":{"format":"pt"}}""".toByteArray(StandardCharsets.UTF_8)
        val buf = ByteBuffer.allocate(8 + header.size + 16).order(ByteOrder.LITTLE_ENDIAN)
        buf.putLong(header.size.toLong())
        buf.put(header)
        Files.write(file, buf.array())
    }

    @Test
    fun `agente pintor ejecuta tool calls nativas y soporta refinado por chat`(@TempDir tmp: Path) = runBlocking {
        val fakeAssets = FakeAssetsExecutor()
        val client = AssetsClient(fakeAssets)
        val gw = ScriptedGateway(
            listOf(
                listOf(
                    LlmChunk.ToolCall(
                        id = "c1",
                        name = "draw_ops",
                        argsJson = """{"ops":[{"op":"fill_rect","x1":1,"y1":1,"x2":2,"y2":2,"color":1}]}""",
                    ),
                ),
                listOf(LlmChunk.ToolCall(id = "c2", name = "finish", argsJson = """{"notes":"Listo"}""")),
                // Turno de refinado por chat
                listOf(LlmChunk.ToolCall(id = "c3", name = "outline", argsJson = """{"color":0}""")),
                listOf(LlmChunk.ToolCall(id = "c4", name = "finish", argsJson = """{"notes":"Borde aplicado"}""")),
            ),
        )
        val agent = PixelArtAgent(gw, client)
        val events = mutableListOf<PixelAgentEvent>()
        val session = agent.generate(
            PixelAgentRequest(
                prompt = "bloque de piedra",
                width = 4,
                height = 4,
                palette = listOf("#181425", "#8b9bb4"),
                spriteType = PixelSpriteType.BLOCK,
                visionCapable = false,
                useNativeTools = true,
                workDir = tmp,
            ),
        ) { events.add(it) }

        assertTrue(events.any { it is PixelAgentEvent.CanvasUpdated })
        assertTrue(events.any { it is PixelAgentEvent.Finished })
        assertEquals(2, fakeAssets.calls.count { it.first == "pixel.render" })

        agent.refine(session, "agregá contorno oscuro")
        assertEquals(3, fakeAssets.calls.count { it.first == "pixel.render" })
    }

    @Test
    fun `si la ronda se corta las llamadas que quedan igual reciben respuesta`(@TempDir tmp: Path) = runBlocking {
        val fakeAssets = FakeAssetsExecutor()
        val gw = ScriptedGateway(
            listOf(
                listOf(
                    LlmChunk.ToolCall(id = "c1", name = "finish", argsJson = """{"notes":"Listo"}"""),
                    LlmChunk.ToolCall(id = "c2", name = "outline", argsJson = """{"color":0}"""),
                    LlmChunk.ToolCall(id = "c3", name = "outline", argsJson = """{"color":1}"""),
                ),
            ),
        )
        val session = PixelArtAgent(gw, AssetsClient(fakeAssets)).generate(
            PixelAgentRequest(
                prompt = "moneda",
                width = 4,
                height = 4,
                palette = listOf("#181425", "#feae34"),
                useNativeTools = true,
                workDir = tmp,
            ),
        )

        // Toda tool_call del asistente tiene su mensaje tool: si no, el siguiente
        // pedido (refine) lo rechazaría la API.
        val pedidas = session.messages
            .filter { it.role == "assistant" && it.toolCalls != null }
            .flatMap { m -> (m.toolCalls as JsonArray).map { it.jsonObject["id"]!!.jsonPrimitive.content } }
        val respondidas = session.messages.filter { it.role == "tool" }.map { it.toolCallId }
        assertEquals(listOf("c1", "c2", "c3"), pedidas)
        assertEquals(pedidas, respondidas)
        // Las omitidas no se ejecutan: solo el render inicial del lienzo.
        assertEquals(1, fakeAssets.calls.count { it.first == "pixel.render" })
    }

    @Test
    fun `agente pintor funciona en modo prompt para modelos locales sin tool calling nativo`(@TempDir tmp: Path) = runBlocking {
        val fakeAssets = FakeAssetsExecutor()
        val gw = ScriptedGateway(
            listOf(
                listOf(
                    LlmChunk.Text(
                        """Voy a dibujar el bloque.
```tool_call
{"tool":"fill_rect","arguments":{"x1":0,"y1":0,"x2":3,"y2":3,"color":1}}
```""",
                    ),
                ),
                listOf(
                    LlmChunk.Text(
                        """```tool_call
{"tool":"finish","arguments":{"notes":"ok"}}
```""",
                    ),
                ),
            ),
        )
        val agent = PixelArtAgent(gw, AssetsClient(fakeAssets))
        val session = agent.generate(
            PixelAgentRequest(
                prompt = "cuadrado",
                width = 4,
                height = 4,
                palette = listOf("#000000", "#00ff00"),
                useNativeTools = false,
                workDir = tmp,
            ),
        )
        assertTrue(Files.isRegularFile(session.currentPngPath))
        assertEquals(2, fakeAssets.calls.count { it.first == "pixel.render" })
    }

    @Test
    fun `importador de LoRA Civitai valida cabecera safetensors y guarda licencia no comercial`(@TempDir tmp: Path) {
        val modelsRoot = tmp.resolve("models/imagen")
        val src = tmp.resolve("pixel-art-xl-v1.1.safetensors")
        writeFakeSafetensors(src)

        val meta = ImageModelCatalog.importExternalLora(src, modelsRoot, civitaiV11Notice = true)
        assertFalse(meta.commercialUseAllowed)
        assertTrue(meta.attributionRequired)
        assertTrue(meta.omitPixelArtTrigger)

        val lorasDir = ImageModelCatalog.roleDir(modelsRoot, ImageModelRole.LORA)
        val readBack = ImageModelCatalog.readLoraMetadata(lorasDir, "pixel-art-xl-v1.1.safetensors")
        assertNotNull(readBack)
        assertEquals(meta, readBack)

        val corrupt = Files.writeString(tmp.resolve("bad.safetensors"), "not-a-safetensor")
        assertFalse(ImageModelCatalog.isValidSafetensorsHeader(corrupt))
    }

    @Test
    fun `DiffusionService exige VAE fijo, arma receta LCM + v1_1 + vae-tiling y encadena pipeline hibrido`(@TempDir tmp: Path) = runBlocking {
        val modelsRoot = tmp.resolve("models/imagen")
        val fakeAssets = FakeAssetsExecutor()
        val client = AssetsClient(fakeAssets)

        val base = ImageModelCatalog.roleDir(modelsRoot, ImageModelRole.BASE).resolve("sd_xl_base_1.0.safetensors")
        val vae = ImageModelCatalog.roleDir(modelsRoot, ImageModelRole.VAE).resolve("sdxl_vae.safetensors")
        val loraSrc = tmp.resolve("pixel-art-xl-v1.1.safetensors")
        val lcm = ImageModelCatalog.roleDir(modelsRoot, ImageModelRole.LORA).resolve("lcm-lora-sdxl.safetensors")
        writeFakeSafetensors(base)
        writeFakeSafetensors(loraSrc)
        writeFakeSafetensors(lcm)
        ImageModelCatalog.importExternalLora(loraSrc, modelsRoot, civitaiV11Notice = true)

        val cfg = AssetsConfig(
            sdLoraModel = "pixel-art-xl-v1.1.safetensors",
            useLcm = true,
            sdSteps = 8,
            sdCfgScale = 1.5,
            sdLoraStrength = 1.2,
        )
        val sdExe = Files.writeString(tmp.resolve("sd"), "#!/bin/sh\n")
        val capturedArgs = mutableListOf<String>()
        val fakeRunner = object : SdProcessRunner {
            override suspend fun run(executable: Path, args: List<String>, workDir: Path): SdProcessResult {
                capturedArgs.addAll(args)
                val outIdx = args.indexOf("-o")
                val outPath = Path.of(args[outIdx + 1])
                Files.write(outPath, byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
                return SdProcessResult(0, "ok")
            }
        }
        val service = DiffusionService(modelsRoot, client, fakeRunner)

        // Sin VAE fijo debe fallar rapido con missing_vae.
        val ex = assertThrows(DiffusionException::class.java) {
            service.buildCommandArgs(
                cfg,
                DiffusionRequest(
                    prompt = "pixel art sword",
                    outputRawPng = tmp.resolve("raw.png"),
                    outputPixelPng = tmp.resolve("px.png"),
                ),
            )
        }
        assertEquals("missing_vae", ex.code)

        // Con VAE fijo + GPU integrada -> activa --vae-tiling, LCM y quita trigger "pixel art" en v1.1.
        writeFakeSafetensors(vae)
        val integratedHw = PerfilHardware(gpus = listOf(Gpu("Radeon Vega", VendorGpu.AMD, integrada = true)), vulkan = true)
        val gw = ScriptedGateway(
            listOf(listOf(LlmChunk.ToolCall("f1", "finish", """{"notes":"refinado"}"""))),
        )
        val pipeline = HybridPixelPipeline(
            assets = client,
            agent = PixelArtAgent(gw, client),
            diffusion = service,
            sdExecutable = sdExe,
            config = cfg,
            hardware = integratedHw,
        )
        val hybridRes = pipeline.execute(
            HybridPipelineRequest(
                mode = PixelGenerationMode.HYBRID,
                prompt = "pixel art medieval sword",
                width = 32,
                height = 32,
                palette = listOf("#181425", "#e43b44"),
                workDir = tmp.resolve("work"),
            ),
        )

        assertTrue(capturedArgs.contains("--vae"))
        assertTrue(capturedArgs.contains("--vae-tiling"))
        assertTrue(capturedArgs.contains("lcm"))
        val promptArg = capturedArgs[capturedArgs.indexOf("-p") + 1]
        assertFalse(promptArg.contains("pixel art", ignoreCase = true))
        assertTrue(promptArg.contains("<lora:pixel-art-xl-v1.1:1.2>"))
        assertTrue(promptArg.contains("<lora:lcm-lora-sdxl:1.0>"))
        assertNotNull(hybridRes.licenseWarning)
        assertTrue(fakeAssets.calls.any { it.first == "pixel.quantize" })
        assertTrue(fakeAssets.calls.any { it.first == "pixel.render" })
    }

    @Test
    fun `la resolucion de sd respeta la relacion de aspecto del lienzo`() {
        // 128x128 con factor 8: la imagen nativa 1024x1024 se reduce por factor.
        assertEquals(SdResolution(1024, 1024, exactFactor = true), sdResolutionFor(128, 128, 8))
        assertEquals(SdResolution(1024, 768, exactFactor = true), sdResolutionFor(128, 96, 8))
        // 32x32: sigue siendo cuadrada y se cuantiza a la medida pedida.
        assertEquals(SdResolution(1024, 1024, exactFactor = false), sdResolutionFor(32, 32, 8))
        // 32x64 ya no se genera cuadrada: alto el doble de ancho y lados múltiplos de 64.
        val alta = sdResolutionFor(32, 64, 8)
        assertFalse(alta.exactFactor)
        assertEquals(0, alta.width % 64)
        assertEquals(0, alta.height % 64)
        assertEquals(2.0, alta.height.toDouble() / alta.width, 0.15)
        // Relaciones extremas quedan dentro de lo que SDXL soporta.
        val extrema = sdResolutionFor(8, 256, 8)
        assertTrue(extrema.width >= 512 && extrema.height <= 2048)
    }

    @Test
    fun `sin paleta se cuantiza con 16 colores y no con 4`() {
        assertEquals(16, maxColorsFor(emptyList()))
        assertEquals(4, maxColorsFor(listOf("#000000", "#ffffff")))
        assertEquals(8, maxColorsFor(List(8) { "#000000" }))
    }

    @Test
    fun `difusion de un lienzo 32x64 sin paleta pide imagen alta y 16 colores`(@TempDir tmp: Path) = runBlocking {
        val modelsRoot = tmp.resolve("models/imagen")
        val fakeAssets = FakeAssetsExecutor()
        val client = AssetsClient(fakeAssets)
        writeFakeSafetensors(ImageModelCatalog.roleDir(modelsRoot, ImageModelRole.BASE).resolve("sd_xl_base_1.0.safetensors"))
        writeFakeSafetensors(ImageModelCatalog.roleDir(modelsRoot, ImageModelRole.VAE).resolve("sdxl_vae.safetensors"))
        writeFakeSafetensors(ImageModelCatalog.roleDir(modelsRoot, ImageModelRole.LORA).resolve("pixel-art-xl.safetensors"))
        val args = mutableListOf<String>()
        val runner = object : SdProcessRunner {
            override suspend fun run(executable: Path, args: List<String>, workDir: Path): SdProcessResult {
                capturar(args)
                Files.write(Path.of(args[args.indexOf("-o") + 1]), byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
                return SdProcessResult(0, "ok")
            }
            fun capturar(a: List<String>) { args.addAll(a) }
        }
        val pipeline = HybridPixelPipeline(
            assets = client,
            agent = null,
            diffusion = DiffusionService(modelsRoot, client, runner),
            sdExecutable = Files.writeString(tmp.resolve("sd"), "#!/bin/sh\n"),
            config = AssetsConfig(useLcm = false),
        )
        pipeline.execute(
            HybridPipelineRequest(
                mode = PixelGenerationMode.DIFFUSION,
                prompt = "torre",
                width = 32,
                height = 64,
                palette = emptyList(),
                workDir = tmp.resolve("work"),
            ),
        )

        val ancho = args[args.indexOf("-W") + 1].toInt()
        val alto = args[args.indexOf("-H") + 1].toInt()
        assertTrue(alto > ancho, "sd generó ${ancho}x$alto")
        val cuantizar = fakeAssets.calls.single { it.first == "pixel.quantize" }.second
        assertEquals(16, cuantizar["maxColors"]!!.jsonPrimitive.int)
        assertEquals(32, cuantizar["targetWidth"]!!.jsonPrimitive.int)
        assertEquals(64, cuantizar["targetHeight"]!!.jsonPrimitive.int)
    }
}
