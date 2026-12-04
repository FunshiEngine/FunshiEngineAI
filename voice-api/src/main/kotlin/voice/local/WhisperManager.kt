package voice.local

import binarios.Actualizacion
import binarios.BinarioListo
import binarios.BinarioNoDisponibleException
import binarios.DescriptorWhisper
import binarios.FaseBinario
import binarios.GestorBinario
import java.nio.file.Files
import java.nio.file.Path
import voice.config.VoiceConfig
import voice.error.VoiceErrorCode
import voice.error.VoiceException

/** Fase de la preparación de whisper-cli. */
enum class WhisperSetupStage { CHECK, DOWNLOAD, EXTRACT }

/** Progreso de la preparación: etapa + porcentaje (null = indeterminado) + mensaje. */
data class WhisperSetupProgress(val stage: WhisperSetupStage, val percent: Int?, val message: String)

/**
 * `whisper-cli` para el dictado local: el binario oficial de las releases de
 * whisper.cpp (gestionado por [GestorBinario]: variante según el hardware,
 * actualización en el siguiente arranque, reversión de versiones rotas), o uno
 * propio (`voice.stt.whisperCliPath`), o el del PATH.
 *
 * Gemelo del `llama-server` del motor: ya no se clona ni se compila nada.
 */
class WhisperManager(
    private val cfg: () -> VoiceConfig,
    /** El `app-home`: el binario va a `<app-home>/bin/whisper`. */
    val baseDir: Path,
    autoActualizar: () -> Boolean = { true },
    val gestor: GestorBinario = GestorBinario(
        descriptor = DescriptorWhisper,
        base = baseDir.resolve("bin").resolve(DescriptorWhisper.id),
        varianteFijada = { cfg().stt.whisperVariante },
        autoActualizar = autoActualizar,
    ),
) {
    fun binaryName(): String = DescriptorWhisper.ejecutable + gestor.plataforma.sufijoEjecutable

    /** Ruta del binario sin descargar nada: propio → oficial instalado → PATH. */
    fun findBinary(): String? = listo()?.ejecutable?.toString()

    /** Binario listo para lanzar (con su entorno), sin red. */
    fun listo(): BinarioListo? {
        explicito()?.let { return if (Files.isRegularFile(it)) BinarioListo(it) else null }
        gestor.listo()?.let { return it }
        return findInPath()?.let { BinarioListo(Path.of(it)) }
    }

    /** ¿El binario en uso es el oficial gestionado? (sólo ese tiene seguimiento de versiones). */
    fun esOficial(): Boolean = explicito() == null && gestor.ejecutableInstalado() != null

    /** Busca `whisper-cli` en el PATH. */
    fun findInPath(): String? {
        val path = System.getenv("PATH") ?: return null
        for (dir in path.split(java.io.File.pathSeparatorChar)) {
            if (dir.isBlank()) continue
            for (n in listOf("whisper-cli", "whisper", "whisper-cpp")) {
                val p = Path.of(dir, n + gestor.plataforma.sufijoEjecutable)
                if (Files.isRegularFile(p)) return p.toString()
            }
        }
        return null
    }

    /**
     * Deja el binario listo: el propio si está configurado; si no, el oficial
     * (aplica la actualización pendiente y, si no hay ninguno, descarga la
     * última versión en la variante del hardware).
     */
    suspend fun ensureReady(onProgress: (WhisperSetupProgress) -> Unit = {}): String {
        explicito()?.let { p ->
            if (Files.isRegularFile(p)) return p.toString()
            throw VoiceException(VoiceErrorCode.CONFIG_INVALIDA, "El binario de whisper no existe: $p")
        }
        return try {
            gestor.prepararArranque { p ->
                val stage = when (p.fase) {
                    FaseBinario.DESCARGANDO -> WhisperSetupStage.DOWNLOAD
                    FaseBinario.EXTRAYENDO -> WhisperSetupStage.EXTRACT
                    else -> WhisperSetupStage.CHECK
                }
                onProgress(WhisperSetupProgress(stage, p.porcentaje, p.mensaje))
            }.toString()
        } catch (e: BinarioNoDisponibleException) {
            findInPath() ?: throw VoiceException(
                VoiceErrorCode.CONFIG_INVALIDA,
                (e.message ?: "No hay whisper-cli.") + " También puedes indicar uno propio en Ajustes -> Voz.",
                retryable = e.sinConexion,
                cause = e,
            )
        }
    }

    /** Busca una versión nueva (se aplica la próxima vez que se prepare el dictado). */
    suspend fun buscarActualizacion(): Actualizacion? = if (esOficial()) gestor.buscarActualizacion() else null

    fun noBinaryError(): VoiceException = VoiceException(
        VoiceErrorCode.CONFIG_INVALIDA,
        "No hay whisper-cli. Descárgalo desde Ajustes -> Voz (\"Descargar whisper.cpp\"): " +
            "la app baja el binario oficial para tu equipo. También puedes indicar uno propio " +
            "(voice.stt.whisperCliPath).",
    )

    private fun explicito(): Path? = cfg().stt.whisperCliPath.trim().takeIf { it.isNotEmpty() }?.let { Path.of(it) }
}
