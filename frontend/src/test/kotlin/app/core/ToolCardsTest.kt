package app.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Tarjetas de herramientas del chat: cada resultado tiene que caer en la
 * tarjeta de SU llamada, aunque haya dos llamadas en curso a la misma
 * herramienta en la misma ronda.
 */
class ToolCardsTest {

    @Test
    fun `dos llamadas a la misma herramienta se emparejan por id`() {
        val cards = listOf(
            UiToolCall("web_fetch", """{"url":"a"}""", null, "", "c1"),
            UiToolCall("web_fetch", """{"url":"b"}""", null, "", "c2"),
        )
        val tras = cards.finishToolCard("c1", "web_fetch", true, "página a")

        assertEquals(true, tras[0].ok, "el resultado de c1 va a la tarjeta de c1")
        assertEquals("página a", tras[0].result)
        assertEquals(null, tras[1].ok, "la tarjeta de c2 sigue en curso")
    }

    @Test
    fun `sin id se usa la ultima tarjeta en curso con ese nombre`() {
        val cards = listOf(UiToolCall("get_time", "{}", null, ""))
        val tras = cards.finishToolCard("", "get_time", true, "10:00")
        assertEquals(1, tras.size)
        assertEquals("10:00", tras[0].result)
    }

    @Test
    fun `un resultado sin tarjeta agrega una`() {
        val tras = emptyList<UiToolCall>().finishToolCard("c9", "get_time", false, "falló")
        assertEquals(1, tras.size)
        assertEquals("c9", tras[0].callId)
        assertEquals(false, tras[0].ok)
    }
}
