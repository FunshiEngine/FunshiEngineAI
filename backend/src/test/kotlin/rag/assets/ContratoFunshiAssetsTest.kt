package rag.assets

import assets.bridge.AssetsClient
import assets.bridge.JsonlAssetsBridge
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import llm.config.LlmConfig
import llm.config.LlmMode
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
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
 * Contrato con el **FunshiAssets real** (FunshiEngineAssets).
 *
 * Solo corre si `FUNSHI_ASSETS_EXE` apunta al binario `FunshiAssets`; si no,
 * se saltea. En CI, el job `contrato-assets` compila FunshiEngineAssets en la
 * versión fijada y lo define. Localmente:
 *
 * ```
 * FUNSHI_ASSETS_EXE=/ruta/a/FunshiAssets ./gradlew :backend:test --tests "rag.assets.ContratoFunshiAssetsTest"
 * ```
 *
 * Si FunshiEngineAssets cambia el formato de `pixel.palette` o `pixel.render`,
 * esto se pone rojo antes de que llegue a un usuario.
 */
class ContratoFunshiAssetsTest {

    private lateinit var cliente: AssetsClient

    @TempDir
    lateinit var tmp: Path

    @BeforeEach
    fun abrir() {
        val exe = System.getenv("FUNSHI_ASSETS_EXE")?.trim().orEmpty()
        assumeTrue(exe.isNotEmpty(), "FUNSHI_ASSETS_EXE no está definido: se saltea el contrato con FunshiAssets")
        val ruta = Path.of(exe)
        assertTrue(Files.isRegularFile(ruta), "FUNSHI_ASSETS_EXE no apunta a un archivo: $exe")
        val funshiHome = Files.createDirectories(tmp.resolve("funshi-home"))
        cliente = AssetsClient(JsonlAssetsBridge(ruta, funshiHome = funshiHome, noRegister = true))
    }

    @AfterEach
    fun cerrar() {
        if (::cliente.isInitialized) cliente.close()
    }

    @Test
    fun `informa su version`() = runBlocking {
        val version = cliente.version()
        assertTrue(Regex("""\d+\.\d+\.\d+.*""").matches(version), "versión inesperada: $version")
    }

    @Test
    fun `trae el preset de paleta que usa el worker por defecto`() = runBlocking {
        val presets = cliente.listPalettePresets()
        val porDefecto = AppConfig().assets.defaultPalettePreset
        assertTrue(porDefecto in presets, "FunshiAssets no tiene '$porDefecto': $presets")
        val colores = cliente.getPresetPalette(porDefecto).colors
        assertTrue(colores.isNotEmpty())
        colores.forEach { assertTrue(Regex("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?").matches(it), "color inválido: $it") }
    }

    @Test
    fun `pixel render dibuja un PNG con la grilla y los pixeles que lee el agente`() = runBlocking {
        val png = tmp.resolve("lienzo.png")
        val ops = buildJsonArray {
            addJsonObject {
                put("op", "fill_rect"); put("x1", 1); put("y1", 1); put("x2", 2); put("y2", 2); put("color", 1)
            }
        }
        val res = cliente.renderCanvas(png, 8, 8, listOf("#000000", "#ffffff"), ops)
        assertTrue(Files.isRegularFile(png))
        assertArrayEquals(PNG_1X1.copyOf(8), Files.readAllBytes(png).copyOf(8), "no es un PNG")
        assertEquals(8, res.width)
        assertEquals(8, res.height)
        assertEquals(1, res.opsApplied)
        assertEquals(8, res.grid.size)
        assertEquals(8, res.pixelData.size)
        assertEquals(1, res.pixelData[1][1], "el rectángulo tenía que pintar el color 1: ${res.grid}")
    }

    @Test
    fun `el worker pinta con el agente sobre el FunshiAssets real`() {
        val salida = tmp.resolve("sprites").resolve("cofre.png")
        val bytes = ByteArrayOutputStream()
        val worker = AssetWorker(
            cfg = AppConfig(llm = LlmConfig(mode = LlmMode.REMOTE)),
            assetsClient = cliente,
            sdExe = null,
            modelsRoot = tmp.resolve("modelos"),
            hardware = null,
            ensureGateway = { guionDibujarYTerminar() },
        )
        val rutaJson = salida.toString().replace("\\", "\\\\")
        worker.serve(
            BufferedReader(
                StringReader(
                    """{"id":1,"command":"pixel.generate_agent","args":{"prompt":"un cofre","output":"$rutaJson","width":8,"height":8,"palettePreset":"endesga16"}}""" + "\n",
                ),
            ),
            PrintStream(bytes, true, StandardCharsets.UTF_8),
        )
        val respuesta = Json.parseToJsonElement(bytes.toString(StandardCharsets.UTF_8).trim()).jsonObject
        assertTrue(respuesta["ok"]!!.jsonPrimitive.boolean, "respuesta: $respuesta")
        assertTrue(Files.isRegularFile(salida))
        assertArrayEquals(PNG_1X1.copyOf(8), Files.readAllBytes(salida).copyOf(8), "no es un PNG")
        assertEquals(8, respuesta["result"]!!.jsonObject["width"]!!.jsonPrimitive.int)
        assertTrue(respuesta["result"]!!.jsonObject["palette"]!!.jsonArray.isNotEmpty())
    }
}
