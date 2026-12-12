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
 * La salida se lee como UTF-8 estricto: un byte inválido hace fallar la
 * prueba, igual que hace fallar a `nlohmann::json` en FunshiEngineAssets.
 */
class AssetWorkerProcesoTest {

    private class Resultado(val primeraLinea: String, val todo: String, val codigo: Int, val errores: String)

    /**
     * stderr se lee por un pipe en un hilo aparte y no a un archivo dentro de
     * `@TempDir`: en Windows ese archivo quedó abierto después de que el worker
     * terminó y JUnit no pudo borrar la carpeta. El hilo es daemon y no se
     * espera: si algo más sostiene el pipe, la prueba no se cuelga.
     */
    private fun drenar(stream: java.io.InputStream): StringBuffer {
        val texto = StringBuffer()
        Thread {
            runCatching { stream.bufferedReader(StandardCharsets.UTF_8).forEachLine { texto.appendLine(it) } }
        }.apply { isDaemon = true; start() }
        return texto
    }

    private fun pedir(tmp: Path, pedido: String): Resultado {
        val appHome = Files.createDirectories(tmp.resolve("app-home"))
        val funshiHome = Files.createDirectories(tmp.resolve("funshi-home"))
        val pb = ProcessBuilder(AssetWorkerProceso.commandLine(appHome))
            .directory(tmp.toFile())
        pb.environment()["FUNSHI_HOME"] = funshiHome.toString()
        pb.environment().remove("DOCS_CHATBOT_HOME")
        val proceso = pb.start()
        val errores = drenar(proceso.errorStream)
        proceso.outputStream.use { it.write((pedido + "\n").toByteArray(StandardCharsets.UTF_8)) }
        val crudo = proceso.inputStream.readAllBytes()
        val salida = runCatching {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(crudo)).toString()
        }.getOrElse { fail("stdout del worker no es UTF-8 válido: ${crudo.toList()}") }
        val termino = proceso.waitFor(60, TimeUnit.SECONDS)
        if (!termino) proceso.destroyForcibly()
        assertTrue(termino, "el worker tiene que terminar solo al cerrarse stdin. stderr:\n$errores")
        assertFalse(salida.contains('\r'), "las respuestas terminan en \\n, sin \\r: ${crudo.toList()}")
        val primera = salida.lineSequence().firstOrNull().orEmpty()
        val codigo = proceso.exitValue()
        proceso.errorStream.close()
        return Resultado(primera, salida, codigo, errores.toString())
    }

    @Test
    fun `responde worker capabilities en la primera linea y termina con codigo 0`(@TempDir tmp: Path) {
        val r = pedir(tmp, """{"id":1,"command":"worker.capabilities"}""")
        val json = Json.parseToJsonElement(r.primeraLinea).jsonObject
        assertEquals(JsonPrimitive(1), json["id"])
        assertTrue(json["ok"]!!.jsonPrimitive.boolean, "${r.todo}\nstderr:\n${r.errores}")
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
        // El mensaje lleva tildes: tienen que llegar enteras.
        assertTrue(json["error"]!!.jsonObject["message"]!!.jsonPrimitive.content.contains("está"), r.primeraLinea)
        assertEquals(0, r.codigo)
    }
}
