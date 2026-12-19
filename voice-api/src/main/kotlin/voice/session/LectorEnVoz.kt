package voice.session

import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.ensureActive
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
 * entre frases.
 *
 * La síntesis corre en un scope propio: si el motor nativo tarda, cancelar
 * [leer] no espera a que termine; [detener] corta el audio y abandona lo
 * pendiente.
 */
class LectorEnVoz(
    private val tts: TextToSpeechGateway,
    private val playback: AudioPlayback,
    private val opciones: TtsOptions = TtsOptions(),
) {
    /** Scope independiente: la síntesis no retiene la cancelación del llamador. */
    private val sintesis = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Síntesis en vuelo, para abandonarlas al detener. */
    private val pendientes = ConcurrentLinkedQueue<Deferred<AudioClip>>()

    /** `detener()` la pone: el bucle de lectura termina en la próxima vuelta. */
    @Volatile
    private var parado = false

    /**
     * Lee [markdown] (se limpia antes: sin código ni enlaces).
     * [alEmpezar] se llama con el número de frase que empieza a sonar y su texto.
     */
    suspend fun leer(
        markdown: String,
        idioma: String = "es",
        alEmpezar: (Int, Int, String) -> Unit = { _, _, _ -> },
    ) {
        parado = false
        val frases = TextoParaVoz.frases(TextoParaVoz.limpiar(markdown, idioma))
        if (frases.isEmpty()) return
        var siguiente = sintetizar(frases[0])
        for (i in frases.indices) {
            coroutineContext.ensureActive()
            if (parado) return
            val clip = following(siguiente)
            // La siguiente se prepara mientras suena esta.
            if (i + 1 < frases.size) siguiente = sintetizar(frases[i + 1])
            alEmpezar(i, frases.size, frases[i])
            try {
                playback.play(clip)
            } catch (e: CancellationException) {
                playback.stop()
                throw e
            }
        }
    }

    /**
     * Lee frases recibidas incrementalmente desde [frases] (streaming del LLM):
     * empieza a reproducir apenas llega la primera frase y pre-sintetiza la
     * siguiente cuando ya está disponible en el canal.
     */
    suspend fun leerFlujo(
        frases: ReceiveChannel<String>,
        idioma: String = "es",
        alEmpezar: (Int, String) -> Unit = { _, _ -> },
    ) {
        parado = false
        var indice = 0
        var pendienteTexto: String? = null
        var pendienteSynth: Deferred<AudioClip>? = null
        try {
            while (true) {
                coroutineContext.ensureActive()
                if (parado) return
                val textoActual: String
                val synthActual: Deferred<AudioClip>
                if (pendienteTexto != null && pendienteSynth != null) {
                    textoActual = pendienteTexto
                    synthActual = pendienteSynth
                    pendienteTexto = null
                    pendienteSynth = null
                } else {
                    val recibido = frases.receiveCatching().getOrNull() ?: break
                    val limpio = TextoParaVoz.limpiar(recibido, idioma).trim()
                    if (limpio.isEmpty()) continue
                    textoActual = limpio
                    synthActual = sintetizar(limpio)
                }

                val clip = following(synthActual)
                if (parado) return

                // Si ya llegó otra frase en el canal, pre-sintetizarla mientras suena esta.
                while (pendienteTexto == null) {
                    val siguiente = frases.tryReceive().getOrNull() ?: break
                    val limpioSig = TextoParaVoz.limpiar(siguiente, idioma).trim()
                    if (limpioSig.isNotEmpty()) {
                        pendienteTexto = limpioSig
                        pendienteSynth = sintetizar(limpioSig)
                    }
                }

                alEmpezar(indice++, textoActual)
                try {
                    playback.play(clip)
                } catch (e: CancellationException) {
                    playback.stop()
                    throw e
                }
            }
        } finally {
            pendienteSynth?.cancel()
        }
    }

    private fun sintetizar(frase: String): Deferred<AudioClip> {
        val d = sintesis.async { tts.synthesize(frase, opciones) }
        pendientes.add(d)
        d.invokeOnCompletion { pendientes.remove(d) }
        return d
    }

    private suspend fun following(d: Deferred<AudioClip>) =
        try {
            d.await()
        } catch (e: CancellationException) {
            d.cancel()
            throw e
        }

    /** Corta lo que esté sonando y abandona la síntesis pendiente. */
    fun detener() {
        parado = true
        pendientes.forEach { it.cancel() }
        playback.stop()
    }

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
