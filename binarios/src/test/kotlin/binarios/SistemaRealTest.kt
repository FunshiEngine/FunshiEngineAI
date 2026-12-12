package binarios

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class SistemaRealTest {

    private val java = ProcessHandle.current().info().command().orElseThrow()

    private fun programa(dir: Path, nombre: String, cuerpo: String): String {
        val f = dir.resolve("$nombre.java")
        Files.writeString(f, "class $nombre { public static void main(String[] a) throws Exception { $cuerpo } }")
        return f.toString()
    }

    @Test
    fun `devuelve toda la salida y el codigo`(@TempDir tmp: Path) {
        val fuente = programa(tmp, "Mucho", "for (int i = 0; i < 20000; i++) System.out.println(\"linea \" + i); System.exit(2);")
        val salida = SistemaReal.ejecutar(listOf(java, fuente), timeoutMs = 60_000)!!
        assertEquals(2, salida.codigo)
        assertTrue(salida.texto.contains("linea 19999"), salida.texto.takeLast(200))
    }

    @Test
    fun `un proceso que no termina a tiempo da null`(@TempDir tmp: Path) {
        val fuente = programa(tmp, "Colgado", "Thread.sleep(120000);")
        assertNull(SistemaReal.ejecutar(listOf(java, fuente), timeoutMs = 1_500))
    }

    @Test
    fun `un programa que no existe da null`() {
        assertNull(SistemaReal.ejecutar(listOf("no-existe-este-programa-funshi")))
    }
}
