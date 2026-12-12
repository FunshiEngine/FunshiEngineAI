package estructuras.arboles

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ArbolBinarioEnlazadoTest {

    @Test
    fun `izquierdo y derecho se agregan una sola vez y children los da en orden`() {
        val t = ArbolBinarioEnlazado<Int>()
        val r = t.createRoot(1)
        val l = t.addLeft(r, 2)
        val d = t.addRight(r, 3)
        assertEquals(listOf(2, 3), t.children(r).map { it.getElement() })
        assertSame(l, t.left(r))
        assertSame(d, t.right(r))
        assertSame(r, t.parent(l))
        assertEquals(3, t.size())
        assertThrows<IllegalStateException> { t.addLeft(r, 9) }
        assertThrows<IllegalStateException> { t.addRight(r, 9) }
    }

    @Test
    fun `children omite el lado vacio`() {
        val t = ArbolBinarioEnlazado<Int>()
        val r = t.createRoot(1)
        t.addRight(r, 3)
        assertEquals(listOf(3), t.children(r).map { it.getElement() })
        assertNull(t.left(r))
    }

    @Test
    fun `remove saca el subarbol y libera el lado del padre`() {
        val t = ArbolBinarioEnlazado<Int>()
        val r = t.createRoot(1)
        val l = t.addLeft(r, 2)
        t.addLeft(l, 4)
        t.addRight(l, 5)
        t.addRight(r, 3)
        assertEquals(2, t.remove(l))
        assertNull(t.left(r))
        assertEquals(2, t.size())
        // El lado quedó libre para otro hijo.
        t.addLeft(r, 6)
        assertEquals(3, t.size())
    }

    @Test
    fun `remove de la raiz vacia el arbol`() {
        val t = ArbolBinarioEnlazado<Int>()
        val r = t.createRoot(1)
        t.addLeft(r, 2)
        t.remove(r)
        assertTrue(t.isEmpty())
        assertEquals(0, t.size())
    }

    @Test
    fun `una hoja es externa y un nodo con un hijo no`() {
        val t = ArbolBinarioEnlazado<Int>()
        val r = t.createRoot(1)
        val l = t.addLeft(r, 2)
        assertTrue(t.isExternal(l))
        assertFalse(t.isExternal(r))
        assertEquals(1, t.replace(r, 10))
    }
}
