package app.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.chat.ChatViewModel
import app.chat.motorVe
import app.chat.setApiVision
import llm.config.LlmMode

/**
 * Quién responde los mensajes con imágenes (P4): el motor activo si las
 * entiende (modelo local con visión o una API) y, si no, una API guardada
 * elegida acá (p. ej. Gemini) sólo para esos mensajes.
 */
@Composable
internal fun VisionCard(vm: ChatViewModel) {
    val l = vm.config.llm
    val cs = MaterialTheme.colorScheme
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Visión (imágenes en el chat)", style = MaterialTheme.typography.titleMedium)
            Text(
                when {
                    l.mode == LlmMode.REMOTE ->
                        "Las imágenes van a la API activa. Si su modelo no las acepta, el proveedor devolverá un error."
                    vm.motorVe() -> "El modelo local activo entiende imágenes (${l.localModelLabel()} con su proyector de visión)."
                    else -> "El modelo local activo (${l.localModelLabel()}) sólo entiende texto. Activá uno con visión en " +
                        "Modelos (Qwen3-VL) o elegí abajo una API que responda los mensajes con imágenes."
                },
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            if (l.mode == LlmMode.LOCAL && !vm.motorVe()) {
                Spacer(Modifier.height(6.dp))
                Opcion("Ninguna: avisar que el modelo no ve imágenes", l.visionApiId == null) { vm.setApiVision(null) }
                l.apiPresets.forEach { api ->
                    Opcion("${api.label} · ${api.model}", l.visionApiId == api.id) { vm.setApiVision(api.id) }
                }
                if (l.apiPresets.isEmpty()) {
                    Text(
                        "No tenés APIs guardadas: agregá una en \"API remota\" (Gemini y OpenAI entienden imágenes).",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun Opcion(texto: String, elegida: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = elegida, onClick = onClick)
        Text(texto, style = MaterialTheme.typography.bodyMedium)
    }
}
