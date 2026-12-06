package voice.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Normalización de volumen: pura, sin micrófono ni motores. */
class AudioNormalizerTest {

    private fun pcm(samples: Int, amplitude: Int): ByteArray {
        val out = ByteArray(samples * 2)
        for (i in 0 until samples) {
            val v = if (i % 2 == 0) amplitude else -amplitude
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }

    @Test
    fun `un audio bajo se sube cerca del objetivo`() {
        val out = AudioNormalizer.normalizar(pcm(1600, 4000))
        val pico = AudioNormalizer.pico(out)
        assertTrue(pico in 22_000..24_000, "pico esperado ~-3 dBFS, fue $pico")
    }

    @Test
    fun `un audio que ya esta alto no se toca`() {
        val original = pcm(1600, 30_000)
        assertTrue(AudioNormalizer.normalizar(original).contentEquals(original))
    }

    @Test
    fun `el silencio no se amplifica`() {
        val original = pcm(1600, 0)
        assertTrue(AudioNormalizer.normalizar(original).contentEquals(original))
    }

    @Test
    fun `la ganancia tiene tope para no amplificar ruido`() {
        val out = AudioNormalizer.normalizar(pcm(1600, 100))
        assertEquals(800, AudioNormalizer.pico(out))
    }
}
