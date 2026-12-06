package uml.plantuml

/**
 * Conversión PlantUML → Mermaid (P10).
 *
 * Es best-effort y cubre lo que usan los documentos de la organización:
 * clases, secuencia, estados y diagramas de componentes. Lo que no se
 * reconoce se conserva como texto Mermaid cuando la sintaxis coincide; lo
 * demás se descarta (no rompe el archivo). El resultado se valida con el
 * parser de Mermaid al abrirlo en la pantalla.
 */
fun convertirPlantUml(texto: String): Result<String> {
    if (!texto.contains("@startuml", ignoreCase = true)) {
        return Result.failure(IllegalArgumentException("El archivo no tiene un bloque @startuml…@enduml."))
    }
    val cuerpo = texto.lines()
        .dropWhile { !it.trim().equals("@startuml", true) && !it.trim().startsWith("@startuml") }
        .drop(1)
        .takeWhile { !it.trim().equals("@enduml", true) }
    val lineas = cuerpo.map { it.trim() }.filter { it.isNotEmpty() }

    val tipo = when {
        lineas.any { Regex("""^(participant|actor)\b""", RegexOption.IGNORE_CASE).containsMatchIn(it) } &&
            lineas.any { Regex("""->""").containsMatchIn(it) && it.contains(':') } -> Tipo.SECUENCIA
        lineas.any { it.startsWith("state ") || it.startsWith("[*]") } -> Tipo.ESTADOS
        lineas.any {
            Regex("""^(class|interface|abstract\s+class|enum|entity)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(it)
        } -> Tipo.CLASES
        lineas.any {
            Regex("""^(component|node|package|rectangle|database|usecase|cloud|folder)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(it)
        } -> Tipo.FLUJO
        else -> return Result.failure(
            IllegalArgumentException(
                "No reconocí el tipo de diagrama PlantUML. " +
                    "Soporto clases, secuencia, estados y componentes.",
            ),
        )
    }

    val salida = when (tipo) {
        Tipo.CLASES -> clases(lineas)
        Tipo.SECUENCIA -> secuencia(lineas)
        Tipo.ESTADOS -> estados(lineas)
        Tipo.FLUJO -> flujo(lineas)
    }
    val mermaid = salida.joinToString("\n")
    return if (mermaid.isBlank()) {
        Result.failure(IllegalArgumentException("El diagrama PlantUML quedó vacío al convertirlo."))
    } else {
        Result.success(mermaid)
    }
}

private enum class Tipo { CLASES, SECUENCIA, ESTADOS, FLUJO }

private fun ignorable(t: String): Boolean =
    t.startsWith("@startuml", true) || t.equals("@enduml", true) ||
        t.startsWith("skinparam", true) || t.startsWith("hide ", true) ||
        t.startsWith("title ", true) || t.startsWith("caption ", true) ||
        t.startsWith("header ", true) || t.startsWith("footer ", true) ||
        t.startsWith("left to right direction", true) ||
        t.startsWith("top to bottom direction", true) ||
        t.startsWith("!theme", true) || t.startsWith("!define", true) ||
        t.startsWith("!include", true) || t.startsWith("'", true) ||
        t.startsWith("/'", true) || t.startsWith("legend", true) ||
        t.startsWith("scale ", true) || t.startsWith("set ", true)

private fun clases(lineas: List<String>): List<String> {
    val out = mutableListOf("classDiagram", "    direction TB")
    var dentro = false
    for (t in lineas) {
        when {
            ignorable(t) -> Unit
            t == "}" -> {
                out += "    }"
                dentro = false
            }
            Regex("""^(abstract\s+class|interface|enum|entity|class)\s+[\w.]+""", RegexOption.IGNORE_CASE)
                .containsMatchIn(t) -> {
                val estereotipo = when {
                    t.startsWith("interface", true) -> "interface"
                    t.startsWith("enum", true) -> "enumeration"
                    t.startsWith("abstract", true) -> "abstract"
                    t.startsWith("entity", true) -> "entity"
                    else -> null
                }
                val nombre = Regex("""^(?:abstract\s+class|interface|enum|entity|class)\s+([\w.]+)""", RegexOption.IGNORE_CASE)
                    .find(t)?.groupValues?.get(1).orEmpty()
                if (nombre.isNotBlank()) {
                    if (estereotipo != null) out += "    <<$estereotipo>> $nombre"
                    out += "    class $nombre"
                }
                dentro = t.trimEnd().endsWith("{")
                if (dentro) out += "    class $nombre {"
            }
            dentro -> {
                if (t == "--" || t == ".." || t == "__") Unit
                else if (t.startsWith("{field}") || t.startsWith("{method}")) Unit
                else out += "        ${t.removePrefix("{static} ").removePrefix("{abstract} ")}"
            }
            else -> out += "    ${relacionClase(t)}"
        }
    }
    return out
}

/** Relaciones PlantUML: casi todas ya son válidas en Mermaid. */
private fun relacionClase(t: String): String {
    var s = t
    s = s.replace(Regex("""^(\S+)\s*<\|\.\.\s*(\S+)"""), "$1 <|.. $2")
    s = Regex("""^(\S+)\s*([<|*o.\-=>]+)\s*(\S+)\s*:\s*(.*)$""").find(s)?.let { m ->
        "${m.groupValues[1]} ${m.groupValues[2]} ${m.groupValues[3]} : ${m.groupValues[4]}"
    } ?: s
    return s
}

private fun secuencia(lineas: List<String>): List<String> {
    val out = mutableListOf("sequenceDiagram")
    for (t in lineas) {
        when {
            ignorable(t) -> Unit
            t.startsWith("autonumber", true) || t.startsWith("box ", true) -> Unit
            t.equals("end box", true) -> Unit
            Regex("""^(participant|actor)\b""", RegexOption.IGNORE_CASE).containsMatchIn(t) ->
                out += "    $t"
            t.startsWith("note", true) -> out += "    ${t.replace(", ", ",")}"
            t.startsWith("group ", true) -> out += "    opt ${t.removePrefix("group").trim()}"
            Regex("""^(alt|else|opt|loop|par|critical|break|end)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(t) -> out += "    $t"
            t.contains(':') && t.contains("->") -> out += "    " + mensaje(t)
            else -> Unit
        }
    }
    return out
}

private fun mensaje(t: String): String {
    val m = Regex("""^(\S+)\s*([-<>\w\\]+?)\s*(\S+)\s*:\s*(.*)$""").find(t) ?: return t
    val de = m.groupValues[1]
    val flecha = m.groupValues[2]
    val a = m.groupValues[3]
    val texto = m.groupValues[4]
    val punteada = flecha.startsWith("--") || flecha.contains("<--")
    val respuesta = flecha.contains("-->") || flecha.contains("<--")
    return if (punteada || respuesta) "$de-->>$a: $texto" else "$de->>$a: $texto"
}

private fun estados(lineas: List<String>): List<String> {
    val out = mutableListOf("stateDiagram-v2")
    for (t in lineas) {
        when {
            ignorable(t) -> Unit
            t.startsWith("state ", true) || t.startsWith("[*]") ||
                Regex("""^[\w.]+\s*-->\s*[\w.\[\]*]+""").containsMatchIn(t) ||
                t == "}" -> out += "    $t"
            t.startsWith("note", true) -> Unit
            else -> Unit
        }
    }
    return out
}

private fun flujo(lineas: List<String>): List<String> {
    val out = mutableListOf("flowchart TD")
    for (t in lineas) {
        when {
            ignorable(t) -> Unit
            Regex(
                """^(component|node|package|rectangle|database|usecase|cloud|folder)\s+(.+)$""",
                RegexOption.IGNORE_CASE,
            ).containsMatchIn(t) -> {
                val m = Regex(
                    """^(component|node|package|rectangle|database|usecase|cloud|folder)\s+("([^"]+)"\s+as\s+(\w+)|(\w+))""",
                    RegexOption.IGNORE_CASE,
                ).find(t)
                if (m != null) {
                    val etiqueta = m.groupValues[3].ifBlank { m.groupValues[5] }
                    val id = m.groupValues[4].ifBlank { m.groupValues[5] }
                    out += "    $id[$etiqueta]"
                }
            }
            t == "}" || t.endsWith("{") -> Unit
            t.contains("->") || t.contains("--") -> out += "    " + arista(t)
            else -> Unit
        }
    }
    return out
}

private fun arista(t: String): String {
    val m = Regex("""^(\S+)\s*([-.]+>|--+|\.\.+)\s*(\S+)\s*:\s*(.*)$""").find(t) ?: return t
    val de = m.groupValues[1]
    val flecha = m.groupValues[2]
    val a = m.groupValues[3]
    val etiqueta = m.groupValues[4].trim()
    val flechador = when {
        flecha.startsWith("..") -> "-.->"
        flecha.startsWith("--") -> "-->"
        else -> "-->"
    }
    return if (etiqueta.isEmpty()) "$de $flechador $a" else "$de $flechador|$etiqueta| $a"
}
