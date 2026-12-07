package app.uml

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import uml.layout.Escena
import uml.layout.construirEscena
import uml.mermaid.parsear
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

/** Pestaña que queda activa al cerrar [cerrada]: la de la derecha, o la de la izquierda si era la última. */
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

/** Extensiones que "Guardar" puede reescribir tal cual (sólo Mermaid). */
internal fun reescribible(ruta: Path): Boolean =
    ruta.fileName.toString().substringAfterLast('.', "").lowercase() in setOf("mmd", "mermaid", "txt")
