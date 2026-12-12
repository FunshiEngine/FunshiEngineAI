package binarios

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** Sistema operativo para el que se busca un binario. */
enum class So { LINUX, MACOS, WINDOWS, OTRO }

/** Arquitectura de la CPU. */
enum class Arch { X64, ARM64, OTRA }

/** Sistema + arquitectura: decide qué assets de una release sirven. */
data class Plataforma(val so: So, val arch: Arch) {

    /** Sufijo de los ejecutables (".exe" en Windows). */
    val sufijoEjecutable: String get() = if (so == So.WINDOWS) ".exe" else ""

    override fun toString(): String = "${so.name.lowercase()}-${arch.name.lowercase()}"

    companion object {
        /** La plataforma de la JVM actual. */
        fun actual(): Plataforma = de(
            System.getProperty("os.name").orEmpty(),
            System.getProperty("os.arch").orEmpty(),
        )

        /** Pura (testeable): traduce `os.name` y `os.arch` de la JVM. */
        fun de(osName: String, osArch: String): Plataforma {
            val n = osName.lowercase()
            val so = when {
                n.contains("win") -> So.WINDOWS
                n.contains("mac") || n.contains("darwin") -> So.MACOS
                n.contains("linux") -> So.LINUX
                else -> So.OTRO
            }
            val arch = when (osArch.lowercase()) {
                "amd64", "x86_64", "x64" -> Arch.X64
                "aarch64", "arm64" -> Arch.ARM64
                else -> Arch.OTRA
            }
            return Plataforma(so, arch)
        }
    }
}

/** Resultado de ejecutar un comando del sistema. */
data class Salida(val codigo: Int, val texto: String)

/**
 * Lo que la detección de hardware necesita del sistema. Es un seam: en los
 * tests se reemplaza por un falso con respuestas fijas (sin procesos reales).
 */
interface Sistema {
    /** Ejecuta [cmd]; null si el programa no existe o no terminó a tiempo. */
    fun ejecutar(cmd: List<String>, timeoutMs: Long = 5_000): Salida?

    /** ¿Existe el archivo o carpeta? */
    fun existe(ruta: Path): Boolean

    /** Nombres de los archivos de una carpeta (vacío si no existe). */
    fun listar(dir: Path): List<String>
}

/** El sistema real. */
object SistemaReal : Sistema {
    override fun ejecutar(cmd: List<String>, timeoutMs: Long): Salida? = try {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        // La salida se lee en otro hilo: un proceso que escribe mucho no se bloquea.
        // El texto vuelve por un Future: el hilo lector nunca comparte un buffer a medias.
        val texto = java.util.concurrent.CompletableFuture<String>()
        Thread {
            texto.complete(runCatching { p.inputStream.bufferedReader().use { it.readText() } }.getOrDefault(""))
        }.apply { isDaemon = true; start() }
        if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
            p.destroyForcibly()
            null
        } else {
            // Si un hijo dejó el pipe abierto, no se espera para siempre.
            val salida = runCatching { texto.get(1_000, TimeUnit.MILLISECONDS) }.getOrDefault("")
            Salida(p.exitValue(), salida)
        }
    } catch (_: Exception) {
        null
    }

    override fun existe(ruta: Path): Boolean = Files.exists(ruta)

    override fun listar(dir: Path): List<String> = try {
        Files.list(dir).use { s -> s.map { it.fileName.toString() }.toList() }
    } catch (_: Exception) {
        emptyList()
    }
}
