package llm.provider

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** El proveedor se deduce de la URL: de eso depende qué clave se usa. */
class ProvidersTest {

    @Test
    fun `cada url conocida es de su proveedor`() {
        assertEquals("google", Providers.forUrl("https://generativelanguage.googleapis.com/v1beta/openai"))
        assertEquals("openai", Providers.forUrl("https://api.openai.com/v1"))
        assertEquals("nvidia", Providers.forUrl("https://integrate.api.nvidia.com/v1/"))
        assertEquals("openrouter", Providers.forUrl("https://openrouter.ai/api/v1"))
        assertEquals("groq", Providers.forUrl("https://api.groq.com/openai/v1"))
        assertEquals("xai", Providers.forUrl("https://api.x.ai/v1"))
    }

    @Test
    fun `en localhost decide el puerto`() {
        assertEquals("ollama", Providers.forUrl("http://localhost:11434/v1"))
        assertEquals("ollama", Providers.forUrl("http://127.0.0.1:11434/v1"))
        assertEquals("lmstudio", Providers.forUrl("http://localhost:1234/v1"))
        assertEquals(Providers.CUSTOM, Providers.forUrl("http://localhost:8000/v1"))
    }

    @Test
    fun `un servidor propio tiene su propia clave por host`() {
        assertEquals("custom:mi-vllm.lan:8000", Providers.keyIdFor("http://mi-vllm.lan:8000/v1"))
        assertEquals("custom:ia.empresa.com", Providers.keyIdFor("https://ia.empresa.com/v1"))
        assertEquals("openai", Providers.keyIdFor("https://api.openai.com/v1"))
    }

    @Test
    fun `una url rota no explota`() {
        assertEquals(Providers.CUSTOM, Providers.forUrl("sk-esto-es-una-clave"))
        assertEquals(Providers.CUSTOM, Providers.forUrl(""))
    }

    @Test
    fun `las urls locales no piden clave`() {
        assertTrue(Providers.isLocalUrl("http://localhost:1234/v1"))
        assertFalse(Providers.isLocalUrl("https://api.openai.com/v1"))
    }
}
