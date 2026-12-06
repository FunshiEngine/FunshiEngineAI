package voice.audio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import voice.api.AudioClip
import voice.error.VoiceErrorCode
import voice.error.VoiceException
import javax.sound.sampled.AudioFormat as JdkFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine

/**
 * Reproducción de audio.
 *
 * Contrato (y no implementación) por el mismo motivo que el micrófono: la
 * sesión de voz no sabe si hay salida de audio ni cómo se reproduce.
 */
interface AudioPlayback {
    /** Reproduce el clip completo (bloquea hasta que termina). */
    suspend fun play(clip: AudioClip)

    /** Corta la reproducción en curso. */
    fun stop()
}

/**
 * Reproducción con el sistema (`javax.sound.sampled`, sin dependencias
 * extra): el clip es PCM 16 bits mono, así que la línea de salida se abre
 * con ese mismo formato.
 */
class JdkAudioPlayback : AudioPlayback, AudioLevelSource {

    private var line: SourceDataLine? = null
    @Volatile
    private var nivelActual = 0f

    /** `stop()` la pone: la reproducción en curso termina sin reportar error. */
    @Volatile
    private var detenido = false

    override fun nivel(): Float = nivelActual

    override suspend fun play(clip: AudioClip) = withContext(Dispatchers.IO) {
        if (clip.isEmpty) return@withContext
        detenido = false
        val format = JdkFormat(clip.sampleRate.toFloat(), 16, 1, true, false)
        val target = try {
            AudioSystem.getSourceDataLine(format)
        } catch (e: Exception) {
            throw VoiceException(
                VoiceErrorCode.REPRODUCCION_FALLIDA,
                "No se pudo abrir la salida de audio: ${e.message ?: e.javaClass.simpleName}",
                cause = e,
            )
        }
        // Bloques de ~64 ms: el nivel del avatar se actualiza mientras suena.
        val bloque = (clip.sampleRate * 2 * 64 / 1000).coerceAtLeast(512)
        try {
            target.open(format, clip.pcm.size)
            target.start()
            line = target
            var offset = 0
            while (offset < clip.pcm.size && !detenido) {
                coroutineContext.ensureActive()
                val fin = minOf(offset + bloque, clip.pcm.size)
                nivelActual = SilenceDetector.rms(clip.pcm.copyOfRange(offset, fin))
                val written = target.write(clip.pcm, offset, fin - offset)
                if (written > 0) offset += written
            }
            if (!detenido) target.drain()
        } catch (e: VoiceException) {
            throw e
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // `stop()` cierra la línea mientras `write`/`drain` esperan: eso
            // no es un fallo, es la interrupción pedida.
            if (detenido) return@withContext
            throw VoiceException(
                VoiceErrorCode.REPRODUCCION_FALLIDA,
                "Falló la reproducción del audio: ${e.message ?: e.javaClass.simpleName}",
                cause = e,
            )
        } finally {
            line = null
            nivelActual = 0f
            try {
                target.stop()
            } catch (_: Exception) {
                // Ya estaba parado.
            }
            try {
                target.close()
            } catch (_: Exception) {
                // Nada que hacer.
            }
        }
    }

    /**
     * Corta la reproducción de verdad: parar la línea sólo silencia; cerrarla
     * desbloquea el `write`/`drain` que está esperando en [play].
     */
    override fun stop() {
        detenido = true
        nivelActual = 0f
        val current = line ?: return
        try {
            current.stop()
            current.flush()
            current.close()
        } catch (_: Exception) {
            // Ya estaba cerrada o la cerró el finally de play().
        }
    }
}
