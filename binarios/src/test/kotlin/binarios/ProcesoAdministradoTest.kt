package binarios

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** El propio `java` hace de programa externo: funciona igual en Linux y Windows. */
class ProcesoAdministradoTest {

    private val java = ProcessHandle.current().info().command().orElseThrow()

    private fun programa(dir: Path, nombre: String, cuerpo: String): String {
        val f = dir.resolve("$nombre.java")
        Files.writeString(f, "class $nombre { public static void main(String[] a) throws Exception { $cuerpo } }")
        return f.toString()
    }

    /** Un programa que lanza un hijo colgado y se queda esperando. */
    private fun conHijo(dir: Path): String {
        val hijo = programa(dir, "Hijo", "Thread.sleep(120000);")
        return programa(
            dir, "Padre",
            "new ProcessBuilder(\"${java.replace("\\", "\\\\")}\", \"${hijo.replace("\\", "\\\\")}\").start();" +
                " System.out.println(\"listo\"); System.out.flush(); Thread.sleep(120000);",
        )
    }

    @Test
    fun `devuelve stdout y stderr juntos con el codigo`(@TempDir tmp: Path) {
        val fuente = programa(tmp, "Ambos", "System.out.println(\"afuera\"); System.err.println(\"error\"); System.exit(4);")
        val salida = ProcesoAdministrado.lanzar(listOf(java, fuente)).esperar(60_000)!!
        assertEquals(4, salida.codigo)
        assertTrue(salida.texto.contains("afuera") && salida.texto.contains("error"), salida.texto)
    }

    @Test
    fun `al vencer el plazo mata el proceso y sus hijos`(@TempDir tmp: Path) {
        val proceso = ProcesoAdministrado.lanzar(listOf(java, conHijo(tmp)))
        val hijos = esperarHijos(proceso.pid)
        assertNull(proceso.esperar(500))
        terminado(proceso.pid)
        assertFalse(proceso.vivo)
        assertTrue(hijos.all { it.onExit().get(10, TimeUnit.SECONDS) != null && !it.isAlive })
    }

    @Test
    fun `cancelar la espera mata el proceso y sus hijos`(@TempDir tmp: Path) {
        val proceso = ProcesoAdministrado.lanzar(listOf(java, conHijo(tmp)))
        val hijos = esperarHijos(proceso.pid)
        assertThrows(TimeoutCancellationException::class.java) {
            runBlocking { withTimeout(500) { proceso.esperar() } }
        }
        terminado(proceso.pid)
        assertFalse(proceso.vivo)
        assertTrue(hijos.all { it.onExit().get(10, TimeUnit.SECONDS) != null && !it.isAlive })
    }

    /** Espera a que el proceso termine (destroyForcibly no espera). */
    private fun terminado(pid: Long) {
        ProcessHandle.of(pid).ifPresent { it.onExit().get(10, TimeUnit.SECONDS) }
    }

    /** Espera hasta 60 s a que el padre lance a su hijo (compilar el .java tarda). */
    private fun esperarHijos(pid: Long): List<ProcessHandle> {
        val padre = ProcessHandle.of(pid).orElseThrow()
        val limite = System.nanoTime() + 60_000_000_000L
        while (System.nanoTime() < limite) {
            val hijos = padre.descendants().toList()
            if (hijos.isNotEmpty()) return hijos
            Thread.sleep(100)
        }
        error("el programa no lanzó a su hijo")
    }
}
