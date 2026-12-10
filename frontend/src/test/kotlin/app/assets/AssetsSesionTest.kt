package app.assets

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class AssetsSesionTest {

    @Test
    fun `guarda y restaura multiples pestanias con pixeles y estado editado`(@TempDir home: Path) {
        val doc1 = DocumentoAsset(
            id = "tab1",
            nombre = "espada.png",
            canvasSize = 8,
            palette = listOf("#000000", "#ff0000"),
            pixels = AssetsState.emptyGrid(8),
        )
        doc1.pintarPixel(2, 3, 1)
        val doc2 = DocumentoAsset(
            id = "tab2",
            nombre = "escudo.png",
            canvasSize = 16,
            palette = listOf("#111111", "#00ff00"),
            pixels = AssetsState.emptyGrid(16),
        )

        val sesion = SesionAssetsGuardada(
            activa = "tab1",
            pestanias = listOf(doc1.aGuardada(), doc2.aGuardada()),
        )
        AssetsSesionStore.guardarSesion(sesion, home)

        val cargada = AssetsSesionStore.cargarSesion(home)
        assertNotNull(cargada)
        assertEquals("tab1", cargada!!.activa)
        assertEquals(2, cargada.pestanias.size)

        val restaurado = AssetsSesionStore.aDocumento(cargada.pestanias[0])
        assertEquals("espada.png", restaurado.nombre)
        assertTrue(restaurado.editado)
        assertEquals(1, restaurado.pixels[3][2])
    }

    @Test
    fun `archiva y restaura versiones en historial`(@TempDir home: Path) {
        val doc = DocumentoAsset(
            id = "h1",
            nombre = "heroe.png",
            canvasSize = 8,
            palette = listOf("#000000", "#ffffff"),
            pixels = AssetsState.emptyGrid(8),
        )
        doc.pintarPixel(1, 1, 1)

        val archivado = AssetsSesionStore.archivarEnHistorial(doc.aGuardada(), home)
        assertNotNull(archivado)

        val lista = AssetsSesionStore.listarHistorial(home)
        assertEquals(1, lista.size)
        assertEquals("heroe.png", lista[0].nombre)
        assertEquals(8, lista[0].canvasSize)

        val leido = AssetsSesionStore.leerVersionHistorial(lista[0].archivo)
        assertNotNull(leido)
        assertEquals(1, leido!!.pixels[1][1])
    }

    @Test
    fun `navegacion de pestanias vecinas y deshacer por pestania`() {
        val ids = listOf("a", "b", "c")
        assertEquals("c", vecinaTrasCerrarAsset(ids, "b", "b"))
        assertEquals("b", vecinaTrasCerrarAsset(ids, "c", "c"))
        assertEquals("a", vecinaTrasCerrarAsset(ids, "b", "a"))
        assertEquals("b", pestaniaVecinaAsset(ids, "a", 1))
        assertEquals("c", pestaniaVecinaAsset(ids, "a", -1))

        val doc = DocumentoAsset("u1", "test.png", 8, palette = listOf("#000000", "#ffffff"))
        assertTrue(doc.pintarPixel(0, 0, 1))
        assertTrue(doc.puedeDeshacer)
        assertTrue(doc.deshacer())
        assertEquals(-1, doc.pixels[0][0])
        assertTrue(doc.puedeRehacer)
        assertTrue(doc.rehacer())
        assertEquals(1, doc.pixels[0][0])
    }
}
