package app.uml

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Trabajo guardado de la pantalla UML (P13): un borrador con autoguardado y un
 * historial de versiones anteriores, para no perder lo hecho cuando se genera
 * o se abre otro diagrama sin descargar el actual.
 */

/** Versiones que se conservan en `historial/`. */
internal const val HISTORIAL_MAX = 12

private val FORMATO_NOMBRE = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
private val FORMATO_FECHA = DateTimeFormatter.ofPattern("dd/MM HH:mm")

internal fun umlDir(): Path = rag.config.AppPaths.resolve("uml")
internal fun borradorMmd(): Path = umlDir().resolve("borrador.mmd")
internal fun borradorNombre(): Path = umlDir().resolve("borrador.nombre")
internal fun historialDir(): Path = umlDir().resolve("historial")

/** Una versión archivada: archivo, fecha legible, primer contenido útil y tamaño. */
data class VersionUml(val archivo: Path, val fecha: String, val titulo: String, val bytes: Long)

/**
 * Nombre de archivo de una versión: `yyyyMMdd-HHmmss-<slug>.mmd`. El prefijo
 * con el tiempo ordena el historial sin mirar metadatos del sistema.
 */
internal fun nombreVersion(fecha: LocalDateTime, codigo: String): String =
    fecha.format(FORMATO_NOMBRE) + "-" + slugDe(codigo) + ".mmd"

private val CABECERAS = setOf("classdiagram", "sequencediagram", "statediagram-v2", "graph", "flowchart")

/** Primera línea que no es la cabecera, en minúsculas y sólo letras/números. */
internal fun slugDe(codigo: String): String {
    val linea = codigo.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() && it.substringBefore(' ').lowercase() !in CABECERAS }
        ?: "diagrama"
    return linea.lowercase().filter { it.isLetterOrDigit() }.take(24).ifEmpty { "diagrama" }
}

/** Primer contenido útil para la lista del historial. */
internal fun tituloDe(codigo: String): String {
    val linea = codigo.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() && it.substringBefore(' ').lowercase() !in CABECERAS }
        ?: codigo.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
        ?: "Diagrama vacío"
    return if (linea.length <= 60) linea else linea.take(59).trimEnd() + "…"
}

/** Fecha legible a partir del prefijo del nombre; vacío si no se reconoce. */
internal fun fechaDeNombre(nombre: String): String {
    val base = nombre.removeSuffix(".mmd")
    if (base.length < 15) return ""
    return runCatching {
        LocalDateTime.parse(base.take(15), FORMATO_NOMBRE).format(FORMATO_FECHA)
    }.getOrDefault("")
}

/** Borra las versiones más viejas: se conservan las [max] de nombre más nuevo. */
internal fun podarHistorial(dir: Path, max: Int = HISTORIAL_MAX): Int {
    if (max < 0) return 0
    val archivos = runCatching {
        Files.list(dir).use { lista ->
            lista.filter { it.fileName.toString().endsWith(".mmd") }
                .sorted { a, b -> b.fileName.toString().compareTo(a.fileName.toString()) }
                .toList()
        }
    }.getOrElse { return 0 }
    var borrados = 0
    for (viejo in archivos.drop(max)) {
        if (runCatching { Files.deleteIfExists(viejo) }.getOrDefault(false)) borrados++
    }
    return borrados
}

/** Versiones archivadas, de la más nueva a la más vieja. */
internal fun listarHistorial(dir: Path): List<VersionUml> = runCatching {
    Files.list(dir).use { lista ->
        lista.filter { it.fileName.toString().endsWith(".mmd") }
            .sorted { a, b -> b.fileName.toString().compareTo(a.fileName.toString()) }
            .map { archivo ->
                val texto = runCatching { Files.readString(archivo, StandardCharsets.UTF_8) }.getOrDefault("")
                VersionUml(
                    archivo = archivo,
                    fecha = fechaDeNombre(archivo.fileName.toString()),
                    titulo = tituloDe(texto),
                    bytes = runCatching { Files.size(archivo) }.getOrDefault(0L),
                )
            }
            .toList()
    }
}.getOrDefault(emptyList())
