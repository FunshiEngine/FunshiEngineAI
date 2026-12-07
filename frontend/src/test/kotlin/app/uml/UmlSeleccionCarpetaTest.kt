package app.uml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Path

/** Panel para elegir qué archivos de una carpeta entran al contexto (P17). */
class UmlSeleccionCarpetaTest {

    private fun c(relativa: String, bytes: Long = 1_000) = Candidato(Path.of("/p/$relativa"), relativa, bytes)

    private val candidatos = listOf(
        c("Main.kt", 2_000),
        c("README.md", 500),
        c("src/Lista.kt", 4_000),
        c("src/modelo/Nodo.kt", 3_000),
        c("test/ListaTest.kt", 6_000),
    )
    private val todos = candidatos.map { it.relativa }.toSet()

    @Test
    fun `la raiz muestra subcarpetas primero con totales y despues archivos`() {
        val entradas = entradasDe(candidatos, "", setOf("src/Lista.kt"))
        assertEquals(listOf("src", "test", "Main.kt", "README.md"), entradas.map { it.nombre })
        val src = entradas.first()
        assertTrue(src.carpeta)
        assertEquals(2, src.archivos)
        assertEquals(1, src.marcados)
        assertEquals(7_000, src.bytes)
    }

    @Test
    fun `una subcarpeta lista solo su contenido directo`() {
        val entradas = entradasDe(candidatos, "src", emptySet())
        assertEquals(listOf("src/modelo", "src/Lista.kt"), entradas.map { it.relativa })
    }

    @Test
    fun `las carpetas que solo tienen otra carpeta se muestran juntas`() {
        val profundos = listOf(c("src/main/kotlin/app/A.kt"), c("src/main/kotlin/app/ui/B.kt"), c("doc/x.md"))
        assertEquals(listOf("doc", "src/main/kotlin/app"), entradasDe(profundos, "", emptySet()).map { it.relativa })
        assertEquals(listOf("src/main/kotlin/app/ui", "src/main/kotlin/app/A.kt"), entradasDe(profundos, "src/main/kotlin/app", emptySet()).map { it.relativa })
        assertEquals("main/kotlin/app", entradasDe(profundos, "src", emptySet()).single().nombre)
    }

    @Test
    fun `la casilla de una carpeta llena o vacia todo lo de adentro`() {
        val lleno = alternarCarpeta(candidatos, "src", setOf("src/Lista.kt"))
        assertEquals(setOf("src/Lista.kt", "src/modelo/Nodo.kt"), lleno)
        assertEquals(emptySet<String>(), alternarCarpeta(candidatos, "src", lleno))
        assertEquals(todos, alternarCarpeta(candidatos, "", emptySet()))
    }

    @Test
    fun `el uso corta cada archivo en el tope por archivo`() {
        val grande = listOf(c("enorme.kt", 100_000), c("chico.kt", 1_000))
        val uso = usoDe(grande, setOf("enorme.kt", "chico.kt"))
        assertEquals(2, uso.archivos)
        assertEquals(MAX_BYTES_ARCHIVO + 1_000L, uso.bytes)
    }

    @Test
    fun `entra respeta archivos y bytes libres`() {
        val uso = usoDe(candidatos, todos)
        assertTrue(entraEnCupo(uso, 5, 15_500))
        assertFalse(entraEnCupo(uso, 4, 15_500))
        assertFalse(entraEnCupo(uso, 5, 15_499))
    }

    @Test
    fun `truncar deja lo que entra con diagramas primero y despues los mas chicos`() {
        val truncado = truncarSeleccion(candidatos, todos, cupoArchivos = 3, cupoBytes = 6_000)
        assertEquals(setOf("README.md", "Main.kt", "src/modelo/Nodo.kt"), truncado)
        assertTrue(entraEnCupo(usoDe(candidatos, truncado), 3, 6_000))
    }

    @Test
    fun `truncar no suma lo que estaba desmarcado`() {
        val marcados = setOf("test/ListaTest.kt", "Main.kt")
        assertEquals(setOf("Main.kt"), truncarSeleccion(candidatos, marcados, 10, 3_000))
    }

    @Test
    fun `las migas van de la raiz a la carpeta actual`() {
        assertEquals(listOf("proyecto" to ""), migasDe("proyecto", ""))
        assertEquals(
            listOf("proyecto" to "", "src" to "src", "modelo" to "src/modelo"),
            migasDe("proyecto", "src/modelo"),
        )
    }
}
