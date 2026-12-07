package app.uml

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import uml.layout.Escena
import uml.layout.construirEscena
import uml.mermaid.parsear
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

/**
 * Un diagrama abierto en una pestaña (P16).
 *
 * [ruta] es el archivo donde "Guardar" escribe sin preguntar; es null si
 * nunca se guardó o si vino de un formato que no se puede reescribir sin
 * perder contenido (PlantUML, Markdown). [origen] es el archivo del que vino
 * (para no abrirlo dos veces y para que "Guardar como" arranque en su
 * carpeta). [editado] marca cambios que no están en disco.
 */
class DocumentoUml(
    val id: String,
    codigo: String,
    nombre: String,
    ruta: Path? = null,
    origen: Path? = ruta,
    editado: Boolean = false,
) {
    var codigo by mutableStateOf(codigo.trim())
        private set
    var nombre by mutableStateOf(nombre)
    var ruta by mutableStateOf(ruta)
    var origen by mutableStateOf(origen)
    var editado by mutableStateOf(editado)
    var resultado by mutableStateOf(parsear(this.codigo))
        private set

    /** Última escena válida: con errores de sintaxis se sigue viendo la anterior. */
    var escena by mutableStateOf(resultado.diagrama?.let(::construirEscena) ?: ESCENA_VACIA)
        private set
    var zoom by mutableStateOf(1f)
    var ajustar by mutableStateOf(true)

    /** Carpeta donde arranca "Guardar como". */
    val carpeta: Path? get() = (ruta ?: origen)?.parent

    private val pila = PilaDeshacer()
    var puedeDeshacer by mutableStateOf(false)
        private set
    var puedeRehacer by mutableStateOf(false)
        private set

    /**
     * Cambio que entra al historial de deshacer. Las teclas seguidas se agrupan;
     * [forzar] abre un paso propio (reemplazo de la IA).
     */
    fun editar(texto: String, ahoraMs: Long, forzar: Boolean = false) {
        pila.registrar(codigo, texto, ahoraMs, forzar)
        cambiarCodigo(texto)
        sincronizarPila()
    }

    fun deshacer(): Boolean = pila.deshacer(codigo)?.let { cambiarCodigo(it); sincronizarPila(); true } ?: false

    fun rehacer(): Boolean = pila.rehacer(codigo)?.let { cambiarCodigo(it); sincronizarPila(); true } ?: false

    private fun sincronizarPila() {
        puedeDeshacer = pila.puedeDeshacer
        puedeRehacer = pila.puedeRehacer
    }

    fun cambiarCodigo(texto: String) {
        codigo = texto
        val nuevo = parsear(texto)
        resultado = nuevo
        nuevo.diagrama?.let { escena = construirEscena(it) }
    }

    fun guardada(): PestaniaGuardada =
        PestaniaGuardada(id, nombre, ruta?.toString(), origen?.toString(), editado)

    companion object {
        val ESCENA_VACIA = Escena(0f, 0f, emptyList())

        fun nuevoId(): String = UUID.randomUUID().toString().take(8)
    }
}

/**
 * Pestaña que queda activa al cerrar [cerrada]: la de la derecha, o la de la
 * izquierda si era la última; null si no queda ninguna.
 */
internal fun vecinaTrasCerrar(ids: List<String>, cerrada: String, activa: String): String? {
    val restantes = ids - cerrada
    if (restantes.isEmpty()) return null
    if (activa != cerrada && activa in restantes) return activa
    val i = ids.indexOf(cerrada)
    return restantes[i.coerceAtMost(restantes.lastIndex)]
}

/** Pestaña a [paso] posiciones de la activa, dando la vuelta (Ctrl+Tab). */
internal fun pestaniaVecina(ids: List<String>, activa: String, paso: Int): String? {
    if (ids.isEmpty()) return null
    val i = ids.indexOf(activa).coerceAtLeast(0)
    return ids[Math.floorMod(i + paso, ids.size)]
}

/**
 * Lo que distingue a las pestañas que se llaman igual, como en los editores de
 * código: las últimas carpetas de su ruta, las mínimas para que no se repita
 * con ninguna otra del mismo nombre. null si el nombre es único o no hay ruta.
 */
internal fun distintivosPestanias(pestanias: List<Pair<String, Path?>>): List<String?> {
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

/** Extensiones que "Guardar" puede reescribir tal cual (sólo Mermaid). */
internal fun reescribible(ruta: Path): Boolean =
    ruta.fileName.toString().substringAfterLast('.', "").lowercase() in setOf("mmd", "mermaid", "txt")

/** Lo que "Abrir" acepta. Dentro de una carpeta, `.md` y `.txt` sólo se abren si tienen un diagrama. */
internal val EXTENSIONES_ABRIR = setOf("mmd", "mermaid", "puml", "plantuml", "pu", "md", "markdown", "txt")

/** Extensiones que siempre son diagramas: al abrir una carpeta van primero. */
private val EXTENSIONES_DIAGRAMA = setOf("mmd", "mermaid", "puml", "plantuml", "pu")

/** Pestañas nuevas que se abren de una vez (una carpeta grande no llena la fila). */
internal const val MAX_PESTANIAS_POR_VEZ = 30

/** Tope de archivos que se miran al recorrer carpetas, antes de leerlos. */
internal const val MAX_CANDIDATOS_ABRIR = 300

/** Un archivo a abrir; [desdeCarpeta] = salió de recorrer una carpeta elegida, no lo eligió el usuario uno por uno. */
internal data class ArchivoParaAbrir(val ruta: Path, val desdeCarpeta: Boolean)

/**
 * Convierte lo elegido en "Abrir" en la lista de archivos: los archivos tal
 * cual; las carpetas, recorridas con las mismas exclusiones que el contexto
 * (`.git`, `build`, `.gitignore`…), con los diagramas primero y después
 * Markdown y texto, cada grupo por ruta. Sin repetidos. Devuelve también
 * cuántos quedaron afuera por [max].
 */
internal fun expandirParaAbrir(elegidos: List<Path>, max: Int = MAX_CANDIDATOS_ABRIR): Pair<List<ArchivoParaAbrir>, Int> {
    val salida = LinkedHashMap<Path, ArchivoParaAbrir>()
    var afuera = 0
    for (elegido in elegidos) {
        val ruta = elegido.toAbsolutePath().normalize()
        val nuevos = if (Files.isDirectory(ruta)) {
            runCatching { recorrerCarpeta(ruta, EXTENSIONES_ABRIR) }.getOrDefault(emptyList())
                .sortedBy { if (it.ruta.fileName.toString().substringAfterLast('.', "").lowercase() in EXTENSIONES_DIAGRAMA) 0 else 1 }
                .map { ArchivoParaAbrir(it.ruta.toAbsolutePath().normalize(), desdeCarpeta = true) }
        } else {
            listOf(ArchivoParaAbrir(ruta, desdeCarpeta = false))
        }
        for (archivo in nuevos) {
            when {
                archivo.ruta in salida -> Unit
                salida.size >= max -> afuera++
                else -> salida[archivo.ruta] = archivo
            }
        }
    }
    return salida.values.toList() to afuera
}

/**
 * Historial de deshacer/rehacer de una pestaña. Guarda textos completos (los
 * diagramas son chicos) y agrupa la escritura continua: una tecla se suma al
 * paso anterior si llega en menos de [pausaMs]; un espacio o salto de línea
 * abre un paso nuevo (así se deshace palabra por palabra). Pegar, borrar una
 * selección o un reemplazo de la IA son pasos propios.
 */
internal class PilaDeshacer(private val max: Int = 200, private val pausaMs: Long = 1_000) {
    private val atras = ArrayDeque<String>()
    private val adelante = ArrayDeque<String>()
    private var ultimoMs = Long.MIN_VALUE
    private var agrupable = false
    private var ultimaTecla = NO_ES_TECLA

    val puedeDeshacer: Boolean get() = atras.isNotEmpty()
    val puedeRehacer: Boolean get() = adelante.isNotEmpty()

    fun registrar(previo: String, nuevo: String, ahoraMs: Long, forzar: Boolean = false) {
        if (previo == nuevo) return
        adelante.clear()
        val tecla = if (forzar) NO_ES_TECLA else tipoTecla(previo, nuevo)
        // Un separador después de una palabra abre paso; los separadores
        // seguidos (indentación) y la palabra que viene después se suman a él.
        val continua = tecla == TECLA || (tecla == SEPARADOR && ultimaTecla == SEPARADOR)
        val seguido = agrupable && continua && ultimoMs != Long.MIN_VALUE && ahoraMs - ultimoMs < pausaMs
        if (!seguido) {
            atras.addLast(previo)
            if (atras.size > max) atras.removeFirst()
        }
        agrupable = tecla != NO_ES_TECLA
        ultimaTecla = tecla
        ultimoMs = ahoraMs
    }

    fun deshacer(actual: String): String? {
        val texto = atras.removeLastOrNull() ?: return null
        adelante.addLast(actual)
        agrupable = false
        return texto
    }

    fun rehacer(actual: String): String? {
        val texto = adelante.removeLastOrNull() ?: return null
        atras.addLast(actual)
        agrupable = false
        return texto
    }

    /** Un carácter agregado o quitado: [TECLA], [SEPARADOR] (espacio o salto) o [NO_ES_TECLA]. */
    private fun tipoTecla(previo: String, nuevo: String): Int {
        val diferencia = nuevo.length - previo.length
        if (diferencia != 1 && diferencia != -1) return NO_ES_TECLA
        val largo = if (diferencia == 1) nuevo else previo
        val corto = if (diferencia == 1) previo else nuevo
        var i = 0
        while (i < corto.length && corto[i] == largo[i]) i++
        if (largo.removeRange(i, i + 1) != corto) return NO_ES_TECLA
        return if (largo[i].isWhitespace()) SEPARADOR else TECLA
    }

    private companion object {
        const val NO_ES_TECLA = 0
        const val TECLA = 1
        const val SEPARADOR = 2
    }
}

/**
 * Dónde dejar el cursor cuando el texto cambia desde afuera (deshacer, IA):
 * al final de la zona que cambió.
 */
internal fun cursorTrasCambio(antes: String, despues: String): Int {
    var inicio = 0
    val tope = minOf(antes.length, despues.length)
    while (inicio < tope && antes[inicio] == despues[inicio]) inicio++
    var fin = 0
    while (fin < tope - inicio && antes[antes.length - 1 - fin] == despues[despues.length - 1 - fin]) fin++
    return despues.length - fin
}
