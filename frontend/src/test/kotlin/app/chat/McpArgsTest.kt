package app.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Argumentos MCP editados como texto (P11). */
class McpArgsTest {

    @Test
    fun `una linea por argumento, sin blancos ni espacios sobrantes`() {
        val texto = "  --root\n\n /tmp/proyecto \n--verbose  \n"
        assertEquals(listOf("--root", "/tmp/proyecto", "--verbose"), parseMcpArgs(texto))
    }

    @Test
    fun `texto vacio no produce argumentos`() {
        assertEquals(emptyList<String>(), parseMcpArgs(""))
    }

    @Test
    fun `el texto editable conserva el orden de los argumentos`() {
        assertEquals("a\nb c", mcpArgsText(listOf("a", "b c")))
        assertEquals(listOf("a", "b c"), parseMcpArgs(mcpArgsText(listOf("a", "b c"))))
    }
}
