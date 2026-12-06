package voice.stt

import binarios.AccionFallo
import binarios.BinarioListo
import binarios.CausaFallo
import binarios.SeguimientoBinario
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import voice.api.AudioClip
import voice.error.VoiceException

/**
 * El bucle de reintento del dictado local con binarios falsos (scripts sh):
 * si el oficial falla, el seguimiento decide y la transcripción se reintenta.
 */
@EnabledOnOs(OS.LINUX, OS.MAC)
class WhisperCliSpeechToTextTest {

    @TempDir
    lateinit var home: Path

    private val clip = AudioClip(ByteArray(3200), 16_000)

    private fun script(nombre: String, cuerpo: String): Path {
        val p = home.resolve(nombre)
        Files.writeString(p, "#!/bin/sh\n$cuerpo\n")
        Files.setPosixFilePermissions(p, PosixFilePermissions.fromString("rwxr-xr-x"))
        return p
    }

    /** Escribe "hola mundo" en `<-of>.txt`, como whisper-cli. */
    private fun bueno() = script(
        "whisper-bueno",
        """while [ ${'$'}# -gt 0 ]; do if [ "${'$'}1" = "-of" ]; then out="${'$'}2"; fi; shift; done
           echo "hola mundo" > "${'$'}out.txt"""",
    )

    private fun modeloRelativo(): String {
        Files.createDirectories(home.resolve("models/voz"))
        Files.writeString(home.resolve("models/voz/ggml-tiny.bin"), "x")
        return "models/voz/ggml-tiny.bin"
    }

    private class Seguimiento(val reemplazo: Path?) : SeguimientoBinario {
        val funcionaron = mutableListOf<Path>()
        val fallaron = mutableListOf<Int?>()
        override suspend fun funciono(ejecutable: Path) { funcionaron.add(ejecutable) }
        override suspend fun fallo(ejecutable: Path, codigo: Int?, log: String): AccionFallo {
            fallaron.add(codigo)
            return if (reemplazo != null) AccionFallo.Reintentar(reemplazo, "se vuelve a la anterior")
            else AccionFallo.Rendirse(CausaFallo.DESCONOCIDO, "sin alternativa")
        }
        override fun entorno(ejecutable: Path) = emptyMap<String, String>()
    }

    @Test
    fun `el oficial que funciona se valida y el modelo relativo se resuelve contra el app-home`() = runBlocking {
        val seg = Seguimiento(null)
        val ok = bueno()
        val stt = WhisperCliSpeechToText(
            modelPath = modeloRelativo(), baseDir = home,
            gestionado = { BinarioListo(ok) }, seguimiento = seg,
        )
        assertEquals("hola mundo", stt.transcribe(clip).text)
        assertEquals(listOf(ok), seg.funcionaron)
    }

    @Test
    fun `si el oficial falla se reintenta con el que indica el seguimiento`() = runBlocking {
        val roto = script("whisper-roto", "kill -ILL $$")
        val ok = bueno()
        val seg = Seguimiento(ok)
        val stt = WhisperCliSpeechToText(
            modelPath = modeloRelativo(), baseDir = home,
            gestionado = { BinarioListo(roto) }, seguimiento = seg,
        )
        assertEquals("hola mundo", stt.transcribe(clip).text)
        assertEquals(listOf<Int?>(132), seg.fallaron, "SIGILL llega como 128 + 4")
        assertEquals(listOf(ok), seg.funcionaron)
    }

    @Test
    fun `si el seguimiento se rinde el error llega al usuario`() {
        val roto = script("whisper-roto", "echo fallo; exit 3")
        val stt = WhisperCliSpeechToText(
            modelPath = modeloRelativo(), baseDir = home,
            gestionado = { BinarioListo(roto) }, seguimiento = Seguimiento(null),
        )
        val e = assertThrows(VoiceException::class.java) { runBlocking { stt.transcribe(clip) } }
        assertTrue(e.message.contains("código 3"), e.message)
    }
}
