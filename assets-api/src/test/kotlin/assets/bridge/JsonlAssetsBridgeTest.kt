package assets.bridge

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException

/**
 * [JsonlAssetsBridge] contra un proceso real ([FakeFunshiAssets] en otra JVM).
 *
 * `PixelArtEngineTest` prueba [AssetsClient] con un ejecutor en memoria; acá
 * se prueba lo que está entre los dos: lanzar el proceso, el pipe, los ids,
 * los errores y el reinicio cuando el proceso se cae.
 *
 * Las pruebas que pueden colgarse (un FunshiAssets que no responde o que
 * llena stderr) corren con [assertTimeoutPreemptively]: si el puente vuelve a
 * quedarse esperando, la prueba falla en vez de trabar toda la suite.
 */
class JsonlAssetsBridgeTest {

    private fun puente(
        funshiHome: Path? = null,
        noRegister: Boolean = false,
        timeoutMs: Long = 30_000L,
        vararg extra: String,
    ) = JsonlAssetsBridge(
        commandLine = FakeFunshiAssets.commandLine(*extra),
        executableLabel = "FakeFunshiAssets",
        funshiHome = funshiHome,
        timeoutMs = timeoutMs,
        noRegister = noRegister,
    )

    /** Falla (sin colgar la suite) si [bloque] tarda más de [segundos]. */
    private fun <T> antesDe(segundos: Long, bloque: () -> T): T =
        assertTimeoutPreemptively(Duration.ofSeconds(segundos), bloque)

    @Test
    fun `manda el comando y los argumentos y devuelve solo el resultado`() = runBlocking {
        val p = puente()
        try {
            val res = p.call("pixel.render", buildJsonObject { put("width", 8) })
            assertEquals("pixel.render", res["command"]?.jsonPrimitive?.content)
            assertEquals(8, res["args"]!!.jsonObject["width"]?.jsonPrimitive?.int)
            assertNull(res["ok"], "el puente tiene que devolver el result, no la respuesta entera: $res")
        } finally {
            p.close()
        }
    }

    @Test
    fun `reusa el mismo proceso entre llamadas`() = runBlocking {
        val p = puente()
        try {
            val pid1 = p.call("eco")["pid"]!!.jsonPrimitive.long
            val pid2 = p.call("eco")["pid"]!!.jsonPrimitive.long
            assertEquals(pid1, pid2, "cada llamada no tiene que lanzar un FunshiAssets nuevo")
        } finally {
            p.close()
        }
    }

    @Test
    fun `pasa FUNSHI_HOME y FUNSHI_ASSETS_NO_REGISTER al proceso`(@TempDir home: Path) = runBlocking {
        val p = puente(funshiHome = home, noRegister = true)
        try {
            val res = p.call("eco")
            assertEquals(home.toAbsolutePath().normalize().toString(), res["funshiHome"]?.jsonPrimitive?.content)
            assertEquals("1", res["noRegister"]?.jsonPrimitive?.content)
        } finally {
            p.close()
        }
    }

    @Test
    fun `sin noRegister no marca la variable`() = runBlocking {
        val p = puente()
        try {
            assertEquals("", p.call("eco")["noRegister"]?.jsonPrimitive?.content)
        } finally {
            p.close()
        }
    }

    @Test
    fun `ok false se convierte en una excepcion con el codigo y el mensaje de FunshiAssets`() = runBlocking {
        val p = puente()
        try {
            val e = assertThrows<AssetsBridgeException> { runBlocking { p.call("falla") } }
            assertEquals("bad_args", e.code)
            assertEquals("Faltan argumentos para el ñandú", e.message, "el mensaje tiene que llegar en UTF-8")
            assertFalse(e.retryable)
            // Un error de FunshiAssets no rompe la conexión: la siguiente llamada anda.
            assertEquals("eco", p.call("eco")["command"]?.jsonPrimitive?.content)
        } finally {
            p.close()
        }
    }

    @Test
    fun `una respuesta que no es JSON se informa con la linea recibida`() = runBlocking {
        val p = puente(timeoutMs = 10_000L)
        try {
            val e = antesDe(20) { assertThrows<AssetsBridgeException> { runBlocking { p.call("basura") } } }
            assertEquals("assets_invalid_json", e.code)
            assertTrue(e.message.contains("esto no es json"), e.message)
        } finally {
            p.close()
        }
    }

    @Test
    fun `saltea el ruido en stdout y las respuestas con otro id`() = runBlocking {
        val p = puente(timeoutMs = 10_000L)
        try {
            val res = antesDe(20) { runBlocking { p.call("ruido_stdout", buildJsonObject { put("n", 7) }) } }
            assertNull(res["otro"], "una respuesta con otro id no es la de este pedido: $res")
            assertEquals(7, res["args"]!!.jsonObject["n"]?.jsonPrimitive?.int)
            // El canal queda alineado: la llamada siguiente recibe su propia respuesta.
            assertEquals("eco", p.call("eco")["command"]?.jsonPrimitive?.content)
        } finally {
            p.close()
        }
    }

    @Test
    fun `acepta respuestas terminadas en CRLF como las de Windows`() = runBlocking {
        val p = puente(extra = arrayOf("--crlf"))
        try {
            assertEquals("uno", p.call("uno")["command"]?.jsonPrimitive?.content)
            assertEquals("dos", p.call("dos")["command"]?.jsonPrimitive?.content)
        } finally {
            p.close()
        }
    }

    @Test
    fun `si el proceso se cae lo reinicia y reintenta una vez`(@TempDir tmp: Path) = runBlocking {
        val marca = tmp.resolve("marca.txt")
        val p = puente()
        try {
            val pidAntes = p.call("eco")["pid"]!!.jsonPrimitive.long
            val res = p.call("morir_una_vez", buildJsonObject { put("marca", marca.toString()) })
            assertTrue(Files.exists(marca), "el primer proceso tenía que caerse")
            assertNotEquals(pidAntes, res["pid"]!!.jsonPrimitive.long, "la respuesta tiene que venir de un proceso nuevo")
        } finally {
            p.close()
        }
    }

    @Test
    fun `si el proceso se cae dos veces seguidas avisa assets_eof`() = runBlocking {
        val p = puente()
        try {
            val e = assertThrows<AssetsBridgeException> { runBlocking { p.call("morir") } }
            assertEquals("assets_eof", e.code)
            // Después de fallar, el puente vuelve a arrancar el proceso.
            assertEquals("eco", p.call("eco")["command"]?.jsonPrimitive?.content)
        } finally {
            p.close()
        }
    }

    @Test
    fun `un ejecutable que no existe da assets_spawn_failed`(@TempDir tmp: Path) = runBlocking {
        val p = JsonlAssetsBridge(tmp.resolve("no-existe").resolve("FunshiAssets"))
        val e = assertThrows<AssetsBridgeException> { runBlocking { p.call("version") } }
        assertEquals("assets_spawn_failed", e.code)
        assertTrue(e.message.contains("no-existe"), e.message)
        assertFalse(e.retryable)
    }

    @Test
    fun `close termina el proceso`() = runBlocking {
        val p = puente()
        val pid = p.call("eco")["pid"]!!.jsonPrimitive.long
        val proceso = ProcessHandle.of(pid).orElseThrow()
        p.close()
        assertTrue(
            proceso.onExit().toCompletableFuture().get(10, java.util.concurrent.TimeUnit.SECONDS) != null,
            "el proceso tiene que terminar al cerrar el puente",
        )
        assertFalse(proceso.isAlive)
    }

    @Test
    fun `AssetsClient lee version y presets a traves del proceso`() = runBlocking {
        val cliente = AssetsClient(puente())
        try {
            assertEquals("9.9.9", cliente.version())
            assertEquals(listOf("endesga16", "pico8"), cliente.listPalettePresets())
        } finally {
            cliente.close()
        }
    }

    @Test
    fun `si FunshiAssets no responde la llamada vence con assets_timeout`() {
        val p = puente(timeoutMs = 500L)
        try {
            val pid = runBlocking { p.call("eco") }["pid"]!!.jsonPrimitive.long
            val e = antesDe(15) { assertThrows<AssetsBridgeException> { runBlocking { p.call("colgar") } } }
            assertEquals("assets_timeout", e.code)
            assertTrue(e.message.contains("colgar"), e.message)
            // El proceso trabado se termina: no queda vivo esperando.
            val viejo = ProcessHandle.of(pid)
            if (viejo.isPresent) viejo.get().onExit().get(10, TimeUnit.SECONDS)
            // Y la llamada siguiente arranca un FunshiAssets nuevo.
            val nuevo = antesDe(15) { runBlocking { p.call("eco") } }["pid"]!!.jsonPrimitive.long
            assertNotEquals(pid, nuevo)
        } finally {
            antesDe(10) { p.close() }
        }
    }

    @Test
    fun `cancelar la llamada no espera a que FunshiAssets responda`() {
        val p = puente(timeoutMs = 60_000L)
        try {
            antesDe(15) {
                assertThrows<TimeoutCancellationException> {
                    runBlocking { withTimeout(500L) { p.call("colgar") } }
                }
            }
            assertEquals("eco", antesDe(15) { runBlocking { p.call("eco") } }["command"]?.jsonPrimitive?.content)
        } finally {
            antesDe(10) { p.close() }
        }
    }

    @Test
    fun `close no se traba con un FunshiAssets colgado`() {
        val p = puente(timeoutMs = 60_000L)
        val pid = runBlocking { p.call("eco") }["pid"]!!.jsonPrimitive.long
        val hilo = Thread { runCatching { runBlocking { p.call("colgar") } } }.apply { isDaemon = true; start() }
        Thread.sleep(300)
        antesDe(10) { p.close() }
        val proceso = ProcessHandle.of(pid)
        if (proceso.isPresent) proceso.get().onExit().get(10, TimeUnit.SECONDS)
        hilo.join(10_000)
        assertFalse(hilo.isAlive, "la llamada colgada tiene que terminar al cerrar el puente")
    }

    @Test
    fun `mucho texto en stderr no traba a FunshiAssets`() {
        val p = puente()
        try {
            val res = antesDe(30) {
                runBlocking { p.call("ruido", buildJsonObject { put("bytes", 1_000_000) }) }
            }
            assertEquals("ruido", res["command"]?.jsonPrimitive?.content)
        } finally {
            antesDe(10) { p.close() }
        }
    }

    @Test
    fun `si FunshiAssets se cae el error trae lo ultimo que escribio en stderr`() {
        val p = puente()
        try {
            val e = antesDe(30) {
                assertThrows<AssetsBridgeException> {
                    runBlocking {
                        p.call(
                            "ruido",
                            buildJsonObject {
                                put("bytes", 0)
                                put("ultima", "no encontré la paleta del ñandú")
                                put("despues", "morir")
                            },
                        )
                    }
                }
            }
            assertEquals("assets_eof", e.code)
            assertTrue(e.message.contains("no encontré la paleta del ñandú"), e.message)
        } finally {
            antesDe(10) { p.close() }
        }
    }
}
