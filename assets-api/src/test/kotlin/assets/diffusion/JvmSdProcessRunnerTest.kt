package assets.diffusion

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class JvmSdProcessRunnerTest {

    /** El propio `java` hace de proceso lento: funciona igual en Linux y Windows. */
    private fun java(): Path = Path.of(ProcessHandle.current().info().command().orElseThrow())

    private fun programa(dir: Path, nombre: String, cuerpo: String): Path {
        val archivo = dir.resolve("$nombre.java")
        Files.writeString(archivo, "class $nombre { public static void main(String[] a) throws Exception { $cuerpo } }")
        return archivo
    }

    @Test
    fun `cancelar corta el proceso sin esperar a que termine`(@TempDir tmp: Path) {
        val lento = programa(tmp, "Lento", "System.out.println(\"arranco\"); System.out.flush(); Thread.sleep(120000);")
        val inicio = System.nanoTime()
        assertThrows(TimeoutCancellationException::class.java) {
            runBlocking {
                withTimeout(5_000) { JvmSdProcessRunner().run(java(), listOf(lento.toString()), tmp) }
            }
        }
        val segundos = (System.nanoTime() - inicio) / 1_000_000_000.0
        assertTrue(segundos < 60, "la cancelación tardó $segundos s")
    }

    @Test
    fun `un proceso normal devuelve salida y codigo`(@TempDir tmp: Path) = runBlocking {
        val corto = programa(tmp, "Corto", "System.out.println(\"hola\"); System.exit(3);")
        val r = JvmSdProcessRunner().run(java(), listOf(corto.toString()), tmp)
        assertEquals(3, r.exitCode)
        assertTrue(r.output.contains("hola"), r.output)
    }
}
