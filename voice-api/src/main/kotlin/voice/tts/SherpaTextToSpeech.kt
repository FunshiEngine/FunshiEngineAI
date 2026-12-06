package voice.tts

import binarios.AccionFallo
import binarios.BinarioListo
import binarios.SeguimientoBinario
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import voice.api.AudioClip
import voice.api.TextToSpeechGateway
import voice.api.TtsOptions
import voice.audio.WavCodec
import voice.error.VoiceErrorCode
import voice.error.VoiceException
import voice.sherpa.CatalogoVoces
import voice.sherpa.TipoVoz
import voice.sherpa.VozSherpa

/**
 * Locución local con sherpa-onnx (P5): Kokoro o una voz Piper, ejecutando
 * `sherpa-onnx-offline-tts` por frase. No depende de espeak-ng del sistema:
 * cada voz trae su `espeak-ng-data`.
 */
class SherpaTextToSpeech(
    /** Binario listo (el oficial se descarga antes con `SherpaManager.ensureReady`). */
    private val binario: suspend () -> BinarioListo,
    /** Carpeta extraída de la voz (`<app-home>/models/voces/<id>`). */
    private val vozDir: Path,
    private val voz: VozSherpa,
    /** Hablante (`--sid`); -1 = el de por defecto de la voz. */
    private val hablante: Int = -1,
    private val velocidad: Float = 1.0f,
    private val hilos: Int = 0,
    private val timeoutMs: Long = 120_000,
    private val seguimiento: SeguimientoBinario? = null,
) : TextToSpeechGateway {

    override val id: String = "sherpa"

    override suspend fun synthesize(text: String, options: TtsOptions): AudioClip = withContext(Dispatchers.IO) {
        val contenido = text.trim().trimStart('-').trim()
        if (contenido.isEmpty()) throw VoiceException(VoiceErrorCode.SINTETESIS_FALLIDA, "No hay texto para leer.")
        if (!Files.isDirectory(vozDir)) {
            throw VoiceException(VoiceErrorCode.CONFIG_INVALIDA, "La voz ${voz.etiqueta} no está descargada (Modelos → Voces).")
        }
        var bin = binario()
        repeat(3) {
            ensureActive()
            when (val r = ejecutar(bin, contenido, options)) {
                is Corrida.Ok -> {
                    seguimiento?.funciono(bin.ejecutable)
                    return@withContext r.clip
                }
                is Corrida.Error -> {
                    val seg = seguimiento ?: throw r.error
                    when (val accion = seg.fallo(bin.ejecutable, r.codigo, r.log)) {
                        is AccionFallo.Reintentar -> bin = BinarioListo(accion.ejecutable, seg.entorno(accion.ejecutable))
                        is AccionFallo.Rendirse -> throw VoiceException(
                            VoiceErrorCode.SINTETESIS_FALLIDA, r.error.message + " (" + accion.mensaje + ")",
                        )
                    }
                }
            }
        }
        throw VoiceException(VoiceErrorCode.SINTETESIS_FALLIDA, "sherpa-onnx no pudo leer el texto tras 3 intentos.")
    }

    private sealed interface Corrida {
        class Ok(val clip: AudioClip) : Corrida
        class Error(val codigo: Int?, val log: String, val error: VoiceException) : Corrida
    }

    private fun ejecutar(bin: BinarioListo, texto: String, options: TtsOptions): Corrida {
        val dir = Files.createTempDirectory("funshi-sherpa")
        try {
            val wav = dir.resolve("voz.wav")
            val sid = options.voice.toIntOrNull() ?: hablante
            val vel = if (options.speed != 1.0f) options.speed else velocidad
            val cmd = comando(bin.ejecutable, vozDir, voz, sid, vel, hilosEfectivos(hilos), wav, texto)
            val log = dir.resolve("sherpa.log")
            val pb = ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.to(log.toFile()))
            pb.environment().putAll(bin.entorno)
            val p = try {
                pb.start()
            } catch (e: java.io.IOException) {
                return Corrida.Error(null, e.message.orEmpty(), VoiceException(VoiceErrorCode.CONFIG_INVALIDA, "No se pudo ejecutar sherpa-onnx: ${e.message}", cause = e))
            }
            if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                p.destroyForcibly()
                throw VoiceException(VoiceErrorCode.TIMEOUT, "La locución tardó más de ${timeoutMs / 1000} s y se cortó.", retryable = true)
            }
            val salida = runCatching { Files.readString(log) }.getOrDefault("")
            val clip = if (p.exitValue() == 0 && Files.exists(wav)) WavCodec.decodeWav(Files.readAllBytes(wav)) else null
            if (clip == null) {
                val detalle = salida.lines().filter { it.isNotBlank() }.takeLast(4).joinToString(" ").take(400)
                return Corrida.Error(
                    p.exitValue(), salida.takeLast(16_384),
                    VoiceException(VoiceErrorCode.SINTETESIS_FALLIDA, "sherpa-onnx no generó audio (código ${p.exitValue()}). $detalle".trim()),
                )
            }
            return Corrida.Ok(clip)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    companion object {
        /** Hilos: los pedidos, o la mitad de los núcleos (entre 2 y 8). */
        fun hilosEfectivos(pedidos: Int): Int =
            if (pedidos > 0) pedidos else (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 8)

        /**
         * Comando de `sherpa-onnx-offline-tts` para la voz. Puro (testeable).
         *
         * - Kokoro: modelo + `voices.bin` + `tokens.txt` + `espeak-ng-data`; el
         *   idioma (`--kokoro-lang`) es el del hablante elegido.
         * - Piper/VITS: el `.onnx` de la carpeta + `tokens.txt` + `espeak-ng-data`.
         * La velocidad va como `length-scale` = 1 / velocidad.
         */
        fun comando(
            ejecutable: Path, dir: Path, voz: VozSherpa, hablante: Int, velocidad: Float, hilos: Int, salida: Path, texto: String,
        ): List<String> = buildList {
            add(ejecutable.toString())
            val sid = if (hablante >= 0) hablante else CatalogoVoces.hablantePorDefecto(voz)
            val escala = (1.0f / velocidad.coerceIn(0.5f, 2.0f))
            when (voz.tipo) {
                TipoVoz.KOKORO -> {
                    val modelo = listOf("model.int8.onnx", "model.onnx").map { dir.resolve(it) }.firstOrNull { Files.exists(it) }
                        ?: dir.resolve("model.onnx")
                    add("--kokoro-model=$modelo")
                    add("--kokoro-voices=${dir.resolve("voices.bin")}")
                    add("--kokoro-tokens=${dir.resolve("tokens.txt")}")
                    add("--kokoro-data-dir=${dir.resolve("espeak-ng-data")}")
                    val idioma = voz.hablantes.firstOrNull { it.sid == sid }?.idioma ?: "es"
                    add("--kokoro-lang=$idioma")
                    add("--kokoro-length-scale=$escala")
                }
                TipoVoz.VITS -> {
                    val modelo = runCatching {
                        Files.list(dir).use { s -> s.filter { it.toString().endsWith(".onnx") }.sorted().findFirst().orElse(null) }
                    }.getOrNull() ?: dir.resolve("${voz.id}.onnx")
                    add("--vits-model=$modelo")
                    add("--vits-tokens=${dir.resolve("tokens.txt")}")
                    add("--vits-data-dir=${dir.resolve("espeak-ng-data")}")
                    add("--vits-length-scale=$escala")
                }
            }
            add("--sid=$sid")
            add("--num-threads=$hilos")
            add("--output-filename=$salida")
            add(texto)
        }
    }
}
