package app.chat

/**
 * Saneamiento de respuestas interrumpidas a mitad de generación.
 *
 * Cuando el usuario detiene al modelo mientras escribe, conserva lo útil
 * generado hasta ese instante pero amputa cualquier bloque o sintaxis que haya
 * quedado abierta o truncada al final (bloques de código, bloques de
 * razonamiento, fórmulas, etiquetas, enlaces o palabras partidas).
 */
internal fun recortarTextoInterrumpido(bruto: String): String {
    if (bruto.isBlank()) return ""
    val original = bruto.replace("\r\n", "\n")
    val terminabaEnEspacio = original.last().isWhitespace()
    var texto = original

    // 1. Amputar bloques internos abiertos sin cerrar (<think>, <tool_call>, <tool_code>).
    for (tag in listOf("think", "tool_call", "tool_code")) {
        val inicio = Regex("<$tag\\b[^>]*>", RegexOption.IGNORE_CASE)
        val fin = Regex("</$tag\\s*>", RegexOption.IGNORE_CASE)
        val ultimoInicio = inicio.findAll(texto).lastOrNull()
        if (ultimoInicio != null) {
            val cierreDespues = fin.find(texto, ultimoInicio.range.last + 1)
            if (cierreDespues == null) {
                texto = texto.substring(0, ultimoInicio.range.first)
            }
        }
    }

    // 2. Amputar bloque de código cercado (``` o ~~~) si quedó abierto.
    texto = amputarBloqueCodigoAbierto(texto)

    // 3. Amputar bloque matemático $$ si quedó abierto.
    val marcasBloqueMath = Regex("\\$\\$").findAll(texto).toList()
    if (marcasBloqueMath.size % 2 == 1) {
        texto = texto.substring(0, marcasBloqueMath.last().range.first)
    }

    // 4. Quitar líneas finales que quedaron en estructura markdown incompleta
    //    (encabezado vacío, viñeta vacía, fila de tabla o cita incompleta).
    val antesLimpiezaLinea = texto.trimEnd()
    val amputoBloque = antesLimpiezaLinea.length < original.trimEnd().length
    texto = limpiarLineaFinalIncompleta(antesLimpiezaLinea)
    val amputoSintaxis = amputoBloque || texto.length < antesLimpiezaLinea.length

    // 5. Sólo si no se amputó sintaxis previa y el stream cortó sin espacio final
    //    (posible palabra partida a la mitad), recortar el último fragmento.
    if (!amputoSintaxis && !terminabaEnEspacio) {
        texto = recortarPalabraPartidaAlFinal(texto)
    }

    return texto.trimEnd()
}

private fun amputarBloqueCodigoAbierto(texto: String): String {
    val lineas = texto.split('\n')
    var enBloque = false
    var delimitador = ""
    var inicioBloqueLinea = -1
    for (i in lineas.indices) {
        val trimmed = lineas[i].trimStart()
        if (!enBloque) {
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                enBloque = true
                delimitador = trimmed.take(3)
                inicioBloqueLinea = i
            }
        } else if (trimmed.startsWith(delimitador)) {
            enBloque = false
            delimitador = ""
            inicioBloqueLinea = -1
        }
    }
    if (!enBloque || inicioBloqueLinea < 0) return texto
    return lineas.subList(0, inicioBloqueLinea).joinToString("\n")
}

private fun limpiarLineaFinalIncompleta(entrada: String): String {
    var texto = entrada
    while (texto.isNotEmpty()) {
        val salto = texto.lastIndexOf('\n')
        val prefijo = if (salto >= 0) texto.substring(0, salto) else ""
        var ultima = if (salto >= 0) texto.substring(salto + 1) else texto

        // Tabla markdown cortada en la última fila.
        val t = ultima.trim()
        if (t.startsWith("|") && (!t.endsWith("|") || t.count { it == '|' } < 2)) {
            texto = prefijo.trimEnd()
            continue
        }
        // Encabezado, viñeta, numeración o cita vacía al final.
        if (Regex("^(#{1,6}|[-*+]|\\d+[.)]|>)\\s*$").matches(t)) {
            texto = prefijo.trimEnd()
            continue
        }

        // Sintaxis inline sin cerrar en la última línea: priorizamos el índice
        // de apertura más temprano que haya quedado sin par.
        val corteInline = indiceSintaxisInlineAbierta(ultima)
        if (corteInline >= 0) {
            ultima = ultima.substring(0, corteInline).trimEnd()
            texto = if (ultima.isEmpty()) prefijo.trimEnd()
            else if (salto >= 0) "$prefijo\n$ultima" else ultima
            continue
        }
        break
    }
    return texto
}

private fun indiceSintaxisInlineAbierta(linea: String): Int {
    var mejorCorte = -1
    fun considerar(idx: Int) {
        if (idx >= 0 && (mejorCorte < 0 || idx < mejorCorte)) mejorCorte = idx
    }

    // Código inline `... sin cerrar.
    var ticks = 0
    var ultimoTick = -1
    for (i in linea.indices) {
        if (linea[i] == '`') {
            ticks++
            ultimoTick = i
        }
    }
    if (ticks % 2 == 1) considerar(ultimoTick)

    // Enlace o imagen markdown: ![alt](url  o  [texto](url  o  [texto sin cerrar.
    val ultimoAbreCorchete = linea.lastIndexOf('[')
    if (ultimoAbreCorchete >= 0) {
        val inicio = if (ultimoAbreCorchete > 0 && linea[ultimoAbreCorchete - 1] == '!') {
            ultimoAbreCorchete - 1
        } else {
            ultimoAbreCorchete
        }
        val cierraCorchete = linea.indexOf(']', ultimoAbreCorchete + 1)
        if (cierraCorchete < 0) {
            considerar(inicio)
        } else if (cierraCorchete + 1 < linea.length && linea[cierraCorchete + 1] == '(') {
            val cierraParen = linea.indexOf(')', cierraCorchete + 2)
            if (cierraParen < 0) considerar(inicio)
        }
    }

    // Etiqueta HTML/XML abierta sin cerrar al final: <span...
    val ultimoMenor = linea.lastIndexOf('<')
    if (ultimoMenor >= 0 && linea.indexOf('>', ultimoMenor + 1) < 0) {
        val resto = linea.substring(ultimoMenor + 1)
        if (resto.isEmpty() || resto[0].isLetter() || resto[0] == '/') {
            considerar(ultimoMenor)
        }
    }

    // Delimitadores de énfasis dobles: **, __, ~~
    for (delim in listOf("**", "__", "~~")) {
        val pos = mutableListOf<Int>()
        var idx = linea.indexOf(delim)
        while (idx >= 0) {
            pos.add(idx)
            idx = linea.indexOf(delim, idx + delim.length)
        }
        if (pos.size % 2 == 1) considerar(pos.last())
    }

    // Fórmula inline $... sin cerrar (ignorando \$ escapado y montos como $10).
    val dolares = mutableListOf<Int>()
    for (i in linea.indices) {
        if (linea[i] == '$' && (i == 0 || linea[i - 1] != '\\')) {
            val sig = linea.getOrNull(i + 1)
            val esMoneda = sig != null && sig.isDigit() && dolares.size % 2 == 0
            if (!esMoneda) dolares.add(i)
        }
    }
    if (dolares.size % 2 == 1) considerar(dolares.last())

    // Énfasis simple * (después de ignorar ** y viñetas al inicio).
    val sinDobles = linea.replace("**", "  ")
    val asteriscos = mutableListOf<Int>()
    for (i in sinDobles.indices) {
        if (sinDobles[i] == '*') {
            val esVineta = i == 0 && sinDobles.getOrNull(1) == ' '
            if (!esVineta) asteriscos.add(i)
        }
    }
    if (asteriscos.size % 2 == 1) considerar(asteriscos.last())

    return mejorCorte
}

private fun recortarPalabraPartidaAlFinal(texto: String): String {
    if (texto.isEmpty()) return ""
    val ultimo = texto.last()
    // Si termina con signo de cierre o puntuación terminal, se conserva intacto.
    if (ultimo in ".!?…:;)]}\"»'*`_") return texto
    // Si termina en letra/dígito y hay espacio antes, recortar el último token
    // potencialmente partido a la mitad por la interrupción.
    if (ultimo.isLetterOrDigit()) {
        val ultimoEspacio = texto.lastIndexOfAny(charArrayOf(' ', '\t', '\n'))
        if (ultimoEspacio > 0) {
            val recortado = texto.substring(0, ultimoEspacio).trimEnd { c ->
                c.isWhitespace() || c == ',' || c == '(' || c == '[' || c == '/' || c == '-'
            }
            if (recortado.isNotEmpty()) return recortado
        }
    }
    return texto
}
