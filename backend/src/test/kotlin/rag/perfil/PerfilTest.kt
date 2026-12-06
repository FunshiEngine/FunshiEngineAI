package rag.perfil

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PerfilTest {

    @Test
    fun `el perfil es Silvy de FunshiEngine y prohibe presentarse como otra empresa`() {
        val t = Perfil.texto
        assertTrue(t.startsWith("Sos Silvy"), t.take(80))
        assertTrue("FunshiEngine" in t)
        assertTrue("Nunca te presentes como un modelo" in t)
        assertTrue("No te presentes en cada respuesta" in t)
        assertFalse("{nombre}" in t, "quedó el marcador sin reemplazar")
    }

    @Test
    fun `el prompt de Docs nuevo no define otra identidad y el viejo se reconoce para reemplazarlo`() {
        val nuevo = rag.config.AppConfig::class.java.getResourceAsStream("/default_system_prompt.md")!!
            .readBytes().toString(Charsets.UTF_8)
        assertFalse("Eres un asistente" in nuevo)
        assertTrue(rag.config.AppConfig.PROMPT_DOCS_V1.startsWith("Eres un asistente técnico"))
    }
}
