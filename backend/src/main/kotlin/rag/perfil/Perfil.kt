package rag.perfil

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.Serializable

/**
 * Capa de perfil del asistente: quién es (nombre, rol, identidad) y cómo
 * responde. Se antepone al prompt de sistema de **todos** los modos (General,
 * Docs, voz), así el modelo sabe siempre quién es y no se presenta como el
 * producto de otra empresa.
 *
 * El texto vive en `config/perfil.md` (editable; se relee en cada pregunta)
 * con `{nombre}` reemplazado por [nombre].
 */
@Serializable
data class PerfilConfig(
    /** false = sin capa de perfil (sólo el prompt del modo). */
    val activo: Boolean = true,
    /** Nombre del asistente (reemplaza `{nombre}` en el texto). */
    val nombre: String = "Silvy",
    /** Archivo con el texto del perfil, relativo al `app-home`. */
    val archivo: String = "config/perfil.md",
)

object Perfil {

    /** Texto del perfil por defecto (recurso empaquetado). */
    fun porDefecto(): String =
        Perfil::class.java.getResourceAsStream("/default_perfil.md")!!.readBytes().toString(Charsets.UTF_8)

    /**
     * Texto listo para el prompt: el archivo (o el de por defecto si no está)
     * con el nombre aplicado. "" si el perfil está apagado.
     */
    fun texto(cfg: PerfilConfig, home: Path): String {
        if (!cfg.activo) return ""
        val f = home.resolve(cfg.archivo)
        val base = runCatching { Files.readString(f) }.getOrNull()?.takeIf { it.isNotBlank() } ?: porDefecto()
        return aplicarNombre(base, cfg.nombre)
    }

    /** Reemplaza `{nombre}`; un nombre vacío vuelve a "Silvy". */
    fun aplicarNombre(texto: String, nombre: String): String =
        texto.replace("{nombre}", nombre.trim().ifEmpty { "Silvy" }).trim()

    /** Crea `config/perfil.md` con el texto por defecto si todavía no existe. */
    fun asegurarArchivo(cfg: PerfilConfig, home: Path) {
        val f = home.resolve(cfg.archivo)
        if (Files.exists(f)) return
        Files.createDirectories(f.parent)
        Files.writeString(f, porDefecto())
    }
}
