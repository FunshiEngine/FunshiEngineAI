package app.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rag.store.StoredMessage

/** Buscador de chats de la barra lateral (P3). */
class ChatTreeSearchTest {

    private fun arbol(): ChatTree = ChatTree().apply {
        addChild(null, ChatNode.Folder("f1", "Trabajo"))
        addChild("f1", ChatNode.Chat("c1", "Canción de cuna"))
        addChild("f1", ChatNode.Chat("c2", "Notas", messages = listOf(StoredMessage("user", "la CANCIÓN del verano"))))
        addChild(null, ChatNode.Chat("c3", "Otro tema"))
    }

    @Test
    fun `encuentra chats dentro de carpetas cerradas sin importar tildes ni mayusculas`() {
        val r = arbol().search("cancion", activeChatId = "c3")
        // Primero el que coincide por nombre, después el que coincide por contenido.
        assertEquals(listOf("c1", "c2"), r.map { it.id })
        assertTrue(r.all { !it.isFolder && it.depth == 0 })
    }

    @Test
    fun `marca el chat activo y una busqueda vacia no devuelve nada`() {
        val t = arbol()
        assertTrue(t.search("otro", activeChatId = "c3").single().active)
        assertEquals(emptyList<ChatRow>(), t.search("   ", activeChatId = "c3"))
    }
}
