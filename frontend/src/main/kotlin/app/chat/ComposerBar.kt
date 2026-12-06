package app.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Stop
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.shell.Atajo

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

    // Sugerencias de comandos: sólo mientras se escribe el nombre (empieza
    // con "/" y todavía no hay espacio). Se ordenan por uso y, a igualdad,
    // alfabético; sin historial arrancan alfabéticas.
    val sugerencias = if (vm.ready) comandosSugeridos(vm.composerInput, vm.commandUsage) else emptyList()
    var seleccion by remember { mutableStateOf(0) }
    var ocultas by remember { mutableStateOf(false) }
    // Cada cambio del texto vuelve la selección al primer ítem y reabre la lista.
    LaunchedEffect(vm.composerInput) { seleccion = 0; ocultas = false }
    val visibles = sugerencias.isNotEmpty() && !ocultas
    fun completar(c: ChatCommand) {
        vm.setComposerInput("/${c.name} ")
    }

    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            if (visibles) {
                ComandosSugeridos(
                    lista = sugerencias,
                    seleccion = seleccion.coerceIn(0, sugerencias.lastIndex),
                    onElegir = ::completar,
                    onSenalar = { seleccion = it },
                )
                Spacer(Modifier.height(6.dp))
            }
            // Caja de redacción: campo sin borde propio dentro de una
            // superficie redondeada; los íconos de funcionalidades viven en
            // una franja inferior separada por una línea punteada.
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
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    TextField(
                        value = vm.composerInput,
                        onValueChange = vm::setComposerInput,
                        modifier = Modifier.weight(1f).focusRequester(focusRequester).onPreviewKeyEvent { e ->
                            val abajo = e.type == KeyEventType.KeyDown
                            when {
                                visibles && abajo && e.key == Key.DirectionDown -> {
                                    seleccion = (seleccion + 1) % sugerencias.size; true
                                }
                                visibles && abajo && e.key == Key.DirectionUp -> {
                                    seleccion = (seleccion - 1 + sugerencias.size) % sugerencias.size; true
                                }
                                visibles && abajo && e.key == Key.Escape -> {
                                    ocultas = true; true
                                }
                                visibles && abajo && e.key == Key.Tab -> {
                                    completar(sugerencias[seleccion.coerceIn(0, sugerencias.lastIndex)]); true
                                }
                                e.key == Key.Enter && abajo && !e.isShiftPressed -> {
                                    // Comando completo escrito: Enter lo ejecuta. A mitad
                                    // de camino, completa la sugerencia elegida.
                                    val exacto = CHAT_COMMANDS.any { "/" + it.name == vm.composerInput.trim() }
                                    if (visibles && !exacto) {
                                        completar(sugerencias[seleccion.coerceIn(0, sugerencias.lastIndex)])
                                    } else {
                                        submit()
                                    }
                                    true
                                }
                                e.key == Key.V && abajo && (e.isCtrlPressed || e.isMetaPressed) -> {
                                    // Ctrl+V con una imagen (o archivos de imagen) la adjunta;
                                    // con texto, el pegado normal sigue igual.
                                    vm.pegarImagen()
                                }
                                else -> false
                            }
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
                LineaPunteada(cs.outlineVariant)
                // Franja inferior: funcionalidades separadas del texto para
                // que el redactor no se sienta saturado.
                Row(
                    Modifier.fillMaxWidth().padding(start = 2.dp, end = 10.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BotonAdjuntar(vm, Modifier.size(36.dp))
                    DictationButton(vm, Modifier.size(36.dp))
                    Spacer(Modifier.weight(1f))
                    if (!vm.puedeVerImagenes()) {
                        Atajo(vm.motivoSinVision(), null) {
                            Text(
                                "Imágenes desactivadas",
                                Modifier.padding(end = 4.dp),
                                fontSize = 10.sp,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    ModeloButton(vm)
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

/**
 * Separador punteado entre el campo de texto y la franja de funcionalidades.
 * Se dibuja a mano porque Compose no trae un divisor punteado nativo.
 */
@Composable
private fun LineaPunteada(color: Color) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .height(2.dp)
            .drawBehind {
                val y = size.height / 2
                drawLine(
                    color = color,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx())),
                    cap = StrokeCap.Round,
                )
            },
    )
}

/**
 * Lista acotada de comandos para el redactor: `↑↓` mueve la selección,
 * `Tab`/`Enter` completan y `Esc` la cierra. El clic también completa.
 */
@Composable
private fun ComandosSugeridos(
    lista: List<ChatCommand>,
    seleccion: Int,
    onElegir: (ChatCommand) -> Unit,
    onSenalar: (Int) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
    ) {
        Column(Modifier.padding(vertical = 4.dp)) {
            lista.forEachIndexed { i, c ->
                val interaction = remember { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                LaunchedEffect(hovered) { if (hovered) onSenalar(i) }
                val activo = i == seleccion
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                        .background(
                            if (activo || hovered) cs.secondaryContainer else Color.Transparent,
                            RoundedCornerShape(8.dp),
                        )
                        .hoverable(interaction)
                        .clickable { onElegir(c) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "/${c.name}",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (activo) cs.onSecondaryContainer else cs.primary,
                    )
                    if (c.args.isNotBlank()) {
                        Spacer(Modifier.width(6.dp))
                        Text(c.args, fontSize = 11.sp, color = cs.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        c.help,
                        Modifier.weight(1f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (activo) cs.onSecondaryContainer else cs.onSurfaceVariant,
                    )
                }
            }
            Text(
                "↑↓ elegir · Tab/Enter completar · Esc cerrar",
                fontSize = 10.sp,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, top = 2.dp, bottom = 2.dp),
            )
        }
    }
}
