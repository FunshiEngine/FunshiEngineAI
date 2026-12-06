package voice.session

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import voice.api.AudioClip
import voice.api.TextToSpeechGateway
import voice.api.TtsOptions
import voice.audio.AudioLevelSource
import voice.audio.AudioPlayback
import voice.tts.TextoParaVoz

/**
 * Lee un texto largo **por frases**: sintetiza la siguiente mientras suena la
 * actual, así la primera frase empieza enseguida y no hay silencios largos
 * entre frases. Cancelar la corrutina corta la lectura.
 */
class LectorEnVoz(
    private val tts: TextToSpeechGateway,
    private val playback: AudioPlayback,
    private val opciones: TtsOptions = TtsOptions(),
) {
    /**
     * Lee [markdown] (se limpia antes: sin código ni enlaces).
     * [alEmpezar] se llama con el número de frase que empieza a sonar y su texto.
     */
    suspend fun leer(
        markdown: String,
        idioma: String = "es",
        alEmpezar: (Int, Int, String) -> Unit = { _, _, _ -> },
    ) = coroutineScope {
        val frases = TextoParaVoz.frases(TextoParaVoz.limpiar(markdown, idioma))
        if (frases.isEmpty()) return@coroutineScope
        var siguiente = sintetizar(this, frases[0])
        for (i in frases.indices) {
            val clip = siguiente.await()
            // La siguiente se prepara mientras suena esta.
            if (i + 1 < frases.size) siguiente = sintetizar(this, frases[i + 1])
            alEmpezar(i, frases.size, frases[i])
            try {
                playback.play(clip)
            } catch (e: CancellationException) {
                playback.stop()
                throw e
            }
        }
    }

    private fun sintetizar(scope: CoroutineScope, frase: String) =
        scope.async(Dispatchers.IO) { tts.synthesize(frase, opciones) }

    /** Corta lo que esté sonando. */
    fun detener() = playback.stop()

    /**
     * Reproduce un clip ya sintetizado (p. ej. una muletilla cacheada).
     * Cancelar la corrutina corta el audio.
     */
    suspend fun reproducir(clip: AudioClip) {
        try {
            playback.play(clip)
        } catch (e: CancellationException) {
            playback.stop()
            throw e
        }
    }

    /**
     * Nivel del audio que está sonando (RMS 0..1), o -1 si la salida no
     * expone amplitud (dobles de test): el avatar usa entonces su envolvente
     * procedural.
     */
    fun nivel(): Float = (playback as? AudioLevelSource)?.nivel() ?: -1f

    companion object {
        /** Lee una sola frase (para "Probar" una voz). */
        suspend fun probar(tts: TextToSpeechGateway, playback: AudioPlayback, frase: String): AudioClip =
            withContext(Dispatchers.IO) { tts.synthesize(frase, TtsOptions()).also { playback.play(it) } }
    }
}
