package rag.retrieval

import kotlin.math.ln
import rag.idioma.Idioma

/**
 * Índice BM25 en memoria, multilingüe. Sin dependencias ni embeddings.
 *
 * - Tokeniza cualquier alfabeto: latino y cirílico por palabras (con una raíz
 *   simple: prefijo de 6 letras, así "script/scripts/scripting" o
 *   "exporto/exportar" coinciden), japonés/chino/coreano por bigramas.
 * - "C++" y "C#" se indexan como `cpp` y `csharp` (si no, la "c" se perdía).
 * - La ruta de títulos del fragmento pesa más que el texto.
 * - Traducciones: de cada documento se usa **una sola** versión, la del idioma
 *   pedido si existe; si no, el original en español; si no, la que haya. Así
 *   el contexto no mezcla el mismo texto en varios idiomas.
 */
class Bm25Index(private val chunks: List<Chunk>) {
    private val k1 = 1.5
    private val b = 0.75

    /**
     * Índice invertido: para cada término, los fragmentos que lo contienen (en orden)
     * y cuántas veces. Buscar sólo toca esos fragmentos, en vez de recorrer todos por
     * cada término de la consulta.
     */
    private class Postings {
        var ids = IntArray(4)
        var tfs = IntArray(4)
        var size = 0

        fun add(id: Int, tf: Int) {
            if (size == ids.size) {
                ids = ids.copyOf(size * 2)
                tfs = tfs.copyOf(size * 2)
            }
            ids[size] = id
            tfs[size] = tf
            size++
        }

        /** Frecuencia del término en el fragmento [id], o 0. */
        fun tf(id: Int): Int {
            val pos = java.util.Arrays.binarySearch(ids, 0, size, id)
            return if (pos >= 0) tfs[pos] else 0
        }
    }

    private val lens = IntArray(chunks.size)
    private val postings: Map<String, Postings> = HashMap<String, Postings>().also { m ->
        chunks.forEachIndexed { i, c ->
            val titulos = tokenize("${c.seccion} ${c.base.substringAfterLast('/')}")
            val tf = (titulos + titulos + tokenize(c.text)).groupingBy { it }.eachCount()
            lens[i] = tf.values.sum()
            for ((term, f) in tf) m.getOrPut(term) { Postings() }.add(i, f)
        }
    }
    private val conCodigo = BooleanArray(chunks.size) { "```" in chunks[it].text }
    private val avgLen = if (lens.isEmpty()) 1.0 else lens.average().coerceAtLeast(1.0)

    /** Idiomas disponibles de cada documento (fuente + ruta sin sufijo). */
    private val variantes: Map<String, Set<String>> =
        chunks.groupBy({ clave(it) }, { it.idioma }).mapValues { it.value.toSet() }

    val size get() = chunks.size

    fun idiomas(): Set<String> = chunks.mapTo(sortedSetOf()) { it.idioma }

    fun search(query: String, k: Int, idioma: String? = null): List<Pair<Chunk, Double>> =
        search(listOf(query to 1.0), k, idioma)

    /**
     * Busca con varias consultas ponderadas (la pregunta pesa 1; la anterior
     * del usuario, menos: da contexto a un "y en C++?" sin taparlo).
     */
    fun search(consultas: List<Pair<String, Double>>, k: Int, idioma: String? = null): List<Pair<Chunk, Double>> {
        if (chunks.isEmpty()) return emptyList()
        val n = chunks.size.toDouble()
        val scores = DoubleArray(chunks.size)
        val pesos = HashMap<String, Double>()
        // ¿Pide un ejemplo o una plantilla? Entonces el fragmento con el código vale más
        // que uno que sólo lo describe (p. ej. un resumen de "cómo son los scripts").
        val pideCodigo = consultas.firstOrNull()?.first?.let { CREAR.containsMatchIn(it) } == true
        for ((q, w) in consultas) {
            if (q.isBlank()) continue
            val toks = tokenize(q).distinct()
            for (t in toks) pesos.merge(t, w) { a, c -> maxOf(a, c) }
            // "en cpp" suele querer decir C++ (no los archivos .cpp).
            if ("cpp" in toks) pesos.merge(CPLUSPLUS, w) { a, c -> maxOf(a, c) }
            // "¿cómo hago/creo…?": la plantilla o el ejemplo de la doc es la mejor respuesta.
            if (CREAR.containsMatchIn(q)) for (t in tokenize(EXPANSION_CREAR)) pesos.merge(t, w * 0.7) { a, c -> maxOf(a, c) }
            // Sinónimos de dominio: la pregunta habla como el usuario ("muevo"), la doc como la API ("fijarPosicion").
            for ((re, extra) in SINONIMOS) if (re.containsMatchIn(q)) {
                for (t in tokenize(extra)) pesos.merge(t, w * 0.6) { a, c -> maxOf(a, c) }
            }
        }
        val tocados = java.util.BitSet(chunks.size)
        for ((term, w) in pesos) {
            val p = postings[term] ?: continue
            val d = p.size
            val idf = ln(1 + (n - d + 0.5) / (d + 0.5))
            for (j in 0 until p.size) {
                val i = p.ids[j]
                val f = p.tfs[j]
                scores[i] += w * idf * f * (k1 + 1) / (f + k1 * (1 - b + b * lens[i] / avgLen))
                tocados.set(i)
            }
        }
        val vistos = HashSet<String>()
        // Sólo los fragmentos con algún término, en el orden del índice: el orden de
        // los empates queda igual que cuando se recorrían todos.
        return tocados.stream().mapToObj { IndexedValue(it, scores[it]) }.toList()
            .filter { it.value > 0 && usar(chunks[it.index], idioma) }
            // Al pedir un ejemplo/plantilla, el fragmento que trae el código
            // va antes que el que sólo lo describe (aunque éste repita más
            // palabras de la pregunta).
            .sortedWith(compareByDescending<IndexedValue<Double>> { pideCodigo && conCodigo[it.index] }.thenByDescending { it.value })
            // El mismo texto en dos fuentes (una copia de la doc en otro repo) va una sola vez.
            .filter { vistos.add(chunks[it.index].text) }
            .take(k)
            .map { chunks[it.index] to it.value }
    }

    /** Depuración: aporte de cada término al puntaje de [c]. */
    internal fun explicar(query: String, c: Chunk): Map<String, Double> {
        val i = chunks.indexOf(c); if (i < 0) return emptyMap()
        val n = chunks.size.toDouble()
        return tokenize(query).distinct().associateWith { term ->
            val p = postings[term] ?: return@associateWith 0.0
            val d = p.size
            val f = p.tf(i).takeIf { it > 0 } ?: return@associateWith 0.0
            ln(1 + (n - d + 0.5) / (d + 0.5)) * f * (k1 + 1) / (f + k1 * (1 - b + b * lens[i] / avgLen))
        }
    }

    /** ¿Es este fragmento la versión del documento que corresponde al idioma pedido? */
    private fun usar(c: Chunk, idioma: String?): Boolean {
        val v = variantes[clave(c)] ?: return true
        if (v.size <= 1) return true
        val elegido = when {
            idioma != null && idioma in v -> idioma
            Idioma.ORIGINAL in v -> Idioma.ORIGINAL
            "en" in v -> "en"
            else -> v.min()
        }
        return c.idioma == elegido
    }

    private fun clave(c: Chunk) = "${c.source}\u0000${c.base}"

    companion object {
        private const val CPLUSPLUS = "cplusplus"
        private val ESPECIALES = setOf(CPLUSPLUS, "csharp")
        private val CAMEL = Regex("([\\p{Ll}0-9])(\\p{Lu})")
        /** "FunshiEngineGL", "FunshiEngineCLI"… → "GL", "CLI": el prefijo está en todos lados. */
        private val PRODUCTO = Regex("(?i)funshi\\s*engine")
        private val CREAR = Regex(
            "(?iU)\\b(crear|creo|crea|cree|hago|hacer|hace|escribir|escribo|armar|armo|nuevo|nueva|create|write|make|" +
                "ejemplo|example|beispiel|exemplo|пример|" +
                "criar|crio|fazer|escrever|erstellen|erstelle|schreiben|schreibe|создать|создаю|написать|сделать)\\b|作成|作る|書く|作り",
        )
        private const val EXPANSION_CREAR = "plantilla template modelo Vorlage шаблон テンプレート ejemplo example Beispiel пример"
        private fun re(s: String) = Regex("(?iU)\\b($s)")
        private val SINONIMOS: List<Pair<Regex, String>> = listOf(
            re("muev|mover|mueve|movimiento|desplaz|move|moving|beweg|двига|перемещ") to "posicion position fijarPosicion trasladar transform",
            re("rot|gir|turn|dreh|поворот|вращ") to "rotacion rotation fijarRotacion",
            re("escal|tamañ|size|scale|größe|масштаб") to "escala scale fijarEscala",
            re("sonid|audio|sound|ruido|efecto de sonido|klang|звук") to "sonido audio reproducirSonido sound",
            re("music|canci|song|музык") to "musica reproducirMusica pista",
            re("salt|jump|spring|прыж") to "salto impulso fuerza velocidad",
            re("tecla|teclad|key|input|entrada|taste|клавиш") to "tecla teclado teclaPresionada input",
            re("choca|choque|colisi|collid|collision|kollision|столкн") to "colision collider colisionInicio contacto",
            re("dispar|bala|proyectil|shoot|bullet|spawn|instanci|выстр") to "instanciar prefab instanciarPrefab",
            re("vida|salud|health|hud|marcador|puntaje|score|leben|здоров") to "interfaz hud InterfaceComponent UIComponent",
            re("camara|cámara|camera|kamera|камер") to "camara camera",
            re("luz|luces|light|licht|свет") to "luz light iluminacion",
        )

        private val DERIVACIONES = listOf(
            "aciones" to "cion", "iciones" to "cion", "ciones" to "cion", "acion" to "cion", "icion" to "cion",
            "cion" to "cion", "ables" to "able", "ibles" to "able", "able" to "able", "ible" to "able",
            "mente" to "mente", "mientos" to "miento", "miento" to "miento",
        )

        /** Terminaciones de plural y verbales (es/pt/en/de) que se recortan antes del prefijo. */
        private val TERMINACIONES = listOf("ing", "es", "os", "as", "ar", "er", "ir", "en", "ed", "s", "o", "a", "e")
        private val CPP = Regex("(?i)(?<![\\p{L}0-9])c\\+\\+")
        private val CSHARP = Regex("(?i)(?<![\\p{L}0-9])c#")
        private val SEPARADOR = Regex("[^\\p{L}\\p{N}]+")

        /** Palabras vacías (artículos, preposiciones, muletillas de pedido) de los idiomas de la doc. */
        private val STOP = setOf(
            // español
            "el", "la", "los", "las", "de", "del", "un", "una", "unos", "unas", "en", "que", "por", "para", "con",
            "es", "se", "como", "cual", "al", "lo", "le", "les", "su", "sus", "mi", "mis", "me", "te", "tu", "tus",
            "si", "no", "ya", "pero", "mas", "muy", "este", "esta", "esto", "ese", "esa", "eso", "hay", "ser",
            "hago", "hacer", "quiero", "puedo", "podria", "gustaria", "poder", "bueno", "ahora", "favor", "necesito",
            "quisiera", "tengo", "algo", "sobre", "cuando", "donde", "porque", "tambien", "sos", "vos", "dime",
            // English
            "the", "an", "and", "or", "of", "to", "in", "is", "it", "for", "on", "with", "how", "what", "do", "does",
            "can", "my", "you", "your", "this", "that", "be", "are", "from", "by", "at", "as", "want", "would",
            "like", "please", "need", "should", "could", "write", "make",
            // português
            "os", "as", "do", "da", "dos", "das", "em", "um", "uma", "com", "nao", "voce", "eu", "meu", "isso", "ao",
            "pelo", "pela", "mas", "quero", "posso", "fazer",
            // Deutsch
            "der", "die", "das", "und", "ist", "nicht", "ein", "eine", "einen", "ich", "zu", "mit", "auf", "fur",
            "wie", "den", "dem", "im", "von", "auch", "kann", "mochte", "bitte", "wird", "sind",
            // русский (sin diacríticos: й → и)
            "как", "на", "не", "что", "это", "для", "по", "из", "от", "мне", "ли", "бы", "или", "так", "его", "но",
            "мои", "мои", "мне", "можно", "хочу",
            // el nombre del motor está en toda la documentación: no distingue nada
            "funshi", "funshiengine", "motor", "engine", "gl",
        )

        fun tokenize(text: String): List<String> {
            val pre = CSHARP.replace(CPP.replace(text, " $CPLUSPLUS "), " csharp ")
                .replace(PRODUCTO, " ")
                .replace(CAMEL, "$1 $2")
            val norm = Idioma.sinAcentos(pre.lowercase())
            val out = ArrayList<String>()
            for (pieza in norm.split(SEPARADOR)) {
                if (pieza.isEmpty()) continue
                if (pieza.any { esCjk(it) }) cjk(pieza, out) else palabra(pieza, out)
            }
            return out
        }

        private fun palabra(p: String, out: MutableList<String>) {
            if (p.length <= 1 || p in STOP) return
            out += if (p in ESPECIALES) p else raiz(p)
        }

        /**
         * Raíz simple: sin la terminación (plural, verbo) y como mucho 6 letras.
         * "aplico/aplicar/aplica" → "aplic"; "scripts/scripting" → "script".
         */
        private fun raiz(p: String): String {
            if (p.all { it.isDigit() }) return p
            // Derivaciones (-able, -ción, -mente…) quedan aparte del verbo:
            // "ejecutable" no es "ejecutar", "exportación" no es "exporto".
            if (p.all { it in 'a'..'z' }) for ((suf, marca) in DERIVACIONES) {
                if (p.endsWith(suf) && p.length - suf.length >= 4) return p.dropLast(suf.length).take(6) + "_" + marca
            }
            var r = p
            if (r.length >= 5 && r.all { it in 'a'..'z' }) {
                TERMINACIONES.firstOrNull { r.endsWith(it) && r.length - it.length >= 4 }?.let { r = r.dropLast(it.length) }
            } else if (r.length == 4 && r.endsWith('s')) {
                r = r.dropLast(1)
            }
            return r.take(6)
        }

        /** Texto CJK: bigramas de caracteres; el resto de la pieza, como palabras. */
        private fun cjk(p: String, out: MutableList<String>) {
            val run = StringBuilder()
            val otro = StringBuilder()
            fun cerrarRun() {
                if (run.length == 1) out += run.toString()
                for (i in 0 until run.length - 1) out += run.substring(i, i + 2)
                run.clear()
            }
            for (ch in p) {
                if (esCjk(ch)) {
                    if (otro.isNotEmpty()) { palabra(otro.toString(), out); otro.clear() }
                    run.append(ch)
                } else {
                    cerrarRun(); otro.append(ch)
                }
            }
            cerrarRun()
            if (otro.isNotEmpty()) palabra(otro.toString(), out)
        }

        private fun esCjk(ch: Char): Boolean = when (Character.UnicodeScript.of(ch.code)) {
            Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA,
            Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL -> true
            else -> false
        }
    }
}
