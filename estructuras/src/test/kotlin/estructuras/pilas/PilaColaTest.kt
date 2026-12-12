package estructuras.pilas

import estructuras.colas.ColaListaDE
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class PilaColaTest {

    @Test
    fun `la pila saca el ultimo que entro`() {
        val p = PilaDE<Int>()
        assertNull(p.pop())
        assertNull(p.top())
        p.push(1); p.push(2); p.push(3)
        assertEquals(3, p.top())
        assertEquals(listOf(3, 2, 1), listOf(p.pop(), p.pop(), p.pop()))
        assertTrue(p.isEmpty())
    }

    @Test
    fun `la cola saca el primero que entro`() {
        val c = ColaListaDE<Int>()
        assertNull(c.dequeue())
        c.enqueue(1); c.enqueue(2); c.enqueue(3)
        assertEquals(1, c.front())
        assertEquals(3, c.size())
        assertEquals(listOf(1, 2, 3), listOf(c.dequeue(), c.dequeue(), c.dequeue()))
        assertTrue(c.isEmpty())
    }

    @Test
    fun `clear vacia pila y cola`() {
        val p = PilaDE<Int>().apply { push(1); push(2) }
        val c = ColaListaDE<Int>().apply { enqueue(1); enqueue(2) }
        p.clear(); c.clear()
        assertEquals(0, p.size())
        assertEquals(0, c.size())
    }
}
