package rag.store

import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DeferredWriterTest {

    private val escrituras = CopyOnWriteArrayList<Pair<Path, String>>()
    private fun escritor(delayMs: Long = 50) = DeferredWriter(delayMs) { p, t, _ -> escrituras += p to t }

    @Test
    fun `muchos guardados seguidos se escriben una sola vez con el ultimo valor`() {
        val w = escritor()
        val f = Path.of("config.json")
        repeat(100) { i -> w.schedule(f) { "v$i" } }
        Thread.sleep(400)
        assertEquals(listOf(f to "v99"), escrituras.toList())
    }

    @Test
    fun `flush escribe lo pendiente sin esperar`() {
        val w = escritor(delayMs = 60_000)
        w.schedule(Path.of("a.json")) { "a" }
        w.schedule(Path.of("b.json")) { "b" }
        w.flush()
        assertEquals(setOf("a", "b"), escrituras.map { it.second }.toSet())
        w.flush()
        assertEquals(2, escrituras.size, "un segundo flush no repite")
    }

    @Test
    fun `un guardado inmediato descarta el diferido mas viejo`() {
        val w = escritor()
        val f = Path.of("config.json")
        w.schedule(f) { "viejo" }
        w.writeNow(f) { "nuevo" }
        Thread.sleep(300)
        assertEquals(listOf(f to "nuevo"), escrituras.toList())
    }

    @Test
    fun `un error al escribir no rompe al que guarda`() {
        val w = DeferredWriter(10) { _, _, _ -> error("disco lleno") }
        w.schedule(Path.of("x.json")) { "x" }
        w.flush()
        assertTrue(true)
    }
}
