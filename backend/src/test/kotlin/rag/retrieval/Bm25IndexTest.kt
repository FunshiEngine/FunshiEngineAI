package rag.retrieval

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Tests del índice BM25.
 *
 * El índice es el que decide qué documentos se le pasan al modelo. Si ordena
 * mal, el modelo responde con la documentación equivocada.
 */
class Bm25IndexTest {

    private fun chunk(text: String, path: String = "doc.md", heading: String = "", seccion: String = heading, idioma: String = "es") =
        Chunk("Manual", path, heading, text, seccion, idioma, rag.idioma.Idioma.sinSufijo(path))

    private fun t(s: String) = Bm25Index.tokenize(s)

    @Test
    fun `la tokenizacion parte el camel case`() {
        assertEquals(t("llama server"), t("llamaServer"))
        assertEquals(2, t("llamaServer").size)
    }

    @Test
    fun `la tokenizacion saca los acentos`() {
        assertEquals(t("cacion"), t("cación"), "los acentos no pueden romper la búsqueda")
    }

    @Test
    fun `la tokenizacion saca las palabras vacias`() {
        val tokens = t("el render de la app")
        assertTrue("el" !in tokens)
        assertTrue("de" !in tokens)
        assertEquals(2, tokens.size, "$tokens")
    }

    @Test
    fun `la tokenizacion ignora las palabras de una letra`() {
        val tokens = t("a b cd")
        assertEquals(listOf("cd"), tokens)
    }

    @Test
    fun `la tokenizacion parte por lo que no es alfanumerico`() {
        assertEquals(4, t("hola, mundo; otra vez").size)
    }

    @Test
    fun `plural, verbo y gerundio comparten raiz`() {
        assertEquals(t("script"), t("scripts"))
        assertEquals(t("script"), t("scripting"))
        assertEquals(t("aplicar"), t("aplico"))
        assertEquals(t("exportar"), t("exporto"))
    }

    @Test
    fun `una derivacion no se confunde con su verbo`() {
        assertNotEquals(t("ejecutar"), t("ejecutable"))
        assertEquals(t("ejecutable"), t("ejecutables"))
    }

    @Test
    fun `C++ no se pierde y no es lo mismo que un archivo cpp`() {
        assertEquals(listOf("cplusplus"), t("C++"))
        assertNotEquals(t("C++"), t("main.cpp").filter { it != "main" })
    }

    @Test
    fun `el nombre del motor no cuenta pero lo que le sigue si`() {
        assertEquals(t("CLI"), t("FunshiEngineCLI"))
    }

    @Test
    fun `cirilico y japones se tokenizan`() {
        assertTrue(t("скрипт на C++").contains("скрипт"))
        val ja = t("スクリプトを作成")
        assertTrue("スク" in ja && "作成" in ja, "$ja")
    }

    @Test
    fun `un indice vacio no devuelve nada`() {
        val index = Bm25Index(emptyList())
        assertEquals(0, index.size)
        assertTrue(index.search("cualquier cosa", 5).isEmpty())
    }

    @Test
    fun `la busqueda devuelve el chunk que mas coincide`() {
        val index = Bm25Index(
            listOf(
                chunk("el render usa Vulkan y OpenGL"),
                chunk("la configuracion del render esta en el archivo"),
                chunk("un tutorial de shaders"),
            ),
        )
        val resultados = index.search("shaders", 3)
        assertEquals(1, resultados.size, "sólo un chunk habla de shaders")
        assertTrue("shaders" in resultados[0].first.text)
    }

    @Test
    fun `la busqueda ordena por relevancia`() {
        val index = Bm25Index(listOf(chunk("render"), chunk("render render render vulkan"), chunk("no dice nada")))
        val resultados = index.search("render", 3)
        assertEquals(2, resultados.size)
        assertTrue("vulkan" in resultados[0].first.text, "el chunk con más apariciones va primero")
    }

    @Test
    fun `la busqueda respeta el limite de resultados`() {
        val index = Bm25Index(List(10) { chunk("render $it") })
        assertEquals(3, index.search("render", 3).size)
    }

    @Test
    fun `una busqueda sin coincidencias devuelve nada`() {
        val index = Bm25Index(listOf(chunk("el render dibuja")))
        assertTrue(index.search("teclado", 5).isEmpty())
    }

    @Test
    fun `una consulta vacia no devuelve nada`() {
        val index = Bm25Index(listOf(chunk("el render dibuja")))
        assertTrue(index.search("", 5).isEmpty())
        assertTrue(index.search("   ", 5).isEmpty())
    }

    @Test
    fun `el titulo y el path tambien cuentan para la busqueda`() {
        val index = Bm25Index(listOf(chunk("contenido cualquiera", "guia-de-shaders.md")))
        assertEquals(1, index.search("shaders", 5).size, "el nombre del archivo tiene que ayudar a encontrarlo")
    }

    @Test
    fun `como hago un script en cpp encuentra la plantilla de C++ y no los listados de archivos`() {
        val index = Bm25Index(
            listOf(
                chunk("src/main.cpp\nsrc/scripts/Jugador.cpp\nsrc/scripts/Enemigo.cpp\nsrc/ui.cpp", seccion = "Árbol de archivos"),
                chunk("```cpp\nclass FUNSHI_NOMBRE_CLASE : public IScriptBehaviour {}\n```", seccion = "14. Scripting C++ › 13.1 Plantilla"),
                chunk("```java\npublic class Jugador extends ScriptJava {}\n```", seccion = "15. Scripting Java › 15.1 Plantilla"),
            ),
        )
        val top = index.search("Como hago un script en cpp", 3).first().first
        assertTrue("IScriptBehaviour" in top.text, top.seccion)
    }

    @Test
    fun `la pregunta pesa mas que la anterior en un seguimiento`() {
        val index = Bm25Index(
            listOf(
                chunk("plantilla de script", seccion = "Scripting Java"),
                chunk("plantilla de script", seccion = "Scripting C++ › Plantilla"),
            ),
        )
        val top = index.search(listOf("y ahora en C++?" to 1.0, "crear un script en Java" to 0.35), 2).first().first
        assertTrue("C++" in top.seccion)
    }

    @Test
    fun `de un documento traducido se usa solo la version del idioma pedido`() {
        val index = Bm25Index(
            listOf(
                chunk("exportar juego", "doc/MANUAL.md", idioma = "es"),
                chunk("export game exportar", "doc/MANUAL.en.md", idioma = "en"),
                chunk("Spiel exportieren exportar", "doc/MANUAL.de.md", idioma = "de"),
            ),
        )
        assertEquals(setOf("en"), index.search("exportar", 5, "en").map { it.first.idioma }.toSet())
        assertEquals(setOf("es"), index.search("exportar", 5, "es").map { it.first.idioma }.toSet())
        // Sin traducción al idioma pedido: el original en español.
        assertEquals(setOf("es"), index.search("exportar", 5, "ja").map { it.first.idioma }.toSet())
    }

    @Test
    fun `el mismo texto en dos fuentes va una sola vez`() {
        val a = Chunk("repoA", "doc/x.md", "", "texto del render")
        val b = Chunk("repoB", "doc/x.md", "", "texto del render")
        assertEquals(1, Bm25Index(listOf(a, b)).search("render", 5).size)
    }

    @Test
    fun `si pide un ejemplo gana el fragmento con el codigo y no el que lo resume`() {
        val index = Bm25Index(
            listOf(
                chunk(
                    "La guía de scripts del motor trae la plantilla de un script Java y de uno C++ con ejemplos, " +
                        "y el lenguaje de cada uno.",
                    seccion = "CLI › Chat › Scripts del motor",
                ),
                chunk("```cpp\nclass FUNSHI_NOMBRE_CLASE : public IScriptBehaviour {}\n```", seccion = "14. Scripting C++ › 13.1 Plantilla"),
            ),
        )
        val top = index.search(listOf("Ahora quiero ver otro ejemplo en otro lenguaje, como C++" to 1.0, "crear un script en Java" to 0.2), 2)
        assertTrue("IScriptBehaviour" in top.first().first.text, top.first().first.seccion)
    }
}
