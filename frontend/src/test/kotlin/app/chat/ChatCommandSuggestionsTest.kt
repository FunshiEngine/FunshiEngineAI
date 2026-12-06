package app.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Sugerencias de comandos del redactor: filtrado por prefijo y orden por uso
 * (alfabético cuando todavía no hay historial).
 */
class ChatCommandSuggestionsTest {

    @Test
    fun `solo la barra sugiere los cinco primeros alfabeticos sin historial`() {
        val esperados = CHAT_COMMANDS.map { it.name }.sorted().take(5)
        assertEquals(esperados, comandosSugeridos("/", emptyMap()).map { it.name })
    }

    @Test
    fun `las letras descartan por prefijo`() {
        assertEquals(
            listOf("permisos", "permitir-archivos", "permitir-mcp", "permitir-web"),
            comandosSugeridos("/per", emptyMap()).map { it.name },
        )
    }

    @Test
    fun `los mas usados van primero y los empates quedan alfabeticos`() {
        val usos = mapOf("revocar-mcp" to 9, "voz" to 4)
        val nombres = comandosSugeridos("/", usos).map { it.name }
        assertEquals("revocar-mcp", nombres.first())
        assertEquals("voz", nombres[1])
        // Los tres restantes no tienen historial: alfabéticos entre sí.
        assertEquals(nombres.drop(2).sorted(), nombres.drop(2))
    }

    @Test
    fun `al empezar un argumento ya no hay sugerencias`() {
        assertTrue(comandosSugeridos("/model gpt", emptyMap()).isEmpty())
    }

    @Test
    fun `el comando escrito completo encabeza las sugerencias`() {
        // voz-off también empieza con "voz": el exacto va primero.
        assertEquals(
            listOf("voz", "voz-off"),
            comandosSugeridos("/voz", emptyMap()).map { it.name },
        )
    }

    @Test
    fun `un texto sin barra no sugiere nada`() {
        assertTrue(comandosSugeridos("hola", emptyMap()).isEmpty())
    }
}
