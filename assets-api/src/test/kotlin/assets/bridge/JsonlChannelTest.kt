package assets.bridge

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.PipedReader
import java.io.PipedWriter
import java.io.StringWriter

/** El canal contra un "proceso" en memoria: lo que el test escribe es su stdout. */
class JsonlChannelTest {

    private class Otro(val stdout: BufferedWriter, val stdin: StringWriter)

    private fun canal(maxDescartadas: Int = 5): Pair<JsonlChannel, Otro> {
        val tubo = PipedWriter()
        val entrada = BufferedReader(PipedReader(tubo, 64 * 1024))
        val stdin = StringWriter()
        val canal = JsonlChannel(
            entrada = entrada,
            salida = BufferedWriter(stdin),
            nombreHilo = "canal-test",
            maxDescartadas = maxDescartadas,
            alTerminar = { AssetsBridgeException("assets_eof", "se terminó", retryable = true) },
            demasiadoRuido = { comando, n, ultima -> AssetsBridgeException("assets_invalid_json", "$comando $n $ultima") },
        )
        return canal to Otro(BufferedWriter(tubo), stdin)
    }

    private fun Otro.responder(vararg lineas: String) {
        lineas.forEach { stdout.write(it); stdout.newLine() }
        stdout.flush()
    }

    @Test
    fun `cada respuesta llega a su pedido aunque vengan en otro orden`() = runBlocking {
        val (canal, otro) = canal()
        val uno = canal.enviar(1, "a", """{"id":1,"command":"a"}""")
        val dos = canal.enviar(2, "b", """{"id":2,"command":"b"}""")
        assertTrue(otro.stdin.toString().contains("\"id\":2"), "los dos pedidos se escribieron")
        otro.responder("""{"id":2,"v":20}""", """{"id":1,"v":10}""")
        withTimeout(5_000) {
            assertEquals(20, dos.await()["v"]!!.jsonPrimitive.int)
            assertEquals(10, uno.await()["v"]!!.jsonPrimitive.int)
        }
    }

    @Test
    fun `el ruido y los ids desconocidos se descartan`() = runBlocking {
        val (canal, otro) = canal()
        val r = canal.enviar(7, "a", "{}")
        otro.responder("aviso de una libreria", "", """{"id":99,"v":0}""", """{"id":7,"v":7}""")
        assertEquals(7, withTimeout(5_000) { r.await() }["v"]!!.jsonPrimitive.int)
    }

    @Test
    fun `un objeto sin id es la respuesta del pedido mas viejo`() = runBlocking {
        val (canal, otro) = canal()
        val viejo = canal.enviar(1, "a", "{}")
        val nuevo = canal.enviar(2, "b", "{}")
        otro.responder("""{"ok":false}""", """{"id":2,"v":2}""")
        withTimeout(5_000) {
            assertEquals("false", viejo.await()["ok"]!!.jsonPrimitive.content)
            assertEquals(2, nuevo.await()["v"]!!.jsonPrimitive.int)
        }
    }

    @Test
    fun `demasiado ruido hace fallar al pedido`() = runBlocking {
        val (canal, otro) = canal(maxDescartadas = 3)
        val r = canal.enviar(1, "pintar", "{}")
        otro.responder("x1", "x2", "x3", "x4")
        val e = assertThrows<AssetsBridgeException> { runBlocking { withTimeout(5_000) { r.await() } } }
        assertEquals("assets_invalid_json", e.code)
        assertTrue(e.message.contains("pintar") && e.message.contains("x4"), e.message)
    }

    @Test
    fun `si la entrada se termina fallan los pedidos en espera y los nuevos`() = runBlocking {
        val (canal, otro) = canal()
        val r = canal.enviar(1, "a", "{}")
        otro.stdout.close()
        val e = assertThrows<AssetsBridgeException> { runBlocking { withTimeout(5_000) { r.await() } } }
        assertEquals("assets_eof", e.code)
        val despues = canal.enviar(2, "b", "{}")
        assertThrows<AssetsBridgeException> { runBlocking { withTimeout(5_000) { despues.await() } } }
        Unit
    }
}
