package binarios

import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PerfilCompartidoTest {

    /** Cuenta cuántas veces se ejecutan programas para detectar el hardware. */
    private class SistemaContado : Sistema {
        val llamadas = AtomicInteger()
        override fun ejecutar(cmd: List<String>, timeoutMs: Long): Salida? { llamadas.incrementAndGet(); return null }
        override fun existe(ruta: Path) = false
        override fun listar(dir: Path) = emptyList<String>()
    }

    @Test
    fun `el perfil se detecta una vez por proceso y se puede forzar`() {
        val sistema = SistemaContado()
        val linux = Plataforma(So.LINUX, Arch.X64)
        DetectorHardware.compartido(linux, sistema = sistema)
        val primera = sistema.llamadas.get()
        assertTrue(primera > 0, "la detección corre programas")
        repeat(5) { DetectorHardware.compartido(linux, sistema = sistema) }
        assertEquals(primera, sistema.llamadas.get(), "no vuelve a correr programas")
        DetectorHardware.compartido(linux, forzar = true, sistema = sistema)
        assertEquals(primera * 2, sistema.llamadas.get(), "forzar vuelve a detectar")
    }
}
