package binarios

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.util.concurrent.TimeUnit
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

/** Extrae un archivo (.tar.gz, .tar.bz2, .zip). Seam para los tests. */
fun interface Extractor {
    fun extraer(archivo: Path, destino: Path)
}

/**
 * Extrae con el `tar` del sistema, como FunshiEngineCLI y LATextAI: en
 * Linux/macOS conserva los symlinks de las `.so`/`.dylib`
 * (`libllama.so -> libllama.so.0`); en Windows 10+ es `bsdtar`, que también
 * abre `.zip`.
 */
object ExtractorTar : Extractor {
    override fun extraer(archivo: Path, destino: Path) {
        Files.createDirectories(destino)
        val p = try {
            ProcessBuilder("tar", "-xf", archivo.toString(), "-C", destino.toString())
                .redirectErrorStream(true).start()
        } catch (e: IOException) {
            throw IOException("No se pudo ejecutar 'tar' para extraer ${archivo.name}: ${e.message}", e)
        }
        val salida = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(5, TimeUnit.MINUTES)) {
            p.destroyForcibly()
            throw IOException("La extracción de ${archivo.name} no terminó a tiempo.")
        }
        if (p.exitValue() != 0) {
            throw IOException("No se pudo extraer ${archivo.name}: ${salida.trim().take(300)}")
        }
    }
}

/** Busca el ejecutable dentro de un árbol extraído (los assets traen subcarpetas distintas). */
internal fun buscarEjecutable(raiz: Path, nombre: String): Path? =
    Files.walk(raiz).use { s -> s.filter { it.isRegularFile() && it.name == nombre }.findFirst().orElse(null) }

/** Marca como ejecutables los binarios de la carpeta del ejecutable (en POSIX). */
internal fun hacerEjecutable(ejecutable: Path) {
    runCatching {
        val perms = Files.getPosixFilePermissions(ejecutable) + setOf(
            PosixFilePermission.OWNER_EXECUTE, PosixFilePermission.GROUP_EXECUTE, PosixFilePermission.OTHERS_EXECUTE,
        )
        Files.setPosixFilePermissions(ejecutable, perms)
    }
}

/** Carpetas que contienen librerías nativas dentro de una instalación. */
internal fun carpetasDeLibrerias(raiz: Path): List<Path> {
    if (!raiz.isDirectory()) return emptyList()
    val lib = Regex(""".*\.(so(\.\d+)*|dylib|dll)$""")
    return Files.walk(raiz).use { s ->
        s.filter { lib.matches(it.name) }.map { it.parent }.distinct().toList()
    }
}

/** Borra un árbol (sin seguir symlinks fuera de él). */
internal fun borrarArbol(raiz: Path) {
    if (!Files.exists(raiz, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return
    Files.walk(raiz).use { s ->
        s.sorted(Comparator.reverseOrder()).forEach { runCatching { Files.deleteIfExists(it) } }
    }
}

/**
 * Variables de entorno para lanzar un binario instalado: la carpeta de sus
 * librerías va delante en `LD_LIBRARY_PATH` / `DYLD_LIBRARY_PATH` / `PATH`.
 * Así se encuentran aunque se mueva la carpeta del proyecto (el RUNPATH
 * absoluto de un binario compilado a mano se rompía al moverla).
 */
fun entornoDeLanzamiento(
    raizInstalacion: Path,
    plataforma: Plataforma = Plataforma.actual(),
    actual: Map<String, String> = System.getenv(),
): Map<String, String> {
    val dirs = carpetasDeLibrerias(raizInstalacion).map { it.toAbsolutePath().toString() }
    if (dirs.isEmpty()) return emptyMap()
    val (variable, separador) = when (plataforma.so) {
        So.WINDOWS -> "PATH" to ";"
        So.MACOS -> "DYLD_LIBRARY_PATH" to ":"
        else -> "LD_LIBRARY_PATH" to ":"
    }
    // En Windows la variable puede llamarse "Path": se busca sin distinguir mayúsculas.
    val previo = (actual[variable] ?: actual.entries.firstOrNull { it.key.equals(variable, ignoreCase = true) }?.value)
        .orEmpty()
    val valor = (dirs + listOf(previo).filter { it.isNotBlank() }).joinToString(separador)
    return mapOf(variable to valor)
}
