package uml.perf

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import uml.layout.construirEscena
import uml.model.ClassDiagram
import uml.model.RelacionTipo
import uml.model.UmlClass
import uml.model.UmlRelation
import kotlin.random.Random

/**
 * Mediciones de tiempo del layout UML. No corren con `test` ni en la CI: se
 * corren a mano con `./gradlew perfTest` y cada prueba imprime cuánto tardó.
 */
@Tag("perf")
class RendimientoUmlTest {

    private fun diagrama(clases: Int, relaciones: Int): ClassDiagram {
        val r = Random(4)
        val lista = (0 until clases).map { UmlClass("C$it", atributos = listOf("+id: Int", "-nombre: String")) }
        val rel = (0 until relaciones).map {
            val a = r.nextInt(clases)
            val b = r.nextInt(clases)
            UmlRelation("C$a", "C$b", RelacionTipo.entries[r.nextInt(RelacionTipo.entries.size)])
        }
        return ClassDiagram(lista, rel)
    }

    @Test
    fun `layout de diagramas de clases`() {
        for ((clases, relaciones) in listOf(50 to 80, 150 to 250, 300 to 500)) {
            val d = diagrama(clases, relaciones)
            construirEscena(d) // calentamiento del JIT
            val inicio = System.nanoTime()
            val escena = construirEscena(d)
            val ms = (System.nanoTime() - inicio) / 1_000_000.0
            println("[perf] %-45s %10.2f ms".format("UML: $clases clases, $relaciones relaciones", ms))
            assertTrue(escena.toString().isNotEmpty())
        }
    }
}
