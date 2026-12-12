package binarios

import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Una versión instalada. Las rutas son **relativas** a la carpeta del binario
 * (`<app-home>/bin/<id>`): mover el proyecto no rompe nada.
 */
@Serializable
data class Instalada(
    val tag: String,
    val variante: String,
    val assets: List<String> = emptyList(),
    /** Carpeta de la versión, relativa a la base ("b12969-vulkan"). */
    val dir: String,
    /** Ejecutable, relativo a la base ("b12969-vulkan/llama-server"). */
    val ejecutable: String,
    /** Arrancó bien al menos una vez. */
    val validada: Boolean = false,
    val fecha: String = "",
)

/** Una versión que falló por culpa propia: nunca se vuelve a instalar. */
@Serializable
data class Rota(val tag: String, val variante: String, val motivo: String, val fecha: String = "")

/** Una variante que no funciona en este equipo (p. ej. Vulkan sin dispositivo). */
@Serializable
data class Descartada(val variante: String, val motivo: String, val fecha: String = "")

/**
 * `installed.json` v2. Invariante: en disco sólo existen las carpetas de
 * [activa], [anterior] y [pendiente].
 */
@Serializable
data class Registro(
    val version: Int = 2,
    /** La que se usa. */
    val activa: Instalada? = null,
    /** La última que funcionó antes de la activa: respaldo si la activa falla. */
    val anterior: Instalada? = null,
    /** Descargada y verificada; se activa en el próximo arranque. */
    val pendiente: Instalada? = null,
    val rotas: List<Rota> = emptyList(),
    val variantesDescartadas: List<Descartada> = emptyList(),
) {
    fun estaRota(tag: String, variante: String) = rotas.any { it.tag == tag && it.variante == variante }
    fun descartada(variante: String) = variantesDescartadas.any { it.variante == variante }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

        fun archivo(base: Path): Path = base.resolve("installed.json")

        /** Lee el registro; uno ausente, ilegible o de otro formato cuenta como vacío. */
        fun leer(base: Path): Registro = try {
            val f = archivo(base)
            if (!Files.isRegularFile(f)) Registro() else json.decodeFromString<Registro>(Files.readString(f))
                .takeIf { it.version == 2 } ?: Registro()
        } catch (_: Exception) {
            Registro()
        }

        /** Ordena las escrituras de este proceso (ver [escribir]). */
        private val escrituras = Any()

        /**
         * Escritura atómica: un corte a mitad no deja un JSON a medias. El temporal tiene
         * nombre único para que dos escrituras a la vez no se pisen el mismo archivo.
         * Dentro del proceso se escribe de a una: en Windows, dos reemplazos a la vez
         * sobre el mismo destino hacen fallar a uno (entre procesos lo ordena [bloquear]).
         */
        fun escribir(base: Path, registro: Registro): Unit = synchronized(escrituras) {
            Files.createDirectories(base)
            val tmp = Files.createTempFile(base, "installed.json.", ".tmp")
            try {
                Files.writeString(tmp, json.encodeToString(registro))
                try {
                    Files.move(tmp, archivo(base), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: Exception) {
                    Files.move(tmp, archivo(base), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                Files.deleteIfExists(tmp)
            }
        }

        /**
         * Toma el lock entre procesos de `<base>/.lock` (espera si otro proceso lo tiene).
         * Dentro de un mismo proceso hay que llamarlo ya serializado: la JVM no deja tomar
         * dos veces el mismo lock de archivo.
         */
        suspend fun bloquear(base: Path): AutoCloseable = withContext(Dispatchers.IO) {
            Files.createDirectories(base)
            val canal = FileChannel.open(base.resolve(".lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            val lock = try {
                canal.lock()
            } catch (e: Throwable) {
                canal.close()
                throw e
            }
            AutoCloseable {
                runCatching { lock.release() }
                canal.close()
            }
        }
    }
}
