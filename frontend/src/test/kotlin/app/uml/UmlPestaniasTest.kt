package app.uml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/** Pestañas de archivos abiertos y su sesión (P16). */
class UmlPestaniasTest {

    private val dosPestanias = SesionUml(
        listOf(
            PestaniaGuardada("a1", "clases.mmd", "/p/clases.mmd", "/p/clases.mmd", editado = false),
            PestaniaGuardada("b2", "flujo.mmd", null, "/p/flujo.puml", editado = true),
        ),
        activa = "b2",
    )

    @Test
    fun `la sesion se serializa y se vuelve a leer igual`() {
        assertEquals(dosPestanias, parsearSesion(serializarSesion(dosPestanias)))
    }

    @Test
    fun `una sesion danada salta lineas y no deja una activa inexistente`() {
        val texto = "activa=zz\nbasura\n../x\t0\t\t\tmalo.mmd\nok1\t1\t\t\tbien.mmd\n"
        val sesion = parsearSesion(texto)
        assertEquals(listOf("ok1"), sesion.pestanias.map { it.id })
        assertNull(sesion.activa)
    }

    @Test
    fun `los tabs y saltos en el nombre no rompen el formato`() {
        val raro = SesionUml(listOf(PestaniaGuardada("c3", "a\tb\nc.mmd", null, null, false)), "c3")
        assertEquals("a b c.mmd", parsearSesion(serializarSesion(raro)).pestanias.single().nombre)
    }

    @Test
    fun `guardar y cargar conserva textos y borra los de pestanias cerradas`(@TempDir dir: Path) {
        guardarSesion(dir, dosPestanias, mapOf("a1" to "classDiagram", "b2" to "flowchart TD"))
        val solo = SesionUml(dosPestanias.pestanias.take(1), "a1")
        guardarSesion(dir, solo, mapOf("a1" to "classDiagram\n  class X"))
        val (sesion, textos) = cargarSesion(dir)!!
        assertEquals(solo, sesion)
        assertEquals("classDiagram\n  class X", textos["a1"])
        assertFalse(Files.exists(dir.resolve("b2.mmd")))
    }

    @Test
    fun `cerrar todas las pestanias queda guardado como sesion vacia`(@TempDir dir: Path) {
        guardarSesion(dir, dosPestanias, mapOf("a1" to "classDiagram", "b2" to "flowchart TD"))
        guardarSesion(dir, SesionUml(emptyList(), null), emptyMap())
        val (sesion, textos) = cargarSesion(dir)!!
        assertTrue(sesion.pestanias.isEmpty())
        assertNull(sesion.activa)
        assertTrue(textos.isEmpty())
        assertFalse(Files.exists(dir.resolve("a1.mmd")))
    }

    @Test
    fun `sin sesion guardada no hay nada que cargar`(@TempDir dir: Path) {
        assertNull(cargarSesion(dir.resolve("sesion")))
    }

    @Test
    fun `el borrador de P13 pasa a ser la primera pestana y se borra`(@TempDir uml: Path) {
        Files.writeString(uml.resolve("borrador.mmd"), "stateDiagram-v2\n  [*] --> A\n")
        Files.writeString(uml.resolve("borrador.nombre"), "estados.mmd\n")
        val dir = uml.resolve("sesion")
        val (sesion, textos) = migrarBorrador(uml, dir) { "m1" }!!
        assertEquals("estados.mmd", sesion.pestanias.single().nombre)
        assertEquals("m1", sesion.activa)
        assertTrue(textos.getValue("m1").startsWith("stateDiagram-v2"))
        assertFalse(Files.exists(uml.resolve("borrador.mmd")))
        assertNotNull(cargarSesion(dir))
        assertNull(migrarBorrador(uml, dir) { "m2" })
    }

    @Test
    fun `al cerrar queda activa la vecina de la derecha o la de la izquierda`() {
        val ids = listOf("a", "b", "c")
        assertEquals("c", vecinaTrasCerrar(ids, "b", "b"))
        assertEquals("b", vecinaTrasCerrar(ids, "c", "c"))
        assertEquals("a", vecinaTrasCerrar(ids, "c", "a"))
        assertNull(vecinaTrasCerrar(listOf("a"), "a", "a"))
    }

    @Test
    fun `ctrl tab da la vuelta en los dos sentidos`() {
        val ids = listOf("a", "b", "c")
        assertEquals("a", pestaniaVecina(ids, "c", 1))
        assertEquals("c", pestaniaVecina(ids, "a", -1))
        assertEquals("b", pestaniaVecina(ids, "a", 1))
    }

    @Test
    fun `solo mermaid se reescribe al guardar`() {
        assertTrue(reescribible(Path.of("/p/a.mmd")))
        assertFalse(reescribible(Path.of("/p/a.puml")))
        assertFalse(reescribible(Path.of("/p/README.md")))
    }

    @Test
    fun `un documento con texto invalido arranca con la escena vacia`() {
        val doc = DocumentoUml("x1", "esto no es mermaid", "x.mmd")
        assertEquals(DocumentoUml.ESCENA_VACIA, doc.escena)
        doc.cambiarCodigo("classDiagram\n  class A")
        assertTrue(doc.escena.elementos.isNotEmpty())
        doc.cambiarCodigo("classDiagram\n  class A {")
        assertTrue(doc.escena.elementos.isNotEmpty())
    }

    @Test
    fun `pestanias con el mismo nombre muestran la carpeta minima que las distingue`() {
        fun en(vararg partes: String) = Path.of("/docs", *partes, "DIAGRAMAS.mmd")
        val d = distintivosPestanias(
            listOf(
                "DIAGRAMAS.mmd" to en("main", "chat-ia"),
                "DIAGRAMAS.mmd" to en("renderer", "chat-ia"),
                "DIAGRAMAS.mmd" to en("main", "descargas"),
                "clases.mmd" to en("main"),
                "DIAGRAMAS.mmd" to null,
            ),
        )
        assertEquals(listOf("main/chat-ia", "renderer/chat-ia", "descargas", null, null), d)
    }

    @Test
    fun `sin nombres repetidos no hay distintivos`() {
        val d = distintivosPestanias(listOf("a.mmd" to Path.of("/p/a.mmd"), "b.mmd" to Path.of("/p/b.mmd")))
        assertEquals(listOf(null, null), d)
    }
}
