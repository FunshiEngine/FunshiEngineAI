package estructuras.listas

import estructuras.posicion.Position
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ListaDETest {

    private fun <E> ListaDE<E>.adelante(): List<E> {
        val out = mutableListOf<E>()
        var p = first()
        while (p != null) { out.add(p.getElement()); p = next(p) }
        return out
    }

    private fun <E> ListaDE<E>.atras(): List<E> {
        val out = mutableListOf<E>()
        var p = last()
        while (p != null) { out.add(p.getElement()); p = prev(p) }
        return out
    }

    @Test
    fun `addFirst y addLast arman la lista en los dos sentidos`() {
        val l = ListaDE<Int>()
        l.addLast(2)
        l.addFirst(1)
        l.addLast(3)
        assertEquals(listOf(1, 2, 3), l.adelante())
        assertEquals(listOf(3, 2, 1), l.atras())
        assertEquals(3, l.size())
    }

    @Test
    fun `addAfter y addBefore insertan al lado y actualizan los extremos`() {
        val l = ListaDE<String>()
        l.addLast("b")
        l.addAfter(l.last()!!, "c")
        l.addBefore(l.first()!!, "a")
        l.addAfter(l.first()!!, "a2")
        assertEquals(listOf("a", "a2", "b", "c"), l.adelante())
        assertEquals(listOf("c", "b", "a2", "a"), l.atras())
        assertEquals("a", l.first()!!.getElement())
        assertEquals("c", l.last()!!.getElement())
    }

    @Test
    fun `remove en el medio y en los extremos mantiene los enlaces`() {
        val l = ListaDE<Int>()
        (1..5).forEach { l.addLast(it) }
        val medio = l.next(l.next(l.first()!!)!!)!!
        assertEquals(3, l.remove(medio))
        assertEquals(1, l.remove(l.first()!!))
        assertEquals(5, l.remove(l.last()!!))
        assertEquals(listOf(2, 4), l.adelante())
        assertEquals(listOf(4, 2), l.atras())
        assertEquals(2, l.size())
    }

    @Test
    fun `remove del unico elemento deja la lista vacia`() {
        val l = ListaDE<Int>()
        l.addLast(1)
        l.remove(l.first()!!)
        assertTrue(l.isEmpty())
        assertNull(l.first())
        assertNull(l.last())
    }

    @Test
    fun `replace y clear`() {
        val l = ListaDE<Int>()
        l.addLast(1)
        assertEquals(1, l.replace(l.first()!!, 9))
        assertEquals(listOf(9), l.adelante())
        l.clear()
        assertTrue(l.isEmpty())
        assertEquals(0, l.size())
    }

    @Test
    fun `una posicion ajena se rechaza`() {
        val l = ListaDE<String>()
        val ajena = object : Position<String> { override fun getElement() = "x" }
        assertThrows<IllegalArgumentException> { l.remove(ajena) }
    }
}
