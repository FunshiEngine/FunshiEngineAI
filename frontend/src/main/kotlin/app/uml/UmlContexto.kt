package app.uml

/**
 * Archivos de contexto para la IA de UML (P13): código y diagramas ya
 * existentes que ayudan al modelo a respetar nombres y estructuras. Viven en
 * memoria mientras la pantalla está abierta: no se persisten.
 */

internal const val MAX_ARCHIVOS_CONTEXTO = 8
internal const val MAX_BYTES_ARCHIVO = 32 * 1024
internal const val MAX_BYTES_CONTEXTO = 128 * 1024

/** Extensiones que se pueden adjuntar (el chooser las filtra igual). */
internal val EXTENSIONES_CONTEXTO = listOf(
    "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx", "cs", "cpp", "cc", "c", "h", "hpp",
    "go", "rs", "rb", "php", "sql", "json", "yaml", "yml", "xml", "md", "mmd", "mermaid",
    "puml", "pu", "txt",
)

data class ArchivoContexto(val nombre: String, val contenido: String)

/** Etiqueta del cercado según la extensión. */
internal fun lenguajeDe(nombre: String): String = when (nombre.substringAfterLast('.', "").lowercase()) {
    "kt", "kts" -> "kotlin"
    "py" -> "python"
    "ts", "tsx" -> "typescript"
    "js", "jsx" -> "javascript"
    "cs" -> "csharp"
    "cpp", "cc", "hpp" -> "cpp"
    "c", "h" -> "c"
    "rs" -> "rust"
    "md" -> "markdown"
    "yml" -> "yaml"
    "mmd", "mermaid" -> "mermaid"
    "puml", "pu" -> "plantuml"
    else -> ""
}

/** Bloque de contexto listo para el prompt, un cercado por archivo. */
internal fun armarContexto(archivos: List<ArchivoContexto>): String = buildString {
    appendLine("Contexto del proyecto (archivos que adjuntó el usuario):")
    appendLine("Usalos para respetar nombres de clases, funciones, módulos y convenciones ya existentes.")
    for (a in archivos) {
        appendLine()
        appendLine("Archivo `${a.nombre}`:")
        appendLine("```${lenguajeDe(a.nombre)}")
        appendLine(a.contenido.trimEnd())
        appendLine("```")
    }
}

/** Corta en un límite UTF-8 válido (no parte caracteres multibyte). */
internal fun recortarBytes(texto: String, max: Int): String {
    val bytes = texto.toByteArray(Charsets.UTF_8)
    if (bytes.size <= max) return texto
    var corte = max.coerceAtLeast(0)
    while (corte > 0 && (bytes[corte].toInt() and 0xC0) == 0x80) corte--
    return String(bytes, 0, corte, Charsets.UTF_8)
}

/**
 * Aplica los topes (8 archivos, 32 KB por archivo, 128 KB en total) y devuelve
 * los archivos listos más los avisos de lo que se descartó o recortó.
 */
internal fun prepararContexto(
    archivos: List<ArchivoContexto>,
    maxArchivos: Int = MAX_ARCHIVOS_CONTEXTO,
    maxPorArchivo: Int = MAX_BYTES_ARCHIVO,
    maxTotal: Int = MAX_BYTES_CONTEXTO,
): Pair<List<ArchivoContexto>, List<String>> {
    val avisos = mutableListOf<String>()
    val elegidos = archivos.take(maxArchivos)
    if (archivos.size > maxArchivos) {
        avisos += "Se ignoraron ${archivos.size - maxArchivos} archivo(s): el máximo es $maxArchivos."
    }
    var restante = maxTotal
    val listos = mutableListOf<ArchivoContexto>()
    for (a in elegidos) {
        var contenido = a.contenido
        if (contenido.toByteArray(Charsets.UTF_8).size > maxPorArchivo) {
            contenido = recortarBytes(contenido, maxPorArchivo)
            avisos += "${a.nombre} se recortó a ${maxPorArchivo / 1024} KB."
        }
        if (contenido.toByteArray(Charsets.UTF_8).size > restante) {
            contenido = recortarBytes(contenido, restante)
            avisos += "El contexto llegó al máximo de ${maxTotal / 1024} KB; ${a.nombre} se recortó."
        }
        restante -= contenido.toByteArray(Charsets.UTF_8).size
        if (contenido.isNotEmpty()) listos += ArchivoContexto(a.nombre, contenido)
    }
    return listos to avisos
}
