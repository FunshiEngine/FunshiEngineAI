package app.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rag.store.StoredNode

/** El flag de título automático sobrevive al guardado (P9). */
class ChatTreePersistTest {

    @Test
    fun `autoName se conserva al guardar y volver a cargar`() {
        val t1 = ChatTree()
        t1.addChild(null, ChatNode.Chat("manual", "Mi nombre", autoName = false))
        t1.addChild(null, ChatNode.Chat("auto", "Chat nuevo", autoName = true))

        val t2 = ChatTree()
        t2.loadFrom(t1.toStored())

        assertFalse((t2.nodeOf("manual") as ChatNode.Chat).autoName)
        assertTrue((t2.nodeOf("auto") as ChatNode.Chat).autoName)
    }

    @Test
    fun `un archivo viejo sin autoName se infiere por el nombre`() {
        val t = ChatTree()
        t.loadFrom(
            listOf(
                StoredNode(id = "sin-tocar", name = "Chat nuevo"),
                StoredNode(id = "renombrado", name = "Investigación"),
            ),
        )
        assertTrue((t.nodeOf("sin-tocar") as ChatNode.Chat).autoName)
        assertFalse((t.nodeOf("renombrado") as ChatNode.Chat).autoName)
    }
}
