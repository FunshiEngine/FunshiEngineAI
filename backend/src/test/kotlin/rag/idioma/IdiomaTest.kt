package rag.idioma

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class IdiomaTest {

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "es|¿Cómo hago un script en C++ para el motor?",
            "es|Bueno, ahora me gustaría ver otro ejemplo con el lenguaje C++",
            "en|How do I write a C++ script for the engine?",
            "pt|Como eu faço um script em C++ para o motor? Não entendi.",
            "de|Wie exportiere ich mein Spiel für Windows?",
            "fr|Comment créer un script pour le moteur ?",
            "ru|Как создать скрипт на C++?",
            "ja|C++でスクリプトを作成するには？",
        ],
    )
    fun `detecta el idioma de preguntas reales`(esperado: String, texto: String) {
        assertEquals(esperado, Idioma.detectar(texto)?.codigo, texto)
    }

    @Test
    fun `lo corto o ambiguo no se detecta con seguridad`() {
        assertTrue(Idioma.detectar("ok")?.seguro != true)
        assertNull(Idioma.detectar("```cpp\nint main() {}\n```"))
    }

    @Test
    fun `la conversacion no salta de idioma por un ok o por codigo`() {
        val previas = listOf("How do I export my game for Windows?")
        assertEquals("en", Idioma.deConversacion("ok", previas))
        assertEquals("en", Idioma.deConversacion("```cpp\nvoid onUpdate() {}\n```", previas))
        // Si el usuario cambia de idioma de verdad, se cambia.
        assertEquals("es", Idioma.deConversacion("¿Y cómo lo hago en Linux? No me funciona el ejemplo.", previas))
        // Sin nada: español.
        assertEquals("es", Idioma.deConversacion("ok", emptyList()))
    }

    @Test
    fun `idioma y base por el sufijo del archivo`() {
        assertEquals("en", Idioma.deArchivo("doc/MANUAL_DE_USO.en.md"))
        assertEquals("en", Idioma.deArchivo("doc/uml/DiagramaClases.eng.md"))
        assertEquals("ja", Idioma.deArchivo("README.ja.md"))
        assertNull(Idioma.deArchivo("doc/MANUAL_DE_USO.md"))
        assertEquals("doc/MANUAL_DE_USO.md", Idioma.sinSufijo("doc/MANUAL_DE_USO.ru.md"))
        assertEquals("README.md", Idioma.sinSufijo("README.md"))
    }
}
