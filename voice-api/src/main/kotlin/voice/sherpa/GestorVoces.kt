package voice.sherpa

import binarios.Extractor
import binarios.ExtractorTar
import binarios.Red
import binarios.RedJdk
import binarios.parsearRelease
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Estado de una voz del catálogo en este equipo. */
data class EstadoVoz(val voz: VozSherpa, val descargada: Boolean, val enUso: Boolean)

/**
 * Descarga, extrae y borra las voces de sherpa-onnx en
 * `<app-home>/models/voces/<id>/`. La descarga es reanudable y verifica el
 * SHA-256 que publica la release `tts-models` (si la API no responde, baja
 * igual y verifica sólo el tamaño).
 */
class GestorVoces(
    /** `<app-home>/models/voces`. */
    val dir: () -> Path,
    private val red: Red = RedJdk(),
    private val extractor: Extractor = ExtractorTar,
) {
    fun carpeta(voz: VozSherpa): Path = dir().resolve(voz.id)

    /** ¿Está extraída? (tiene sus `tokens.txt` y el modelo). */
    fun descargada(voz: VozSherpa): Boolean {
        val d = carpeta(voz)
        if (!Files.isRegularFile(d.resolve("tokens.txt"))) return false
        return runCatching { Files.list(d).use { s -> s.anyMatch { it.toString().endsWith(".onnx") } } }.getOrDefault(false)
    }

    fun estados(enUso: String): List<EstadoVoz> =
        CatalogoVoces.VOCES.map { EstadoVoz(it, descargada(it), it.id == enUso) }

    /**
     * Descarga y extrae la voz. [progreso] recibe el porcentaje (null =
     * indeterminado, p. ej. al extraer) y un mensaje.
     */
    suspend fun descargar(voz: VozSherpa, progreso: (Int?, String) -> Unit) = withContext(Dispatchers.IO) {
        val base = dir()
        Files.createDirectories(base)
        val archivo = base.resolve(voz.archivo)
        progreso(0, "Buscando ${voz.etiqueta}…")
        val asset = runCatching {
            parsearRelease(red.texto("https://api.github.com/repos/${CatalogoVoces.REPO}/releases/tags/${CatalogoVoces.TAG}"))
                .assets.firstOrNull { it.name == voz.archivo }
        }.getOrNull()
        red.descargar(CatalogoVoces.url(voz), archivo, asset?.size ?: 0L, asset?.sha256) { hecho, total ->
            val pct = if (total > 0) (hecho * 100 / total).toInt().coerceIn(0, 100) else null
            progreso(pct, "Descargando ${voz.etiqueta}: ${hecho / 1_000_000} de ${if (total > 0) total / 1_000_000 else "?"} MB")
        }
        progreso(null, "Extrayendo ${voz.etiqueta}…")
        // Se extrae aparte y se mueve al final: una extracción a medias nunca queda como "descargada".
        val tmp = base.resolve(".extrayendo-${voz.id}")
        tmp.toFile().deleteRecursively()
        try {
            extractor.extraer(archivo, tmp)
            val raiz = tmp.resolve(voz.id).takeIf { Files.isDirectory(it) } ?: tmp
            val destino = carpeta(voz)
            destino.toFile().deleteRecursively()
            Files.move(raiz, destino)
        } finally {
            tmp.toFile().deleteRecursively()
            Files.deleteIfExists(archivo)
        }
        progreso(100, "${voz.etiqueta} lista.")
    }

    /** Borra la voz descargada (y una descarga a medias). */
    fun borrar(voz: VozSherpa) {
        carpeta(voz).toFile().deleteRecursively()
        Files.deleteIfExists(dir().resolve(voz.archivo + ".part"))
        Files.deleteIfExists(dir().resolve(voz.archivo))
    }
}
