package uml.layout

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class NivelesTest {

    @Test
    fun `una cadena de miles de nodos no desborda la pila`() {
        val ids = (0 until 20_000).map { "n$it" }
        val padres = ids.zipWithNext()
        val nivel = niveles(ids, padres)
        assertEquals(0, nivel["n0"])
        assertEquals(19_999, nivel["n19999"])
    }

    @Test
    fun `el nivel es el del camino mas largo`() {
        // a → b → d y a → d: d queda debajo de b.
        val nivel = niveles(listOf("a", "b", "c", "d"), listOf("a" to "b", "b" to "d", "a" to "d", "a" to "c"))
        assertEquals(mapOf("a" to 0, "b" to 1, "c" to 1, "d" to 2), nivel)
    }

    @Test
    fun `un ciclo se corta en la arista de retorno`() {
        // a → b → c → a: la arista c → a vuelve a la pila y no cuenta.
        val nivel = niveles(listOf("a", "b", "c"), listOf("a" to "b", "b" to "c", "c" to "a", "b" to "b"))
        assertEquals(mapOf("a" to 0, "b" to 1, "c" to 2), nivel)
    }
}
