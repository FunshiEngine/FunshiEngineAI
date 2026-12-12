package binarios

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

class RegistroTest {

    @Test
    fun `escrituras simultaneas no se pisan el temporal ni lo dejan tirado`(@TempDir base: Path) = runBlocking {
        (1..40).map { i ->
            async(Dispatchers.IO) {
                Registro.escribir(base, Registro(rotas = listOf(Rota("b$i", "cpu", "prueba"))))
            }
        }.awaitAll()

        assertEquals(1, Registro.leer(base).rotas.size, "el archivo final es un registro completo")
        val sobrantes = Files.list(base).use { s -> s.filter { it.fileName.toString().endsWith(".tmp") }.toList() }
        assertTrue(sobrantes.isEmpty(), "quedaron temporales: $sobrantes")
    }

    @Test
    fun `el lock del registro espera a otro proceso`(@TempDir base: Path) = runBlocking {
        // Otro proceso (el propio java) toma el lock de <base>/.lock y lo suelta a los 2 s.
        val fuente = base.resolve("Ocupa.java")
        Files.writeString(
            fuente,
            """
            import java.nio.channels.FileChannel;
            import java.nio.file.*;
            class Ocupa {
                public static void main(String[] a) throws Exception {
                    try (var c = FileChannel.open(Path.of(a[0]), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                         var l = c.lock()) {
                        System.out.println("tomado");
                        System.out.flush();
                        Thread.sleep(2000);
                    }
                }
            }
            """.trimIndent(),
        )
        val java = ProcessHandle.current().info().command().orElseThrow()
        val otro = ProcessBuilder(java, fuente.toString(), base.resolve(".lock").toString())
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        try {
            val linea = otro.inputStream.bufferedReader().lineSequence().firstOrNull { it.isNotBlank() }
            assertEquals("tomado", linea)
            val inicio = System.nanoTime()
            Registro.bloquear(base).use { }
            val esperado = (System.nanoTime() - inicio) / 1_000_000
            assertTrue(esperado >= 1000, "tomó el lock en $esperado ms sin esperar al otro proceso")
        } finally {
            otro.destroyForcibly()
            otro.waitFor(10, TimeUnit.SECONDS)
        }
    }
}
