package app.chat

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.*
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import app.shell.Atajo
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.core.UiCitation
import app.core.UiMessage
import app.ui.MarkdownText

/**
 * Burbuja de un mensaje del chat.
 *
 * Las respuestas del modelo se renderizan como markdown ([MarkdownText]); los
 * mensajes del usuario se muestran en texto plano (lo que se escribe no se
 * interpreta como markdown).
 */
@Composable
internal fun MessageBubble(
    m: UiMessage,
    editable: Boolean,
    editableNow: Boolean,
    editText: String,
    onEditTextChange: (String) -> Unit,
    onEdit: () -> Unit,
    onCancelEdit: () -> Unit,
    onSaveEdit: () -> Unit,
    onDelete: () -> Unit,
    onCopy: () -> Unit,
    onRegenerate: (() -> Unit)? = null,
    /** Lee la respuesta en voz alta (sólo en mensajes del asistente). */
    onSpeak: (() -> Unit)? = null,
    /** Abre un bloque Mermaid/PlantUML de la respuesta en la pantalla UML. */
    onOpenUml: ((String, String) -> Unit)? = null,
    /** El último mensaje deja sus acciones siempre visibles. */
    esUltimo: Boolean = false,
    /** true mientras el asistente está generando este mensaje. */
    generando: Boolean = false,
    /** Etiqueta de estado mientras piensa, razona o ejecuta una herramienta. */
    estadoGeneracion: String = "",
) {
    val isUser = m.role == "user"
    val cs = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Column(
        Modifier.fillMaxWidth().hoverable(interaction),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        if (editableNow) {
            // Modo edición: se reemplaza el texto por un campo + acciones.
            Column(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = editText,
                    onValueChange = onEditTextChange,
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 10,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onSaveEdit, enabled = editText.isNotBlank()) { Text("Guardar y reenviar") }
                    OutlinedButton(onClick = onCancelEdit) { Text("Cancelar") }
                }
            }
            return@Column
        }
        // Usuario: burbuja a la derecha. IA: texto a todo el ancho, sin burbuja
        // (se lee como un documento; el código y las tablas tienen más lugar).
        val contenido: @Composable () -> Unit = {
            // Selección limitada al texto (no a los botones): evita el crash
            // "ActiveParent with no focused child" al hacer clic en las acciones.
            SelectionContainer {
                Column {
                    // Imágenes adjuntas (P4).
                    if (m.images.isNotEmpty()) {
                        ImagenesMensaje(m.images)
                        if (m.text.isNotEmpty()) Spacer(Modifier.height(8.dp))
                    }
                    // Tarjetas de herramientas usadas en esta respuesta (F1).
                    m.toolCalls.forEach { tc -> ToolCallCard(tc) }
                    if (m.role == "assistant") {
                        val esperandoTexto = generando && (m.text.isBlank() || m.text == "…")
                        if (esperandoTexto) {
                            IndicadorPensando(estadoGeneracion.ifBlank { "Pensando" })
                        } else if (m.text.isNotEmpty()) {
                            MarkdownText(text = m.text, onOpenUml = onOpenUml)
                            if (generando && estadoGeneracion.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                IndicadorPensando(estadoGeneracion)
                            }
                        }
                    } else {
                        Text(m.text, style = MaterialTheme.typography.bodyLarge, color = cs.onPrimaryContainer)
                    }
                    if (m.sources.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text("Fuentes", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                        m.sources.forEachIndexed { i, s ->
                            Text("[${i + 1}] $s", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        }
                    }
                    // Verificación de las citas (F9).
                    m.citation?.let { CitationBadge(it) }
                    // Archivos que el modelo creó o descargó (F3).
                    if (m.attachments.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        m.attachments.forEach { a -> AttachmentCard(a) }
                    }
                }
            }
        }
        if (isUser) {
            Surface(
                shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp),
                color = cs.primaryContainer,
                modifier = Modifier.widthIn(max = 620.dp),
            ) {
                Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) { contenido() }
            }
        } else {
            Box(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) { contenido() }
        }

        // Acciones como iconos: aparecen al pasar el mouse (o siempre en el
        // último mensaje). Se reserva su alto para que nada salte al aparecer.
        val visibles = hovered || esUltimo
        Row(
            Modifier.height(30.dp).alpha(if (visibles) 1f else 0f),
            horizontalArrangement = Arrangement.spacedBy(0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (visibles) {
                Accion(Icons.Outlined.ContentCopy, "Copiar", onCopy)
                if (onSpeak != null) Accion(Icons.AutoMirrored.Outlined.VolumeUp, "Leer en voz alta", onSpeak)
                if (isUser && editable) Accion(Icons.Outlined.Edit, "Editar y reenviar", onEdit)
                if (onRegenerate != null) Accion(Icons.Outlined.Refresh, "Regenerar respuesta", onRegenerate)
                if (editable) Accion(Icons.Outlined.DeleteOutline, "Borrar", onDelete, peligro = true)
            }
        }
    }
}

/** Indicador animado visible mientras el modelo piensa, razona o usa una herramienta. */
@Composable
private fun IndicadorPensando(etiqueta: String) {
    val cs = MaterialTheme.colorScheme
    val transicion = rememberInfiniteTransition()
    val pulso by transicion.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
    )
    Row(
        modifier = Modifier.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(14.dp),
            strokeWidth = 1.8.dp,
            color = cs.primary,
        )
        Text(
            text = etiqueta,
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
            modifier = Modifier.alpha(pulso),
        )
    }
}

/** Botón de acción de un mensaje: icono chico con tooltip. */
@Composable
private fun Accion(icono: ImageVector, titulo: String, onClick: () -> Unit, peligro: Boolean = false) {
    Atajo(titulo, null) {
        IconButton(onClick = onClick, modifier = Modifier.size(30.dp)) {
            Icon(
                icono,
                contentDescription = titulo,
                modifier = Modifier.size(16.dp),
                tint = if (peligro) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Distintivo de verificación de citas (F9).
 *
 * En modo Docs cada `[n]` de la respuesta se comprueba contra la fuente `n`.
 * Si todo está respaldado, se dice que las citas están verificadas; si algo
 * no lo está, se avisa cuántas citas no tienen respaldo (o apuntan a una
 * fuente que no existe).
 */
@Composable
private fun CitationBadge(c: UiCitation) {
    // Sin citas no hay nada que verificar: no se muestra el distintivo.
    if (c.total == 0) return
    val ok = c.ok
    val color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    val texto = when {
        ok -> "Citas verificadas (${c.total})"
        else -> buildString {
            append("${c.unsupported} cita${if (c.unsupported == 1) "" else "s"} sin respaldo")
            if (c.unknown > 0) append(" · ${c.unknown} sin fuente")
        }
    }
    Row(
        Modifier.padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            if (ok) Icons.Filled.Verified else Icons.Filled.WarningAmber,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = color,
        )
        Text(texto, fontSize = 11.sp, color = color)
    }
}
