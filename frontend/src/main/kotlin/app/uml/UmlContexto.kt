package app.uml

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.EnumSet

/**
 * Archivos de contexto para la IA de UML (P13, carpetas en P16): código y
 * diagramas ya existentes que ayudan al modelo a respetar nombres y
 * estructuras. Viven en memoria mientras la pantalla está abierta: no se
 * persisten.
 */

internal const val MAX_ARCHIVOS_CONTEXTO = 40
internal const val MAX_BYTES_ARCHIVO = 32 * 1024
internal const val MAX_BYTES_CONTEXTO = 128 * 1024

/** Extensiones que se pueden adjuntar (el chooser las filtra igual). */
internal val EXTENSIONES_CONTEXTO = listOf(
    "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx", "cs", "cpp", "cc", "c", "h", "hpp",
    "go", "rs", "rb", "php", "sql", "json", "yaml", "yml", "xml", "md", "mmd", "mermaid",
    "puml", "pu", "txt",
)

/** Lo que entra cómodo en el modelo local (8192 tokens, con lugar para el pedido y la respuesta). */
internal const val BYTES_AVISO_LOCAL = 20 * 1024

/** Profundidad máxima al recorrer una carpeta de contexto. */
internal const val PROFUNDIDAD_MAX = 8

/** Carpetas que nunca aportan contexto útil (dependencias, compilados, VCS). */
internal val CARPETAS_EXCLUIDAS = setOf(
    ".git", ".hg", ".svn", ".gradle", ".idea", ".vscode", ".venv", "venv", "__pycache__",
    "build", "out", "target", "dist", "bin", "obj", "node_modules", ".kotlin",
)

private val EXTENSIONES_DIAGRAMA = setOf("mmd", "mermaid", "puml", "pu", "md")

/**
 * Un archivo adjunto. [nombre] es lo que ve el modelo (la ruta relativa si
 * vino de una carpeta); [grupo] agrupa los archivos de un mismo chip (la ruta
 * absoluta del archivo o de la carpeta elegida); [clave] es la ruta absoluta,
 * para no adjuntar dos veces lo mismo.
 */
data class ArchivoContexto(
    val nombre: String,
    val contenido: String,
    val grupo: String = nombre,
    val clave: String = nombre,
    val carpeta: Boolean = false,
)

/** Un chip de la fila de contexto: un archivo suelto o una carpeta entera. */
data class GrupoContexto(val grupo: String, val etiqueta: String, val archivos: Int, val carpeta: Boolean)

/** Chips en el orden en que se adjuntaron. */
internal fun gruposDe(archivos: List<ArchivoContexto>): List<GrupoContexto> =
    archivos.groupBy { it.grupo }.map { (grupo, lista) ->
        val primero = lista.first()
        val etiqueta = if (primero.carpeta) {
            val nombre = grupo.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
            "$nombre/ · ${lista.size} archivo${if (lista.size == 1) "" else "s"}"
        } else {
            primero.nombre
        }
        GrupoContexto(grupo, etiqueta, lista.size, primero.carpeta)
    }

/**
 * Patrones simples de un `.gitignore`: nombres, comodines `*`, `?` y `**`,
 * `/` inicial (anclado a la raíz) y `/` final (sólo carpetas). Las negaciones
 * (`!`) se ignoran: en el peor caso queda afuera algo que se podía incluir.
 */
internal class ReglasIgnorar(lineas: List<String>) {
    private class Regla(val regex: Regex, val anclada: Boolean, val soloCarpetas: Boolean)

    private val reglas: List<Regla> = lineas.mapNotNull { cruda ->
        var linea = cruda.trim()
        if (linea.isEmpty() || linea.startsWith("#") || linea.startsWith("!")) return@mapNotNull null
        val soloCarpetas = linea.endsWith("/")
        linea = linea.trimEnd('/')
        val anclada = linea.contains('/')
        linea = linea.trimStart('/')
        if (linea.isEmpty()) return@mapNotNull null
        Regla(globARegex(linea), anclada, soloCarpetas)
    }

    /** [relativa] usa `/` como separador, sin barra inicial. */
    fun ignora(relativa: String, esCarpeta: Boolean): Boolean = reglas.any { r ->
        if (r.soloCarpetas && !esCarpeta) return@any false
        val objetivo = if (r.anclada) relativa else relativa.substringAfterLast('/')
        r.regex.matches(objetivo)
    }

    private fun globARegex(glob: String): Regex {
        val sb = StringBuilder()
        var i = 0
        while (i < glob.length) {
            val c = glob[i]
            when {
                c == '*' && glob.getOrNull(i + 1) == '*' -> {
                    sb.append(".*")
                    i++
                    if (glob.getOrNull(i + 1) == '/') i++
                }
                c == '*' -> sb.append("[^/]*")
                c == '?' -> sb.append("[^/]")
                else -> sb.append(Regex.escape(c.toString()))
            }
            i++
        }
        return Regex(sb.toString())
    }

    companion object {
        fun de(raiz: Path): ReglasIgnorar = ReglasIgnorar(
            runCatching { Files.readAllLines(raiz.resolve(".gitignore")) }.getOrDefault(emptyList()),
        )
    }
}

/** Un archivo encontrado en una carpeta: ruta relativa con `/` y tamaño. */
data class Candidato(val ruta: Path, val relativa: String, val bytes: Long)

/**
 * Archivos de [raiz] que sirven como contexto: sólo extensiones conocidas,
 * sin [CARPETAS_EXCLUIDAS] ni lo que ignore su `.gitignore`, hasta
 * [PROFUNDIDAD_MAX] niveles y sin seguir enlaces simbólicos.
 */
internal fun recorrerCarpeta(
    raiz: Path,
    extensiones: Set<String> = EXTENSIONES_CONTEXTO.toSet(),
): List<Candidato> {
    val reglas = ReglasIgnorar.de(raiz)
    val encontrados = mutableListOf<Candidato>()
    fun relativa(p: Path) = raiz.relativize(p).joinToString("/")
    Files.walkFileTree(
        raiz,
        EnumSet.noneOf(java.nio.file.FileVisitOption::class.java),
        PROFUNDIDAD_MAX,
        object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (dir == raiz) return FileVisitResult.CONTINUE
                val nombre = dir.fileName.toString()
                return if (nombre in CARPETAS_EXCLUIDAS || reglas.ignora(relativa(dir), esCarpeta = true)) {
                    FileVisitResult.SKIP_SUBTREE
                } else {
                    FileVisitResult.CONTINUE
                }
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                val ext = file.fileName.toString().substringAfterLast('.', "").lowercase()
                if (attrs.isRegularFile && ext in extensiones && !reglas.ignora(relativa(file), esCarpeta = false)) {
                    encontrados += Candidato(file, relativa(file), attrs.size())
                }
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
        },
    )
    return encontrados.sortedBy { it.relativa }
}

/**
 * Elige qué archivos de una carpeta entran en [maxArchivos] y [maxBytes]:
 * primero los diagramas, después los más chicos (más archivos distintos con el
 * mismo presupuesto). Devuelve los elegidos en orden de ruta y cuántos quedaron
 * afuera.
 */
internal fun elegirDeCarpeta(
    candidatos: List<Candidato>,
    maxArchivos: Int,
    maxBytes: Int,
    maxPorArchivo: Int = MAX_BYTES_ARCHIVO,
): Pair<List<Candidato>, Int> {
    val orden = candidatos.sortedWith(
        compareBy<Candidato> { it.relativa.substringAfterLast('.', "").lowercase() !in EXTENSIONES_DIAGRAMA }
            .thenBy { it.bytes }
            .thenBy { it.relativa },
    )
    val elegidos = mutableListOf<Candidato>()
    var restante = maxBytes.toLong()
    for (c in orden) {
        if (elegidos.size >= maxArchivos) break
        val costo = minOf(c.bytes, maxPorArchivo.toLong())
        if (costo > restante) continue
        elegidos += c
        restante -= costo
    }
    return elegidos.sortedBy { it.relativa } to (candidatos.size - elegidos.size)
}

/** Bytes que ocupa el contexto en el prompt. */
internal fun bytesDe(archivos: List<ArchivoContexto>): Int =
    archivos.sumOf { it.contenido.toByteArray(Charsets.UTF_8).size }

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
        if (contenido.isNotEmpty()) listos += a.copy(contenido = contenido)
    }
    return listos to avisos
}
