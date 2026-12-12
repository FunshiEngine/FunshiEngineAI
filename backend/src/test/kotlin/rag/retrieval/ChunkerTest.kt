package rag.retrieval

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Tests del troceador de documentos (RAG).
 *
 * El chunking decide qué se le muestra al modelo como contexto. Si parte mal
 * un documento, el modelo recibe media sección y responde sobre eso.
 */
class ChunkerTest {

    private fun doc(text: String, path: String = "docs/guia.md") = Doc("Manual", path, text)

    @Test
    fun `un documento vacio no da chunks`() {
        assertTrue(Chunker.split(doc(""), 100, 0).isEmpty())
        assertTrue(Chunker.split(doc("   \n  \n"), 100, 0).isEmpty())
    }

    @Test
    fun `un documento chico es un solo chunk`() {
        val chunks = Chunker.split(doc("hola mundo"), 1000, 0)
        assertEquals(1, chunks.size)
        assertEquals("hola mundo", chunks[0].text)
    }

    @Test
    fun `cada encabezado abre un chunk`() {
        val texto = """
            # Título uno
            contenido uno

            ## Título dos
            contenido dos
        """.trimIndent()
        val chunks = Chunker.split(doc(texto), 1000, 0)
        assertEquals(2, chunks.size)
        assertEquals("Título uno", chunks[0].heading)
        assertEquals("Título dos", chunks[1].heading)
        assertTrue("contenido uno" in chunks[0].text)
        assertTrue("contenido dos" in chunks[1].text)
    }

    @Test
    fun `un texto sin encabezado usa el nombre del archivo`() {
        val chunks = Chunker.split(doc("contenido", "docs/introduccion.md"), 1000, 0)
        assertEquals(1, chunks.size)
        assertEquals("introduccion.md", chunks[0].heading)
    }

    @Test
    fun `un chunk grande se parte por tamaño`() {
        val largo = (1..200).joinToString("\n") { "linea $it de relleno" }
        val chunks = Chunker.split(doc(largo), 200, 0)
        assertTrue(chunks.size > 1, "un texto largo tiene que partirse")
        chunks.forEach {
            assertTrue(it.text.length <= 260, "ningún chunk puede pasar el tamaño pedido: ${it.text.length}")
        }
    }

    @Test
    fun `el solapamiento repite contenido entre chunks`() {
        val largo = (1..100).joinToString("\n") { "linea $it" }
        val chunks = Chunker.split(doc(largo), 200, 40)
        assertTrue(chunks.size > 1)
        // Con solapamiento hay texto que aparece en dos chunks seguidos.
        val primero = chunks[0].text
        val segundo = chunks[1].text
        val comunes = primero.lines().filter { it.isNotBlank() && it in segundo }
        assertTrue(comunes.isNotEmpty(), "con solapamiento hay que repetir contenido")
    }

    @Test
    fun `un heading dentro de un bloque de codigo no corta el chunk`() {
        val texto = """
            # Real

            ```python
            # esto es un comentario, no un encabezado
            print("hola")
            ```
        """.trimIndent()
        val chunks = Chunker.split(doc(texto), 1000, 0)
        assertEquals(1, chunks.size, "el # de un fence no puede abrir un chunk nuevo")
        assertTrue("print" in chunks[0].text)
    }

    @Test
    fun `el chunk guarda de donde vino`() {
        val chunks = Chunker.split(doc("texto", "docs/guia.md"), 1000, 0)
        assertEquals("Manual", chunks[0].source)
        assertEquals("docs/guia.md", chunks[0].path)
        assertEquals("Manual: docs/guia.md", chunks[0].label)
    }

    @Test
    fun `un encabezado vacio no rompe nada`() {
        val chunks = Chunker.split(doc("#\ncontenido"), 1000, 0)
        assertEquals(1, chunks.size)
    }

    @Test
    fun `una plantilla de codigo no se corta aunque el chunk se llene`() {
        val codigo = "```cpp\n" + (1..30).joinToString("\n") { "    linea_de_codigo_$it();" } + "\n```"
        val texto = "## Plantilla\n\n" + "Texto de introducción. ".repeat(20) + "\n\n" + codigo + "\n\nNotas finales."
        val chunks = Chunker.split(doc(texto), 1000, 100)
        val conCodigo = chunks.filter { "linea_de_codigo_1()" in it.text }
        assertEquals(1, conCodigo.size)
        assertTrue("linea_de_codigo_30()" in conCodigo[0].text, "el bloque tiene que quedar entero en un chunk")
    }

    @Test
    fun `la seccion lleva la ruta de titulos sin el titulo del documento`() {
        val texto = "# Manual\n\nintro\n\n## 14. Scripting C++\n\nx\n\n### 13.1 Plantilla\n\ncodigo"
        val c = Chunker.split(doc(texto), 1000, 0).last()
        assertEquals("13.1 Plantilla", c.heading)
        assertEquals("14. Scripting C++ › 13.1 Plantilla", c.seccion)
    }

    @Test
    fun `el idioma y la base salen del nombre del archivo`() {
        val c = Chunker.split(doc("# Manual\n\nThe engine renders with Vulkan.", "doc/MANUAL_DE_USO.en.md"), 1000, 0).single()
        assertEquals("en", c.idioma)
        assertEquals("doc/MANUAL_DE_USO.md", c.base)
        val es = Chunker.split(doc("# Manual\n\nEl motor dibuja con Vulkan y es rápido.", "doc/MANUAL_DE_USO.md"), 1000, 0).single()
        assertEquals("es", es.idioma)
    }

    @Test
    fun `un BOM al principio no esconde el primer titulo`() {
        val chunks = Chunker.split(doc("\uFEFF# Titulo\ncontenido"), 1000, 0)
        assertEquals("Titulo", chunks.single().heading)
        assertEquals("Titulo", textoUtf8(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Titulo".toByteArray()))
    }

    @Test
    fun `include o hashtag sin espacio no abren seccion`() {
        val texto = "# Guia\nintro\n#include <cstdio>\n#etiqueta\n## Paso\nfin"
        val chunks = Chunker.split(doc(texto), 1000, 0)
        assertEquals(listOf("Guia", "Paso"), chunks.map { it.heading })
        assertTrue(chunks[0].text.contains("#include <cstdio>"))
    }

    @Test
    fun `un bloque con tildes no se parte por los numerales de adentro`() {
        val texto = "# Guia\n~~~bash\n# comentario de shell\n```\necho hola\n~~~\nfin"
        val chunks = Chunker.split(doc(texto), 1000, 0)
        assertEquals(listOf("Guia"), chunks.map { it.heading })
        assertTrue(chunks.single().text.contains("# comentario de shell"))
    }
}
