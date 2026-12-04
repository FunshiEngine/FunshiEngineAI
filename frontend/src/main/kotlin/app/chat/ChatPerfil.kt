package app.chat

import java.nio.file.Files
import rag.config.AppPaths
import rag.perfil.Perfil
import rag.perfil.PerfilConfig
import rag.util.EscrituraAtomica

/** Texto del perfil para el prompt (se pide en cada pregunta). */
internal fun ChatViewModel.textoPerfil(): String = Perfil.texto(config.perfil, AppPaths.home)

/** Nombre del asistente si el perfil está activo (para saludos de la UI). */
internal fun ChatViewModel.nombreAsistente(): String? =
    config.perfil.takeIf { it.activo }?.nombre?.trim()?.ifEmpty { "Silvy" }

/** Activa/desactiva el perfil o cambia el nombre. */
internal fun ChatViewModel.setPerfil(cfg: PerfilConfig) {
    config = config.copy(perfil = cfg).save()
}

/** Texto crudo del archivo de perfil (con `{nombre}`), para editarlo. */
internal fun ChatViewModel.leerPerfil(): String =
    runCatching { Files.readString(AppPaths.resolve(config.perfil.archivo)) }.getOrNull()
        ?.takeIf { it.isNotBlank() } ?: Perfil.porDefecto()

/** Guarda el texto del perfil (aplica desde la próxima pregunta). */
internal fun ChatViewModel.guardarPerfil(texto: String) {
    EscrituraAtomica.escribir(AppPaths.resolve(config.perfil.archivo), texto.trimEnd() + "\n")
    status = "Perfil guardado: se usa desde la próxima pregunta."
}

/** Vuelve al perfil original (Silvy de FunshiEngine). */
internal fun ChatViewModel.restaurarPerfil(): String {
    val t = Perfil.porDefecto()
    guardarPerfil(t)
    return t
}
