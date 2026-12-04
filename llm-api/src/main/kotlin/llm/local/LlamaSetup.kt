package llm.local

import binarios.DescriptorLlama
import binarios.FaseBinario
import binarios.GestorBinario
import binarios.ProgresoBinario
import java.nio.file.Path
import llm.config.LlmConfig

/** Fase de la preparación de `llama-server` (binario oficial + arranque). */
enum class LlamaSetupStage { CHECK, DOWNLOAD, EXTRACT, START }

/** Progreso de la preparación: etapa + porcentaje (null = indeterminado) + mensaje. */
data class LlamaSetupProgress(val stage: LlamaSetupStage, val percent: Int?, val message: String)

/** Traduce el progreso del gestor de binarios al de la preparación del motor. */
fun ProgresoBinario.comoSetup(): LlamaSetupProgress = LlamaSetupProgress(
    stage = when (fase) {
        FaseBinario.COMPROBANDO -> LlamaSetupStage.CHECK
        FaseBinario.DESCARGANDO -> LlamaSetupStage.DOWNLOAD
        FaseBinario.EXTRAYENDO -> LlamaSetupStage.EXTRACT
        FaseBinario.LISTO -> LlamaSetupStage.CHECK
    },
    percent = porcentaje,
    message = mensaje,
)

/**
 * Gestor del `llama-server` oficial: `<app-home>/bin/llama`, variante según el
 * hardware (o la fijada en `llm.llamaVariante`) y actualización en el próximo
 * arranque. Reemplaza al clonado + compilado con cmake.
 */
fun gestorLlama(home: Path, cfg: () -> LlmConfig): GestorBinario = GestorBinario(
    descriptor = DescriptorLlama,
    base = home.resolve("bin").resolve(DescriptorLlama.id),
    varianteFijada = { cfg().llamaVariante },
    autoActualizar = { cfg().autoActualizarBinarios },
)
