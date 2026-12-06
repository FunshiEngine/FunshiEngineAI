package app.chat

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Capacidad de visión de los modelos remotos usada por el selector. */
class ChatVisionTest {

    @Test
    fun `reconoce familias multimodales conocidas`() {
        listOf(
            "gpt-4o-mini",
            "gpt-4.1",
            "gpt-5",
            "gemini-3.8-flash",
            "grok-4",
            "grok-2-vision-1212",
            "qwen2.5-vl-7b-instruct",
            "llama-3.2-90b-vision-preview",
            "llava:13b",
            "moondream",
            "gemma3:12b",
            "claude-3-7-sonnet",
            "o3",
        ).forEach { modelo ->
            assertTrue(modeloRemotoVe(modelo), "debería ver imágenes: $modelo")
        }
    }

    @Test
    fun `los modelos de texto o desconocidos no habilitan imagenes`() {
        listOf(
            "llama-3.3-70b-versatile",
            "mixtral-8x7b-instruct",
            "deepseek-chat",
            "phi-4-mini",
            "openrouter/auto",
            "local-model",
            "",
        ).forEach { modelo ->
            assertFalse(modeloRemotoVe(modelo), "no debería ver imágenes: $modelo")
        }
    }
}
