package rag.idioma

import java.text.Normalizer

/** Resultado de [Idioma.detectar]: código ISO 639-1 y si la evidencia es clara. */
data class Deteccion(val codigo: String, val seguro: Boolean)

/**
 * Idioma de un texto o de un documento, sin dependencias.
 *
 * - Documentos: por el sufijo del archivo (`MANUAL_DE_USO.en.md`, `.eng.md`),
 *   como los traduce la organización; sin sufijo, por el contenido.
 * - Preguntas: por el alfabeto (japonés, ruso, chino, coreano…) o por las
 *   palabras funcionales más comunes de cada idioma latino.
 *
 * Una pregunta corta o ambigua ("ok", un bloque de código) da `seguro = false`:
 * el chat mantiene el idioma que venía usando en vez de saltar de idioma.
 */
object Idioma {

    /** Nombre de cada idioma en su propio idioma (para instruir al modelo). */
    val NOMBRES = mapOf(
        "es" to "español", "en" to "English", "pt" to "português", "de" to "Deutsch",
        "fr" to "français", "it" to "italiano", "ru" to "русский", "ja" to "日本語",
        "zh" to "中文", "ko" to "한국어",
    )

    /** El idioma original de la documentación de FunshiEngine. */
    const val ORIGINAL = "es"

    private val SUFIJO = Regex("""\.(es|en|eng|pt|de|fr|it|ru|ja|zh|ko)(\.[A-Za-z0-9]+)$""", RegexOption.IGNORE_CASE)

    /** Idioma por el sufijo del archivo, o null si no lo tiene. */
    fun deArchivo(path: String): String? =
        SUFIJO.find(path)?.groupValues?.get(1)?.lowercase()?.let { if (it == "eng") "en" else it }

    /** La ruta sin el sufijo de idioma: las traducciones de un documento comparten base. */
    fun sinSufijo(path: String): String = SUFIJO.replace(path) { it.groupValues[2] }

    /** Idioma de un documento: sufijo → contenido → el original. */
    fun deDocumento(path: String, texto: String): String =
        deArchivo(path) ?: detectar(texto.take(8000))?.codigo ?: ORIGINAL

    /** Detecta el idioma del texto; null si no hay nada que decida. */
    fun detectar(texto: String): Deteccion? {
        val limpio = texto.replace(CODIGO, " ").replace(CODIGO_LINEA, " ").replace(URL, " ")
        var kana = 0; var han = 0; var hangul = 0; var cirilico = 0; var latino = 0
        for (ch in limpio) {
            when (Character.UnicodeScript.of(ch.code)) {
                Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> kana++
                Character.UnicodeScript.HAN -> han++
                Character.UnicodeScript.HANGUL -> hangul++
                Character.UnicodeScript.CYRILLIC -> cirilico++
                Character.UnicodeScript.LATIN -> latino++
                else -> {}
            }
        }
        if (kana >= 2) return Deteccion("ja", true)
        if (hangul >= 2) return Deteccion("ko", true)
        if (han >= 2 && han * 2 >= latino) return Deteccion("zh", true)
        if (cirilico >= 3 && cirilico >= latino) return Deteccion("ru", true)

        val bajo = limpio.lowercase()
        val puntos = HashMap<String, Int>()
        fun suma(cod: String, n: Int) { if (n > 0) puntos.merge(cod, n, Int::plus) }
        for (p in PALABRA.findAll(bajo).map { it.value }) {
            for ((cod, set) in MARCAS) if (p in set) suma(cod, 1)
        }
        // Signos propios de cada idioma.
        suma("es", 2 * bajo.count { it == 'ñ' || it == '¿' || it == '¡' })
        suma("pt", 2 * bajo.count { it == 'ã' || it == 'õ' })
        suma("de", 2 * bajo.count { it == 'ß' || it == 'ä' || it == 'ö' })
        val orden = puntos.entries.sortedByDescending { it.value }
        val mejor = orden.firstOrNull() ?: return null
        val segundo = orden.getOrNull(1)?.value ?: 0
        if (mejor.value == segundo) return null
        val seguro = mejor.value >= 3 && mejor.value >= 2 * segundo || mejor.value >= 2 && segundo == 0
        return Deteccion(mejor.key, seguro)
    }

    /**
     * Idioma en el que hay que responder: el de la pregunta si es claro; si no,
     * el de los mensajes anteriores del usuario (no se salta de idioma por un
     * "ok"); si nada decide, el de la pregunta aunque sea dudoso, o español.
     */
    fun deConversacion(pregunta: String, anterioresDelUsuario: List<String>): String {
        val d = detectar(pregunta)
        if (d != null && d.seguro) return d.codigo
        for (m in anterioresDelUsuario.asReversed()) {
            val a = detectar(m) ?: continue
            if (a.seguro) return a.codigo
        }
        return d?.codigo ?: ORIGINAL
    }

    fun nombre(codigo: String): String = NOMBRES[codigo] ?: codigo

    /** Quita acentos y diacríticos (para comparar palabras). */
    fun sinAcentos(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARCAS_DIACRITICAS, "")

    private val MARCAS_DIACRITICAS = Regex("\\p{M}+")
    private val CODIGO = Regex("```[\\s\\S]*?(```|$)")
    private val CODIGO_LINEA = Regex("`[^`\\n]*`")
    private val URL = Regex("https?://\\S+")
    private val PALABRA = Regex("[\\p{L}']+")

    /** Palabras funcionales que distinguen cada idioma (sin las que comparten). */
    private val MARCAS: Map<String, Set<String>> = mapOf(
        "es" to setOf(
            "el", "los", "las", "del", "y", "un", "una", "es", "por", "con", "lo", "pero", "sus", "le", "ya", "este",
            "porque", "esta", "está", "cuando", "muy", "sin", "también", "hay", "donde", "dónde", "quien", "desde",
            "todo", "nos", "les", "ni", "otros", "ese", "eso", "ellos", "esto", "yo", "otro", "otra", "él", "mucho",
            "nada", "ella", "algo", "mi", "mis", "tú", "te", "tu", "hola", "gracias", "cómo", "qué", "cuál", "hago",
            "puedo", "quiero", "necesito", "hacer", "sos", "vos", "tenés", "querés", "podés", "ahora", "bueno",
            "gustaría", "ejemplo", "sobre", "entre", "más", "hasta", "estoy", "tengo", "puede", "son", "fue",
        ),
        "pt" to setOf(
            "os", "do", "da", "dos", "das", "em", "um", "uma", "é", "não", "você", "com", "mas", "ao", "pelo", "pela",
            "isso", "isto", "ele", "ela", "eu", "meu", "minha", "já", "quando", "muito", "sem", "onde", "olá",
            "obrigado", "obrigada", "fazer", "posso", "quero", "preciso", "também", "está", "agora", "exemplo",
            "nao", "voce", "são", "foi", "tenho", "pode",
        ),
        "en" to setOf(
            "the", "and", "of", "to", "is", "it", "you", "that", "was", "for", "on", "are", "with", "they", "be",
            "at", "have", "this", "from", "or", "had", "by", "what", "how", "do", "does", "can", "my", "hello", "hi",
            "thanks", "please", "want", "need", "where", "which", "would", "should", "could", "i", "an", "in", "write",
            "make", "create", "example", "now", "show", "use",
        ),
        "de" to setOf(
            "der", "die", "das", "und", "ist", "nicht", "ein", "eine", "ich", "zu", "mit", "auf", "für", "wie", "den",
            "dem", "im", "von", "auch", "kann", "möchte", "bitte", "hallo", "danke", "wo", "einen", "ich", "sie",
            "wir", "jetzt", "beispiel", "erstellen", "schreiben", "wird", "sind",
        ),
        "fr" to setOf(
            "le", "les", "des", "et", "est", "une", "pas", "je", "vous", "avec", "pour", "dans", "sur", "ce", "qui",
            "bonjour", "merci", "comment", "faire", "nous", "maintenant", "exemple", "créer", "au", "aux", "du",
        ),
        "it" to setOf(
            "il", "gli", "della", "che", "è", "sono", "per", "ciao", "grazie", "perché", "questo", "questa", "fare",
            "voglio", "posso", "anche", "esempio", "creare", "nel", "della", "degli",
        ),
    )
}
