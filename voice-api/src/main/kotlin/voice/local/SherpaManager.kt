package voice.local

import binarios.Actualizacion
import binarios.BinarioListo
import binarios.BinarioNoDisponibleException
import binarios.DescriptorSherpa
import binarios.FaseBinario
import binarios.GestorBinario
import java.nio.file.Files
import java.nio.file.Path
import voice.config.VoiceConfig
import voice.error.VoiceErrorCode
import voice.error.VoiceException

/** Progreso de la preparación de sherpa-onnx: porcentaje (null = indeterminado) + mensaje. */
data class SherpaProgreso(val descargando: Boolean, val porcentaje: Int?, val mensaje: String)

/**
 * `sherpa-onnx-offline-tts` para la locución local (P5): el binario oficial de
 * las releases 1.x de sherpa-onnx (gestionado por [GestorBinario]: se
 * actualiza en el siguiente uso y vuelve atrás si una versión falla), o uno
 * propio (`voice.tts.sherpaPath`).
 */
class SherpaManager(
    private val cfg: () -> VoiceConfig,
    /** El `app-home`: el binario va a `<app-home>/bin/sherpa`. */
    val baseDir: Path,
    autoActualizar: () -> Boolean = { true },
    val gestor: GestorBinario = GestorBinario(
        descriptor = DescriptorSherpa,
        base = baseDir.resolve("bin").resolve(DescriptorSherpa.id),
        autoActualizar = autoActualizar,
    ),
) {
    /** Binario listo para lanzar (con su entorno), sin red. */
    fun listo(): BinarioListo? {
        explicito()?.let { return if (Files.isRegularFile(it)) BinarioListo(it) else null }
        return gestor.listo()
    }

    /** ¿El binario en uso es el oficial gestionado? */
    fun esOficial(): Boolean = explicito() == null && gestor.ejecutableInstalado() != null

    /** Deja el binario listo: el propio, o el oficial (lo descarga si no está). */
    suspend fun ensureReady(onProgress: (SherpaProgreso) -> Unit = {}): BinarioListo {
        explicito()?.let { p ->
            if (Files.isRegularFile(p)) return BinarioListo(p)
            throw VoiceException(VoiceErrorCode.CONFIG_INVALIDA, "El binario de sherpa-onnx no existe: $p")
        }
        return try {
            val exe = gestor.prepararArranque { p ->
                onProgress(SherpaProgreso(p.fase == FaseBinario.DESCARGANDO, p.porcentaje, p.mensaje))
            }
            BinarioListo(exe, gestor.entorno(exe))
        } catch (e: BinarioNoDisponibleException) {
            throw VoiceException(
                VoiceErrorCode.CONFIG_INVALIDA,
                (e.message ?: "No hay sherpa-onnx.") + " Se descarga desde Modelos → Voces.",
                retryable = e.sinConexion,
                cause = e,
            )
        }
    }

    suspend fun buscarActualizacion(): Actualizacion? = if (esOficial()) gestor.buscarActualizacion() else null

    private fun explicito(): Path? = cfg().tts.sherpaPath.trim().takeIf { it.isNotEmpty() }?.let { Path.of(it) }
}
