package app.uml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Deshacer y rehacer del editor UML. */
class UmlDeshacerTest {

    /** Escribe [texto] tecla por tecla a partir de [desde], con [pausa] ms entre teclas. */
    private fun PilaDeshacer.teclear(desde: String, texto: String, inicioMs: Long, pausa: Long = 50): String {
        var actual = desde
        texto.forEachIndexed { i, c ->
            val nuevo = actual + c
            registrar(actual, nuevo, inicioMs + i * pausa)
            actual = nuevo
        }
        return actual
    }

    @Test
    fun `las teclas seguidas de una palabra son un solo paso`() {
        val pila = PilaDeshacer()
        val texto = pila.teclear("", "hola", 0)
        assertEquals("", pila.deshacer(texto))
        assertFalse(pila.puedeDeshacer)
    }

    @Test
    fun `un espacio corta el paso y cada palabra se deshace por separado`() {
        val pila = PilaDeshacer()
        val texto = pila.teclear("", "class A", 0)
        assertEquals("class", pila.deshacer(texto))
        assertEquals("", pila.deshacer("class"))
    }

    @Test
    fun `un salto con indentacion y la palabra siguiente son un solo paso`() {
        val pila = PilaDeshacer()
        val texto = pila.teclear("classDiagram", "\n    class Moto", 0)
        assertEquals("classDiagram\n    class", pila.deshacer(texto))
        assertEquals("classDiagram", pila.deshacer("classDiagram\n    class"))
        assertFalse(pila.puedeDeshacer)
    }

    @Test
    fun `una pausa larga abre un paso nuevo`() {
        val pila = PilaDeshacer(pausaMs = 1_000)
        val a = pila.teclear("", "ab", 0)
        val b = pila.teclear(a, "cd", 5_000)
        assertEquals("ab", pila.deshacer(b))
    }

    @Test
    fun `pegar y reemplazos forzados son pasos propios`() {
        val pila = PilaDeshacer()
        val a = pila.teclear("", "x", 0)
        pila.registrar(a, "x\nclass Pegado", 10)
        assertEquals("x", pila.deshacer("x\nclass Pegado"))
        pila.registrar("x", "xy", 20)
        pila.registrar("xy", "xyz", 30, forzar = true)
        assertEquals("xy", pila.deshacer("xyz"))
    }

    @Test
    fun `rehacer vuelve lo deshecho y una edicion nueva lo descarta`() {
        val pila = PilaDeshacer()
        pila.registrar("a", "a b", 0, forzar = true)
        assertEquals("a", pila.deshacer("a b"))
        assertTrue(pila.puedeRehacer)
        assertEquals("a b", pila.rehacer("a"))
        assertEquals("a", pila.deshacer("a b"))
        pila.registrar("a", "ac", 100)
        assertFalse(pila.puedeRehacer)
        assertNull(pila.rehacer("ac"))
    }

    @Test
    fun `despues de deshacer la siguiente tecla no se pega al paso anterior`() {
        val pila = PilaDeshacer()
        val a = pila.teclear("", "ab", 0)
        val previo = pila.deshacer(a)!!
        pila.registrar(previo, "z", 60)
        assertEquals("", pila.deshacer("z"))
        assertEquals("z", pila.rehacer(""))
    }

    @Test
    fun `el historial tiene un tope`() {
        val pila = PilaDeshacer(max = 3)
        var actual = ""
        repeat(10) { i ->
            val nuevo = "$actual $i"
            pila.registrar(actual, nuevo, i * 10_000L, forzar = true)
            actual = nuevo
        }
        var pasos = 0
        while (pila.deshacer(actual)?.also { actual = it } != null) pasos++
        assertEquals(3, pasos)
    }

    @Test
    fun `el documento deshace y rehace un reemplazo de la ia`() {
        val doc = DocumentoUml("d1", "classDiagram\n  class A", "a.mmd")
        assertFalse(doc.puedeDeshacer)
        doc.editar("classDiagram\n  class B", 0, forzar = true)
        assertTrue(doc.puedeDeshacer)
        assertTrue(doc.deshacer())
        assertEquals("classDiagram\n  class A", doc.codigo)
        assertTrue(doc.puedeRehacer)
        assertTrue(doc.rehacer())
        assertEquals("classDiagram\n  class B", doc.codigo)
    }

    @Test
    fun `el cursor queda al final de lo que cambio`() {
        assertEquals(4, cursorTrasCambio("abc", "abXYc"))
        assertEquals(2, cursorTrasCambio("abXYc", "abc"))
        assertEquals(4, cursorTrasCambio("abc", "abcd"))
        assertEquals(0, cursorTrasCambio("hola", ""))
    }
}
