package estructuras.heap

import estructuras.colas.ColaPrioridadHeap
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class HeapTest {

    private val desordenados = listOf(7, 3, 9, 1, 8, 2, 6, 5, 4, 0, 3)

    private fun Heap<Int>.vaciar(): List<Int> = generateSequence { extract() }.toList()

    @Test
    fun `MinHeap extrae de menor a mayor, con repetidos`() {
        val h = MinHeap<Int>(naturalOrder())
        desordenados.forEach { h.insert(it) }
        assertEquals(0, h.peek())
        assertEquals(desordenados.size, h.size())
        assertEquals(desordenados.sorted(), h.vaciar())
        assertTrue(h.isEmpty())
        assertNull(h.extract())
        assertNull(h.peek())
    }

    @Test
    fun `MaxHeap extrae de mayor a menor`() {
        val h = MaxHeap<Int>(naturalOrder())
        desordenados.forEach { h.insert(it) }
        assertEquals(9, h.peek())
        assertEquals(desordenados.sortedDescending(), h.vaciar())
    }

    @Test
    fun `insertar y extraer intercalado mantiene el orden`() {
        val h = MinHeap<Int>(naturalOrder())
        h.insert(5); h.insert(1)
        assertEquals(1, h.extract())
        h.insert(0); h.insert(9)
        assertEquals(listOf(0, 5, 9), h.vaciar())
    }

    @Test
    fun `la cola de prioridad saca primero la prioridad mas baja`() {
        val c = ColaPrioridadHeap<String>()
        c.enqueue("tarde", 3.0)
        c.enqueue("ya", 0.5)
        c.enqueue("despues", 1.0)
        assertEquals("ya", c.peek())
        assertEquals(listOf("ya", "despues", "tarde"), listOf(c.dequeue(), c.dequeue(), c.dequeue()))
        assertNull(c.dequeue())
        c.enqueue("x", 1.0)
        c.clear()
        assertTrue(c.isEmpty())
    }
}
