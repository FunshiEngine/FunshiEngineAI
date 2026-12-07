package voice.sherpa

import binarios.Extractor
import binarios.Red
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import voice.config.TtsConfig
import voice.config.TtsProvider
import voice.config.VoiceConfig
import voice.tts.SherpaTextToSpeech

class SherpaTest {

    @Test
    fun `el catalogo trae Kokoro por defecto con Dora y las voces Piper en espanol`() {
        val k = CatalogoVoces.porId(CatalogoVoces.POR_DEFECTO)!!
        assertEquals(TipoVoz.KOKORO, k.tipo)
        assertEquals(54, k.hablantes.size)
        // sid según el orden de voices.bin de Kokoro v1.0.
        assertEquals(28, CatalogoVoces.hablantePorDefecto(k))
        assertEquals(setOf(28, 29, 53), k.hablantes.filter { it.idioma == "es" }.map { it.sid }.toSet())
        assertNotNull(CatalogoVoces.porId("vits-piper-es_AR-daniela-high-int8"))
        assertTrue(CatalogoVoces.VOCES.filter { it.tipo == TipoVoz.VITS }.all { it.idioma.startsWith("es_") })
        assertEquals(CatalogoVoces.VOCES.size, CatalogoVoces.VOCES.map { it.id }.toSet().size, "ids únicos")
    }

    @Test
    fun `comando de Kokoro en espanol`() {
        val dir = Files.createTempDirectory("kokoro")
        Files.writeString(dir.resolve("model.int8.onnx"), "")
        val voz = CatalogoVoces.porId("kokoro-int8-multi-lang-v1_0")!!
        val bin = Path.of("/bin/tts")
        val c = SherpaTextToSpeech.comando(bin, dir, voz, -1, 1.25f, 4, Path.of("/tmp/o.wav"), "Hola")
        assertEquals(bin.toString(), c.first())
        assertTrue("--kokoro-model=${dir.resolve("model.int8.onnx")}" in c)
        assertTrue("--kokoro-voices=${dir.resolve("voices.bin")}" in c)
        assertTrue("--kokoro-data-dir=${dir.resolve("espeak-ng-data")}" in c)
        assertTrue("--kokoro-lang=es" in c)
        assertTrue("--sid=28" in c)
        assertTrue("--kokoro-length-scale=0.8" in c, "$c")
        assertEquals("Hola", c.last())
    }

    @Test
    fun `un hablante de otro idioma cambia el kokoro-lang`() {
        val voz = CatalogoVoces.porId("kokoro-int8-multi-lang-v1_0")!!
        val c = SherpaTextToSpeech.comando(Path.of("tts"), Path.of("/v"), voz, 0, 1f, 2, Path.of("o.wav"), "Hi")
        assertTrue("--kokoro-lang=en-us" in c && "--sid=0" in c, "$c")
    }

    @Test
    fun `comando de una voz Piper`() {
        val dir = Files.createTempDirectory("piper")
        Files.writeString(dir.resolve("es_AR-daniela-high.onnx"), "")
        Files.writeString(dir.resolve("es_AR-daniela-high.onnx.json"), "")
        val voz = CatalogoVoces.porId("vits-piper-es_AR-daniela-high-int8")!!
        val c = SherpaTextToSpeech.comando(Path.of("tts"), dir, voz, -1, 1f, 2, Path.of("o.wav"), "Hola")
        assertTrue("--vits-model=${dir.resolve("es_AR-daniela-high.onnx")}" in c, "$c")
        assertTrue("--vits-data-dir=${dir.resolve("espeak-ng-data")}" in c)
        assertTrue("--sid=0" in c)
        assertFalse(c.any { it.startsWith("--kokoro") })
    }

    @Test
    fun `la locucion de sherpa pide una voz del catalogo`() {
        val mal = VoiceConfig(tts = TtsConfig(provider = TtsProvider.SHERPA, sherpaVoz = "no-existe"))
        assertTrue(mal.validate().any { "Modelos → Voces" in it })
        val bien = VoiceConfig(tts = TtsConfig(provider = TtsProvider.SHERPA, sherpaVoz = CatalogoVoces.POR_DEFECTO))
        assertTrue(bien.validate().isEmpty(), "${bien.validate()}")
    }

    /** Red falsa: la API no responde y la descarga escribe un archivo. */
    private class RedFalsa : Red {
        var url = ""
        override suspend fun texto(url: String): String = throw java.io.IOException("sin red")
        override suspend fun descargar(url: String, destino: Path, tamano: Long, sha256: String?, progreso: (Long, Long) -> Unit) {
            this.url = url
            Files.writeString(destino, "tar")
            progreso(3, 3)
        }
    }

    /** Extrae "creando" la carpeta de la voz como la trae el tar. */
    private class ExtractorFalso(private val id: String) : Extractor {
        override fun extraer(archivo: Path, destino: Path) {
            val d = destino.resolve(id)
            Files.createDirectories(d.resolve("espeak-ng-data"))
            Files.writeString(d.resolve("tokens.txt"), "a 1")
            Files.writeString(d.resolve("model.onnx"), "x")
        }
    }

    @Test
    fun `descargar extrae en su carpeta, borra el archivo y queda en uso al elegirla`() = runBlocking {
        val base = Files.createTempDirectory("voces")
        val voz = CatalogoVoces.porId("vits-piper-es_MX-claude-high-int8")!!
        val red = RedFalsa()
        val g = GestorVoces({ base }, red, ExtractorFalso(voz.id))
        assertFalse(g.descargada(voz))
        val mensajes = mutableListOf<String>()
        g.descargar(voz) { _, m -> mensajes += m }
        assertTrue(red.url.endsWith("/releases/download/tts-models/vits-piper-es_MX-claude-high-int8.tar.bz2"))
        assertTrue(g.descargada(voz))
        assertFalse(Files.exists(base.resolve(voz.archivo)), "el .tar.bz2 se borra")
        assertTrue(g.estados(voz.id).single { it.voz == voz }.enUso)
        g.borrar(voz)
        assertFalse(g.descargada(voz))
    }
}
