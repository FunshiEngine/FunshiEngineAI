package rag.perfil

/**
 * Capa de perfil del asistente: quién es (Silvy, asistente de desarrollo de
 * FunshiEngine) y cómo responde. Se antepone al prompt de sistema de **todos**
 * los modos (General, Docs, voz), así el modelo sabe siempre quién es y no se
 * presenta como el producto de otra empresa.
 *
 * Vive sólo en el backend: es un recurso empaquetado (`/default_perfil.md`),
 * no un archivo de `app-home` ni una opción de la interfaz.
 */
object Perfil {

    /** Nombre del asistente. */
    const val NOMBRE = "Silvy"

    /** Texto listo para el prompt de sistema. */
    val texto: String by lazy {
        Perfil::class.java.getResourceAsStream("/default_perfil.md")!!.readBytes().toString(Charsets.UTF_8)
            .replace("{nombre}", NOMBRE).trim()
    }
}
