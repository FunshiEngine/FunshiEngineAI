package voice.stt

import binarios.AccionFallo
import binarios.BinarioListo
import binarios.SeguimientoBinario
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import voice.api.AudioClip
import voice.api.SpeechToTextGateway
import voice.api.Transcription
import voice.audio.WavCodec
import voice.error.VoiceErrorCode
import voice.error.VoiceException

/**
 * Dictado **local** con whisper.cpp: el binario `whisper-cli` (o `whisper`)
 * y su modelo GGML.
 *
 * Es la opción que **no manda el audio a Internet**: el micrófono es dato
 * privado y este motor lo transcribe en la máquina.
 *
 * El binario: la ruta configurada, el oficial que gestiona la app (P1) o el
 * del PATH. El modelo hay que apuntarlo sí o sí (`voice.stt.whisperModelPath`);
 * una ruta relativa se resuelve contra [baseDir] (el `app-home`).
 *
 * Si el binario oficial falla, el [seguimiento] decide (versión anterior,
 * otra variante o una más vieja) y la transcripción se reintenta en el acto.
 */
class WhisperCliSpeechToText(
    /** Ruta del binario; vacía = autodetectar en el PATH. */
    private val cliPath: String = "",
    /** Ruta del modelo GGML (obligatoria). */
    private val modelPath: String,
    /** Idioma forzado ("es", "en"…); vacío = que lo detecte whisper. */
    private val language: String = "es",
    private val timeoutMs: Long = 120_000,
    /** Contra qué carpeta se resuelve un [modelPath] relativo (el `app-home`). */
    private val baseDir: Path? = null,
    /** Binario oficial instalado (sin red), si lo hay. */
    private val gestionado: () -> BinarioListo? = { null },
    /** Validación y reversión de versiones del binario oficial. */
    private val seguimiento: SeguimientoBinario? = null,
) : SpeechToTextGateway {

    override val id: String = "whisper-cli"

    override suspend fun transcribe(clip: AudioClip): Transcription = withContext(Dispatchers.IO) {
        if (clip.isEmpty) {
            throw VoiceException(VoiceErrorCode.SIN_HABLA, "No hay audio para transcribir.")
        }
        if (modelPath.isBlank()) {
            throw VoiceException(
                VoiceErrorCode.CONFIG_INVALIDA,
                "Falta el modelo de whisper (voice.stt.whisperModelPath).",
            )
        }
        val model = resolverModelo()
        if (!Files.exists(model)) {
            throw VoiceException(
                VoiceErrorCode.CONFIG_INVALIDA,
                "El modelo de whisper no existe: $model",
            )
        }
        var binario = resolveBinary()
        val oficial = binario.second
        repeat(MAX_INTENTOS) {
            when (val r = ejecutar(binario.first, model, clip)) {
                is Corrida.Ok -> {
                    if (oficial) seguimiento?.funciono(binario.first.ejecutable)
                    return@withContext r.transcripcion
                }
                is Corrida.Error -> {
                    val seg = seguimiento
                    if (!oficial || seg == null) throw r.error
                    when (val accion = seg.fallo(binario.first.ejecutable, r.codigo, r.log)) {
                        is AccionFallo.Reintentar ->
                            binario = BinarioListo(accion.ejecutable, seg.entorno(accion.ejecutable)) to true
                        is AccionFallo.Rendirse -> throw VoiceException(
                            VoiceErrorCode.TRANSCRIPCION_FALLIDA,
                            r.error.message + " (" + accion.mensaje + ")",
                        )
                    }
                }
            }
        }
        throw VoiceException(VoiceErrorCode.TRANSCRIPCION_FALLIDA, "whisper no pudo transcribir tras $MAX_INTENTOS intentos.")
    }

    private sealed interface Corrida {
        data class Ok(val transcripcion: Transcription) : Corrida
        data class Error(val codigo: Int?, val log: String, val error: VoiceException) : Corrida
    }

    /** Una ejecución de whisper-cli sobre [clip]. Un timeout se lanza (no es culpa de la versión). */
    private fun ejecutar(binario: BinarioListo, model: Path, clip: AudioClip): Corrida {
        val dir = Files.createTempDirectory("funshi-voice")
        try {
            val wav = dir.resolve("audio.wav")
            Files.write(wav, WavCodec.encodeWav(clip.pcm, clip.sampleRate))
            val outBase = dir.resolve("out").toString()
            val command = buildList {
                add(binario.ejecutable.toString())
                add("-m"); add(model.toString())
                add("-f"); add(wav.toString())
                if (language.isNotBlank()) { add("-l"); add(language) }
                add("-t"); add(hilos().toString())
                add("-nt")
                add("-otxt")
                add("-of"); add(outBase)
            }
            val log = dir.resolve("whisper.log")
            val pb = ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.to(log.toFile()))
            pb.environment().putAll(binario.entorno)
            val process = try {
                pb.start()
            } catch (e: java.io.IOException) {
                return Corrida.Error(
                    null, e.message.orEmpty(),
                    VoiceException(VoiceErrorCode.CONFIG_INVALIDA, "No se pudo ejecutar whisper: ${e.message}", cause = e),
                )
            }
            val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroyForcibly()
                throw VoiceException(
                    VoiceErrorCode.TIMEOUT,
                    "whisper tardó más de ${timeoutMs / 1000} segundos y se cortó.",
                    retryable = true,
                )
            }
            if (process.exitValue() != 0) {
                val texto = runCatching { Files.readString(log) }.getOrDefault("").trim()
                val detalle = texto.take(400)
                return Corrida.Error(
                    process.exitValue(), texto.takeLast(16_384),
                    VoiceException(
                        VoiceErrorCode.TRANSCRIPCION_FALLIDA,
                        "whisper terminó con error (código ${process.exitValue()})." +
                            if (detalle.isNotBlank()) " Detalle: $detalle" else "",
                    ),
                )
            }
            // whisper escribe el texto en `<salida>.txt`; si no está, se usa
            // lo que haya salido por consola.
            val txt = dir.resolve("out.txt")
            val text = when {
                Files.exists(txt) -> Files.readString(txt)
                else -> runCatching { Files.readString(log) }.getOrDefault("")
            }
            return Corrida.Ok(Transcription(text = clean(text), language = language))
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    /** El modelo: absoluto tal cual; relativo, contra el `app-home`. */
    private fun resolverModelo(): Path {
        val p = Path.of(modelPath)
        return if (p.isAbsolute || baseDir == null) p else baseDir.resolve(p).normalize()
    }

    /** Binario: la ruta configurada, el oficial gestionado o el PATH (`true` = oficial). */
    private fun resolveBinary(): Pair<BinarioListo, Boolean> {
        if (cliPath.isNotBlank()) {
            val file = Path.of(cliPath)
            if (!Files.exists(file)) {
                throw VoiceException(
                    VoiceErrorCode.CONFIG_INVALIDA,
                    "El binario de whisper no existe: $cliPath",
                )
            }
            return BinarioListo(file) to false
        }
        gestionado()?.let { return it to true }
        for (name in listOf("whisper-cli", "whisper", "whisper-cpp")) {
            val found = which(name)
            if (found != null) return BinarioListo(Path.of(found)) to false
        }
        throw VoiceException(
            VoiceErrorCode.CONFIG_INVALIDA,
            "No hay whisper-cli. Descárgalo desde Ajustes -> Voz (\"Descargar whisper.cpp\") " +
                "o indica la ruta de uno propio (voice.stt.whisperCliPath).",
        )
    }

    /** Busca un ejecutable en el PATH (sirve en Windows y en Unix). */
    private fun which(name: String): String? {
        val path = System.getenv("PATH") ?: return null
        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        val exts = if (isWindows) listOf(".exe", ".cmd", ".bat", "") else listOf("")
        for (dir in path.split(java.io.File.pathSeparatorChar)) {
            if (dir.isBlank()) continue
            for (ext in exts) {
                val candidate = Path.of(dir, name + ext)
                if (Files.isRegularFile(candidate)) return candidate.toString()
            }
        }
        return null
    }

    /** Limpia el texto de whisper: quita marcas de tiempo y corchetes. */
    private fun clean(raw: String): String = raw
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("[") }
        .joinToString(" ")
        .trim()

    private companion object {
        /** Ejecuciones como máximo (reversión de versión, cambio de variante). */
        const val MAX_INTENTOS = 4

        /** Hilos para whisper-cli: los núcleos disponibles, con tope. */
        fun hilos(): Int =
            Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
    }
}
