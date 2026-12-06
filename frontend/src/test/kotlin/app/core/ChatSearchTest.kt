package app.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rag.store.StoredMessage

/** Búsqueda tokenizada, ranking y snippets del sidebar (P9). */
class ChatSearchTest {

    private fun tree(): ChatTree = ChatTree()

    private fun ChatTree.chat(
        id: String,
        name: String,
        parent: String? = null,
        mensajes: List<StoredMessage> = emptyList(),
    ): ChatNode.Chat = ChatNode.Chat(id, name, mensajes).also { addChild(parent, it) }

    @Test
    fun `rankear nombre exacto y prefijo antes que contenido`() {
        val t = tree()
        t.chat("a", "Rust")
        t.chat("b", "Rust notes")
        t.chat("c", "Aprender Rust")
        t.chat("d", "Otro", mensajes = listOf(StoredMessage("user", "hablando de rust")))
        t.chat("e", "Nada")

        val ids = t.searchHits("rust", activeChatId = "").map { it.row.id }
        assertEquals(listOf("a", "b", "c", "d"), ids)
        assertTrue(t.searchHits("rust", "").first().score > t.searchHits("rust", "").last().score)
    }

    @Test
    fun `todos los terminos deben aparecer y el contexto viene del mensaje`() {
        val t = tree()
        t.chat("a", "Canción de cuna")
        t.chat("b", "Notas", mensajes = listOf(StoredMessage("user", "la CANCIÓN del verano")))
        t.chat("c", "Canción de verano")

        val hits = t.searchHits("cancion verano", activeChatId = "")
        assertEquals(listOf("c", "b"), hits.map { it.row.id })
        assertEquals("la CANCIÓN del verano", hits[1].snippet)
        val resaltado = hits[1].snippetRanges.map { hits[1].snippet!!.substring(it.first, it.last + 1) }
        assertTrue(resaltado.contains("CANCIÓN"))
        assertTrue(resaltado.contains("verano"))
    }

    @Test
    fun `coincidir por carpeta muestra en que carpeta esta`() {
        val t = tree()
        t.addChild(null, ChatNode.Folder("f2", "Trabajo"))
        t.chat("c", "Notas", parent = "f2")

        val hit = t.searchHits("trabajo", activeChatId = "").single()
        assertEquals("En Trabajo", hit.snippet)
        assertEquals("Trabajo", hit.snippet!!.substring(hit.snippetRanges.single().first, hit.snippetRanges.single().last + 1))
    }

    @Test
    fun `los rangos del nombre apuntan al texto original con tilde`() {
        val t = tree()
        t.chat("a", "Canción de cuna")
        val hit = t.searchHits("cancion", activeChatId = "").single()
        val r = hit.nameRanges.single()
        assertEquals("Canción", hit.row.name.substring(r.first, r.last + 1))
    }

    @Test
    fun `solo coincide al inicio de una palabra`() {
        val t = tree()
        t.chat("casa", "Casa")
        t.chat("cascara", "Cáscara")
        assertEquals(setOf("casa", "cascara"), t.search("cas", "").map { it.id }.toSet())
        assertTrue(t.search("asa", "").isEmpty())
    }

    @Test
    fun `el indice se refresca al renombrar mover o cambiar mensajes`() {
        val t = tree()
        val chat = t.chat("c", "Nuevo")
        assertTrue(t.search("viejo", "").isEmpty())

        chat.name = "Viejo tema"
        assertEquals(listOf("c"), t.search("viejo", "").map { it.id })

        chat.messages = listOf(StoredMessage("user", "contenido exclusivo"))
        assertEquals("contenido exclusivo", t.searchHits("exclusivo", "").single().snippet)

        val t2 = tree()
        val c2 = t2.chat("c", "Notas")
        t2.addChild(null, ChatNode.Folder("f", "Archivo"))
        t2.move("c", "f", 0)
        assertEquals("En Archivo", t2.searchHits("archivo", "").single().snippet)
        assertEquals("Notas", c2.name)
    }
}
