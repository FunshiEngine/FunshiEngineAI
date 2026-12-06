package app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chat.ChatViewModel
import app.chat.comenzarConversacion
import app.chat.interrumpirVoz
import app.chat.reintentarModoVoz
import app.chat.setAvisoVozLenta
import app.chat.startVoiceMode
import app.chat.stopVoiceMode
import app.core.ModelCatalogKind
import app.core.Screen
import app.core.VozFase
import kotlinx.coroutines.delay
import voice.config.TtsProvider

/**
 * Modo voz (P7): pantalla dedicada, sin chat visible.
 *
 * Al entrar arranca solo (`startVoiceMode`); al salir se liberan micrófono y
 * altavoz (`stopVoiceMode`). El gatito reacciona al audio real y el ánimo
 * cambia con el contenido de la respuesta.
 */
@Composable
fun VoiceModePane(vm: ChatViewModel) {
    val cs = MaterialTheme.colorScheme
    var subtitulos by remember { mutableStateOf(true) }
    var avisoVozLenta by remember { mutableStateOf(!vm.config.voice.tts.avisoKokoroOculto) }
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        vm.startVoiceMode()
        delay(60)
        try {
            foco.requestFocus()
        } catch (_: IllegalStateException) {
            // Si el foco llega tarde, el botón Interrumpir sigue disponible.
        }
    }
    DisposableEffect(Unit) {
        onDispose { vm.stopVoiceMode() }
    }
    val fase = vm.vozFase
    Box(
        Modifier
            .fillMaxSize()
            .background(fondo(fase))
            .focusRequester(foco)
            .focusable()
            .onPreviewKeyEvent { e ->
                val hablando = fase == VozFase.PENSANDO || fase == VozFase.HABLANDO
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && hablando) {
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
            Cabecera(subtitulos) { subtitulos = !subtitulos }
            if (vozLenta(vm) && avisoVozLenta && vm.vozLatenciaMs == null) {
                AvisoVozLenta(
                    vm = vm,
                    onCerrar = { avisoVozLenta = false },
                    onOcultarSiempre = {
                        vm.setAvisoVozLenta(false)
                        avisoVozLenta = false
                    },
                )
            }
            Spacer(Modifier.weight(0.7f))
            if (fase == VozFase.ERROR) {
                PanelError(vm)
            } else {
                Estado(vm, fase)
            }
            Spacer(Modifier.weight(0.5f))
            if (subtitulos) Subtitulos(vm)
            vm.vozLatenciaMs?.let { ms ->
                Text(
                    "Primer audio del turno: ${String.format("%.1f", ms / 1000f)} s",
                    Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(20.dp))
            Controles(vm, fase) {
                vm.comenzarConversacion()
                try {
                    foco.requestFocus()
                } catch (_: IllegalStateException) {
                    // El botón Interrumpir sigue disponible sin foco.
                }
            }
        }
    }
}

@Composable
private fun Cabecera(subtitulos: Boolean, alternarSubtitulos: () -> Unit) {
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
    }
}

/** Kokoro es la voz más natural, pero tarda más en empezar a sonar. */
private fun vozLenta(vm: ChatViewModel): Boolean =
    vm.config.voice.tts.provider == TtsProvider.SHERPA &&
        vm.config.voice.tts.sherpaVoz.startsWith("kokoro")

@Composable
private fun AvisoVozLenta(vm: ChatViewModel, onCerrar: () -> Unit, onOcultarSiempre: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        Modifier.padding(top = 12.dp).widthIn(max = 720.dp),
        color = cs.surfaceContainer,
        shape = RoundedCornerShape(10.dp),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Kokoro tarda ~5 s hasta el primer audio. Una voz Piper responde en ~3 s.",
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            TextButton(onClick = {
                vm.stopVoiceMode()
                vm.abrirCatalogo(ModelCatalogKind.SHERPA)
            }) { Text("Cambiar voz") }
            TextButton(onClick = onOcultarSiempre) { Text("No volver a mostrar") }
            IconButton(onClick = onCerrar, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.Close, "Ocultar aviso", Modifier.size(16.dp), tint = cs.onSurfaceVariant)
            }
        }
    }
}

/** Gatito + estado textual de la conversación. */
@Composable
private fun Estado(vm: ChatViewModel, fase: VozFase) {
    val cs = MaterialTheme.colorScheme
    GatitoAvatar(
        fase = fase,
        animo = vm.vozAnimo,
        nivel = vm.vozNivel,
        modifier = Modifier.size(360.dp),
    )
    Spacer(Modifier.height(10.dp))
    Text(textoFase(fase), style = MaterialTheme.typography.headlineSmall, color = cs.onSurface)
    Spacer(Modifier.height(6.dp))
    Text(
        when (fase) {
            VozFase.ESCUCHANDO -> "Hablá cuando quieras; al callarte respondo."
            VozFase.PENSANDO -> "El modelo está preparando la respuesta."
            VozFase.HABLANDO -> "Hablá o pulsá Interrumpir (Esc) para cortarme."
            VozFase.ERROR -> ""
            VozFase.LISTO -> "El micrófono se abre cuando pulsás Comenzar."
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
private fun Controles(vm: ChatViewModel, fase: VozFase, onComenzar: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (fase == VozFase.LISTO) {
            Button(
                onClick = onComenzar,
                modifier = Modifier.height(48.dp).widthIn(min = 190.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Filled.Mic, null, Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text("Comenzar")
            }
        } else {
            Button(
                onClick = vm::interrumpirVoz,
                enabled = fase == VozFase.PENSANDO || fase == VozFase.HABLANDO,
                modifier = Modifier.height(48.dp).widthIn(min = 190.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Filled.Mic, null, Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text("Interrumpir   Esc")
            }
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
            Icon(Icons.AutoMirrored.Outlined.Logout, null, Modifier.size(18.dp))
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
    VozFase.LISTO -> "Listo para comenzar"
    VozFase.ESCUCHANDO -> "Te escucho…"
    VozFase.PENSANDO -> "Pensando…"
    VozFase.HABLANDO -> "Hablando…"
    VozFase.ERROR -> "Sin conexión de voz"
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
