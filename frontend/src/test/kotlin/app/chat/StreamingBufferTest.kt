package app.chat

import app.core.UiAttachment
import app.core.UiToolCall
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.concurrent.thread

class StreamingBufferTest {

    @Test
    fun `la foto junta todo lo que llego`() {
        val b = StreamingBuffer()
        b.append("ho")
        b.append("la")
        b.updateCards { it + UiToolCall("buscar", "{}", null, "", "c1") }
        b.addAttachments(listOf(UiAttachment("a.png", "/tmp/a.png", 3, "image/png")))
        val s = b.snapshot()
        assertEquals("hola", s.text)
        assertEquals(listOf("c1"), s.cards.map { it.callId })
        assertEquals(1, s.attachments.size)
    }

    @Test
    fun `escribir desde otro hilo mientras se leen fotos no pierde texto`() {
        val b = StreamingBuffer()
        val escritor = thread { repeat(20_000) { b.append("x") } }
        var ultima = 0
        while (escritor.isAlive) {
            val n = b.snapshot().text.length
            assertTrue(n >= ultima, "la foto retrocedió")
            ultima = n
        }
        escritor.join()
        assertEquals(20_000, b.snapshot().text.length)
    }
}
