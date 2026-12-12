package rag.retrieval

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.random.Random

/** El índice invertido da los mismos fragmentos, en el mismo orden y con el mismo puntaje. */
class Bm25EquivalenciaTest {
    @Test
    fun `el indice invertido da lo mismo que el recorrido lineal`() {
        val r = Random(7)
        val voc = "mover sprite posicion fijarPosicion C++ C# script scripting plantilla ejemplo sonido audio camara luz colision colliders bala instanciar prefab escena nodo render textura shader vulkan menú interfaz hud vida tecla teclado salto física rigidbody exportar importar proyecto carpeta archivo json config motor FunshiEngineGL".split(" ")
        val idiomas = listOf("es", "en", "pt")
        val chunks = (0 until 2500).map { i ->
            val texto = (0 until r.nextInt(5, 60)).joinToString(" ") { voc[r.nextInt(voc.size)] } + if (r.nextInt(5) == 0) "\n```cpp\nint x;\n```" else ""
            Chunk("src${i % 3}", "docs/d${i / 7}.md", "h$i", texto, "Sec ${voc[r.nextInt(voc.size)]} › ${voc[r.nextInt(voc.size)]}", idiomas[(i / 7) % 3], "docs/d${(i / 7) / 2}.md")
        }
        val viejo = Bm25IndexLineal(chunks)
        val nuevo = Bm25Index(chunks)
        val consultas = (0 until 150).map { (0 until r.nextInt(1, 5)).joinToString(" ") { voc[r.nextInt(voc.size)] } } +
            listOf("¿cómo creo un script en C++?", "como muevo la camara", "ejemplo de sonido", "", "zzz")
        for (q in consultas) for (idi in listOf(null, "en", "es")) {
            val a = viejo.search(listOf(q to 1.0, "salto" to 0.4), 8, idi).map { it.first.heading to it.second }
            val b = nuevo.search(listOf(q to 1.0, "salto" to 0.4), 8, idi).map { it.first.heading to it.second }
            assertEquals(a, b, "consulta '$q' idioma $idi")
        }
        val c = chunks[123]
        assertEquals(viejo.explicar("mover sprite luz", c), nuevo.explicar("mover sprite luz", c))
    }
}
