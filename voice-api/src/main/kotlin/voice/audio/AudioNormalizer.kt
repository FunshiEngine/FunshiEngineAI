package voice.audio

/**
 * Normalización de volumen antes de transcribir.
 *
 * whisper.cpp rinde peor con audio muy bajo; subir el pico del clip a ~-3 dBFS
 * mejora la transcripción sin tocar el contenido. La ganancia tiene tope para
 * no convertir el ruido de fondo en señal.
 */
object AudioNormalizer {

    /** Pico objetivo (-3 dBFS). */
    const val OBJETIVO_DB = -3f

    /** Ganancia máxima aplicada (x8 = +18 dB). */
    const val GANANCIA_MAXIMA = 8f

    /** Devuelve el PCM con el pico llevado al objetivo (o el mismo si no hace falta). */
    fun normalizar(
        pcm: ByteArray,
        objetivoDb: Float = OBJETIVO_DB,
        gananciaMaxima: Float = GANANCIA_MAXIMA,
    ): ByteArray {
        val pico = pico(pcm)
        if (pico <= 0) return pcm
        val objetivo = (32767.0 * Math.pow(10.0, objetivoDb / 20.0)).toFloat()
        val ganancia = (objetivo / pico).coerceIn(1f, gananciaMaxima)
        if (ganancia <= 1.05f) return pcm
        val out = ByteArray(pcm.size)
        for (i in 0 until pcm.size / 2) {
            val v = (AudioResampler.sampleAt(pcm, i * 2) * ganancia)
                .toInt().coerceIn(-32768, 32767)
            AudioResampler.writeSample(out, i * 2, v)
        }
        return out
    }

    /** Pico absoluto del PCM (0..32768). */
    fun pico(pcm: ByteArray): Int {
        var max = 0
        for (i in 0 until pcm.size / 2) {
            val v = kotlin.math.abs(AudioResampler.sampleAt(pcm, i * 2))
            if (v > max) max = v
        }
        return max
    }
}
