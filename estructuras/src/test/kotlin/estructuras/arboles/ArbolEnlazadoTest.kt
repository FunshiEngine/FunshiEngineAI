package estructuras.arboles

import estructuras.posicion.Position
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/**
 * [ArbolEnlazado] sostiene el árbol de chats y carpetas de la app
 * (`app/core/ChatTree.kt`), que se guarda en disco: el orden de los hijos, el
 * tamaño y los movimientos tienen que ser exactos.
 */
class ArbolEnlazadoTest {

    private fun <E> ArbolEnlazado<E>.hijos(p: Position<E>) = children(p).map { it.getElement() }

    @Test
    fun `un arbol nuevo esta vacio y sin raiz`() {
        val t = ArbolEnlazado<String>()
        assertTrue(t.isEmpty())
        assertEquals(0, t.size())
        assertNull(t.root())
    }

    @Test
    fun `createRoot deja una raiz sin padre y no admite una segunda`() {
        val t = ArbolEnlazado<String>()
        val r = t.createRoot("raíz")
        assertFalse(t.isEmpty())
        assertEquals(1, t.size())
        assertSame(r, t.root())
        assertTrue(t.isRoot(r))
        assertNull(t.parent(r))
        assertThrows<IllegalStateException> { t.createRoot("otra") }
    }

    @Test
    fun `addChild agrega al final en orden y apunta al padre`() {
        val t = ArbolEnlazado<String>()
        val r = t.createRoot("r")
        val a = t.addChild(r, "a")
        t.addChild(r, "b")
        t.addChild(r, "c")
        assertEquals(listOf("a", "b", "c"), t.hijos(r))
        assertSame(r, t.parent(a))
        assertEquals(4, t.size())
        assertTrue(t.isInternal(r))
        assertTrue(t.isExternal(a))
        assertFalse(t.isRoot(a))
    }

    @Test
    fun `replace cambia el elemento y devuelve el anterior`() {
        val t = ArbolEnlazado<String>()
        val r = t.createRoot("viejo")
        assertEquals("viejo", t.replace(r, "nuevo"))
        assertEquals("nuevo", r.getElement())
    }

    @Test
    fun `removeExternal saca una hoja y rechaza nodos con hijos y la raiz`() {
        val t = ArbolEnlazado<String>()
        val r = t.createRoot("r")
        val a = t.addChild(r, "a")
        val a1 = t.addChild(a, "a1")
        assertThrows<IllegalStateException> { t.removeExternal(a) }
        assertEquals("a1", t.removeExternal(a1))
        assertEquals(listOf<String>(), t.hijos(a))
        assertEquals(2, t.size())
        t.removeExternal(a)
        assertThrows<IllegalStateException> { t.removeExternal(r) }
        assertEquals(1, t.size())
    }

    @Test
    fun `remove saca el subarbol entero y descuenta todos sus nodos`() {
        val t = ArbolEnlazado<String>()
        val r = t.createRoot("r")
        val a = t.addChild(r, "a")
        t.addChild(a, "a1")
        t.addChild(a, "a2")
        t.addChild(r, "b")
        assertEquals(5, t.size())
        assertEquals("a", t.remove(a))
        assertEquals(listOf("b"), t.hijos(r))
        assertEquals(2, t.size())
        assertNull(t.parent(a))
    }

    @Test
    fun `remove de la raiz vacia el arbol`() {
        val t = ArbolEnlazado<String>()
        val r = t.createRoot("r")
        t.addChild(r, "a")
        t.remove(r)
        assertTrue(t.isEmpty())
        assertEquals(0, t.size())
        assertNull(t.root())
    }

    @Test
    fun `move cambia de padre en la posicion pedida sin cambiar el tamano`() {
        val t = ArbolEnlazado<String>()
        val r = t.createRoot("r")
        val carpeta = t.addChild(r, "carpeta")
        t.addChild(carpeta, "x")
        t.addChild(carpeta, "y")
        val chat = t.addChild(r, "chat")
        t.move(chat, carpeta, 1)
        assertEquals(listOf("x", "chat", "y"), t.hijos(carpeta))
        assertEquals(listOf("carpeta"), t.hijos(r))
        assertSame(carpeta, t.parent(chat))
        assertEquals(5, t.size())
    }

    @Test
    fun `move reordena dentro del mismo padre`() {
        val t = ArbolEnlazado<String>()
        val r = t.createRoot("r")
        t.addChild(r, "a")
        t.addChild(r, "b")
        val c = t.addChild(r, "c")
        t.move(c, r, 0)
        assertEquals(listOf("c", "a", "b"), t.hijos(r))
    }

    @Test
    fun `move ajusta un indice fuera de rango al principio o al final`() {
        val t = ArbolEnlazado<String>()
        val r = t.createRoot("r")
        val a = t.addChild(r, "a")
        val b = t.addChild(r, "b")
        t.addChild(r, "c")
        t.move(a, r, 99)
        assertEquals(listOf("b", "c", "a"), t.hijos(r))
        t.move(b, r, -5)
        assertEquals(listOf("b", "c", "a"), t.hijos(r))
    }

    @Test
    fun `move no deja meter un nodo dentro de su propio subarbol`() {
        val t = ArbolEnlazado<String>()
        val r = t.createRoot("r")
        val a = t.addChild(r, "a")
        val a1 = t.addChild(a, "a1")
        assertThrows<IllegalArgumentException> { t.move(a, a1, 0) }
        assertThrows<IllegalArgumentException> { t.move(a, a, 0) }
        assertEquals(listOf("a"), t.hijos(r))
    }

    @Test
    fun `una posicion que no es de un arbol enlazado se rechaza`() {
        val t = ArbolEnlazado<String>()
        t.createRoot("r")
        val ajena = object : Position<String> { override fun getElement() = "ajena" }
        assertThrows<IllegalArgumentException> { t.children(ajena) }
    }
}
