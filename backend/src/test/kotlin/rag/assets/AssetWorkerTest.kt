package rag.assets

import assets.bridge.AssetsClient
import kotlinx.serialization.json.*
import llm.api.LlmGateway
import llm.config.LlmConfig
import llm.config.LlmMode
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rag.config.AppConfig
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.io.StringReader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * El protocolo JSONL de `FunshiEngineAI --asset-worker` con dependencias
 * falsas: sin procesos, sin red y sin modelos.
 *
 * Es el contrato que usa FunshiEngineAssets (`src/ia/IaAssetsBridge.cpp`):
 * una línea por pedido, una línea por respuesta, `id` de vuelta tal cual, y
 * errores como `{"ok":false,"error":{"code","message"}}`.
 */
class AssetWorkerTest {

    private class Corrida(val lineas: List<JsonObject>, val texto: String)

    private fun correr(
        entrada: String,
        cfg: AppConfig = AppConfig(),
        assets: AssetsClient? = null,
        sdExe: Path? = null,
        modelos: Path = Path.of("modelos-que-no-existen"),
        gateway: suspend () -> LlmGateway = { error("este test no tenía que usar el LLM") },
        trabajo: Path = Files.createTempDirectory("worker-test-"),
    ): Corrida {
        val bytes = ByteArrayOutputStream()
        val salida = PrintStream(bytes, true, StandardCharsets.UTF_8)
        AssetWorker(cfg, assets, sdExe, modelos, hardware = null, ensureGateway = gateway, workRoot = trabajo)
            .serve(BufferedReader(StringReader(entrada)), salida)
        val texto = bytes.toString(StandardCharsets.UTF_8)
        val lineas = texto.lines().filter { it.isNotBlank() }.map { Json.parseToJsonElement(it).jsonObject }
        return Corrida(lineas, texto)
    }

    private fun JsonObject.ok() = this["ok"]!!.jsonPrimitive.boolean
    private fun JsonObject.codigo() = this["error"]!!.jsonObject["code"]!!.jsonPrimitive.content
    private fun JsonObject.mensaje() = this["error"]!!.jsonObject["message"]!!.jsonPrimitive.content
    private fun JsonObject.resultado() = this["result"]!!.jsonObject

    @Test
    fun `worker capabilities anuncia los tres modos y lo que tiene disponible`() {
        val r = correr("""{"id":1,"command":"worker.capabilities"}""" + "\n")
        val res = r.lineas.single().resultado()
        assertTrue(r.lineas.single().ok())
        assertEquals("FunshiEngineAI", res["worker"]!!.jsonPrimitive.content)
        assertEquals(
            listOf("pixel.agent", "pixel.diffusion", "pixel.hybrid"),
            res["capabilities"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertFalse(res["assetsBridgeAvailable"]!!.jsonPrimitive.boolean)
        assertFalse(res["sdBinaryAvailable"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun `version responde igual que worker capabilities`() {
        val r = correr("""{"id":1,"command":"version"}""" + "\n")
        assertTrue(r.lineas.single().ok())
        assertNotNull(r.lineas.single().resultado()["version"])
    }

    @Test
    fun `informa la misma version que la app empaquetada`() {
        // Gradle pasa appVersion (gradle.properties), la misma que usa jpackage.
        val esperada = System.getProperty("funshi.appVersion")
        assertNotNull(esperada, "el build tiene que pasar funshi.appVersion a los tests")
        for (comando in listOf("version", "worker.capabilities")) {
            val r = correr("""{"id":1,"command":"$comando"}""" + "\n")
            assertEquals(esperada, r.lineas.single().resultado()["version"]!!.jsonPrimitive.content, comando)
        }
    }

    @Test
    fun `responde en UTF-8 y con LF aunque la salida use otra codificacion`() {
        // Así llega System.out en Windows cuando stdout es un pipe: con la
        // página de códigos del sistema. El worker igual tiene que mandar UTF-8.
        val bytes = ByteArrayOutputStream()
        val salida = PrintStream(bytes, true, StandardCharsets.ISO_8859_1)
        AssetWorker(AppConfig(), null, null, Path.of("modelos-que-no-existen"), hardware = null, ensureGateway = { error("sin LLM") })
            .serve(
                BufferedReader(StringReader("""{"id":1,"command":"pixel.generate_agent","args":{"prompt":"un cofre","output":"c.png"}}""" + "\n")),
                salida,
            )
        val crudo = bytes.toByteArray()
        val texto = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(crudo)).toString()
        assertTrue(texto.endsWith("\n") && !texto.contains('\r'), "cada respuesta termina en \\n, sin \\r: ${texto.toByteArray().toList()}")
        val linea = Json.parseToJsonElement(texto.trim()).jsonObject
        assertTrue(linea.mensaje().contains("está"), linea.mensaje())
    }

    @Test
    fun `con FunshiAssets y sd disponibles lo anuncia`(@TempDir tmp: Path) {
        val sd = Files.writeString(tmp.resolve("sd"), "")
        val r = correr(
            """{"id":1,"command":"worker.capabilities"}""" + "\n",
            assets = AssetsClient(FunshiAssetsEnMemoria()),
            sdExe = sd,
        )
        val res = r.lineas.single().resultado()
        assertTrue(res["assetsBridgeAvailable"]!!.jsonPrimitive.boolean)
        assertTrue(res["sdBinaryAvailable"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun `devuelve el id tal cual llego, numero o texto`() {
        val r = correr(
            """{"id":7,"command":"version"}""" + "\n" + """{"id":"pedido-a","command":"version"}""" + "\n",
        )
        assertEquals(JsonPrimitive(7), r.lineas[0]["id"])
        assertEquals(JsonPrimitive("pedido-a"), r.lineas[1]["id"])
    }

    @Test
    fun `sin id la respuesta tampoco lleva id`() {
        val r = correr("""{"command":"version"}""" + "\n")
        assertNull(r.lineas.single()["id"])
        assertTrue(r.lineas.single().ok())
    }

    @Test
    fun `una respuesta por pedido, en orden, y las lineas vacias se ignoran`() {
        val r = correr(
            "\n" + """{"id":1,"command":"version"}""" + "\n   \n" + """{"id":2,"command":"version"}""" + "\n\n",
        )
        assertEquals(listOf(1, 2), r.lineas.map { it["id"]!!.jsonPrimitive.int })
    }

    @Test
    fun `una linea rota responde invalid_json y el worker sigue atendiendo`() {
        val r = correr("{json roto\n" + """{"id":2,"command":"version"}""" + "\n")
        assertEquals(2, r.lineas.size)
        assertFalse(r.lineas[0].ok())
        assertEquals("invalid_json", r.lineas[0].codigo())
        assertNull(r.lineas[0]["id"])
        assertTrue(r.lineas[1].ok())
    }

    @Test
    fun `un JSON que no es objeto tambien es invalid_json`() {
        val r = correr("[1,2,3]\n")
        assertEquals("invalid_json", r.lineas.single().codigo())
    }

    @Test
    fun `sin FunshiAssets los comandos de pixel art avisan missing_funshi_assets`() {
        val r = correr(
            """{"id":3,"command":"pixel.generate_agent","args":{"prompt":"x","output":"o.png"}}""" + "\n",
        )
        val linea = r.lineas.single()
        assertEquals(JsonPrimitive(3), linea["id"])
        assertEquals("missing_funshi_assets", linea.codigo())
        assertTrue(linea.mensaje().contains("está disponible"), "el mensaje tiene que salir en UTF-8: ${linea.mensaje()}")
    }

    @Test
    fun `un comando desconocido responde unknown_command con su nombre`() {
        val r = correr(
            """{"id":4,"command":"pixel.volar"}""" + "\n",
            assets = AssetsClient(FunshiAssetsEnMemoria()),
        )
        assertEquals("unknown_command", r.lineas.single().codigo())
        assertTrue(r.lineas.single().mensaje().contains("pixel.volar"))
    }

    @Test
    fun `sin prompt o sin output responde invalid_request`() {
        val assets = FunshiAssetsEnMemoria()
        val r = correr(
            """{"id":5,"command":"pixel.generate_agent","args":{"output":"o.png"}}""" + "\n" +
                """{"id":6,"command":"pixel.generate_hybrid","args":{"prompt":"  "}}""" + "\n" +
                """{"id":7,"command":"pixel.generate_diffusion"}""" + "\n",
            assets = AssetsClient(assets),
        )
        assertEquals(listOf("invalid_request", "invalid_request", "invalid_request"), r.lineas.map { it.codigo() })
        assertTrue(assets.llamadas.isEmpty(), "con un pedido inválido no se tenía que llamar a FunshiAssets")
    }

    @Test
    fun `un fallo adentro del pipeline vuelve como worker_error sin cortar el worker`(@TempDir tmp: Path) {
        // Difusión sin binario sd: el pipeline lo rechaza.
        val r = correr(
            """{"id":8,"command":"pixel.generate_diffusion","args":{"prompt":"p","output":"${json(tmp.resolve("o.png"))}","palette":["#000000","#ffffff"]}}""" + "\n" +
                """{"id":9,"command":"version"}""" + "\n",
            assets = AssetsClient(FunshiAssetsEnMemoria()),
            modelos = tmp.resolve("modelos"),
        )
        assertEquals(2, r.lineas.size)
        assertEquals("worker_error", r.lineas[0].codigo())
        assertTrue(r.lineas[0].mensaje().isNotBlank())
        assertTrue(r.lineas[1].ok())
    }

    @Test
    fun `un fallo del LLM vuelve como worker_error`(@TempDir tmp: Path) {
        val r = correr(
            """{"id":10,"command":"pixel.generate_agent","args":{"prompt":"p","output":"${json(tmp.resolve("o.png"))}","palette":["#000000"]}}""" + "\n",
            assets = AssetsClient(FunshiAssetsEnMemoria()),
            gateway = { throw IllegalStateException("no hay modelo cargado") },
        )
        assertEquals("worker_error", r.lineas.single().codigo())
        assertEquals("no hay modelo cargado", r.lineas.single().mensaje())
    }

    @Test
    fun `los comandos que no pintan no levantan el LLM`() {
        var levantado = false
        correr(
            """{"id":1,"command":"version"}""" + "\n" + """{"id":2,"command":"pixel.volar"}""" + "\n",
            assets = AssetsClient(FunshiAssetsEnMemoria()),
            gateway = { levantado = true; error("no") },
        )
        assertFalse(levantado)
    }

    @Test
    fun `pixel generate_agent pinta con el agente y deja el PNG en output`(@TempDir tmp: Path) {
        val assets = FunshiAssetsEnMemoria()
        val gateway = guionDibujarYTerminar()
        val salida = tmp.resolve("sprites").resolve("piedra.png")
        val r = correr(
            """{"id":11,"command":"pixel.generate_agent","args":{"prompt":"bloque de piedra","output":"${json(salida)}","width":16,"height":16,"palette":["#181425","#8b9bb4"],"spriteType":"block"}}""" + "\n",
            // REMOTE: el agente usa tool calls nativas (el guion las trae así).
            cfg = AppConfig(llm = LlmConfig(mode = LlmMode.REMOTE)),
            assets = AssetsClient(assets),
            gateway = { gateway },
        )
        val linea = r.lineas.single()
        assertTrue(linea.ok(), "tenía que pintar: ${r.texto}")
        val res = linea.resultado()
        assertEquals(salida.toAbsolutePath().normalize().toString(), res["output"]!!.jsonPrimitive.content)
        assertEquals("agent", res["mode"]!!.jsonPrimitive.content)
        assertEquals(16, res["width"]!!.jsonPrimitive.int)
        assertEquals(16, res["height"]!!.jsonPrimitive.int)
        assertTrue(Files.isRegularFile(salida), "el PNG tiene que quedar en output")
        assertArrayEquals(PNG_1X1, Files.readAllBytes(salida))
        assertTrue(assets.llamadas.any { it.first == "pixel.render" })
        assertTrue(gateway.llamadas >= 1)
    }

    @Test
    fun `los archivos intermedios no quedan junto al output y la carpeta de trabajo se borra`(@TempDir tmp: Path) {
        val assets = FunshiAssetsEnMemoria()
        val salida = tmp.resolve("sprites").resolve("piedra.png")
        val trabajo = tmp.resolve("trabajo")
        val r = correr(
            """{"id":21,"command":"pixel.generate_agent","args":{"prompt":"piedra","output":"${json(salida)}","width":16,"height":16,"palette":["#181425","#8b9bb4"]}}""" + "\n",
            cfg = AppConfig(llm = LlmConfig(mode = LlmMode.REMOTE)),
            assets = AssetsClient(assets),
            gateway = { guionDibujarYTerminar() },
            trabajo = trabajo,
        )
        assertTrue(r.lineas.single().ok(), r.texto)
        val enSprites = Files.list(salida.parent).use { s -> s.map { it.fileName.toString() }.toList() }
        assertEquals(listOf("piedra.png"), enSprites, "en la carpeta del usuario sólo tiene que quedar el PNG pedido")
        val restos = Files.list(trabajo).use { it.count() }
        assertEquals(0L, restos, "la carpeta de trabajo del pedido se borra al terminar")
    }

    @Test
    fun `el tamano se limita entre 8 y 256 y el alto copia al ancho`(@TempDir tmp: Path) {
        val r = correr(
            """{"id":12,"command":"pixel.generate_agent","args":{"prompt":"p","output":"${json(tmp.resolve("a.png"))}","width":2,"palette":["#000000"]}}""" + "\n" +
                """{"id":13,"command":"pixel.generate_agent","args":{"prompt":"p","output":"${json(tmp.resolve("b.png"))}","width":999,"palette":["#000000"]}}""" + "\n",
            cfg = AppConfig(llm = LlmConfig(mode = LlmMode.REMOTE)),
            assets = AssetsClient(FunshiAssetsEnMemoria()),
            gateway = { guionDibujarYTerminar() },
        )
        assertEquals(listOf(8, 8), r.lineas[0].resultado().let { listOf(it["width"]!!.jsonPrimitive.int, it["height"]!!.jsonPrimitive.int) })
        assertEquals(listOf(256, 256), r.lineas[1].resultado().let { listOf(it["width"]!!.jsonPrimitive.int, it["height"]!!.jsonPrimitive.int) })
    }

    @Test
    fun `sin paleta pide el preset a FunshiAssets`(@TempDir tmp: Path) {
        val assets = FunshiAssetsEnMemoria()
        correr(
            """{"id":14,"command":"pixel.generate_agent","args":{"prompt":"p","output":"${json(tmp.resolve("c.png"))}","palettePreset":"pico8"}}""" + "\n",
            cfg = AppConfig(llm = LlmConfig(mode = LlmMode.REMOTE)),
            assets = AssetsClient(assets),
            gateway = { guionDibujarYTerminar() },
        )
        val pedido = assets.llamadas.first { it.first == "pixel.palette" }.second
        assertEquals("pico8", pedido["preset"]!!.jsonPrimitive.content)
    }

    @Test
    fun `cada respuesta es una sola linea de JSON compacto`() {
        val r = correr("""{"id":1,"command":"worker.capabilities"}""" + "\n")
        val lineas = r.texto.lines().filter { it.isNotEmpty() }
        assertEquals(1, lineas.size, "la respuesta no puede partirse en varias líneas: ${r.texto}")
        assertTrue(r.texto.endsWith("\n"))
    }

    @Test
    fun `termina cuando se cierra la entrada sin escribir nada`() {
        val r = correr("")
        assertEquals("", r.texto)
    }

    /** Ruta como texto JSON (las barras de Windows se escapan). */
    private fun json(p: Path): String = p.toString().replace("\\", "\\\\")
}
