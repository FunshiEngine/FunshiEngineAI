package binarios

import java.nio.file.Path
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Qué releases se consideran: nunca borradores; prerelease sólo si el repo publica así sus builds. */
class FuenteReleasesTest {

    private class RedFija(val json: String) : Red {
        var pedidos = 0
        override suspend fun texto(url: String): String { pedidos++; return json }
        override suspend fun descargar(url: String, destino: Path, tamano: Long, sha256: String?, progreso: (Long, Long) -> Unit) =
            error("no se descarga nada")
    }

    private val json = """[
        {"tag_name":"b3","draft":true,"prerelease":false,"assets":[]},
        {"tag_name":"b2","draft":false,"prerelease":true,"assets":[]},
        {"tag_name":"v1","draft":false,"prerelease":false,"assets":[]}
    ]"""

    @Test
    fun `los borradores nunca se usan y las prerelease sólo si se piden`() = runBlocking {
        val fuente = FuenteReleases(RedFija(json))
        assertEquals(listOf("v1"), fuente.releases("x/y").map { it.tag })
        assertEquals(listOf("b2", "v1"), fuente.releases("x/y", incluirPrerelease = true).map { it.tag })
    }

    @Test
    fun `las dos consultas comparten la misma descarga en caché`() = runBlocking {
        val red = RedFija(json)
        val fuente = FuenteReleases(red)
        fuente.releases("x/y")
        fuente.releases("x/y", incluirPrerelease = true)
        assertEquals(1, red.pedidos)
    }

    @Test
    fun `llama y whisper usan sus builds publicados como prerelease`() {
        assertTrue(DescriptorLlama.aceptaPrerelease)
        assertTrue(DescriptorWhisper.aceptaPrerelease)
    }
}
