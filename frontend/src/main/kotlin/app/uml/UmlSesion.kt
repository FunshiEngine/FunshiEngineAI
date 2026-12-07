package app.uml

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Sesión de pestañas de la pantalla UML (P16): qué archivos estaban abiertos,
 * en qué orden, cuál estaba activo y el texto actual de cada uno (aunque no
 * se haya guardado). Reemplaza al borrador único de P13.
 *
 * ```
 * app-home/uml/sesion/
 *   sesion.txt   // "activa=<id>" y una línea por pestaña: id, editado, ruta, origen, nombre (con tabs)
 *   <id>.mmd     // texto de cada pestaña
 * ```
 *
 * Texto plano a propósito: se lee y se arregla a mano si algo sale mal.
 */

internal fun sesionDir(): Path = umlDir().resolve("sesion")

private const val ARCHIVO_SESION = "sesion.txt"
private const val PREFIJO_ACTIVA = "activa="

/** Lo que se guarda de una pestaña, además de su texto. */
data class PestaniaGuardada(
    val id: String,
    val nombre: String,
    val ruta: String?,
    val origen: String?,
    val editado: Boolean,
)

data class SesionUml(val pestanias: List<PestaniaGuardada>, val activa: String?)

private fun limpio(texto: String) = texto.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

internal fun serializarSesion(sesion: SesionUml): String = buildString {
    appendLine(PREFIJO_ACTIVA + (sesion.activa ?: ""))
    for (p in sesion.pestanias) {
        appendLine(
            listOf(
                limpio(p.id),
                if (p.editado) "1" else "0",
                limpio(p.ruta.orEmpty()),
                limpio(p.origen.orEmpty()),
                limpio(p.nombre),
            ).joinToString("\t"),
        )
    }
}

/** Líneas que no se entienden se saltan: una sesión dañada no impide abrir la pantalla. */
internal fun parsearSesion(texto: String): SesionUml {
    var activa: String? = null
    val pestanias = mutableListOf<PestaniaGuardada>()
    for (linea in texto.lineSequence()) {
        if (linea.isBlank()) continue
        if (linea.startsWith(PREFIJO_ACTIVA)) {
            activa = linea.removePrefix(PREFIJO_ACTIVA).trim().ifEmpty { null }
            continue
        }
        val campos = linea.split('\t')
        if (campos.size < 5 || campos[0].isBlank() || !idValido(campos[0])) continue
        pestanias += PestaniaGuardada(
            id = campos[0],
            editado = campos[1] == "1",
            ruta = campos[2].ifEmpty { null },
            origen = campos[3].ifEmpty { null },
            nombre = campos.drop(4).joinToString(" ").ifBlank { "diagrama.mmd" },
        )
    }
    return SesionUml(pestanias, activa?.takeIf { id -> pestanias.any { it.id == id } })
}

/** Los ids son nombres de archivo dentro de `sesion/`: nada de rutas. */
internal fun idValido(id: String): Boolean = id.isNotEmpty() && id.all { it.isLetterOrDigit() || it == '-' }

/**
 * Escribe la sesión y el texto de cada pestaña; borra los textos de pestañas
 * que ya no existen. El índice se escribe al final y de forma atómica.
 */
internal fun guardarSesion(dir: Path, sesion: SesionUml, textos: Map<String, String>) {
    Files.createDirectories(dir)
    for (p in sesion.pestanias) {
        Files.writeString(dir.resolve("${p.id}.mmd"), textos[p.id].orEmpty(), StandardCharsets.UTF_8)
    }
    val vivos = sesion.pestanias.map { "${it.id}.mmd" }.toSet()
    runCatching {
        Files.list(dir).use { lista ->
            lista.filter { it.fileName.toString().endsWith(".mmd") && it.fileName.toString() !in vivos }
                .toList()
        }.forEach { Files.deleteIfExists(it) }
    }
    val tmp = dir.resolve("$ARCHIVO_SESION.tmp")
    Files.writeString(tmp, serializarSesion(sesion), StandardCharsets.UTF_8)
    Files.move(tmp, dir.resolve(ARCHIVO_SESION), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}

/** Sesión guardada con el texto de cada pestaña; null si no hay ninguna. */
internal fun cargarSesion(dir: Path): Pair<SesionUml, Map<String, String>>? {
    val indice = dir.resolve(ARCHIVO_SESION)
    if (!Files.isRegularFile(indice)) return null
    val sesion = parsearSesion(runCatching { Files.readString(indice, StandardCharsets.UTF_8) }.getOrDefault(""))
    val textos = sesion.pestanias.associate { p ->
        p.id to runCatching { Files.readString(dir.resolve("${p.id}.mmd"), StandardCharsets.UTF_8) }.getOrDefault("")
    }
    return sesion to textos
}

/**
 * Migración desde P13: el `borrador.mmd` (y su nombre) pasa a ser la única
 * pestaña de la sesión y se borra. Devuelve null si no hay borrador o si ya
 * existe una sesión.
 */
internal fun migrarBorrador(uml: Path, dir: Path, nuevoId: () -> String): Pair<SesionUml, Map<String, String>>? {
    if (Files.isRegularFile(dir.resolve(ARCHIVO_SESION))) return null
    val borrador = uml.resolve("borrador.mmd")
    val texto = runCatching { Files.readString(borrador, StandardCharsets.UTF_8) }.getOrNull()
        ?.takeIf { it.isNotBlank() } ?: return null
    val nombreArchivo = uml.resolve("borrador.nombre")
    val nombre = runCatching { Files.readString(nombreArchivo, StandardCharsets.UTF_8) }.getOrNull()
        ?.trim()?.takeIf { it.isNotEmpty() } ?: "diagrama.mmd"
    val id = nuevoId()
    val sesion = SesionUml(listOf(PestaniaGuardada(id, nombre, null, null, editado = false)), id)
    val textos = mapOf(id to texto.trim())
    guardarSesion(dir, sesion, textos)
    Files.deleteIfExists(borrador)
    Files.deleteIfExists(nombreArchivo)
    return sesion to textos
}
