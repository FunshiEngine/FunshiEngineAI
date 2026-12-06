package voice.tts

/**
 * Prepara una respuesta del chat (Markdown) para leerla en voz alta.
 *
 * - Los bloques de código no se leen: se reemplazan por un aviso corto.
 * - Del código en línea, los enlaces y los énfasis queda sólo el texto.
 * - Las URL sueltas, las citas `[1]`, los emojis y los adornos se omiten.
 * - [frases] corta el resultado en frases para sintetizar una mientras suena
 *   la anterior (la primera suena antes y la lectura no se traba).
 */
object TextoParaVoz {

    private val CODIGO = Regex("```[\\s\\S]*?(```|$)")
    private val CODIGO_LINEA = Regex("`([^`\\n]*)`")
    private val IMAGEN = Regex("!\\[([^\\]]*)]\\([^)]*\\)")
    private val ENLACE = Regex("\\[([^\\]]+)]\\([^)]*\\)")
    private val URL = Regex("https?://\\S+")
    private val CITA = Regex("\\[\\d+(\\s*,\\s*\\d+)*]")
    private val TITULO = Regex("(?m)^\\s{0,3}#{1,6}\\s*")
    private val VINETA = Regex("(?m)^\\s*([-*+]|\\d+[.)])\\s+")
    private val CITA_BLOQUE = Regex("(?m)^\\s*>\\s?")
    private val SEPARADOR_TABLA = Regex("(?m)^\\s*\\|?\\s*:?-{2,}.*$")
    private val ENFASIS = Regex("(\\*\\*|__|\\*|_|~~)(?=\\S)(.+?)(?<=\\S)\\1")
    private val EMOJI = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{FE0F}\\x{200D}]")
    private val ESPACIOS = Regex("[ \\t]+")

    /** Aviso que reemplaza a un bloque de código, por idioma. */
    private fun avisoCodigo(idioma: String) = when (idioma.take(2)) {
        "en" -> "(code block omitted)"
        "pt" -> "(bloco de código omitido)"
        "de" -> "(Codeblock ausgelassen)"
        else -> "(bloque de código omitido)"
    }

    fun limpiar(markdown: String, idioma: String = "es"): String {
        var t = CODIGO.replace(markdown) { "\n${avisoCodigo(idioma)}.\n" }
        t = IMAGEN.replace(t) { it.groupValues[1] }
        t = ENLACE.replace(t) { it.groupValues[1] }
        t = URL.replace(t, "")
        t = CODIGO_LINEA.replace(t) { it.groupValues[1] }
        t = CITA.replace(t, "")
        t = SEPARADOR_TABLA.replace(t, "")
        t = TITULO.replace(t, "")
        t = VINETA.replace(t, "")
        t = CITA_BLOQUE.replace(t, "")
        repeat(2) { t = ENFASIS.replace(t) { it.groupValues[2] } }
        t = t.replace('|', ',')
        t = EMOJI.replace(t, "")
        // Los guiones y signos sueltos al inicio confunden al motor (y al parser de argumentos).
        return t.lines()
            .map { ESPACIOS.replace(it, " ").trim().trimStart('-', ',', '*', '#', '>', ' ').trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    /**
     * Corta en frases de hasta [max] caracteres: por signos de fin de frase y
     * por línea; una frase muy larga se corta en comas o espacios. Las muy
     * cortas se juntan con la siguiente (cada llamada al motor tiene un costo fijo).
     */
    fun frases(texto: String, max: Int = 240, min: Int = 40): List<String> {
        val crudas = mutableListOf<String>()
        for (linea in texto.lines()) {
            val l = linea.trim()
            if (l.isEmpty()) continue
            var inicio = 0
            for (i in l.indices) {
                val c = l[i]
                val fin = (c == '.' || c == '!' || c == '?' || c == '…' || c == ':' || c == ';') &&
                    (i + 1 == l.length || l[i + 1] == ' ')
                if (fin) {
                    crudas += l.substring(inicio, i + 1).trim()
                    inicio = i + 1
                }
            }
            if (inicio < l.length) crudas += l.substring(inicio).trim()
        }
        val partidas = crudas.filter { it.isNotBlank() }.flatMap { partir(it, max) }
        val out = mutableListOf<String>()
        for (f in partidas) {
            val ultimo = out.lastOrNull()
            if (ultimo != null && ultimo.length < min && ultimo.length + f.length + 1 <= max) out[out.size - 1] = "$ultimo $f"
            else out += f
        }
        return out
    }

    private fun partir(f: String, max: Int): List<String> {
        if (f.length <= max) return listOf(f)
        val out = mutableListOf<String>()
        var resto = f
        while (resto.length > max) {
            val corte = resto.lastIndexOf(", ", max).takeIf { it > max / 3 }?.plus(1)
                ?: resto.lastIndexOf(' ', max).takeIf { it > max / 3 }
                ?: max
            out += resto.substring(0, corte).trim()
            resto = resto.substring(corte).trim()
        }
        if (resto.isNotEmpty()) out += resto
        return out
    }
}
