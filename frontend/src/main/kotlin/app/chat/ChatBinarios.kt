package app.chat

import binarios.Actualizacion
import binarios.GestorBinario
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import llm.config.LlmMode
import voice.config.TtsProvider

/**
 * Binarios oficiales (P1): `llama-server` y `whisper-cli` se descargan de las
 * releases de llama.cpp / whisper.cpp en la variante del hardware y se
 * actualizan en el siguiente arranque. Esto es lo que ve la UI de cada uno.
 */
data class UiBinario(
    /** "b8123 · vulkan" o null si todavía no hay ninguno instalado. */
    val activa: String?,
    /** ¿La activa ya arrancó bien alguna vez? */
    val validada: Boolean,
    val anterior: String?,
    /** Descargada, se aplica en el próximo arranque. */
    val pendiente: String?,
    /** Versiones marcadas como rotas (no se vuelven a instalar). */
    val rotas: List<String>,
    /** Variantes que fallaron en esta máquina (se saltan en `auto`). */
    val descartadas: List<String>,
    /** Lo que se detectó del equipo (GPU, Vulkan, CUDA…). */
    val hardware: String,
    /** Variante que se usaría ahora. */
    val variante: String?,
    /** Variantes posibles en esta plataforma, en orden de preferencia. */
    val candidatas: List<String>,
)

private fun GestorBinario.aUi(): UiBinario {
    val r = registro()
    return UiBinario(
        activa = r.activa?.let { "${it.tag} · ${it.variante}" },
        validada = r.activa?.validada == true,
        anterior = r.anterior?.let { "${it.tag} · ${it.variante}" },
        pendiente = r.pendiente?.let { "${it.tag} · ${it.variante}" },
        rotas = r.rotas.map { "${it.tag} · ${it.variante}: ${it.motivo}" },
        descartadas = r.variantesDescartadas.map { "${it.variante}: ${it.motivo}" },
        hardware = perfil.resumen(),
        variante = varianteDeseada(r),
        candidatas = descriptor.candidatas(perfil, plataforma),
    )
}

/** Relee el estado de los binarios (detecta el hardware la primera vez: va en IO). */
internal fun ChatViewModel.refreshBinarios() {
    scope.launch {
        val (l, w, s) = withContext(Dispatchers.IO) {
            Triple(
                runCatching { llmService.gestorMotor.aUi() }.getOrNull(),
                runCatching { whisper.gestor.aUi() }.getOrNull(),
                runCatching { sherpa.gestor.aUi() }.getOrNull(),
            )
        }
        binarioLlama = l
        binarioWhisper = w
        binarioSherpa = s
    }
}

private fun Actualizacion?.texto(nombre: String): String = when (this) {
    null -> "$nombre: se usa un binario propio, no se buscan actualizaciones."
    Actualizacion.Desactivada -> "$nombre: la búsqueda automática está desactivada."
    Actualizacion.SinInstalacion -> "$nombre: todavía no está instalado (se descarga al usarlo)."
    is Actualizacion.AlDia -> "$nombre está al día (${tag})."
    is Actualizacion.Pendiente -> "$nombre $tag ($variante) descargado: se aplica en el próximo arranque."
    is Actualizacion.SinConexion -> "$nombre: sin conexión para buscar versiones ($mensaje)."
    is Actualizacion.Error -> "$nombre: no se pudo buscar versiones ($mensaje)."
}

/**
 * Busca en segundo plano versiones nuevas de los binarios en uso. Se llama
 * cuando el motor ya está listo: nunca demora el arranque.
 */
internal fun ChatViewModel.buscarActualizacionesEnSegundoPlano() {
    if (!config.llm.autoActualizarBinarios) return
    scope.launch(Dispatchers.IO) {
        runCatching { llmService.buscarActualizacionMotor() }
        if (config.voice.enabled) {
            runCatching { whisper.buscarActualizacion() }
            if (config.voice.tts.provider == TtsProvider.SHERPA) runCatching { sherpa.buscarActualizacion() }
        }
        withContext(Dispatchers.Main) { refreshBinarios() }
    }
}

/** Botón "Buscar actualización" del motor local. */
internal fun ChatViewModel.buscarActualizacionLlama() = buscarAhora("llama.cpp", { mensajeLlama = it }) {
    if (config.llm.llamaServerPath.isNotBlank()) null else llmService.gestorMotor.buscarActualizacion()
}

/** Botón "Buscar actualización" de whisper.cpp. */
internal fun ChatViewModel.buscarActualizacionWhisper() = buscarAhora("whisper.cpp", { mensajeWhisper = it }) {
    if (config.voice.stt.whisperCliPath.isNotBlank()) null else whisper.gestor.buscarActualizacion()
}

internal fun ChatViewModel.buscarAhora(
    nombre: String,
    mensaje: (String) -> Unit,
    accion: suspend () -> Actualizacion?,
) {
    if (buscandoBinario) return
    buscandoBinario = true
    mensaje("Buscando versiones de $nombre…")
    scope.launch {
        try {
            mensaje(withContext(Dispatchers.IO) { accion() }.texto(nombre))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mensaje("$nombre: ${e.message}")
        } finally {
            buscandoBinario = false
            refreshBinarios()
        }
    }
}

/** Fija la variante de `llama-server` ("auto" = según el hardware). */
internal fun ChatViewModel.setLlamaVariante(variante: String) {
    config = config.copy(llm = config.llm.copy(llamaVariante = variante)).saveLater()
    // Elegirla a mano es volver a darle una oportunidad si se había descartado.
    if (variante != "auto") scope.launch(Dispatchers.IO) { llmService.gestorMotor.olvidarDescarte(variante) }
    mensajeLlama = "Variante de llama.cpp: $variante (se aplica al reiniciar el motor)."
    refreshBinarios()
}

/** Fija la variante de `whisper-cli` ("auto" = según el hardware). */
internal fun ChatViewModel.setWhisperVariante(variante: String) {
    config = config.copy(voice = config.voice.copy(stt = config.voice.stt.copy(whisperVariante = variante))).saveLater()
    if (variante != "auto") scope.launch(Dispatchers.IO) { whisper.gestor.olvidarDescarte(variante) }
    mensajeWhisper = "Variante de whisper.cpp: $variante (se aplica en el próximo dictado)."
    refreshBinarios()
}

/** Buscar versiones nuevas al arrancar (se aplican en el arranque siguiente). */
internal fun ChatViewModel.setAutoActualizarBinarios(on: Boolean) {
    config = config.copy(llm = config.llm.copy(autoActualizarBinarios = on)).saveLater()
    autoActualizarBinarios = on
}

/** Reinicia el motor local: aplica una versión pendiente o una variante nueva. */
internal fun ChatViewModel.reiniciarMotor() {
    if (busy || config.llm.mode != LlmMode.LOCAL) return
    scope.launch {
        busy = true
        error = ""
        try {
            ready = false
            withContext(Dispatchers.IO) { llmService.stop() }
            boot()
        } finally {
            busy = false
            refreshBinarios()
        }
    }
}
