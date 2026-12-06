package app.uml

import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** Borrador e historial de la pantalla UML (P13). */
class UmlTrabajoTest {

    @Test
    fun `el nombre de la version lleva la fecha y un slug del contenido`() {
        val nombre = nombreVersion(
            LocalDateTime.of(2026, 12, 6, 13, 5, 9),
            "stateDiagram-v2\n    [*] --> Inactivo\n",
        )
        assertEquals("20261206-130509-inactivo.mmd", nombre)
    }

    @Test
    fun `el slug salta la cabecera y limpia signos`() {
        assertEquals("classanimal", slugDe("classDiagram\n  class Animal\n"))
        assertEquals("diagrama", slugDe("classDiagram\n"))
        assertTrue(slugDe("flowchart LR\n  A[Inicio] --> B").startsWith("ainicio"))
    }

    @Test
    fun `la fecha del nombre se muestra legible`() {
        assertEquals("06/12 13:05", fechaDeNombre("20261206-130509-estados.mmd"))
        assertEquals("", fechaDeNombre("cualquier-cosa.mmd"))
    }

    @Test
    fun `el historial conserva solo las ultimas doce versiones`(@TempDir dir: Path) {
        Files.createDirectories(dir)
        for (i in 1..15) {
            val nombre = "20261206-1305%02d-a.mmd".format(i)
            Files.writeString(dir.resolve(nombre), "classDiagram\n  class A$i")
        }
        assertEquals(3, podarHistorial(dir))
        val quedan = listarHistorial(dir)
        assertEquals(12, quedan.size)
        assertTrue(quedan.first().archivo.fileName.toString().startsWith("20261206-130515"))
        assertTrue(quedan.none { it.archivo.fileName.toString().startsWith("20261206-130503") })
    }

    @Test
    fun `el historial lista de la version mas nueva a la mas vieja`(@TempDir dir: Path) {
        Files.createDirectories(dir)
        Files.writeString(dir.resolve("20261206-130500-clases.mmd"), "classDiagram\n  class A")
        Files.writeString(dir.resolve("20261206-131000-estados.mmd"), "stateDiagram-v2\n  [*] --> B")
        val lista = listarHistorial(dir)
        assertEquals(2, lista.size)
        assertEquals("06/12 13:10", lista[0].fecha)
        assertEquals("[*] --> B", lista[0].titulo)
        assertEquals("class A", lista[1].titulo)
    }
}
