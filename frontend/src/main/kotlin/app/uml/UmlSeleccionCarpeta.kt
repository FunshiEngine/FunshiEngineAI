package app.uml

/**
 * Selección manual de los archivos de una carpeta de contexto (P17). El panel
 * navega los candidatos como un buscador de archivos: cada nivel muestra sus
 * subcarpetas y archivos, con casillas. Todo se identifica por la ruta
 * relativa (`src/main/Lista.kt`).
 */

/** Lo que un archivo ocupa en el contexto: se corta en [MAX_BYTES_ARCHIVO]. */
internal fun costoDe(c: Candidato): Long = minOf(c.bytes, MAX_BYTES_ARCHIVO.toLong())

/** Una fila del panel: subcarpeta (con totales de todo lo de adentro) o archivo. */
data class EntradaCarpeta(
    val nombre: String,
    val relativa: String,
    val carpeta: Boolean,
    val archivos: Int,
    val marcados: Int,
    val bytes: Long,
)

/** Contenido directo de [dir] ("" = raíz): primero las subcarpetas, después los archivos, por nombre. */
internal fun entradasDe(candidatos: List<Candidato>, dir: String, marcados: Set<String>): List<EntradaCarpeta> {
    val prefijo = if (dir.isEmpty()) "" else "$dir/"
    val adentro = candidatos.filter { it.relativa.startsWith(prefijo) }
    val carpetas = adentro
        .filter { it.relativa.removePrefix(prefijo).contains('/') }
        .groupBy { it.relativa.removePrefix(prefijo).substringBefore('/') }
        .map { (nombre, lista) ->
            val relativa = compactar(lista, prefijo + nombre)
            EntradaCarpeta(
                nombre = relativa.removePrefix(prefijo),
                relativa = relativa,
                carpeta = true,
                archivos = lista.size,
                marcados = lista.count { it.relativa in marcados },
                bytes = lista.sumOf(::costoDe),
            )
        }
        .sortedBy { it.nombre.lowercase() }
    val archivos = adentro
        .filterNot { it.relativa.removePrefix(prefijo).contains('/') }
        .map { c ->
            EntradaCarpeta(
                nombre = c.relativa.removePrefix(prefijo),
                relativa = c.relativa,
                carpeta = false,
                archivos = 1,
                marcados = if (c.relativa in marcados) 1 else 0,
                bytes = c.bytes,
            )
        }
        .sortedBy { it.nombre.lowercase() }
    return carpetas + archivos
}

/**
 * Junta las carpetas que sólo tienen otra carpeta adentro (`main/kotlin/app`),
 * como los IDE: así no hay que entrar de a una.
 */
private fun compactar(lista: List<Candidato>, carpeta: String): String {
    var actual = carpeta
    while (true) {
        val restos = lista.map { it.relativa.removePrefix("$actual/") }
        if (restos.any { !it.contains('/') }) return actual
        val siguiente = restos.map { it.substringBefore('/') }.toSet().singleOrNull() ?: return actual
        actual = "$actual/$siguiente"
    }
}

/** Rutas de los candidatos dentro de [dir] ("" = todos). */
internal fun rutasBajo(candidatos: List<Candidato>, dir: String): Set<String> {
    val prefijo = if (dir.isEmpty()) "" else "$dir/"
    return candidatos.filter { it.relativa.startsWith(prefijo) }.map { it.relativa }.toSet()
}

/** Casilla de una carpeta: si estaba todo marcado la vacía; si no, la llena. */
internal fun alternarCarpeta(candidatos: List<Candidato>, dir: String, marcados: Set<String>): Set<String> {
    val rutas = rutasBajo(candidatos, dir)
    return if (marcados.containsAll(rutas)) marcados - rutas else marcados + rutas
}

/** Archivos y bytes de lo marcado. */
data class UsoContexto(val archivos: Int, val bytes: Long)

internal fun usoDe(candidatos: List<Candidato>, marcados: Set<String>): UsoContexto {
    val elegidos = candidatos.filter { it.relativa in marcados }
    return UsoContexto(elegidos.size, elegidos.sumOf(::costoDe))
}

/** Si lo marcado entra en lo que queda libre del contexto. */
internal fun entraEnCupo(uso: UsoContexto, cupoArchivos: Int, cupoBytes: Long): Boolean =
    uso.archivos <= cupoArchivos && uso.bytes <= cupoBytes

/**
 * "Truncar": de lo marcado, deja lo que entra con la regla automática de
 * siempre (diagramas primero, después los más chicos).
 */
internal fun truncarSeleccion(
    candidatos: List<Candidato>,
    marcados: Set<String>,
    cupoArchivos: Int,
    cupoBytes: Long,
): Set<String> {
    val (entran, _) = elegirDeCarpeta(
        candidatos.filter { it.relativa in marcados },
        cupoArchivos.coerceAtLeast(0),
        cupoBytes.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
    )
    return entran.map { it.relativa }.toSet()
}

/** Ruta navegable de arriba del panel: (etiqueta, dir) desde la raíz hasta [dir]. */
internal fun migasDe(raiz: String, dir: String): List<Pair<String, String>> {
    val migas = mutableListOf(raiz to "")
    if (dir.isEmpty()) return migas
    var acumulado = ""
    for (parte in dir.split('/')) {
        acumulado = if (acumulado.isEmpty()) parte else "$acumulado/$parte"
        migas += parte to acumulado
    }
    return migas
}

/** Todo lo elegible de una carpeta adjunta, para volver a elegir desde el panel. */
data class CarpetaContexto(val raiz: java.nio.file.Path, val candidatos: List<Candidato>)
