package app.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Stop
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Barra de envío: campo de texto, botón (Enviar / Detener / Cancelar envío),
 * el micrófono del dictado y la cola de mensajes escritos mientras la IA
 * respondía.
 *
 * El texto vive en el ViewModel (`composerInput`) para que la tecla Enter, el
 * botón y el **dictado por voz** compartan exactamente el mismo camino de
 * envío.
 */
@Composable
internal fun ComposerBar(
    vm: ChatViewModel,
    focusRequester: FocusRequester,
) {
    fun submit() {
        // Imágenes que nadie puede ver: se avisa y no se envía (nada se pierde).
        if (vm.adjuntos.isNotEmpty() && !vm.puedeVerImagenes()) {
            vm.error = vm.motivoSinVision()
            return
        }
        // Con la IA respondiendo, las imágenes esperan en el redactor.
        if (vm.busy && vm.adjuntos.isNotEmpty()) {
            vm.status = "Esperá a que termine la respuesta para enviar imágenes."
            return
        }
        vm.send(vm.composerInput)
        vm.setComposerInput("")
        // El foco se queda en el redactor: si la IA está respondiendo, el
        // mensaje se encola y se podrá seguir escribiendo.
        if (vm.ready) focusRequester.requestFocus()
    }

    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            // Caja de redacción: campo sin borde propio dentro de una
            // superficie redondeada, con dictado y enviar/detener a la derecha.
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 6.dp)
                    .border(1.dp, cs.outlineVariant, RoundedCornerShape(18.dp))
                    .background(cs.surfaceContainer, RoundedCornerShape(18.dp)),
            ) {
            // Imágenes adjuntas al mensaje (P4), sobre el campo.
            AdjuntosPendientes(vm)
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Box(Modifier.padding(bottom = 6.dp)) { BotonAdjuntar(vm) }
                TextField(
                    value = vm.composerInput,
                    onValueChange = vm::setComposerInput,
                    modifier = Modifier.weight(1f).focusRequester(focusRequester).onPreviewKeyEvent { e ->
                        if (e.key == androidx.compose.ui.input.key.Key.Enter &&
                            e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                            !e.isShiftPressed
                        ) {
                            submit(); true
                        } else if (e.key == androidx.compose.ui.input.key.Key.V &&
                            e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                            (e.isCtrlPressed || e.isMetaPressed)
                        ) {
                            // Ctrl+V con una imagen (o archivos de imagen) la adjunta;
                            // con texto, el pegado normal sigue igual.
                            vm.pegarImagen()
                        } else false
                    },
                    placeholder = {
                        Text(
                            when {
                                !vm.ready -> "Preparando…"
                                // Con la IA respondiendo el campo sigue activo: lo que
                                // se escriba se encola y se envía junto al terminar.
                                vm.busy -> "Escribí tu mensaje… (se encolará hasta que termine la respuesta)"
                                else -> "Escribí tu mensaje…  (Shift+Enter: nueva línea · /help: comandos)"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    // Habilitado aunque la IA esté respondiendo: permite encolar.
                    enabled = vm.ready,
                    maxLines = 8,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                    ),
                )
                Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Micrófono: dicta el texto al redactor (no lo envía solo).
                    DictationButton(vm)
                    Spacer(Modifier.width(2.dp))
                    when {
                        vm.busy -> FilledIconButton(onClick = vm::cancel) {
                            Icon(Icons.Filled.Stop, "Detener")
                        }
                        vm.queued -> TextButton(onClick = vm::cancel) { Text("Cancelar envío") }
                        else -> FilledIconButton(
                            onClick = ::submit,
                            enabled = vm.ready && (vm.composerInput.isNotBlank() || vm.adjuntos.isNotEmpty()),
                        ) { Icon(Icons.Filled.ArrowUpward, "Enviar") }
                    }
                }
            }
            }
            // Cola de mensajes escritos mientras la IA respondía:
            // se ven los textos (no solo un contador), con Quitar por mensaje.
            if (vm.queuedMessages.isNotEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${vm.queuedMessages.size} en cola — se enviarán juntos al terminar la respuesta",
                            Modifier.weight(1f),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = vm::clearQueue) { Text("Descartar todo") }
                    }
                    vm.queuedMessages.forEachIndexed { i, q ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                q,
                                Modifier.weight(1f),
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(onClick = { vm.removeQueued(i) }) { Text("Quitar") }
                        }
                    }
                }
            }
        }
    }
}
