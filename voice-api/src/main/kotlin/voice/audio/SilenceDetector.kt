package voice.audio

import kotlin.math.sqrt

/**
 * Detector de silencio por energía: decide cuándo el usuario terminó de
 * hablar, sin modelo y sin red.
 *
 * Es **puro** (sólo bytes y números): se puede testear con muestras
 * sintéticas. La regla es:
 *
 *  - hay **voz** cuando el RMS del tramo supera el umbral;
 *  - la grabación termina cuando accumulating [silenceTimeoutMs] de silencio
 *    **después** de haber detectado voz;
 *  - si nunca hay voz, la grabación no termina por silencio (se espera hasta
 *    el tope): así el detector no corta la frase apenas empieza.
 *
 * @param threshold RMS normalizado (0..1) a partir del cual hay voz.
 * @param silenceTimeoutMs silencio seguido que cierra la frase.
 * @param minSpeechMs voz mínima para dar la frase por válida.
 * @param maxMs tope de la grabación.
 */
class SilenceDetector(
    private val threshold: Float = DEFAULT_THRESHOLD,
    private val silenceTimeoutMs: Long = DEFAULT_SILENCE_TIMEOUT_MS,
    private val minSpeechMs: Long = DEFAULT_MIN_SPEECH_MS,
    private val maxMs: Long = DEFAULT_MAX_MS,
) {
    /** Qué hacer con el audio acumulado. */
    enum class Decision {
        /** Seguir grabando. */
        CONTINUE,

        /** Terminó la frase (silencio tras hablar). */
        SPEECH_ENDED,

        /** Se alcanzó el tope de grabación. */
        MAX_DURATION,
    }

    /** Milisegros de voz detectados hasta ahora. */
    var speechMs: Long = 0L
        private set

    /** Milisegros de silencio consecutivos hasta ahora. */
    var silenceMs: Long = 0L
        private set

    /** Milisegros totales procesados. */
    var totalMs: Long = 0L
        private set

    private var pisoSuma = 0.0
    private var pisoTramos = 0

    /** Ruido de fondo estimado (RMS) con los tramos de calibración. */
    val pisoRuido: Float
        get() = if (pisoTramos == 0) 0f else (pisoSuma / pisoTramos).toFloat()

    /**
     * Umbral efectivo: el configurado, salvo que el ruido de fondo esté más
     * alto (si no, el ruido cuenta como voz y la frase no cierra nunca).
     */
    val umbralEfectivo: Float
        get() = maxOf(threshold, (pisoRuido * FACTOR_PISO).coerceAtMost(TOPE_PISO))

    /**
     * Suma un tramo tomado en silencio (al abrir el micrófono) para estimar el
     * piso de ruido. No afecta la detección: sólo ajusta el umbral.
     */
    fun calibrar(pcm: ByteArray) {
        if (pcm.isEmpty()) return
        pisoSuma += rms(pcm)
        pisoTramos++
    }

    /** ¿Se detectó voz alguna vez? */
    val speechDetected: Boolean get() = speechMs > 0L

    /** Reinicia el detector (para la siguiente frase). */
    fun reset() {
        speechMs = 0L
        silenceMs = 0L
        totalMs = 0L
    }

    /**
     * Procesa un tramo de PCM 16 bits mono y dice qué hacer.
     *
     * @param pcm muestras del tramo.
     * @param sampleRate tasa del tramo (para convertir muestras en tiempo).
     */
    fun push(pcm: ByteArray, sampleRate: Int = 16_000): Decision {
        if (pcm.isEmpty() || sampleRate <= 0) return Decision.CONTINUE
        val durationMs = (pcm.size / 2).toLong() * 1000L / sampleRate
        totalMs += durationMs
        if (rms(pcm) >= umbralEfectivo) {
            speechMs += durationMs
            silenceMs = 0L
        } else {
            silenceMs += durationMs
        }
        if (maxMs > 0 && totalMs >= maxMs) return Decision.MAX_DURATION
        // El silencio sólo cierra la frase si ya hubo voz: si no, el usuario
        // todavía no empezó a hablar (o el micrófono está mudo).
        if (speechMs >= minSpeechMs && silenceMs >= silenceTimeoutMs) return Decision.SPEECH_ENDED
        return Decision.CONTINUE
    }

    companion object {
        /** Umbral por defecto (RMS normalizado). */
        const val DEFAULT_THRESHOLD = 0.02f

        /** Silencio por defecto que cierra la frase (ms). */
        const val DEFAULT_SILENCE_TIMEOUT_MS = 1_500L

        /** Voz mínima por defecto para dar la frase por válida (ms). */
        const val DEFAULT_MIN_SPEECH_MS = 400L

        /** Tope por defecto de la grabación (ms). */
        const val DEFAULT_MAX_MS = 30_000L

        /** El piso de ruido se multiplica por esto para el umbral. */
        const val FACTOR_PISO = 3f

        /** Techo del umbral adaptativo: por encima, una voz normal no pasaría. */
        const val TOPE_PISO = 0.06f

        /**
         * Energía media del tramo, normalizada (0..1).
         *
         * Se usa el RMS y no el pico: el pico se dispara con un clic y no
         * distingue una voz de un ruido constante.
         */
        fun rms(pcm: ByteArray): Float {
            val n = pcm.size / 2
            if (n == 0) return 0f
            var sum = 0.0
            for (i in 0 until n) {
                val s = AudioResampler.sampleAt(pcm, i * 2)
                sum += s.toDouble() * s
            }
            return (sqrt(sum / n) / 32768.0).toFloat()
        }
    }
}
