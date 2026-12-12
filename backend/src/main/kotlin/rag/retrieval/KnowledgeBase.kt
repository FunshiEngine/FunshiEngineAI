package rag.retrieval

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import rag.config.AppPaths
import rag.config.RagConfig

/** Carga las fuentes (GitHub + carpetas internas + docs del motor), las trocea e indexa. */
class KnowledgeBase(private val cfg: RagConfig) {

    @Volatile
    private var index = Bm25Index(emptyList())

    /**
     * Carpeta con la documentación del motor activo (API o modelo local):
     * `app-home/api-docs/<id-motor>`. Se setea antes de cada [sync]; null =
     * el motor no tiene docs propias (sólo se indexan las globales).
     */
    @Volatile
    var motorDocsDir: java.nio.file.Path? = null

    val chunkCount get() = index.size

    suspend fun sync(onStatus: (String) -> Unit) = withContext(Dispatchers.IO) {
        val exts = cfg.extensions.map { it.lowercase() }.toSet()
        val cache = AppPaths.resolve(cfg.cacheDir)
        val docs = mutableListOf<Doc>()
        val warnings = mutableListOf<String>()

        // Los repos se bajan en paralelo (hasta [DESCARGAS_SIMULTANEAS] a la vez):
        // con varias fuentes, el arranque pasa de la suma de las descargas a la
        // más lenta. Dos fuentes del mismo repo comparten el zip de la caché,
        // así que esas van en orden dentro de un mismo grupo.
        val porRepo = cfg.githubSources.withIndex().groupBy { (_, g) -> g.owner to g.repo }.values
        val limite = Semaphore(DESCARGAS_SIMULTANEAS)
        val resultados = coroutineScope {
            porRepo.map { grupo ->
                async {
                    limite.withPermit {
                        grupo.map { (i, g) ->
                            onStatus("Descargando ${g.owner}/${g.repo}…")
                            i to runCatching { GithubDocsSource(g, exts, cache).load() }
                        }
                    }
                }
            }.awaitAll().flatten().sortedBy { it.first }
        }
        // Mismo orden que la configuración, para que el índice no dependa de
        // qué descarga terminó primero.
        for ((i, r) in resultados) {
            val g = cfg.githubSources[i]
            r.onSuccess { docs += it }
                .onFailure { warnings += "${g.owner}/${g.repo}: ${it.message}" }
        }
        for (d in cfg.internalDocsDirs) {
            onStatus("Leyendo $d…")
            docs += LocalDocsSource(AppPaths.resolve(d), exts).load()
        }
        // Docs del motor activo (cada API/modelo local tiene su carpeta propia).
        motorDocsDir?.let { dir ->
            onStatus("Leyendo documentación del motor (${dir.fileName})…")
            docs += LocalDocsSource(dir, exts, label = "motor/${dir.fileName}").load()
        }

        onStatus("Indexando ${docs.size} documentos…")
        val chunks = docs.flatMap { Chunker.split(it, cfg.chunkSize, cfg.chunkOverlap) }
        index = Bm25Index(chunks)
        val warn = if (warnings.isEmpty()) "" else " · ⚠ ${warnings.joinToString("; ")}"
        val idiomas = index.idiomas().takeIf { it.size > 1 }?.joinToString(", ", prefix = " · idiomas: ").orEmpty()
        onStatus("Índice listo: ${docs.size} docs / ${chunks.size} fragmentos$idiomas$warn")
    }

    fun retrieve(query: String, k: Int, idioma: String? = null): List<Chunk> =
        index.search(query, k, idioma).map { it.first }

    /** Búsqueda con consultas ponderadas y la versión de cada documento en [idioma]. */
    fun retrieve(consultas: List<Pair<String, Double>>, k: Int, idioma: String?): List<Chunk> =
        index.search(consultas, k, idioma).map { it.first }

    /** Idiomas presentes en la documentación indexada (para la UI). */
    fun idiomas(): Set<String> = index.idiomas()

    private companion object {
        /** Descargas de GitHub en paralelo como máximo (no saturar la red ni el rate limit). */
        const val DESCARGAS_SIMULTANEAS = 4
    }
}
