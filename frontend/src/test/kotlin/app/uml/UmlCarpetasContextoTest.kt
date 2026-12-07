package app.uml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/** Carpetas como contexto de la IA UML (P16). */
class UmlCarpetasContextoTest {

    @TempDir
    lateinit var raiz: Path

    private fun escribir(relativa: String, texto: String = "x") {
        val p = raiz.resolve(relativa)
        Files.createDirectories(p.parent)
        Files.writeString(p, texto)
    }

    @Test
    fun `recorre subcarpetas y filtra por extension`() {
        escribir("src/Main.kt")
        escribir("src/util/Lista.kt")
        escribir("docs/arquitectura.mmd")
        escribir("logo.png")
        escribir("notas.bin")
        val rutas = recorrerCarpeta(raiz).map { it.relativa }
        assertEquals(listOf("docs/arquitectura.mmd", "src/Main.kt", "src/util/Lista.kt"), rutas)
    }

    @Test
    fun `salta carpetas de compilados, dependencias y control de versiones`() {
        escribir("build/Gen.kt")
        escribir("node_modules/lib/index.js")
        escribir(".git/config.txt")
        escribir("src/App.kt")
        assertEquals(listOf("src/App.kt"), recorrerCarpeta(raiz).map { it.relativa })
    }

    @Test
    fun `las carpetas ocultas que no son de herramientas se recorren`() {
        escribir(".local/planes/P1.md")
        assertEquals(listOf(".local/planes/P1.md"), recorrerCarpeta(raiz).map { it.relativa })
    }

    @Test
    fun `respeta los patrones simples del gitignore`() {
        escribir(".gitignore", "# comentario\n*.log.txt\ngenerado/\n/raiz.kt\n!importante.kt\n")
        escribir("generado/Auto.kt")
        escribir("src/generado.kt")
        escribir("raiz.kt")
        escribir("src/raiz.kt")
        escribir("traza.log.txt")
        val rutas = recorrerCarpeta(raiz).map { it.relativa }
        assertEquals(listOf("src/generado.kt", "src/raiz.kt"), rutas)
    }

    @Test
    fun `reglas con comodines dobles y anclas intermedias`() {
        val reglas = ReglasIgnorar(listOf("docs/**/borrador*", "a?c.kt"))
        assertTrue(reglas.ignora("docs/x/y/borrador1.md", esCarpeta = false))
        assertTrue(reglas.ignora("docs/borrador.md", esCarpeta = false))
        assertFalse(reglas.ignora("src/borrador.md", esCarpeta = false))
        assertTrue(reglas.ignora("src/abc.kt", esCarpeta = false))
        assertFalse(reglas.ignora("src/abbc.kt", esCarpeta = false))
    }

    @Test
    fun `al elegir se priorizan diagramas y archivos chicos dentro del tope`() {
        val c = listOf(
            Candidato(raiz.resolve("a.kt"), "a.kt", 900),
            Candidato(raiz.resolve("b.kt"), "b.kt", 100),
            Candidato(raiz.resolve("c.mmd"), "c.mmd", 800),
            Candidato(raiz.resolve("d.kt"), "d.kt", 200),
        )
        val (entran, afuera) = elegirDeCarpeta(c, maxArchivos = 3, maxBytes = 1_200)
        assertEquals(listOf("b.kt", "c.mmd", "d.kt"), entran.map { it.relativa })
        assertEquals(1, afuera)
    }

    @Test
    fun `un archivo grande cuenta solo lo que se adjunta de el`() {
        val c = listOf(Candidato(raiz.resolve("enorme.kt"), "enorme.kt", 10_000_000))
        val (entran, _) = elegirDeCarpeta(c, maxArchivos = 5, maxBytes = MAX_BYTES_ARCHIVO)
        assertEquals(1, entran.size)
    }

    @Test
    fun `una carpeta es un solo chip y los archivos sueltos uno cada uno`() {
        val archivos = listOf(
            ArchivoContexto("src/A.kt", "a", grupo = "/p/src", clave = "/p/src/A.kt", carpeta = true),
            ArchivoContexto("Suelto.kt", "s", grupo = "/q/Suelto.kt", clave = "/q/Suelto.kt"),
            ArchivoContexto("src/B.kt", "b", grupo = "/p/src", clave = "/p/src/B.kt", carpeta = true),
        )
        val grupos = gruposDe(archivos)
        assertEquals(listOf("src/ · 2 archivos", "Suelto.kt"), grupos.map { it.etiqueta })
        assertTrue(grupos.first().carpeta)
    }

    @Test
    fun `preparar conserva grupo y clave de cada archivo`() {
        val a = ArchivoContexto("src/A.kt", "a", grupo = "/p/src", clave = "/p/src/A.kt", carpeta = true)
        val (listos, _) = prepararContexto(listOf(a))
        assertEquals(a, listos.single())
    }
}
