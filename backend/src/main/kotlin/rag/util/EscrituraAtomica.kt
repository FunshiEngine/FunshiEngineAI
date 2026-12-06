package rag.util

import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Escritura de archivos de texto que **nunca deja un archivo a medias**: se
 * escribe a un temporal en la misma carpeta y se mueve encima del destino de
 * forma atómica. Si la app muere a mitad de escritura, queda el archivo
 * anterior entero (antes se sobrescribía en el lugar y un corte dejaba el
 * JSON truncado: al leerlo se perdían todos los chats).
 */
object EscrituraAtomica {

    /** Ruta del respaldo de [destino]: `<nombre>.bak` en la misma carpeta. */
    fun respaldoDe(destino: Path): Path = destino.resolveSibling(destino.fileName.toString() + ".bak")

    /**
     * Escribe [texto] en [destino] de forma atómica.
     *
     * @param respaldo si es true, el contenido anterior (si existía y no está
     *   vacío) se conserva en [respaldoDe] antes de reemplazarlo.
     */
    fun escribir(destino: Path, texto: String, respaldo: Boolean = false) {
        val dir = destino.toAbsolutePath().parent
        Files.createDirectories(dir)
        val tmp = Files.createTempFile(dir, ".${destino.fileName}.", ".tmp")
        try {
            Files.writeString(tmp, texto)
            if (respaldo && Files.exists(destino) && Files.size(destino) > 0) {
                Files.copy(destino, respaldoDe(destino), StandardCopyOption.REPLACE_EXISTING)
            }
            try {
                Files.move(tmp, destino, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp, destino, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(tmp)
        }
    }
}
