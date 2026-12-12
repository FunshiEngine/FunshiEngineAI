package rag.perf

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import rag.retrieval.Bm25Index
import rag.retrieval.Bm25IndexLineal
import rag.retrieval.Chunk
import rag.retrieval.Chunker
import rag.retrieval.Doc
import kotlin.random.Random

/**
 * Mediciones de tiempo del RAG. No corren con `test` ni en la CI: los tiempos
 * dependen de la máquina. Se corren a mano con `./gradlew perfTest` y cada
 * prueba imprime cuánto tardó, para comparar antes y después de un cambio.
 */
@Tag("perf")
class RendimientoRagTest {

    private val voc = ("mover sprite posicion fijarPosicion script scripting plantilla ejemplo sonido audio camara luz " +
        "colision bala instanciar prefab escena nodo render textura shader vulkan menu interfaz hud vida tecla " +
        "salto fisica rigidbody exportar importar proyecto carpeta archivo json config motor").split(" ")

    private fun texto(r: Random, palabras: Int) = (0 until palabras).joinToString(" ") { voc[r.nextInt(voc.size)] }

    private fun chunks(n: Int): List<Chunk> {
        val r = Random(1)
        return (0 until n).map { i -> Chunk("src", "docs/d${i / 10}.md", "h$i", texto(r, r.nextInt(40, 160))) }
    }

    private inline fun <T> medir(nombre: String, repeticiones: Int = 1, block: () -> T): T {
        block() // calentamiento del JIT
        val inicio = System.nanoTime()
        var r: T? = null
        repeat(repeticiones) { r = block() }
        val ms = (System.nanoTime() - inicio) / 1_000_000.0 / repeticiones
        println("[perf] %-45s %10.2f ms".format(nombre, ms))
        @Suppress("UNCHECKED_CAST")
        return r as T
    }

    @Test
    fun `indice BM25 con 20000 fragmentos`() {
        val fragmentos = chunks(20_000)
        val indice = medir("BM25: construir con 20000 fragmentos", 3) { Bm25Index(fragmentos) }
        val r = Random(2)
        val consultas = (0 until 200).map { texto(r, r.nextInt(1, 5)) }
        medir("BM25: 200 búsquedas (k=8)", 3) { consultas.forEach { indice.search(it, 8) } }
        // El recorrido lineal anterior, como referencia para comparar.
        val lineal = Bm25IndexLineal(fragmentos)
        medir("BM25 lineal (antes): 200 búsquedas (k=8)", 3) { consultas.forEach { lineal.search(it, 8) } }
        assertTrue(indice.search("mover sprite", 8).isNotEmpty())
    }

    @Test
    fun `trocear 2000 documentos markdown`() {
        val r = Random(3)
        val docs = (0 until 2_000).map { i ->
            val cuerpo = (0 until 12).joinToString("\n\n") { s ->
                "## Sección $s\n\n${texto(r, 120)}\n\n```cpp\nint x = $s;\n```"
            }
            Doc("src", "docs/d$i.md", "# Documento $i\n\n$cuerpo")
        }
        val trozos = medir("Chunker: 2000 documentos", 3) { docs.flatMap { Chunker.split(it, 1200, 150) } }
        assertTrue(trozos.isNotEmpty())
    }
}
