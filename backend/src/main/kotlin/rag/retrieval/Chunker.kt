package rag.retrieval

import rag.idioma.Idioma

/**
 * Parte documentos Markdown en fragmentos para el índice.
 *
 * - Cada encabezado abre una sección; el fragmento recuerda la ruta de títulos
 *   ("14. Scripting C++ › 13.1 Plantilla"), así una subsección se encuentra
 *   también por el tema de su sección padre.
 * - Dentro de una sección se empaquetan **bloques** (párrafos, tablas, bloques
 *   de código) hasta el tamaño pedido: un bloque de código no se corta salvo
 *   que solo ya no entre.
 * - Solapamiento: el fragmento siguiente repite el último bloque del anterior
 *   si es corto (≤ overlap).
 */
object Chunker {
    fun split(doc: Doc, size: Int, overlap: Int): List<Chunk> {
        val out = mutableListOf<Chunk>()
        val idioma = Idioma.deDocumento(doc.path, doc.text)
        val base = Idioma.sinSufijo(doc.path)
        val titulos = arrayOfNulls<String>(7)
        var heading = doc.path.substringAfterLast('/')
        var seccion = heading
        val buf = StringBuilder()

        fun emitir(texto: String) {
            val t = texto.trim()
            if (t.isNotEmpty()) out += Chunk(doc.source, doc.path, heading, t, seccion, idioma, base)
        }

        fun flush() {
            val texto = buf.toString()
            buf.clear()
            if (texto.isBlank()) return
            val actual = StringBuilder()
            var nuevo = false   // ¿hay contenido propio, además del solapamiento?
            var ultimo = ""
            fun cerrar() {
                if (nuevo) emitir(actual.toString())
                actual.clear()
                nuevo = false
                if (overlap > 0 && ultimo.isNotBlank() && ultimo.length <= overlap) actual.append(ultimo).append("\n\n")
            }
            for (bloque in bloques(texto)) {
                if (nuevo && actual.length + bloque.length + 2 > size) cerrar()
                if (actual.length + bloque.length + 2 <= size) {
                    actual.append(bloque).append("\n\n")
                    nuevo = true
                    ultimo = bloque
                    continue
                }
                // Un bloque que solo no entra (tabla o código largo): por líneas, con solapamiento.
                actual.clear()
                val piezas = porLineas(bloque, size, overlap)
                piezas.dropLast(1).forEach { emitir(it) }
                actual.append(piezas.last()).append("\n\n")
                nuevo = true
                ultimo = piezas.last().lines().takeLast(2).joinToString("\n")
            }
            if (nuevo) emitir(actual.toString())
        }

        var inFence = false
        for (line in doc.text.lineSequence()) {
            if (line.trimStart().startsWith("```")) inFence = !inFence
            if (!inFence && line.startsWith("#")) {
                flush()
                val nivel = line.takeWhile { it == '#' }.length.coerceIn(1, 6)
                val titulo = line.trimStart('#').trim()
                if (titulo.isNotEmpty()) {
                    titulos[nivel] = titulo
                    for (i in nivel + 1..6) titulos[i] = null
                    heading = titulo
                    // El título del documento (#) no entra en la ruta de las subsecciones:
                    // repetido en todos los fragmentos sólo mete ruido en la búsqueda.
                    seccion = if (nivel == 1) titulo else (2..nivel).mapNotNull { titulos[it] }.joinToString(" › ")
                }
            }
            buf.appendLine(line)
        }
        flush()
        return out
    }

    /** Párrafos (separados por líneas en blanco) con los bloques de código enteros. */
    private fun bloques(texto: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inFence = false
        fun corte() { if (cur.isNotBlank()) out += cur.toString().trimEnd(); cur.clear() }
        for (line in texto.lines()) {
            val esFence = line.trimStart().startsWith("```")
            if (!inFence && esFence) corte()
            if (!inFence && line.isBlank()) { corte(); continue }
            cur.append(line).append('\n')
            if (esFence) {
                inFence = !inFence
                if (!inFence) corte()
            }
        }
        corte()
        return out
    }

    /** Parte un bloque por líneas en piezas de hasta [max] caracteres, repitiendo hasta [overlap] al empezar cada una. */
    private fun porLineas(bloque: String, max: Int, overlap: Int): List<String> {
        val lim = max.coerceAtLeast(40)
        val lineas = bloque.lines().flatMap { l -> if (l.length <= lim) listOf(l) else l.chunked(lim) }
        val out = mutableListOf<String>()
        var cur = mutableListOf<String>()
        var len = 0
        for (l in lineas) {
            if (len + l.length + 1 > lim && cur.isNotEmpty()) {
                out += cur.joinToString("\n")
                // Solapamiento: las últimas líneas de la pieza anterior que entren en `overlap`.
                val cola = mutableListOf<String>()
                var n = 0
                for (x in cur.asReversed()) {
                    if (n + x.length + 1 > overlap || n + x.length + 1 + l.length + 1 > lim) break
                    cola.add(0, x); n += x.length + 1
                }
                cur = cola; len = n
            }
            cur.add(l); len += l.length + 1
        }
        if (cur.isNotEmpty()) out += cur.joinToString("\n")
        return out
    }
}
