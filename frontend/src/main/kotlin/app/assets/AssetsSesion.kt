package app.assets

import assets.config.PixelSpriteType
import kotlinx.serialization.json.*
import rag.config.AppPaths
import rag.util.EscrituraAtomica
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class PestaniaAssetGuardada(
    val id: String,
    val nombre: String,
    val ruta: String? = null,
    val origen: String? = null,
    val editado: Boolean = false,
    val canvasSize: Int = 32,
    val spriteType: String = PixelSpriteType.ICON.name,
    val palettePreset: String = "endesga16",
    val palette: List<String> = emptyList(),
    val pixels: List<List<Int>> = emptyList(),
)

data class SesionAssetsGuardada(
    val activa: String? = null,
    val pestanias: List<PestaniaAssetGuardada> = emptyList(),
)

data class VersionHistorialAsset(
    val archivo: Path,
    val fecha: String,
    val nombre: String,
    val canvasSize: Int,
    val bytes: Long,
)

/**
 * Persistencia de pestañas abiertas y versiones archivadas de la pantalla Assets
 * (mismo criterio de no perder trabajo que `app-home/uml/{sesion,historial}/`).
 *
 * Serializa con `kotlinx.serialization.json` manual (el módulo `:frontend` no
 * aplica el plugin `kotlin.serialization`).
 */
object AssetsSesionStore {
    private val json = Json { ignoreUnknownKeys = true }
    private val fmtArchivo = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
    private val fmtVisible = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun assetsDir(home: Path = AppPaths.home): Path = home.resolve("assets")
    fun sesionFile(home: Path = AppPaths.home): Path = assetsDir(home).resolve("sesion/sesion.json")
    fun historialDir(home: Path = AppPaths.home): Path = assetsDir(home).resolve("historial")

    fun guardarSesion(sesion: SesionAssetsGuardada, home: Path = AppPaths.home) {
        val obj = buildJsonObject {
            sesion.activa?.let { put("activa", it) }
            putJsonArray("pestanias") {
                sesion.pestanias.forEach { add(pestaniaToJson(it)) }
            }
        }
        EscrituraAtomica.escribir(sesionFile(home), obj.toString())
    }

    fun cargarSesion(home: Path = AppPaths.home): SesionAssetsGuardada? {
        val archivo = sesionFile(home)
        if (!Files.isRegularFile(archivo)) return null
        return runCatching {
            val obj = json.parseToJsonElement(Files.readString(archivo)).jsonObject
            val activa = obj["activa"]?.jsonPrimitive?.contentOrNull
            val pestanias = obj["pestanias"]?.jsonArray?.mapNotNull { el ->
                (el as? JsonObject)?.let(::jsonToPestania)
            }.orEmpty()
            SesionAssetsGuardada(activa = activa, pestanias = pestanias)
        }.getOrNull()
    }

    fun archivarEnHistorial(doc: PestaniaAssetGuardada, home: Path = AppPaths.home): Path? {
        if (doc.pixels.none { row -> row.any { it >= 0 } }) return null
        val dir = historialDir(home)
        Files.createDirectories(dir)
        val limpio = doc.nombre.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(32).ifBlank { "sprite" }
        val stamp = LocalDateTime.now().format(fmtArchivo)
        val destino = dir.resolve("${stamp}_${limpio}.json")
        EscrituraAtomica.escribir(destino, pestaniaToJson(doc).toString())
        podarHistorial(dir, maxEntradas = 40)
        return destino
    }

    fun listarHistorial(home: Path = AppPaths.home): List<VersionHistorialAsset> {
        val dir = historialDir(home)
        if (!Files.isDirectory(dir)) return emptyList()
        return runCatching {
            Files.list(dir).use { stream ->
                stream.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".json") }
                    .sorted(Comparator.reverseOrder())
                    .map { p ->
                        val parsed = leerVersionHistorial(p)
                        val rawStamp = p.fileName.toString().substringBefore('_')
                        val fecha = runCatching {
                            LocalDateTime.parse(rawStamp, fmtArchivo).format(fmtVisible)
                        }.getOrDefault(rawStamp)
                        VersionHistorialAsset(
                            archivo = p,
                            fecha = fecha,
                            nombre = parsed?.nombre ?: p.fileName.toString(),
                            canvasSize = parsed?.canvasSize ?: 0,
                            bytes = runCatching { Files.size(p) }.getOrDefault(0L),
                        )
                    }
                    .toList()
            }
        }.getOrDefault(emptyList())
    }

    fun leerVersionHistorial(archivo: Path): PestaniaAssetGuardada? = runCatching {
        val obj = json.parseToJsonElement(Files.readString(archivo)).jsonObject
        jsonToPestania(obj)
    }.getOrNull()

    fun aDocumento(guardada: PestaniaAssetGuardada): DocumentoAsset {
        val size = guardada.canvasSize.coerceIn(8, 128)
        val tipo = PixelSpriteType.entries.firstOrNull { it.name.equals(guardada.spriteType, ignoreCase = true) }
            ?: PixelSpriteType.ICON
        val pal = guardada.palette.ifEmpty { AssetsState.DEFAULT_ENDESGA16 }
        val pix = if (guardada.pixels.size == size && guardada.pixels.all { it.size == size }) {
            guardada.pixels
        } else {
            AssetsState.emptyGrid(size)
        }
        return DocumentoAsset(
            id = guardada.id.ifBlank { DocumentoAsset.nuevoId() },
            nombre = guardada.nombre.ifBlank { "sprite.png" },
            canvasSize = size,
            spriteType = tipo,
            palettePreset = guardada.palettePreset.ifBlank { "endesga16" },
            palette = pal,
            pixels = pix,
            ruta = guardada.ruta?.takeIf { it.isNotBlank() }?.let { runCatching { Path.of(it) }.getOrNull() },
            origen = guardada.origen?.takeIf { it.isNotBlank() }?.let { runCatching { Path.of(it) }.getOrNull() },
            editado = guardada.editado,
        )
    }

    private fun pestaniaToJson(p: PestaniaAssetGuardada): JsonObject = buildJsonObject {
        put("id", p.id)
        put("nombre", p.nombre)
        p.ruta?.let { put("ruta", it) }
        p.origen?.let { put("origen", it) }
        put("editado", p.editado)
        put("canvasSize", p.canvasSize)
        put("spriteType", p.spriteType)
        put("palettePreset", p.palettePreset)
        putJsonArray("palette") { p.palette.forEach { add(it) } }
        putJsonArray("pixels") {
            p.pixels.forEach { row -> addJsonArray { row.forEach { add(it) } } }
        }
    }

    private fun jsonToPestania(obj: JsonObject): PestaniaAssetGuardada = PestaniaAssetGuardada(
        id = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        nombre = obj["nombre"]?.jsonPrimitive?.contentOrNull ?: "sprite.png",
        ruta = obj["ruta"]?.jsonPrimitive?.contentOrNull,
        origen = obj["origen"]?.jsonPrimitive?.contentOrNull,
        editado = obj["editado"]?.jsonPrimitive?.booleanOrNull ?: false,
        canvasSize = obj["canvasSize"]?.jsonPrimitive?.intOrNull ?: 32,
        spriteType = obj["spriteType"]?.jsonPrimitive?.contentOrNull ?: PixelSpriteType.ICON.name,
        palettePreset = obj["palettePreset"]?.jsonPrimitive?.contentOrNull ?: "endesga16",
        palette = obj["palette"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
        pixels = obj["pixels"]?.jsonArray?.mapNotNull { r ->
            (r as? JsonArray)?.map { c -> c.jsonPrimitive.intOrNull ?: -1 }
        }.orEmpty(),
    )

    private fun podarHistorial(dir: Path, maxEntradas: Int) {
        try {
            val archivos = Files.list(dir).use { s ->
                s.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".json") }
                    .sorted(Comparator.reverseOrder())
                    .toList()
            }
            archivos.drop(maxEntradas).forEach { Files.deleteIfExists(it) }
        } catch (_: Exception) {
            // Best-effort.
        }
    }
}
