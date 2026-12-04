package binarios

import java.io.IOException
import java.net.ConnectException
import java.net.URI
import java.net.UnknownHostException
import java.net.http.HttpClient
import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** No hay red (DNS, conexión rechazada, timeout de conexión). */
class SinConexionException(mensaje: String, causa: Throwable? = null) : IOException(mensaje, causa)

/** El servidor respondió con un error HTTP. */
class ErrorHttpException(val codigo: Int, mensaje: String) : IOException(mensaje)

/** La descarga no coincide con lo publicado (tamaño o SHA-256). */
class DescargaCorruptaException(mensaje: String) : IOException(mensaje)

/** Lo que el gestor necesita de la red. Seam para los tests. */
interface Red {
    /** GET de texto (la API de GitHub). */
    suspend fun texto(url: String): String

    /**
     * Descarga [url] a [destino] de forma reanudable (`destino.part` + `Range`).
     * Si [sha256] no es null, verifica el hash antes de dar el archivo por bueno.
     */
    suspend fun descargar(
        url: String,
        destino: Path,
        tamano: Long,
        sha256: String?,
        progreso: (descargado: Long, total: Long) -> Unit,
    )
}

/** Red real con el `HttpClient` del JDK. */
class RedJdk(private val agente: String = "FunshiEngineAI") : Red {

    private val cliente: HttpClient = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(15))
        .build()

    override suspend fun texto(url: String): String = withContext(Dispatchers.IO) {
        val req = HttpRequest.newBuilder(URI(url))
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", agente)
            .timeout(Duration.ofSeconds(20))
            .GET().build()
        val r = enviar { cliente.send(req, HttpResponse.BodyHandlers.ofString()) }
        if (r.statusCode() != 200) throw ErrorHttpException(r.statusCode(), "HTTP ${r.statusCode()} en $url")
        r.body()
    }

    override suspend fun descargar(
        url: String,
        destino: Path,
        tamano: Long,
        sha256: String?,
        progreso: (Long, Long) -> Unit,
    ) = withContext(Dispatchers.IO) {
        Files.createDirectories(destino.parent)
        val parte = destino.resolveSibling(destino.fileName.toString() + ".part")
        var desde = if (Files.exists(parte)) Files.size(parte) else 0L
        if (tamano > 0 && desde > tamano) {
            Files.delete(parte)
            desde = 0
        }
        if (tamano <= 0 || desde < tamano) {
            val req = HttpRequest.newBuilder(URI(url))
                .header("User-Agent", agente)
                .apply { if (desde > 0) header("Range", "bytes=$desde-") }
                .GET().build()
            val r = enviar { cliente.send(req, HttpResponse.BodyHandlers.ofInputStream()) }
            val reanuda = r.statusCode() == 206
            if (r.statusCode() != 200 && !reanuda) {
                r.body().close()
                throw ErrorHttpException(r.statusCode(), "HTTP ${r.statusCode()} al descargar $url")
            }
            if (!reanuda) desde = 0 // el servidor ignoró el Range: empezar de cero
            val total = if (tamano > 0) tamano else desde + (r.headers().firstValueAsLong("content-length").orElse(-1))
            val opciones = if (reanuda) {
                arrayOf(StandardOpenOption.CREATE, StandardOpenOption.APPEND)
            } else {
                arrayOf(StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)
            }
            var hecho = desde
            var ultimo = 0L
            r.body().use { entrada ->
                Files.newOutputStream(parte, *opciones).use { salida ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive() // cancelable
                        val n = try {
                            entrada.read(buf)
                        } catch (e: IOException) {
                            throw SinConexionException("La descarga se cortó (${e.message}); se reanudará.", e)
                        }
                        if (n < 0) break
                        salida.write(buf, 0, n)
                        hecho += n
                        val ahora = System.currentTimeMillis()
                        if (ahora - ultimo > 250) {
                            ultimo = ahora
                            progreso(hecho, total)
                        }
                    }
                }
            }
            progreso(hecho, total)
        }
        if (tamano > 0 && Files.size(parte) != tamano) {
            throw DescargaCorruptaException("Tamaño inesperado: ${Files.size(parte)} de $tamano bytes.")
        }
        if (sha256 != null) {
            val real = sha256De(parte)
            if (!real.equals(sha256, ignoreCase = true)) {
                Files.deleteIfExists(parte) // corrupta: no se reanuda sobre basura
                throw DescargaCorruptaException("El SHA-256 no coincide con el publicado (${destino.fileName}).")
            }
        }
        Files.move(parte, destino, StandardCopyOption.REPLACE_EXISTING)
        Unit
    }

    private inline fun <T> enviar(bloque: () -> T): T = try {
        bloque()
    } catch (e: UnknownHostException) {
        throw SinConexionException("Sin conexión (no se resuelve el servidor).", e)
    } catch (e: ConnectException) {
        throw SinConexionException("Sin conexión.", e)
    } catch (e: HttpConnectTimeoutException) {
        throw SinConexionException("Sin conexión (tiempo de espera agotado).", e)
    } catch (e: HttpTimeoutException) {
        throw SinConexionException("El servidor no respondió a tiempo.", e)
    }

    companion object {
        fun sha256De(archivo: Path): String {
            val md = MessageDigest.getInstance("SHA-256")
            Files.newInputStream(archivo).use { input ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

/**
 * Releases de un repo con caché de 10 minutos (la API de GitHub sin token
 * permite 60 consultas por hora).
 */
class FuenteReleases(private val red: Red, private val ttlMs: Long = 10 * 60_000L) {
    private data class Entrada(val cuando: Long, val releases: List<ReleaseGithub>)

    private val cache = mutableMapOf<String, Entrada>()
    private val mutex = Mutex()

    /**
     * Releases publicadas de [repo], la más nueva primero. Los borradores nunca
     * se usan; las prerelease sólo con [incluirPrerelease] (llama.cpp y
     * whisper.cpp publican así sus builds `bNNNN` de cada commit).
     */
    suspend fun releases(repo: String, incluirPrerelease: Boolean = false): List<ReleaseGithub> {
        val todas = mutex.withLock {
            val ahora = System.currentTimeMillis()
            cache[repo]?.takeIf { ahora - it.cuando < ttlMs }?.releases
                ?: parsearReleases(red.texto("https://api.github.com/repos/$repo/releases?per_page=60"))
                    .filter { !it.draft }
                    .also { cache[repo] = Entrada(ahora, it) }
        }
        return if (incluirPrerelease) todas else todas.filter { !it.prerelease }
    }
}
