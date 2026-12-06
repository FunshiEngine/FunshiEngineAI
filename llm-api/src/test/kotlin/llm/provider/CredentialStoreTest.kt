package llm.provider

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

/** Claves: una por proveedor, referencias, variable de entorno y enmascarado. */
class CredentialStoreTest {

    @TempDir
    lateinit var home: Path

    private val env = mutableMapOf<String, String>()
    private fun store() = CredentialStore(home.resolve("config/credentials.json")) { env[it] }

    @Test
    fun `una clave guardada se usa para todas las urls del proveedor`() {
        val s = store()
        s.set("openai", "sk-abcdefgh1234")
        assertEquals("sk-abcdefgh1234", s.keyFor("https://api.openai.com/v1"))
        assertEquals(KeySource.GUARDADA, s.source("openai"))
        assertEquals("", s.keyFor("https://api.groq.com/openai/v1"))
    }

    @Test
    fun `sin clave guardada se usa la variable de entorno estandar`() {
        env["GOOGLE_API_KEY"] = "AIza-desde-env-9876"
        val s = store()
        assertEquals("AIza-desde-env-9876", s.effective("google"))
        assertEquals(KeySource.VARIABLE_ENTORNO, s.source("google"))
        assertEquals("GOOGLE_API_KEY", s.envVarInUse("google"))
        env["GEMINI_API_KEY"] = "AIza-gemini-5555"
        assertEquals("AIza-gemini-5555", s.effective("google"), "GEMINI_API_KEY va primero")
    }

    @Test
    fun `una referencia env se resuelve y se muestra tal cual`() {
        env["MI_CLAVE"] = "nvapi-secreta-0000"
        val s = store()
        s.set("nvidia", "{env:MI_CLAVE}")
        assertEquals("nvapi-secreta-0000", s.effective("nvidia"))
        assertEquals(KeySource.REFERENCIA_ENV, s.source("nvidia"))
        assertEquals("{env:MI_CLAVE}", s.masked("nvidia"), "la referencia no es secreta")
    }

    @Test
    fun `una referencia file lee el archivo relativo a la carpeta de config`() {
        val s = store()
        Files.createDirectories(home.resolve("config"))
        Files.writeString(home.resolve("config/groq.key"), "  gsk-de-archivo  \n")
        s.set("groq", "{file:groq.key}")
        assertEquals("gsk-de-archivo", s.effective("groq"))
        assertEquals(KeySource.REFERENCIA_ARCHIVO, s.source("groq"))
    }

    @Test
    fun `la clave se muestra enmascarada`() {
        val s = store()
        s.set("openai", "sk-abcdefgh1234")
        assertEquals("****1234", s.masked("openai"))
        assertEquals("****", CredentialStore.mask("corta"))
        assertEquals("", s.masked("groq"))
    }

    @Test
    fun `guardar vacio borra y la migracion nunca pisa una existente`() {
        val s = store()
        s.set("openai", "sk-vieja-111111")
        s.mergeIfAbsent(mapOf("openai" to "sk-nueva-222222", "groq" to "gsk-333333"))
        assertEquals("sk-vieja-111111", s.effective("openai"))
        assertEquals("gsk-333333", s.effective("groq"))
        s.set("openai", "  ")
        assertFalse(s.has("openai"))
    }

    @Test
    fun `otra instancia lee lo que escribio la primera`() {
        store().set("openrouter", "sk-or-123456789")
        assertEquals("sk-or-123456789", store().effective("openrouter"))
    }

    @Test
    @EnabledOnOs(OS.LINUX, OS.MAC)
    fun `el archivo queda con permisos 600`() {
        val s = store()
        s.set("openai", "sk-abcdefgh1234")
        val perms = PosixFilePermissions.toString(Files.getPosixFilePermissions(s.file))
        assertEquals("rw-------", perms)
        assertTrue(Files.readString(s.file).contains("\"openai\""))
    }
}
