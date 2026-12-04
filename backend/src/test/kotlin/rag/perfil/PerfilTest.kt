package rag.perfil

import java.nio.file.Files
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PerfilTest {

    @Test
    fun `el perfil por defecto es Silvy de FunshiEngine y prohibe presentarse como otra empresa`() {
        val t = Perfil.texto(PerfilConfig(), Files.createTempDirectory("perfil-"))
        assertTrue(t.startsWith("Sos Silvy"), t.take(80))
        assertTrue("FunshiEngine" in t)
        assertTrue("Nunca te presentes como un modelo" in t)
        assertFalse("{nombre}" in t, "quedó el marcador sin reemplazar")
    }

    @Test
    fun `usa el archivo editado y el nombre configurado`() {
        val home = Files.createTempDirectory("perfil-")
        val cfg = PerfilConfig(nombre = "Kira")
        Perfil.asegurarArchivo(cfg, home)
        Files.writeString(home.resolve(cfg.archivo), "Sos {nombre}. Hablás corto.")
        assertEquals("Sos Kira. Hablás corto.", Perfil.texto(cfg, home))
        // asegurarArchivo no pisa lo que el usuario editó.
        Perfil.asegurarArchivo(cfg, home)
        assertEquals("Sos Kira. Hablás corto.", Perfil.texto(cfg, home))
    }

    @Test
    fun `apagado no agrega nada y un nombre vacio vuelve a Silvy`() {
        val home = Files.createTempDirectory("perfil-")
        assertEquals("", Perfil.texto(PerfilConfig(activo = false), home))
        assertEquals("Soy Silvy", Perfil.aplicarNombre("Soy {nombre}", "  "))
    }

    @Test
    fun `el prompt de Docs nuevo no define otra identidad y el viejo se reconoce para reemplazarlo`() {
        val nuevo = rag.config.AppConfig::class.java.getResourceAsStream("/default_system_prompt.md")!!
            .readBytes().toString(Charsets.UTF_8)
        assertFalse("Eres un asistente" in nuevo)
        assertTrue(rag.config.AppConfig.PROMPT_DOCS_V1.startsWith("Eres un asistente técnico"))
    }
}
