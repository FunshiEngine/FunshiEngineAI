package app.uml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/** "Abrir" con carpetas: cada diagrama de adentro va a su pestaña. */
class UmlAbrirCarpetaTest {

    private fun escribir(raiz: Path, relativa: String, texto: String = "classDiagram\n  class A") {
        val destino = raiz.resolve(relativa)
        Files.createDirectories(destino.parent)
        Files.writeString(destino, texto)
    }

    private fun nombres(lista: List<ArchivoParaAbrir>, raiz: Path) =
        lista.map { raiz.relativize(it.ruta).joinToString("/") }

    @Test
    fun `una carpeta se recorre con subcarpetas y los diagramas van primero`(@TempDir raiz: Path) {
        escribir(raiz, "README.md", "# hola")
        escribir(raiz, "b.mmd")
        escribir(raiz, "sub/a.puml", "@startuml\nA -> B\n@enduml")
        escribir(raiz, "sub/notas.txt", "nada")
        escribir(raiz, "codigo.kt", "class X")
        val (lista, afuera) = expandirParaAbrir(listOf(raiz))
        assertEquals(listOf("b.mmd", "sub/a.puml", "README.md", "sub/notas.txt"), nombres(lista, raiz))
        assertTrue(lista.all { it.desdeCarpeta })
        assertEquals(0, afuera)
    }

    @Test
    fun `se saltean build, git y lo que ignora el gitignore`(@TempDir raiz: Path) {
        escribir(raiz, "ok.mmd")
        escribir(raiz, "build/generado.mmd")
        escribir(raiz, ".git/x.mmd")
        escribir(raiz, "borradores/viejo.mmd")
        Files.writeString(raiz.resolve(".gitignore"), "borradores/\n")
        assertEquals(listOf("ok.mmd"), nombres(expandirParaAbrir(listOf(raiz)).first, raiz))
    }

    @Test
    fun `un archivo elegido suelto no cuenta como de carpeta y no se repite`(@TempDir raiz: Path) {
        escribir(raiz, "a.mmd")
        escribir(raiz, "b.mmd")
        val suelto = raiz.resolve("a.mmd")
        val (lista, _) = expandirParaAbrir(listOf(suelto, raiz))
        assertEquals(listOf("a.mmd", "b.mmd"), nombres(lista, raiz))
        assertFalse(lista.first().desdeCarpeta)
        assertTrue(lista.last().desdeCarpeta)
    }

    @Test
    fun `el tope cuenta los que quedan afuera`(@TempDir raiz: Path) {
        repeat(5) { escribir(raiz, "d$it.mmd") }
        val (lista, afuera) = expandirParaAbrir(listOf(raiz), max = 3)
        assertEquals(3, lista.size)
        assertEquals(2, afuera)
    }
}
