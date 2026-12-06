package app.chat

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import llm.api.LlmChunk
import llm.api.LlmGateway
import llm.api.ToolSpec
import llm.config.ChatMessage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Títulos automáticos de chat (P9). */
class ChatTitleTest {

    @Test
    fun `recorta en una palabra y avisa con elipsis solo si sobra texto`() {
        val largo = recortarEnPalabra("una frase bastante larga que no entra entera en el título del chat")
        assertTrue(largo.endsWith("…"))
        assertTrue(largo.length <= TITULO_MAX_CHARS)
        assertTrue(!largo.dropLast(1).endsWith(" "))
        assertEquals("Hola mundo", recortarEnPalabra("Hola mundo"))
    }

    @Test
    fun `el heuristico limpia marcas markdown y toma la primera frase`() {
        val texto = "## **Receta** de pan\n\nMezclar la harina con agua y sal."
        assertEquals("Receta de pan", tituloHeuristico(texto))
        assertEquals("Plan del viaje", tituloHeuristico("Plan del viaje. Después vemos."))
    }

    @Test
    fun `un mensaje vacio recibe el nombre por defecto`() {
        assertEquals("Chat nuevo", tituloHeuristico("   \n\n"))
    }

    @Test
    fun `el titulo del modelo se limpia de comillas prefijo y punto final`() {
        assertEquals(
            "Plan de viaje a Japón",
            sanearTituloLlm("\"Título: Plan de viaje a Japón.\"\nEsta línea no cuenta."),
        )
        assertNull(sanearTituloLlm("   \n\n"))
    }

    @Test
    fun `el titulo del modelo se limita a seis palabras`() {
        val t = sanearTituloLlm("una dos tres cuatro cinco seis siete")!!
        val palabras = t.removeSuffix("…").split(' ').filter { it.isNotEmpty() }
        assertTrue(palabras.size <= 6, "no puede pasarse de 6 palabras: $t")
    }

    @Test
    fun `el gateway recibe el pedido y devuelve el titulo saneado`() = runBlocking {
        val gw = FakeGateway("\"Clima en Buenos Aires\"")
        val titulo = tituloDesdeGateway(gw, "¿Va a llover hoy en Buenos Aires?", "Sí, a la tarde.")
        assertEquals("Clima en Buenos Aires", titulo)
        assertTrue(gw.ultimos.first().content.contains("Devuelve SOLO un título"))
        assertTrue(gw.ultimos.last().content.contains("Buenos Aires"))
    }

    @Test
    fun `si el modelo falla o responde vacio no hay titulo`() = runBlocking {
        assertNull(tituloDesdeGateway(FakeGateway(error = RuntimeException("sin red")), "hola", "hola"))
        assertNull(tituloDesdeGateway(FakeGateway("   "), "hola", "hola"))
    }

    private class FakeGateway(
        private val respuesta: String = "",
        private val error: Throwable? = null,
    ) : LlmGateway {
        var ultimos: List<ChatMessage> = emptyList()

        override fun chatStream(messages: List<ChatMessage>, tools: List<ToolSpec>?): Flow<LlmChunk> =
            emptyFlow()

        override suspend fun chat(messages: List<ChatMessage>): String {
            ultimos = messages
            error?.let { throw it }
            return respuesta
        }
    }
}
