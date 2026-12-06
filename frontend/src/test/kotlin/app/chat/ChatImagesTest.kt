package app.chat

import app.core.UiMessage
import llm.config.ChatMessage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChatImagesTest {

    @Test
    fun `solo el ultimo mensaje con imagenes las conserva en el historial`() {
        val h = historialConImagenes(
            listOf(
                UiMessage("user", "mirá esto", images = listOf("chats/a/img/1.jpg")),
                UiMessage("assistant", "es un gato"),
                UiMessage("user", "y esta", images = listOf("chats/a/img/2.jpg")),
                UiMessage("assistant", "un perro"),
                UiMessage("assistant", "…"), // placeholder: no entra
            ),
        )
        assertEquals(4, h.size)
        assertEquals(listOf(emptyList(), emptyList(), listOf("chats/a/img/2.jpg"), emptyList<String>()), h.map { it.images })
    }

    @Test
    fun `sin vision las imagenes se quitan antes de mandar`() {
        val ms = listOf(ChatMessage("user", "hola", images = listOf("no-existe.jpg")))
        assertTrue(conImagenes(ms, "", ve = false).single().images.isEmpty())
        // Con visión, una imagen que ya no está en disco se omite (no rompe el envío).
        assertTrue(conImagenes(ms, "", ve = true).single().images.isEmpty())
    }
}
