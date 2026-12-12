package app.chat

import app.core.UiAttachment
import app.core.UiToolCall

/**
 * Lo que el agente va produciendo durante una respuesta (texto, tarjetas de
 * herramientas y adjuntos).
 *
 * El agente escribe desde un hilo de IO y la UI lee desde el hilo principal a lo
 * sumo una vez por cuadro. Antes cada token copiaba la respuesta entera y la lista
 * de mensajes (costo cuadrático) y tocaba el estado de Compose desde IO.
 */
internal class StreamingBuffer {
    private val lock = Any()
    private val text = StringBuilder()
    private var cards: List<UiToolCall> = emptyList()
    private var attachments: List<UiAttachment> = emptyList()

    data class Snapshot(
        val text: String,
        val cards: List<UiToolCall>,
        val attachments: List<UiAttachment>,
    )

    fun append(delta: String) = synchronized(lock) { text.append(delta); Unit }

    fun updateCards(change: (List<UiToolCall>) -> List<UiToolCall>) = synchronized(lock) { cards = change(cards) }

    fun addAttachments(more: List<UiAttachment>) = synchronized(lock) { attachments = attachments + more }

    fun snapshot(): Snapshot = synchronized(lock) { Snapshot(text.toString(), cards, attachments) }

    companion object {
        /** Mínimo entre dos actualizaciones del mensaje en pantalla (~30 por segundo). */
        const val FRAME_MS = 33L
    }
}
