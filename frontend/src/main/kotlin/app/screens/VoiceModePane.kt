package app.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chat.ChatViewModel
import app.chat.interrumpirVoz
import app.chat.reintentarModoVoz
import app.chat.startVoiceMode
import app.chat.stopVoiceMode
import app.core.Screen
import app.core.VozFase
import kotlinx.coroutines.delay

/**
 * Modo voz (P7): pantalla dedicada, sin chat visible.
 *
 * Al entrar arranca solo (`startVoiceMode`); al salir se liberan micrófono y
 * altavoz (`stopVoiceMode`). El gatito completo llega en F2; esta fase deja
 * la máquina de estados, los subtítulos y los controles.
 */
@Composable
fun VoiceModePane(vm: ChatViewModel) {
    val cs = MaterialTheme.colorScheme
    var subtitulos by remember { mutableStateOf(true) }
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        vm.startVoiceMode()
        delay(60)
        runCatching { foco.requestFocus() }
    }
    DisposableEffect(Unit) {
        onDispose { vm.stopVoiceMode() }
    }
    val fase = vm.vozFase
    val escuchar = fase == VozFase.ESCUCHANDO
    Box(
        Modifier
            .fillMaxSize()
            .background(fondo(fase))
            .focusRequester(foco)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && fase == VozFase.HABLANDO) {
                    vm.interrumpirVoz()
                    true
                } else {
                    false
                }
            },
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Cabecera(vm, subtitulos) { subtitulos = !subtitulos }
            Spacer(Modifier.weight(0.7f))
            if (fase == VozFase.ERROR) {
                PanelError(vm)
            } else {
                Estado(vm, fase, escuchar)
            }
            Spacer(Modifier.weight(0.5f))
            if (subtitulos) Subtitulos(vm)
            Spacer(Modifier.height(20.dp))
            Controles(vm, fase)
        }
    }
}

@Composable
private fun Cabecera(vm: ChatViewModel, subtitulos: Boolean, alternarSubtitulos: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.RecordVoiceOver, null, Modifier.size(20.dp), tint = cs.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("Modo voz", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            Text(
                "Conversación hablada · la transcripción queda en el chat",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
        }
        IconButton(onClick = alternarSubtitulos) {
            Icon(
                Icons.Outlined.ClosedCaption,
                if (subtitulos) "Ocultar subtítulos" else "Mostrar subtítulos",
                tint = if (subtitulos) cs.primary else cs.onSurfaceVariant,
            )
        }
        TextButton(onClick = {
            vm.stopVoiceMode()
            vm.go(Screen.CHAT)
        }) { Text("Salir") }
    }
}

/** Círculo de estado con pulso; en F2 lo reemplaza el gatito. */
@Composable
private fun Estado(vm: ChatViewModel, fase: VozFase, escuchar: Boolean) {
    val cs = MaterialTheme.colorScheme
    val color = colorFase(fase)
    val transicion = rememberInfiniteTransition(label = "latido")
    val pulso by transicion.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
        label = "escala",
    )
    Box(contentAlignment = Alignment.Center) {
        if (escuchar) {
            Box(
                Modifier
                    .size(210.dp)
                    .scale(pulso)
                    .alpha(0.18f)
                    .background(color, CircleShape),
            )
        }
        Box(
            Modifier.size(150.dp).background(color.copy(alpha = 0.16f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(iconoFase(fase), null, Modifier.size(56.dp), tint = color)
        }
    }
    Spacer(Modifier.height(22.dp))
    Text(textoFase(fase), style = MaterialTheme.typography.headlineSmall, color = cs.onSurface)
    Spacer(Modifier.height(6.dp))
    Text(
        when (fase) {
            VozFase.ESCUCHANDO -> "Hablá cuando quieras; al callarte respondo."
            VozFase.PENSANDO -> "El modelo está preparando la respuesta."
            VozFase.HABLANDO -> "Hablá o pulsá Interrumpir (Esc) para cortarme."
            VozFase.ERROR -> ""
            VozFase.INACTIVA -> "Preparando micrófono y voz…"
        },
        style = MaterialTheme.typography.bodyMedium,
        color = cs.onSurfaceVariant,
    )
}

/** Una línea de lo entendido y otra de la frase que suena. */
@Composable
private fun Subtitulos(vm: ChatViewModel) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().heightIn(min = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (vm.vozSubtituloUsuario.isNotBlank()) {
            LineaSubtitulo("Vos", vm.vozSubtituloUsuario, cs.onSurfaceVariant)
        }
        if (vm.vozSubtituloGatito.isNotBlank()) {
            LineaSubtitulo("Gatito", vm.vozSubtituloGatito, cs.onSurface)
        }
    }
}

@Composable
private fun LineaSubtitulo(quien: String, texto: String, color: Color) {
    Row(
        Modifier
            .widthIn(max = 760.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "$quien · ",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            texto,
            style = MaterialTheme.typography.bodyMedium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Controles(vm: ChatViewModel, fase: VozFase) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = vm::interrumpirVoz,
            enabled = fase == VozFase.HABLANDO,
            modifier = Modifier.height(48.dp).widthIn(min = 190.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            Icon(Icons.Filled.Mic, null, Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text("Interrumpir   Esc")
        }
        Spacer(Modifier.width(14.dp))
        OutlinedButton(
            onClick = {
                vm.stopVoiceMode()
                vm.go(Screen.CHAT)
            },
            modifier = Modifier.height(48.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            Icon(Icons.Outlined.Logout, null, Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text("Salir")
        }
    }
}

@Composable
private fun PanelError(vm: ChatViewModel) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .widthIn(max = 620.dp)
            .background(cs.errorContainer, RoundedCornerShape(16.dp))
            .padding(horizontal = 24.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.ErrorOutline, null, Modifier.size(40.dp), tint = cs.onErrorContainer)
        Spacer(Modifier.height(12.dp))
        Text(
            "No pude seguir",
            style = MaterialTheme.typography.titleMedium,
            color = cs.onErrorContainer,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            vm.voiceError.ifBlank { "Revisá el micrófono y la voz configurada." },
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onErrorContainer,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = vm::reintentarModoVoz) {
                Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Reintentar")
            }
            TextButton(onClick = { vm.go(Screen.SETTINGS) }) {
                Icon(Icons.Outlined.Settings, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Abrir ajustes")
            }
        }
        Text(
            "Para usar voces locales: Modelos → Voces para leer.",
            Modifier.padding(top = 10.dp),
            style = MaterialTheme.typography.labelSmall,
            color = cs.onErrorContainer,
        )
    }
}

private fun textoFase(fase: VozFase): String = when (fase) {
    VozFase.INACTIVA -> "Preparando…"
    VozFase.ESCUCHANDO -> "Te escucho…"
    VozFase.PENSANDO -> "Pensando…"
    VozFase.HABLANDO -> "Hablando…"
    VozFase.ERROR -> "Sin conexión de voz"
}

private fun iconoFase(fase: VozFase): ImageVector = when (fase) {
    VozFase.INACTIVA -> Icons.Outlined.RecordVoiceOver
    VozFase.ESCUCHANDO -> Icons.Filled.Mic
    VozFase.PENSANDO -> Icons.Filled.Psychology
    VozFase.HABLANDO -> Icons.Filled.VolumeUp
    VozFase.ERROR -> Icons.Filled.ErrorOutline
}

@Composable
private fun colorFase(fase: VozFase): Color {
    val cs = MaterialTheme.colorScheme
    return when (fase) {
        VozFase.ESCUCHANDO -> cs.primary
        VozFase.PENSANDO -> Color(0xFFD99A2B)
        VozFase.HABLANDO -> Color(0xFF4CAF7D)
        VozFase.ERROR -> cs.error
        VozFase.INACTIVA -> cs.onSurfaceVariant
    }
}

@Composable
private fun fondo(fase: VozFase): Brush {
    val cs = MaterialTheme.colorScheme
    val tinte = when (fase) {
        VozFase.PENSANDO -> Color(0xFFD99A2B)
        VozFase.HABLANDO -> Color(0xFF4CAF7D)
        VozFase.ERROR -> cs.error
        else -> cs.primary
    }
    return Brush.verticalGradient(
        listOf(tinte.copy(alpha = 0.10f), cs.surface, cs.surface),
    )
}
