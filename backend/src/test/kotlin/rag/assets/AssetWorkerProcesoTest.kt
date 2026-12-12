package rag.assets

import kotlinx.serialization.json.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * El worker como proceso real, usado exactamente como lo usa
 * FunshiEngineAssets (`invocarWorkerAiJsonl` en `src/ia/IaAssetsBridge.cpp`):
 * escribe **una** línea, **cierra stdin**, lee **la primera línea** de stdout
 * y espera a que el proceso termine.
 *
 * Valida lo que el test en memoria no puede: que nada más escriba en stdout
 * antes de la respuesta, que el proceso termine solo al cerrar stdin y que
 * arranque con un `FUNSHI_HOME` vacío.
 *
 * La salida se lee como UTF-8 sin exigir que los textos con tildes lleguen
 * bien: en Windows el worker hoy escribe con la página de códigos del sistema
 * (ver `doc/TESTING.md`, "Hallazgos").
 */
class AssetWorkerProcesoTest {

    private class Resultado(val primeraLinea: String, val todo: String, val codigo: Int)

    private fun pedir(tmp: Path, pedido: String): Resultado {
        val appHome = Files.createDirectories(tmp.resolve("app-home"))
        val funshiHome = Files.createDirectories(tmp.resolve("funshi-home"))
        val pb = ProcessBuilder(AssetWorkerProceso.commandLine(appHome))
            .directory(tmp.toFile())
            .redirectError(ProcessBuilder.Redirect.to(tmp.resolve("stderr.txt").toFile()))
        pb.environment()["FUNSHI_HOME"] = funshiHome.toString()
        pb.environment().remove("DOCS_CHATBOT_HOME")
        val proceso = pb.start()
        proceso.outputStream.use { it.write((pedido + "\n").toByteArray(StandardCharsets.UTF_8)) }
        val salida = proceso.inputStream.readAllBytes().toString(StandardCharsets.UTF_8)
        val termino = proceso.waitFor(60, TimeUnit.SECONDS)
        if (!termino) proceso.destroyForcibly()
        assertTrue(termino, "el worker tiene que terminar solo al cerrarse stdin")
        val primera = salida.lineSequence().firstOrNull().orEmpty().trimEnd('\r')
        return Resultado(primera, salida, proceso.exitValue())
    }

    @Test
    fun `responde worker capabilities en la primera linea y termina con codigo 0`(@TempDir tmp: Path) {
        val r = pedir(tmp, """{"id":1,"command":"worker.capabilities"}""")
        val json = Json.parseToJsonElement(r.primeraLinea).jsonObject
        assertEquals(JsonPrimitive(1), json["id"])
        assertTrue(json["ok"]!!.jsonPrimitive.boolean, r.todo)
        assertEquals("FunshiEngineAI", json["result"]!!.jsonObject["worker"]!!.jsonPrimitive.content)
        assertEquals(0, r.codigo)
    }

    @Test
    fun `stdout trae solo la respuesta`(@TempDir tmp: Path) {
        val r = pedir(tmp, """{"id":1,"command":"version"}""")
        val lineas = r.todo.lines().filter { it.isNotBlank() }
        assertEquals(1, lineas.size, "cualquier otra línea en stdout rompe a FunshiEngineAssets: ${r.todo}")
    }

    @Test
    fun `sin FunshiAssets registrado el pedido de Assets vuelve como error JSON`(@TempDir tmp: Path) {
        val salida = tmp.resolve("sprite.png").toString().replace("\\", "\\\\")
        val r = pedir(
            tmp,
            """{"id":1,"command":"pixel.generate_agent","args":{"prompt":"un cofre","output":"$salida"}}""",
        )
        val json = Json.parseToJsonElement(r.primeraLinea).jsonObject
        assertFalse(json["ok"]!!.jsonPrimitive.boolean)
        assertEquals("missing_funshi_assets", json["error"]!!.jsonObject["code"]!!.jsonPrimitive.content)
        assertEquals(0, r.codigo)
    }
}
