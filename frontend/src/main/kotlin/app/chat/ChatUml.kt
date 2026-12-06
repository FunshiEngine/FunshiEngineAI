package app.chat

import app.core.Screen
import uml.mermaid.esLenguajeUml
import uml.plantuml.convertirPlantUml

/**
 * Puente chat → pantalla UML (P10).
 *
 * Cualquier bloque Mermaid o PlantUML de una respuesta puede abrirse en el
 * editor de diagramas. PlantUML se convierte al formato nativo (Mermaid) y,
 * si la conversión no es posible, se avisa sin salir del chat.
 */
fun ChatViewModel.abrirEnUml(codigo: String, lenguaje: String) {
    if (!esLenguajeUml(lenguaje)) return
    val cuerpo = codigo.trim()
    if (cuerpo.isEmpty()) {
        error = "El bloque de $lenguaje está vacío."
        return
    }
    val mermaid = when (lenguaje.lowercase()) {
        "plantuml", "puml", "uml" -> convertirPlantUml(cuerpo).getOrElse { fallo ->
            error = fallo.message ?: "No pude convertir el diagrama PlantUML."
            return
        }
        else -> cuerpo
    }
    umlSolicitud = mermaid
    go(Screen.UML)
}
