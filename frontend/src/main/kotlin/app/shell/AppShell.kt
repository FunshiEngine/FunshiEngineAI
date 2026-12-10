package app.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import app.assets.AssetsState
import app.chat.ChatPane
import app.chat.ChatViewModel
import app.chat.LoadingPane
import app.chat.cancelDownload
import app.chat.newChatAndShow
import app.chat.setSidebarCollapsed
import app.core.Screen
import app.screens.ApisPane
import app.screens.AssetsPane
import app.screens.McpPane
import app.screens.ModelsPane
import app.screens.SettingsPane
import app.screens.VoiceModePane
import app.uml.UmlPane
import app.uml.UmlState

/** Estado de la ventana que no es del ViewModel: el foco del buscador. */
class ShellUi {
    val buscador = FocusRequester()

    /** Se incrementa para pedirle el foco al buscador (Ctrl+K). */
    var focoBuscador by mutableStateOf(0)
        private set

    /** Abre la barra si estaba colapsada y pone el foco en el buscador. */
    internal fun buscar(vm: ChatViewModel) {
        if (vm.sidebarCollapsed) vm.setSidebarCollapsed(false)
        focoBuscador++
    }

    /**
     * Atajos globales de la ventana: Ctrl+B barra lateral, Ctrl+N chat nuevo,
     * Ctrl+K buscar chats. Devuelve true si consumió la tecla.
     */
    internal fun atajo(vm: ChatViewModel, e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown || !(e.isCtrlPressed || e.isMetaPressed)) return false
        return when (e.key) {
            Key.B -> { vm.setSidebarCollapsed(!vm.sidebarCollapsed); true }
            Key.N -> { vm.newChatAndShow(); true }
            Key.K -> { buscar(vm); true }
            else -> false
        }
    }
}

/**
 * Raíz de la ventana (P3): barra lateral única a la izquierda y la pantalla
 * activa a la derecha. Reemplaza a `ChatScreen` + `NavigationRail`.
 */
@Composable
fun AppShell(vm: ChatViewModel, shell: ShellUi) {
    val cs = MaterialTheme.colorScheme
    val umlState = remember { UmlState(vm) }
    val assetsState = remember { AssetsState(vm) }
    Row(Modifier.fillMaxSize().background(cs.surface)) {
        Sidebar(vm, shell)
        Column(Modifier.weight(1f).fillMaxHeight()) {
            // Error global: visible en CUALQUIER pantalla.
            if (vm.error.isNotEmpty()) {
                ErrorBanner(vm, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
            }
            // Progreso: mientras se prepara el modelo, o una descarga lanzada
            // desde Modelos aunque el chat ya esté listo.
            if ((!vm.ready || vm.progress != null) && vm.screen == Screen.CHAT) {
                ModelLoadingBanner(vm, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
            }
            when (vm.screen) {
                Screen.CHAT -> ChatPane(vm)
                Screen.VOICE -> VoiceModePane(vm)
                Screen.UML -> UmlPane(vm, umlState)
                Screen.ASSETS -> AssetsPane(vm, assetsState)
                else -> Surface(Modifier.fillMaxSize(), color = cs.surface) {
                    Box(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp)) {
                        when (vm.screen) {
                            Screen.MODELS -> ModelsPane(vm)
                            Screen.APIS -> ApisPane(vm)
                            Screen.MCP -> McpPane(vm)
                            Screen.SETTINGS -> SettingsPane(vm)
                            Screen.LOADING -> LoadingPane(vm)
                            Screen.CHAT, Screen.VOICE, Screen.UML, Screen.ASSETS -> Unit
                        }
                    }
                }
            }
        }
    }
}

/** Banner de error descartable (fallo de descarga, API mal configurada, etc.). */
@Composable
fun ErrorBanner(vm: ChatViewModel, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                vm.error,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                maxLines = 4,
            )
            TextButton(
                onClick = vm::dismissError,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
            ) { Text("Cerrar") }
        }
    }
}

/** Progreso real (fase, porcentaje, barra y MB) en una tarjeta discreta. */
@Composable
fun ModelLoadingBanner(vm: ChatViewModel, modifier: Modifier = Modifier) {
    val p = vm.progress
    val cs = MaterialTheme.colorScheme
    Surface(modifier = modifier.fillMaxWidth(), color = cs.surfaceContainer, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p?.label ?: "Preparando el asistente…", style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
                    Text(vm.status, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 2)
                }
                if (vm.busy && p?.label?.startsWith("Descargando") == true) {
                    OutlinedButton(onClick = vm::cancelDownload) { Text("Cancelar") }
                }
            }
            Spacer(Modifier.height(8.dp))
            val pct = p?.percent
            if (pct != null) {
                LinearProgressIndicator(
                    progress = { pct.coerceIn(0, 100) / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    trackColor = cs.surfaceContainerHighest,
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), trackColor = cs.surfaceContainerHighest)
            }
        }
    }
}
