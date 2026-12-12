package binarios

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * La política de versiones completa, sin red ni procesos: la red sirve un
 * JSON armado en el test y el "extractor" crea el ejecutable.
 */
class GestorBinarioTest {

    @TempDir
    lateinit var base: Path

    private val linux = Plataforma(So.LINUX, Arch.X64)
    private val vulkan = PerfilHardware(gpus = listOf(Gpu("AMD Radeon Graphics", VendorGpu.AMD, true)), vulkan = true)

    /** Red falsa: releases publicadas (más nueva primero) y contador de descargas. */
    private class RedFalsa(var tags: List<String>, var variantes: Set<String> = setOf("vulkan", "cpu")) : Red {
        var sinConexion = false
        val descargados = mutableListOf<String>()

        override suspend fun texto(url: String): String {
            if (sinConexion) throw SinConexionException("sin red")
            return tags.joinToString(",", "[", "]") { tag ->
                val assets = variantes.joinToString(",") { v ->
                    val nombre = if (v == "cpu") "llama-$tag-bin-ubuntu-x64.tar.gz" else "llama-$tag-bin-ubuntu-$v-x64.tar.gz"
                    """{"name":"$nombre","browser_download_url":"https://x/$nombre","size":3}"""
                }
                // Como el repo real: llama.cpp publica todos sus builds como prerelease.
                """{"tag_name":"$tag","prerelease":true,"assets":[$assets]}"""
            }
        }

        override suspend fun descargar(url: String, destino: Path, tamano: Long, sha256: String?, progreso: (Long, Long) -> Unit) {
            if (sinConexion) throw SinConexionException("sin red")
            Files.createDirectories(destino.parent)
            Files.writeString(destino, url)
            descargados += destino.fileName.toString()
        }
    }

    /** "Extrae" creando build/bin/llama-server y una librería al lado. */
    private val extractor = Extractor { _, destino ->
        val bin = Files.createDirectories(destino.resolve("build/bin"))
        Files.writeString(bin.resolve("llama-server"), "#!/bin/sh")
        Files.writeString(bin.resolve("libllama.so"), "")
    }

    private fun gestor(red: RedFalsa, perfil: PerfilHardware = vulkan, auto: Boolean = true, fijada: String = "auto") =
        GestorBinario(
            DescriptorLlama, base,
            varianteFijada = { fijada }, autoActualizar = { auto },
            plataforma = linux, detector = { perfil },
            red = red, fuente = FuenteReleases(red, ttlMs = 0), extractor = extractor,
            ahora = { "2026-12-03T00:00:00Z" },
        )

    private fun carpetas() = Files.list(base).use { s -> s.filter { Files.isDirectory(it) }.map { it.fileName.toString() }.toList() }
        .filter { it != "descargas" }.sorted()

    @Test
    fun `primer arranque instala la última versión en la variante del hardware`() = runBlocking {
        val red = RedFalsa(listOf("b300", "b200"))
        val exe = gestor(red).prepararArranque()
        assertTrue(exe.endsWith("b300-vulkan/build/bin/llama-server"), exe.toString())
        val reg = Registro.leer(base)
        assertEquals("b300", reg.activa!!.tag)
        assertFalse(reg.activa!!.validada)
        assertEquals(listOf("llama-b300-bin-ubuntu-vulkan-x64.tar.gz"), red.descargados)
    }

    @Test
    fun `la actualización se descarga como pendiente y se aplica en el siguiente arranque`() = runBlocking {
        val red = RedFalsa(listOf("b200"))
        val g = gestor(red)
        g.reportarExito(g.prepararArranque())
        red.tags = listOf("b300", "b200")

        val act = g.buscarActualizacion()
        assertEquals(Actualizacion.Pendiente("b300", "vulkan"), act)
        assertEquals("b200", Registro.leer(base).activa!!.tag, "la activa no cambia hasta reiniciar")

        val exe = g.prepararArranque()
        val reg = Registro.leer(base)
        assertTrue(exe.toString().contains("b300-vulkan"))
        assertEquals("b300", reg.activa!!.tag)
        assertEquals("b200", reg.anterior!!.tag, "la anterior queda guardada")
        assertNull(reg.pendiente)
    }

    @Test
    fun `sin versión más nueva está al día`() = runBlocking {
        val red = RedFalsa(listOf("b200"))
        val g = gestor(red)
        g.reportarExito(g.prepararArranque())
        assertEquals(Actualizacion.AlDia("b200"), g.buscarActualizacion())
    }

    @Test
    fun `con autoactualización apagada no se busca nada`() = runBlocking {
        val red = RedFalsa(listOf("b200"))
        val g = gestor(red, auto = false)
        g.prepararArranque()
        assertEquals(Actualizacion.Desactivada, g.buscarActualizacion())
    }

    @Test
    fun `una nueva rota vuelve a la anterior y no se guarda como anterior`() = runBlocking {
        val red = RedFalsa(listOf("b200"))
        val g = gestor(red)
        g.reportarExito(g.prepararArranque())
        red.tags = listOf("b300", "b200")
        g.buscarActualizacion()
        val nueva = g.prepararArranque()

        val accion = g.reportarFallo(nueva, 132, "")
        assertInstanceOf(AccionFallo.Reintentar::class.java, accion)
        assertTrue((accion as AccionFallo.Reintentar).ejecutable.toString().contains("b200-vulkan"))
        val reg = Registro.leer(base)
        assertEquals("b200", reg.activa!!.tag)
        assertNull(reg.anterior, "la rota no queda como anterior")
        assertTrue(reg.estaRota("b300", "vulkan"))
        assertEquals(listOf("b200-vulkan"), carpetas(), "la carpeta de la rota se borra")
    }

    @Test
    fun `una rota nunca se reinstala y la siguiente versión la reemplaza`() = runBlocking {
        val red = RedFalsa(listOf("b200"))
        val g = gestor(red)
        g.reportarExito(g.prepararArranque())
        red.tags = listOf("b300", "b200")
        g.buscarActualizacion()
        g.reportarFallo(g.prepararArranque(), 139, "")
        g.reportarExito(g.prepararArranque())

        assertEquals(Actualizacion.AlDia("b200"), g.buscarActualizacion(), "b300 rota no se vuelve a bajar")
        red.tags = listOf("b400", "b300", "b200")
        assertEquals(Actualizacion.Pendiente("b400", "vulkan"), g.buscarActualizacion())
    }

    @Test
    fun `si la rota es la única se instala la versión anterior publicada`() = runBlocking {
        val red = RedFalsa(listOf("b300", "b200", "b100"))
        val g = gestor(red)
        val exe = g.prepararArranque()
        val accion = g.reportarFallo(exe, null, "")
        assertInstanceOf(AccionFallo.Reintentar::class.java, accion)
        val reg = Registro.leer(base)
        assertEquals("b200", reg.activa!!.tag)
        assertTrue(reg.estaRota("b300", "vulkan"))
        assertEquals(listOf("b200-vulkan"), carpetas())
    }

    @Test
    fun `bajando versiones hacia atrás hay un tope`() = runBlocking {
        val red = RedFalsa((100 downTo 90).map { "b$it" })
        val g = gestor(red)
        var exe = g.prepararArranque()
        var accion: AccionFallo = AccionFallo.Reintentar(exe, "")
        var vueltas = 0
        while (accion is AccionFallo.Reintentar && vueltas < 20) {
            accion = g.reportarFallo(accion.ejecutable, 132, "")
            vueltas++
        }
        assertInstanceOf(AccionFallo.Rendirse::class.java, accion)
        assertEquals(GestorBinario.MAX_HACIA_ATRAS + 1, vueltas)
    }

    @Test
    fun `un fallo sin causa clara se decide con la anterior`() = runBlocking {
        val red = RedFalsa(listOf("b200"))
        val g = gestor(red)
        g.reportarExito(g.prepararArranque())
        red.tags = listOf("b300", "b200")
        g.buscarActualizacion()
        val nueva = g.prepararArranque()

        val prueba = g.reportarFallo(nueva, 1, "algo raro") as AccionFallo.Reintentar
        assertTrue(prueba.ejecutable.toString().contains("b200"))
        assertEquals("b300", Registro.leer(base).activa!!.tag, "todavía no se marca nada")

        g.reportarExito(prueba.ejecutable) // la anterior arranca: la culpa era de b300
        val reg = Registro.leer(base)
        assertEquals("b200", reg.activa!!.tag)
        assertTrue(reg.estaRota("b300", "vulkan"))
    }

    @Test
    fun `si la anterior también falla no se marca la nueva`() = runBlocking {
        val red = RedFalsa(listOf("b200"))
        val g = gestor(red)
        g.reportarExito(g.prepararArranque())
        red.tags = listOf("b300", "b200")
        g.buscarActualizacion()
        val nueva = g.prepararArranque()
        val prueba = g.reportarFallo(nueva, 1, "algo raro") as AccionFallo.Reintentar
        val fin = g.reportarFallo(prueba.ejecutable, 1, "algo raro")
        assertInstanceOf(AccionFallo.Rendirse::class.java, fin)
        val reg = Registro.leer(base)
        assertEquals("b300", reg.activa!!.tag)
        assertTrue(reg.rotas.isEmpty())
    }

    @Test
    fun `un fallo del modelo no toca las versiones`() = runBlocking {
        val red = RedFalsa(listOf("b200"))
        val g = gestor(red)
        val exe = g.prepararArranque()
        val accion = g.reportarFallo(exe, 1, "llama_model_load: error loading model: invalid magic")
        assertEquals(CausaFallo.MODELO, (accion as AccionFallo.Rendirse).causa)
        assertTrue(Registro.leer(base).rotas.isEmpty())
    }

    @Test
    fun `Vulkan que no inicia descarta la variante y cae a CPU de la misma versión`() = runBlocking {
        val red = RedFalsa(listOf("b200"))
        val g = gestor(red)
        val exe = g.prepararArranque()
        val accion = g.reportarFallo(exe, 134, "ggml_vulkan: No devices found.") as AccionFallo.Reintentar
        assertTrue(accion.ejecutable.toString().contains("b200-cpu"), accion.ejecutable.toString())
        val reg = Registro.leer(base)
        assertTrue(reg.descartada("vulkan"))
        assertTrue(reg.rotas.isEmpty(), "no es culpa de la versión")
        assertEquals("cpu", g.varianteDeseada())
    }

    @Test
    fun `sin red y sin nada instalado el error lo dice`() {
        val red = RedFalsa(listOf("b200")).apply { sinConexion = true }
        val e = assertThrows(BinarioNoDisponibleException::class.java) { runBlocking { gestor(red).prepararArranque() } }
        assertTrue(e.sinConexion)
    }

    @Test
    fun `sin red se arranca con lo instalado`() = runBlocking {
        val red = RedFalsa(listOf("b200"))
        val g = gestor(red)
        g.reportarExito(g.prepararArranque())
        red.sinConexion = true
        assertTrue(g.prepararArranque().exists())
        assertInstanceOf(Actualizacion.SinConexion::class.java, g.buscarActualizacion())
        Unit // JUnit no corre un test que devuelve un valor
    }

    @Test
    fun `la variante fijada a mano manda sobre la detección`() = runBlocking {
        val red = RedFalsa(listOf("b200"))
        val exe = gestor(red, fijada = "cpu").prepararArranque()
        assertTrue(exe.toString().contains("b200-cpu"))
    }

    @Test
    fun `si la release más nueva todavía no publicó la variante se usa la anterior que sí`() = runBlocking {
        val red = object : Red by RedFalsa(listOf("b200")) {
            override suspend fun texto(url: String) =
                """[{"tag_name":"b300","assets":[{"name":"llama-b300-bin-ubuntu-x64.tar.gz","size":3}]},
                   {"tag_name":"b200","assets":[{"name":"llama-b200-bin-ubuntu-vulkan-x64.tar.gz","size":3}]}]"""
        }
        val g = GestorBinario(
            DescriptorLlama, base, plataforma = linux, detector = { vulkan },
            red = red, fuente = FuenteReleases(red, 0), extractor = extractor,
        )
        assertTrue(g.prepararArranque().toString().contains("b200-vulkan"))
    }

    @Test
    fun `el entorno de lanzamiento pone las librerías de la instalación primero`() = runBlocking {
        val red = RedFalsa(listOf("b200"))
        val g = gestor(red)
        val exe = g.prepararArranque()
        val env = g.entorno(exe)
        val valor = env.getValue("LD_LIBRARY_PATH")
        assertTrue(valor.startsWith(exe.parent.toAbsolutePath().toString()), valor)
    }

    @Test
    fun `el registro guarda rutas relativas`() = runBlocking {
        val red = RedFalsa(listOf("b200"))
        gestor(red).prepararArranque()
        val texto = Files.readString(Registro.archivo(base))
        assertFalse(texto.contains(base.toString()), "rutas absolutas en el registro: $texto")
    }
}
