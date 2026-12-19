package llm.catalog

import java.nio.file.Files
import java.nio.file.Path
import llm.config.ApiPreset
import llm.config.LlmConfig
import llm.config.LlmMode
import llm.config.ModelPreset

/** Estado de un modelo del catálogo visto desde la UI. */
data class ModelEntry(
    val preset: ModelPreset,
    val downloaded: Boolean,
    val active: Boolean,
    val sizeBytes: Long = 0L,
    /** Bytes ya bajados en el `.part` de una descarga a medias (0 = ninguna). */
    val partBytes: Long = 0L,
) {
    /** Tamaño estimado total del modelo (descargado > parcial > catálogo). */
    val expectedBytes: Long
        get() = when {
            sizeBytes > 0 -> sizeBytes
            partBytes > 0 -> partBytes
            preset.sizeGb > 0 -> (preset.sizeGb * 1024 * 1024 * 1024).toLong()
            else -> 0L
        }
}

/** Resultado de desinstalar un modelo local del disco. */
data class UninstallResult(
    val removed: Boolean,
    val freedBytes: Long = 0L,
    val wasActive: Boolean = false,
)

/** Progreso unificado para la UI (descarga de modelo o setup de llama.cpp). */
data class ModelOpProgress(
    val kind: String,
    val label: String,
    val doneBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val percent: Int? = null,
)

/**
 * Gestor de modelos locales y APIs: catálogo, descargas con progreso y
 * cancelación, activación (cambia hfRepo/hfFile) y colección de APIs.
 * Vive en el backend-front (lo usa el ChatViewModel); persiste en
 * `config/app-config.json` vía [rag.AppConfig.save].
 *
 * La config NO se copia aquí: se lee en cada acceso mediante [state] (la fuente
 * de verdad es el ChatViewModel). Así un cambio hecho en otra parte (tema,
 * modo, API activa) nunca queda desfasado y luego sobrescrito al guardar.
 */
class ModelManager(
    private val state: () -> LlmConfig,
    private val baseDir: Path,
    private val save: (LlmConfig) -> Unit,
) {
    @Volatile private var downloadJob: kotlinx.coroutines.Job? = null

    /** Config actual (viva). */
    private val cfg: LlmConfig get() = state()

    fun modelsDir(): Path = baseDir.resolve(cfg.modelsDir)

    /** Colección completa de APIs guardadas. */
    val apis: List<ApiPreset> get() = cfg.apiPresets

    fun entries(): List<ModelEntry> {
        val dir = modelsDir()
        return cfg.modelCatalog.map { p ->
            val f = dir.resolve(p.file)
            val part = dir.resolve(p.file + ".part")
            // Con visión, el modelo está listo sólo si también está su proyector.
            val proyector = !p.vision || isNonEmpty(mmprojPath(dir, p.repo, p.mmproj))
            ModelEntry(
                preset = p,
                downloaded = isNonEmpty(f) && proyector,
                active = p.repo == cfg.hfRepo && p.file == cfg.hfFile,
                sizeBytes = sizeOf(f),
                partBytes = if (isNonEmpty(f)) 0L else sizeOf(part),
            )
        }
    }

    /** Descarga un preset con progreso (0..100) y cancelación. */
    suspend fun download(
        preset: ModelPreset,
        onProgress: (ModelOpProgress) -> Unit,
    ): Path {
        downloadJob?.cancel()
        val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
        downloadJob = job
        try {
            var last = 0L
            // Reporte inicial: la UI puede pintar la barra desde el primer instante.
            onProgress(ModelOpProgress("download", preset.label, 0L, 0L, 0))
            fun progreso(label: String): (Long, Long) -> Unit = { done, total ->
                val now = System.currentTimeMillis()
                val finished = total > 0 && done >= total
                // Throttle de 250 ms, pero SIEMPRE se emite el último (100%).
                if (now - last > 250 || finished) {
                    last = now
                    val pct = if (total > 0) ((done * 100 / total).toInt().coerceIn(0, 100)) else null
                    onProgress(ModelOpProgress("download", label, done, total, pct))
                }
            }
            val hf = HuggingFaceDownloader(cfg.hfToken)
            val modelo = hf.ensureModel(preset.repo, preset.file, modelsDir(), progreso(preset.label))
            // Modelo con visión: también su proyector (mmproj), en su carpeta.
            if (preset.vision) {
                last = 0L
                val destino = mmprojPath(modelsDir(), preset.repo, preset.mmproj)
                hf.ensureModel(preset.repo, preset.mmproj, destino.parent, progreso("${preset.label} — visión (mmproj)"))
            }
            return modelo
        } finally {
            if (downloadJob == job) downloadJob = null
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
    }

    /** Marca el preset como activo y lo persiste (el próximo arranque lo levanta). */
    fun activate(preset: ModelPreset) {
        save(cfg.copy(hfRepo = preset.repo, hfFile = preset.file, hfMmproj = preset.mmproj))
    }

    fun addModel(preset: ModelPreset) {
        save(cfg.copy(modelCatalog = cfg.modelCatalog.filter { it.id != preset.id } + preset))
    }

    fun removeModel(id: String) {
        save(cfg.copy(modelCatalog = cfg.modelCatalog.filter { it.id != id }))
    }

    /**
     * Desinstala un modelo del disco: borra su `.gguf`, su descarga parcial
     * `.part` y su `mmproj` (si no lo comparte otro modelo del catálogo).
     * Si el modelo era el activo, limpia o reasigna la referencia activa.
     */
    fun uninstallModel(id: String, removeFromCatalog: Boolean = false): UninstallResult {
        val preset = cfg.modelCatalog.firstOrNull { it.id == id }
            ?: return UninstallResult(removed = false)
        val dir = modelsDir()
        var freed = 0L
        var deletedAny = false

        fun deleteFile(path: Path) {
            try {
                if (Files.isRegularFile(path)) {
                    val sz = Files.size(path)
                    if (Files.deleteIfExists(path)) {
                        freed += sz
                        deletedAny = true
                    }
                }
            } catch (_: Exception) {
            }
        }

        val modelFile = dir.resolve(preset.file)
        deleteFile(modelFile)
        deleteFile(dir.resolve(preset.file + ".part"))

        if (preset.vision && preset.mmproj.isNotBlank()) {
            val mmprojFile = mmprojPath(dir, preset.repo, preset.mmproj)
            val sharedByOther = cfg.modelCatalog.any { other ->
                other.id != preset.id && other.vision && other.mmproj.isNotBlank() &&
                    mmprojPath(dir, other.repo, other.mmproj).toAbsolutePath().normalize() ==
                    mmprojFile.toAbsolutePath().normalize()
            }
            if (!sharedByOther) {
                deleteFile(mmprojFile)
                deleteFile(mmprojFile.resolveSibling(mmprojFile.fileName.toString() + ".part"))
                try {
                    val parent = mmprojFile.parent
                    if (parent != null && Files.isDirectory(parent) && Files.list(parent).use { !it.findAny().isPresent }) {
                        Files.deleteIfExists(parent)
                    }
                } catch (_: Exception) {
                }
            }
        }

        val wasActive = preset.repo == cfg.hfRepo && preset.file == cfg.hfFile
        val remaining = if (removeFromCatalog) cfg.modelCatalog.filter { it.id != id } else cfg.modelCatalog
        var nextRepo = cfg.hfRepo
        var nextFile = cfg.hfFile
        var nextMmproj = cfg.hfMmproj
        if (wasActive) {
            val fallback = remaining.firstOrNull { other ->
                other.id != preset.id &&
                    isNonEmpty(dir.resolve(other.file)) &&
                    (!other.vision || isNonEmpty(mmprojPath(dir, other.repo, other.mmproj)))
            }
            if (fallback != null) {
                nextRepo = fallback.repo
                nextFile = fallback.file
                nextMmproj = fallback.mmproj
            } else {
                nextRepo = ""
                nextFile = ""
                nextMmproj = ""
            }
        }

        if (removeFromCatalog || wasActive) {
            save(
                cfg.copy(
                    modelCatalog = remaining,
                    hfRepo = nextRepo,
                    hfFile = nextFile,
                    hfMmproj = nextMmproj,
                ),
            )
        }
        return UninstallResult(
            removed = deletedAny || removeFromCatalog || wasActive,
            freedBytes = freed,
            wasActive = wasActive,
        )
    }

    fun addApi(preset: ApiPreset) {
        save(cfg.copy(apiPresets = cfg.apiPresets.filter { it.id != preset.id } + preset))
    }

    fun removeApi(id: String) {
        val remaining = cfg.apiPresets.filter { it.id != id }
        save(
            cfg.copy(
                apiPresets = remaining,
                // Si borramos la activa, limpiamos el puntero para no marcar una fantasma.
                activeApiId = if (cfg.activeApiId == id) null else cfg.activeApiId,
            )
        )
    }

    /** Activa una API guardada (modo REMOTE) y la persiste. */
    fun activateApi(preset: ApiPreset) {
        save(
            cfg.copy(
                mode = LlmMode.REMOTE,
                remoteBaseUrl = preset.baseUrl,
                modelName = preset.model,
                activeApiId = preset.id,
            )
        )
    }

    fun useLocal() {
        save(cfg.copy(mode = LlmMode.LOCAL))
    }

    /**
     * API activa: primero por id persistido; si no, por coincidencia URL+modelo
     * (compatibilidad con configs antiguas que no tenían `activeApiId`).
     */
    fun activeApi(): ApiPreset? =
        cfg.apiPresets.firstOrNull { it.id == cfg.activeApiId }
            ?: cfg.apiPresets.firstOrNull {
                it.baseUrl == cfg.remoteBaseUrl && it.model == cfg.modelName
            }

    fun current(): LlmConfig = cfg

    companion object {
        /**
         * Dónde va el `mmproj` de un repo: `<models>/mmproj/<owner>__<repo>/<archivo>`.
         * Cada repo en su carpeta porque muchos usan el mismo nombre
         * (`mmproj-F16.gguf`) y se pisarían entre sí.
         */
        /**
         * El proyector de visión de un repo entre sus archivos [nombres], o
         * null si no tiene. Prefiere el Q8_0 (liviano y sin pérdida visible),
         * después F16, BF16 y cualquier otro; nunca el F32 si hay otro.
         */
        fun elegirMmproj(nombres: List<String>): String? {
            val candidatos = nombres.filter { it.substringAfterLast('/').lowercase().let { n -> n.startsWith("mmproj") && n.endsWith(".gguf") } }
            if (candidatos.isEmpty()) return null
            // Por token entero: "bf16" contiene "f16" y no es lo mismo.
            fun cuant(n: String) = n.substringAfterLast('/').lowercase().removeSuffix(".gguf").split('-', '_', '.')
                .let { t -> t.zipWithNext { a, b -> "${a}_$b" } + t }
            val orden = listOf("q8_0", "f16", "bf16")
            return orden.firstNotNullOfOrNull { q -> candidatos.firstOrNull { q in cuant(it) } }
                ?: candidatos.firstOrNull { "f32" !in cuant(it) }
                ?: candidatos.first()
        }

        fun mmprojPath(modelsDir: Path, repo: String, file: String): Path =
            modelsDir.resolve("mmproj").resolve(repo.trim().replace("/", "__").replace("..", "_")).resolve(file)
    }

    private fun isNonEmpty(p: Path): Boolean =
        try {
            Files.isRegularFile(p) && Files.size(p) > 0
        } catch (_: Exception) {
            false
        }

    private fun sizeOf(p: Path): Long =
        try {
            if (Files.isRegularFile(p)) Files.size(p) else 0L
        } catch (_: Exception) {
            0L
        }
}
