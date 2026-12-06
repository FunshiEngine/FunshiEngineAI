package rag.retrieval

data class Doc(val source: String, val path: String, val text: String)

data class Chunk(
    val source: String,
    val path: String,
    /** Título de la sección más cercana. */
    val heading: String,
    val text: String,
    /** Ruta de títulos ("14. Scripting C++ › 13.1 Plantilla"); sin el título del documento. */
    val seccion: String = heading,
    /** Idioma del documento (ISO 639-1). */
    val idioma: String = "es",
    /** Ruta sin sufijo de idioma: las traducciones de un documento comparten base. */
    val base: String = path,
) {
    val label get() = "$source: $path"
}
