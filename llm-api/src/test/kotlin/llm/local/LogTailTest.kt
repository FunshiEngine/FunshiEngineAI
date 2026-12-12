package llm.local

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class LogTailTest {

    @Test
    fun `la cola del log no se come lineas con texto multibyte`(@TempDir tmp: Path) {
        // Cada línea ocupa más bytes que caracteres (ñ, á, emoji).
        val lineas = (1..200).map { "línea $it: añadiendo carga ñandú 🚀" }
        val log = tmp.resolve("server.log")
        Files.writeString(log, lineas.joinToString("\n") + "\n")

        val cola = LocalServerManager.logTail(log, maxLines = 5, maxBytes = 1024)
        assertEquals(lineas.takeLast(5).joinToString("\n"), cola)
    }

    @Test
    fun `un log chico se devuelve entero`(@TempDir tmp: Path) {
        val log = tmp.resolve("server.log")
        Files.writeString(log, "uno\ndos\n")
        assertEquals("uno\ndos", LocalServerManager.logTail(log, maxLines = 12, maxBytes = 4096))
    }

    @Test
    fun `sin log lo dice`(@TempDir tmp: Path) {
        assertEquals("(log vacío)", LocalServerManager.logTail(tmp.resolve("no-existe.log")))
    }
}
