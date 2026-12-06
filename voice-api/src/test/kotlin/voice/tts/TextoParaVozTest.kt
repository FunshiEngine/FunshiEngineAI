package voice.tts

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TextoParaVozTest {

    @Test
    fun `el codigo no se lee y el markdown se limpia`() {
        val md = """
            ## Plantilla
            Usá **la plantilla** del editor [1], ver [la guía](https://x.y/z).
            ```cpp
            class A : public IScriptBehaviour {};
            ```
            - Guardalo como `Jugador.cpp` 🚀
            | Tecla | Acción |
            |---|---|
            | F5 | Depurar |
        """.trimIndent()
        val t = TextoParaVoz.limpiar(md)
        assertFalse("IScriptBehaviour" in t, t)
        assertTrue("(bloque de código omitido)" in t, t)
        assertTrue("Usá la plantilla del editor , ver la guía." in t || "Usá la plantilla del editor, ver la guía." in t.replace(" ,", ","), t)
        assertTrue("Guardalo como Jugador.cpp" in t, t)
        assertFalse("**" in t || "#" in t || "http" in t || "🚀" in t || "[1]" in t || "---" in t, t)
        assertTrue("F5" in t && "Depurar" in t, t)
    }

    @Test
    fun `el aviso de codigo va en el idioma de la respuesta`() {
        assertTrue("(code block omitted)" in TextoParaVoz.limpiar("```\nx\n```", "en"))
    }

    @Test
    fun `corta en frases, junta las cortas y parte las largas`() {
        val f = TextoParaVoz.frases("Hola. Soy Silvy. ¿En qué te ayudo hoy con el motor? Listo.")
        assertEquals(listOf("Hola. Soy Silvy. ¿En qué te ayudo hoy con el motor?", "Listo."), f)
        val larga = (1..60).joinToString(", ") { "parte $it" }
        val partes = TextoParaVoz.frases(larga, max = 120)
        assertTrue(partes.size > 1 && partes.all { it.length <= 120 }, "$partes")
        assertEquals(larga.replace(",", "").split(' ').size, partes.joinToString(" ").replace(",", "").split(' ').size)
    }

    @Test
    fun `un texto que empieza con guion no se confunde con una opcion`() {
        assertFalse(TextoParaVoz.limpiar("--help me").startsWith("-"))
    }
}
