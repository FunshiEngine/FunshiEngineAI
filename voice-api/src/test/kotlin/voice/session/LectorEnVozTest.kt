package voice.session

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import voice.api.AudioClip
import voice.api.TextToSpeechGateway
import voice.api.TtsOptions
import voice.audio.AudioPlayback
import voice.test.runTest

/**
 * Lectura por frases: lo que importa es que interrumpir no quede esperando a
 * la síntesis en curso (Kokoro puede tardar segundos por frase).
 */
class LectorEnVozTest {

    private class PlaybackFalso : AudioPlayback {
        @Volatile var clips = 0

        override suspend fun play(clip: AudioClip) {
            clips++
        }

        override fun stop() = Unit
    }

    private class TtsLento(private val demoraMs: Long) : TextToSpeechGateway {
        override val id = "lento"

        override suspend fun synthesize(text: String, options: TtsOptions): AudioClip {
            delay(demoraMs)
            return AudioClip(ByteArray(4), 16_000)
        }
    }

    private class TtsInmediato : TextToSpeechGateway {
        override val id = "inmediato"

        override suspend fun synthesize(text: String, options: TtsOptions): AudioClip =
            AudioClip(ByteArray(4), 16_000)
    }

    @Test
    fun `detener corta la lectura sin esperar la sintesis`() = runTest {
        val lector = LectorEnVoz(TtsLento(5_000), PlaybackFalso())
        coroutineScope {
            val job = launch(Dispatchers.Default) {
                lector.leer("Hola. Esto es una prueba con varias frases. Gracias.")
            }
            delay(100) // la síntesis de la primera frase ya está en curso
            val inicio = System.nanoTime()
            lector.detener()
            job.cancel()
            job.join()
            val ms = (System.nanoTime() - inicio) / 1_000_000
            assertTrue(ms < 1_000, "detener tardó $ms ms: quedó esperando la síntesis")
        }
    }

    @Test
    fun `una lectura normal reproduce todas las frases`() = runTest {
        val playback = PlaybackFalso()
        val lector = LectorEnVoz(TtsInmediato(), playback)
        lector.leer("Hola, cómo estás hoy. Esto es una prueba de lectura. Gracias por escuchar.")
        assertTrue(playback.clips >= 2, "frases reproducidas: ${playback.clips}")
    }

    @Test
    fun `leerFlujo reproduce frases a medida que llegan por el canal`() = runTest {
        val playback = PlaybackFalso()
        val lector = LectorEnVoz(TtsInmediato(), playback)
        val canal = kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        val vistas = mutableListOf<String>()
        coroutineScope {
            val job = launch(Dispatchers.Default) {
                lector.leerFlujo(canal) { _, frase -> vistas.add(frase) }
            }
            canal.send("Primera frase lista.")
            canal.send("Segunda frase también.")
            canal.close()
            job.join()
        }
        assertTrue(playback.clips == 2, "clips reproducidos: ${playback.clips}")
        assertTrue(vistas.size == 2)
    }
}
