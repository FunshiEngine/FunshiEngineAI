package app.core

/**
 * Búsqueda de chats tokenizada (P9).
 *
 * La consulta se pliega (minúsculas, sin tildes) y se exige que **todos** sus
 * términos aparezcan (AND) en el nombre, en las carpetas ancestras o en los
 * mensajes. Cada término vale como prefijo de palabra mientras se escribe.
 * Los resultados se rankean y llevan un fragmento con la coincidencia para
 * resaltar en la barra lateral.
 */

/** Coincidencia de un chat con la consulta, lista para pintar en la fila. */
data class ChatSearchHit(
    val row: ChatRow,
    val score: Int,
    /** Rangos del nombre (coordenadas del texto original) que coinciden. */
    val nameRanges: List<IntRange> = emptyList(),
    /** Fragmento del mensaje (o "En <carpeta>") con la coincidencia. */
    val snippet: String? = null,
    /** Rangos de [snippet] que hay que resaltar. */
    val snippetRanges: List<IntRange> = emptyList(),
)

/** Texto plegado más el mapa de cada carácter al índice del texto original. */
internal class FoldedText(val text: String, val map: IntArray) {

    /** Índice original del carácter plegado [i] (inicio del carácter fuente). */
    fun original(i: Int): Int = map[i]

    /** Rango en coordenadas del texto original. */
    fun aOriginal(rango: IntRange): IntRange =
        map[rango.first] until (map[rango.last] + 1)

    /**
     * Primer lugar donde [needle] empieza una palabra (o el inicio del texto).
     * Devolver sólo inicios de palabra evita que "a" coincida dentro de "casa".
     */
    fun primerPrefijo(needle: String): IntRange? {
        if (needle.isEmpty()) return null
        var desde = 0
        while (true) {
            val i = text.indexOf(needle, desde)
            if (i < 0) return null
            if (i == 0 || !text[i - 1].isLetterOrDigit()) return i until (i + needle.length)
            desde = i + 1
        }
    }

    /** Todas las apariciones de [needle] al inicio de una palabra. */
    fun prefijos(needle: String): List<IntRange> {
        if (needle.isEmpty()) return emptyList()
        val out = ArrayList<IntRange>()
        var desde = 0
        while (true) {
            val i = text.indexOf(needle, desde)
            if (i < 0) return out
            if (i == 0 || !text[i - 1].isLetterOrDigit()) out += i until (i + needle.length)
            desde = i + 1
        }
    }
}

/**
 * Pliega [texto] a minúsculas sin marcas, conservando un mapa carácter
 * plegado → índice original (NFD cambia largos: "ñ" son dos code points).
 */
internal fun plegarConMapa(texto: String): FoldedText {
    val sb = StringBuilder(texto.length)
    val map = IntArray(texto.length)
    var n = 0
    var i = 0
    while (i < texto.length) {
        val cp = texto.codePointAt(i)
        val chars = Character.charCount(cp)
        val original = i
        val normal = java.text.Normalizer.normalize(
            String(Character.toChars(cp)).lowercase(),
            java.text.Normalizer.Form.NFD,
        )
        var j = 0
        while (j < normal.length) {
            val c = normal[j]
            val tipo = Character.getType(c)
            val marca = tipo == Character.NON_SPACING_MARK.toInt() ||
                tipo == Character.COMBINING_SPACING_MARK.toInt() ||
                tipo == Character.ENCLOSING_MARK.toInt()
            if (!marca) {
                sb.append(c)
                map[n++] = original
            }
            j++
        }
        i += chars
    }
    return FoldedText(sb.toString(), map.copyOf(n))
}

/** Términos de la consulta ya plegados (vacío = sin búsqueda). */
internal fun tokensDeConsulta(q: String): List<String> =
    plegarConMapa(q.trim()).text.split(Regex("\\s+")).filter { it.isNotEmpty() }

/** Rangos de todos los [tokens] dentro de [texto], en coordenadas originales. */
internal fun rangosDeTokens(texto: String, tokens: List<String>): List<IntRange> {
    val f = plegarConMapa(texto)
    return tokens.flatMap { t -> f.prefijos(t).map(f::aOriginal) }.distinct()
}

/**
 * Fragmento de ±[margen] caracteres alrededor de la primera coincidencia de
 * [tokens] en [mensaje], con elipsis sólo si se recortó. Devuelve null si no
 * hay coincidencia.
 */
internal fun snippetDe(
    mensaje: String,
    plegado: FoldedText,
    tokens: List<String>,
    margen: Int = 40,
): Pair<String, List<IntRange>>? {
    val hit = tokens.mapNotNull { plegado.primerPrefijo(it) }.minByOrNull { it.first } ?: return null
    val inicio = plegado.original(hit.first)
    val fin = plegado.original(hit.last) + 1
    val lo = (inicio - margen).coerceAtLeast(0)
    val hi = (fin + margen).coerceAtMost(mensaje.length)
    val prefijo = if (lo > 0) "…" else ""
    val sufijo = if (hi < mensaje.length) "…" else ""
    val snippet = prefijo + mensaje.substring(lo, hi) + sufijo
    return snippet to rangosDeTokens(snippet, tokens)
}
