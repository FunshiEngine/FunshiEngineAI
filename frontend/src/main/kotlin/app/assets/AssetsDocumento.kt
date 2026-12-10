package app.assets

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import assets.agent.PixelAgentSession
import assets.config.PixelSpriteType
import java.nio.file.Path
import java.util.UUID

/**
 * Un asset de pixel art abierto en una pestaña (mismo modelo que `DocumentoUml`).
 *
 * [ruta] es el archivo PNG donde "Guardar" escribe sin preguntar; es null si
 * nunca se guardó. [origen] es el archivo del que vino (para evitar abrirlo dos
 * veces y arrancar "Guardar como" en su carpeta). [editado] marca cambios que
 * todavía no están en disco.
 */
class DocumentoAsset(
    val id: String,
    nombre: String,
    canvasSize: Int,
    spriteType: PixelSpriteType = PixelSpriteType.ICON,
    palettePreset: String = "endesga16",
    palette: List<String> = AssetsState.DEFAULT_ENDESGA16,
    pixels: List<List<Int>> = AssetsState.emptyGrid(canvasSize),
    ruta: Path? = null,
    origen: Path? = ruta,
    editado: Boolean = false,
) {
    var nombre by mutableStateOf(nombre)
    var ruta by mutableStateOf(ruta)
    var origen by mutableStateOf(origen)
    var editado by mutableStateOf(editado)

    var canvasSize by mutableStateOf(canvasSize.coerceIn(8, 128))
    var spriteType by mutableStateOf(spriteType)
    var palettePreset by mutableStateOf(palettePreset)
    var palette by mutableStateOf(palette)
    var pixels by mutableStateOf(pixels)

    var zoom by mutableStateOf(1f)
    var ajustarVista by mutableStateOf(true)
    var vistaAutotile by mutableStateOf(false)
    var autotileSheetPath by mutableStateOf<Path?>(null)
    var autotileJsonPath by mutableStateOf<Path?>(null)
    var session by mutableStateOf<PixelAgentSession?>(null)

    val carpeta: Path? get() = (ruta ?: origen)?.parent
    val tieneContenido: Boolean get() = pixels.any { row -> row.any { it >= 0 } }

    private val undoStack = mutableListOf<List<List<Int>>>()
    private val redoStack = mutableListOf<List<List<Int>>>()

    var puedeDeshacer by mutableStateOf(false)
        private set
    var puedeRehacer by mutableStateOf(false)
        private set

    fun guardarPasoDeshacer() {
        undoStack.add(pixels)
        if (undoStack.size > 40) undoStack.removeAt(0)
        redoStack.clear()
        sincronizarPila()
    }

    fun aplicarPixeles(nuevos: List<List<Int>>, registrarDeshacer: Boolean = true) {
        if (registrarDeshacer) guardarPasoDeshacer()
        pixels = nuevos
        if (nuevos.isNotEmpty() && nuevos.size != canvasSize) {
            canvasSize = nuevos.size.coerceIn(8, 128)
        }
        session?.let { it.currentPixels = nuevos }
        editado = true
    }

    fun pintarPixel(x: Int, y: Int, colorIdx: Int, registrarDeshacer: Boolean = true): Boolean {
        if (y !in pixels.indices || x !in pixels[y].indices) return false
        val target = colorIdx.coerceIn(-1, palette.lastIndex)
        if (pixels[y][x] == target) return false
        if (registrarDeshacer) guardarPasoDeshacer()
        val copia = pixels.mapIndexed { ry, row ->
            if (ry == y) row.mapIndexed { rx, v -> if (rx == x) target else v } else row
        }
        pixels = copia
        session?.let { it.currentPixels = copia }
        editado = true
        return true
    }

    fun deshacer(): Boolean {
        if (undoStack.isEmpty()) return false
        redoStack.add(pixels)
        pixels = undoStack.removeAt(undoStack.lastIndex)
        if (pixels.isNotEmpty()) canvasSize = pixels.size.coerceIn(8, 128)
        session?.let { it.currentPixels = pixels }
        editado = true
        sincronizarPila()
        return true
    }

    fun rehacer(): Boolean {
        if (redoStack.isEmpty()) return false
        undoStack.add(pixels)
        pixels = redoStack.removeAt(redoStack.lastIndex)
        if (pixels.isNotEmpty()) canvasSize = pixels.size.coerceIn(8, 128)
        session?.let { it.currentPixels = pixels }
        editado = true
        sincronizarPila()
        return true
    }

    private fun sincronizarPila() {
        puedeDeshacer = undoStack.isNotEmpty()
        puedeRehacer = redoStack.isNotEmpty()
    }

    fun aGuardada(): PestaniaAssetGuardada = PestaniaAssetGuardada(
        id = id,
        nombre = nombre,
        ruta = ruta?.toString(),
        origen = origen?.toString(),
        editado = editado,
        canvasSize = canvasSize,
        spriteType = spriteType.name,
        palettePreset = palettePreset,
        palette = palette,
        pixels = pixels,
    )

    companion object {
        fun nuevoId(): String = UUID.randomUUID().toString().take(8)
    }
}

internal fun vecinaTrasCerrarAsset(ids: List<String>, cerrada: String, activa: String?): String? {
    val restantes = ids - cerrada
    if (restantes.isEmpty()) return null
    if (activa != null && activa != cerrada && activa in restantes) return activa
    val i = ids.indexOf(cerrada).coerceAtLeast(0)
    return restantes[i.coerceAtMost(restantes.lastIndex)]
}

internal fun pestaniaVecinaAsset(ids: List<String>, activa: String?, paso: Int): String? {
    if (ids.isEmpty()) return null
    val i = if (activa != null) ids.indexOf(activa).coerceAtLeast(0) else 0
    return ids[Math.floorMod(i + paso, ids.size)]
}

internal fun distintivosPestaniasAsset(pestanias: List<Pair<String, Path?>>): List<String?> {
    val resultado = MutableList<String?>(pestanias.size) { null }
    val grupos = pestanias.indices.groupBy { pestanias[it].first }.values.filter { it.size > 1 }
    for (grupo in grupos) {
        val carpetas = grupo.associateWith { i -> pestanias[i].second?.parent?.map { it.toString() }.orEmpty() }
        for (i in grupo) {
            val propias = carpetas.getValue(i)
            val k = (1..propias.size).firstOrNull { k ->
                grupo.none { j -> j != i && carpetas.getValue(j).takeLast(k) == propias.takeLast(k) }
            } ?: propias.size
            resultado[i] = propias.takeLast(k).joinToString("/").ifEmpty { null }
        }
    }
    return resultado
}
