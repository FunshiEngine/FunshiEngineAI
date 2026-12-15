package app.shell

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuOpen
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import app.chat.ChatViewModel
import app.chat.abrirSeleccionBusqueda
import app.chat.moverSeleccionBusqueda
import app.chat.newChatAndShow
import app.chat.newFolder
import app.chat.setChatQuery
import app.chat.setSidebarCollapsed
import app.core.Screen
import llm.config.LlmMode

/** Ancho de la barra lateral expandida y colapsada (sólo iconos). */
private val ANCHO = 264.dp
private val ANCHO_COLAPSADA = 60.dp

/**
 * Barra lateral única (P3): "Nuevo chat", buscador, árbol de chats y navegación.
 * La marca vive en la barra de título de la ventana. Colapsada queda en sólo
 * iconos con tooltip (Ctrl+B), con un punto de estado del motor. Los chats se
 * ven y se abren desde cualquier pantalla.
 */
@Composable
internal fun Sidebar(vm: ChatViewModel, shell: ShellUi) {
    val cs = MaterialTheme.colorScheme
    // Solo se anima el ancho al colapsar/expandir; usar animateContentSize sobre
    // fillMaxHeight animaba la altura en cada pixel al redimensionar la ventana.
    val anchoBarra by animateDpAsState(if (vm.sidebarCollapsed) ANCHO_COLAPSADA else ANCHO)
    Row {
        Column(
            Modifier
                .fillMaxHeight()
                .width(anchoBarra)
                .background(cs.surfaceContainerLow),
        ) {
            if (vm.sidebarCollapsed) Colapsada(vm, shell) else Expandida(vm, shell)
        }
        VerticalDivider(color = cs.outlineVariant)
    }
}

@Composable
private fun ColumnScope.Expandida(vm: ChatViewModel, shell: ShellUi) {
    val cs = MaterialTheme.colorScheme
    // Ctrl+K: el buscador toma el foco (también al venir de la barra colapsada).
    LaunchedEffect(shell.focoBuscador) {
        if (shell.focoBuscador > 0) runCatching { shell.buscador.requestFocus() }
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Atajo("Ocultar barra lateral", "Ctrl+B") {
            IconButton(onClick = { vm.setSidebarCollapsed(true) }) {
                Icon(Icons.AutoMirrored.Filled.MenuOpen, "Ocultar barra lateral", tint = cs.onSurfaceVariant)
            }
        }
    }

    // Nuevo chat: la acción principal de la barra.
    Atajo("Nuevo chat", "Ctrl+N", Modifier.padding(horizontal = 12.dp)) {
        OutlinedButton(
            onClick = vm::newChatAndShow,
            enabled = !vm.busy,
            modifier = Modifier.fillMaxWidth().height(38.dp),
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 12.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.onSurface),
        ) {
            Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Nuevo chat", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        }
    }
    Spacer(Modifier.height(8.dp))
    Buscador(vm, shell.buscador, Modifier.padding(horizontal = 12.dp))
    Spacer(Modifier.height(12.dp))

    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (vm.chatQuery.isBlank()) "CHATS" else "RESULTADOS",
            Modifier.weight(1f),
            style = MaterialTheme.typography.labelSmall,
            color = cs.onSurfaceVariant,
        )
        Atajo("Nueva carpeta", null) {
            IconButton(onClick = { vm.newFolder(null) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Outlined.CreateNewFolder, "Nueva carpeta", Modifier.size(16.dp), tint = cs.onSurfaceVariant)
            }
        }
    }
    Spacer(Modifier.height(4.dp))
    ChatTreeList(vm, Modifier.weight(1f).fillMaxWidth())

    HorizontalDivider(color = cs.outlineVariant)
    Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        NAVEGACION.forEach { n ->
            NavItem(n.icono, n.titulo, vm.screen == n.screen) { vm.go(n.screen) }
        }
    }
}

@Composable
private fun ColumnScope.Colapsada(vm: ChatViewModel, shell: ShellUi) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxHeight().fillMaxWidth().padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Atajo("Mostrar barra lateral", "Ctrl+B") {
            IconButton(onClick = { vm.setSidebarCollapsed(false) }) {
                Icon(Icons.Default.Menu, "Mostrar barra lateral", tint = cs.onSurfaceVariant)
            }
        }
        Atajo("Nuevo chat", "Ctrl+N") {
            IconButton(onClick = vm::newChatAndShow, enabled = !vm.busy) {
                Icon(Icons.Outlined.Add, "Nuevo chat", tint = cs.onSurface)
            }
        }
        Atajo("Buscar chats", "Ctrl+K") {
            IconButton(onClick = { shell.buscar(vm) }) {
                Icon(Icons.Outlined.Search, "Buscar chats", tint = cs.onSurfaceVariant)
            }
        }
        Spacer(Modifier.weight(1f))
        NAVEGACION.forEach { n ->
            Atajo(n.titulo, null) {
                val sel = vm.screen == n.screen
                IconButton(
                    onClick = { vm.go(n.screen) },
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = if (sel) cs.secondaryContainer else Color.Transparent,
                        contentColor = if (sel) cs.onSecondaryContainer else cs.onSurfaceVariant,
                    ),
                ) { Icon(n.icono, n.titulo) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Atajo(resumenMotor(vm), null) { PuntoEstado(vm) }
        Spacer(Modifier.height(4.dp))
    }
}

/** Entrada de la navegación inferior. */
private data class Destino(val screen: Screen, val titulo: String, val icono: ImageVector)

private val NAVEGACION = listOf(
    Destino(Screen.VOICE, "Modo voz", Icons.Outlined.RecordVoiceOver),
    Destino(Screen.UML, "Diagramas UML", Icons.Outlined.AccountTree),
    Destino(Screen.ASSETS, "Assets", Icons.Outlined.Widgets),
    Destino(Screen.MODELS, "Modelos", Icons.Outlined.Inventory2),
    Destino(Screen.APIS, "Motor y proveedores", Icons.Outlined.Key),
    Destino(Screen.MCP, "MCP", Icons.Outlined.Hub),
    Destino(Screen.SETTINGS, "Ajustes", Icons.Outlined.Settings),
)

/** Fila de navegación: icono + texto; la activa con fondo redondeado. */
@Composable
internal fun NavItem(icono: ImageVector, titulo: String, seleccionado: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val bg = when {
        seleccionado -> cs.secondaryContainer
        hovered -> cs.surfaceContainerHigh
        else -> Color.Transparent
    }
    val fg = if (seleccionado) cs.onSecondaryContainer else cs.onSurface
    Row(
        Modifier
            .fillMaxWidth()
            .height(38.dp)
            .background(bg, RoundedCornerShape(10.dp))
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icono, null, Modifier.size(18.dp), tint = if (seleccionado) fg else cs.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(
            titulo,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (seleccionado) FontWeight.Medium else null,
            color = fg,
            maxLines = 1,
        )
    }
}

/** Buscador compacto de chats (Esc lo vacía). */
@Composable
private fun Buscador(vm: ChatViewModel, focus: FocusRequester, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .height(36.dp)
            .background(cs.surfaceContainerHigh, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, null, Modifier.size(16.dp), tint = cs.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (vm.chatQuery.isEmpty()) {
                Text("Buscar chats  (Ctrl+K)", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
            BasicTextField(
                value = vm.chatQuery,
                onValueChange = vm::setChatQuery,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = cs.onSurface),
                cursorBrush = SolidColor(cs.primary),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when {
                        e.key == Key.Escape && vm.chatQuery.isNotEmpty() -> {
                            vm.setChatQuery(""); true
                        }
                        e.key == Key.DirectionDown && vm.chatQuery.isNotBlank() -> {
                            vm.moverSeleccionBusqueda(1); true
                        }
                        e.key == Key.DirectionUp && vm.chatQuery.isNotBlank() -> {
                            vm.moverSeleccionBusqueda(-1); true
                        }
                        e.key == Key.Enter && vm.chatQuery.isNotBlank() -> {
                            vm.abrirSeleccionBusqueda(); true
                        }
                        else -> false
                    }
                },
            )
        }
        if (vm.chatQuery.isNotEmpty()) {
            IconButton(onClick = { vm.setChatQuery("") }, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Default.Close, "Limpiar búsqueda", Modifier.size(14.dp), tint = cs.onSurfaceVariant)
            }
        }
    }
}

/** Punto de color con el estado del motor. */
@Composable
private fun PuntoEstado(vm: ChatViewModel) {
    Box(Modifier.padding(8.dp).size(9.dp).background(colorEstado(vm), CircleShape))
}

@Composable
private fun colorEstado(vm: ChatViewModel): Color = when {
    vm.error.isNotEmpty() -> MaterialTheme.colorScheme.error
    !vm.ready -> Color(0xFFE0A030)
    else -> Color(0xFF3FB950)
}

/** "Listo · local · phi-4-mini" (o la API activa). */
internal fun resumenMotor(vm: ChatViewModel): String {
    val l = vm.config.llm
    val estado = when {
        vm.error.isNotEmpty() -> "Con error"
        !vm.ready -> "Preparando"
        // `busy` también marca descargas: con progreso en curso no está respondiendo.
        vm.progress != null -> "Descargando"
        vm.busy -> "Respondiendo"
        else -> "Listo"
    }
    val donde = if (l.mode == LlmMode.REMOTE) {
        l.apiPresets.firstOrNull { it.id == l.activeApiId }?.label ?: "API remota"
    } else "local · ${l.localModelLabel()}"
    // P4: si el motor local entiende imágenes, se dice.
    val vision = if (l.mode == LlmMode.LOCAL && l.hfMmproj.isNotBlank()) " · visión" else ""
    return "$estado · $donde$vision"
}

/** Tooltip con el nombre de la acción y su atajo de teclado. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Atajo(titulo: String, atajo: String?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    TooltipArea(
        tooltip = {
            Surface(
                color = MaterialTheme.colorScheme.inverseSurface,
                shape = RoundedCornerShape(6.dp),
                shadowElevation = 2.dp,
            ) {
                Text(
                    if (atajo != null) "$titulo   $atajo" else titulo,
                    Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                )
            }
        },
        modifier = modifier,
        delayMillis = 500,
        tooltipPlacement = TooltipPlacement.CursorPoint(offset = DpOffset(0.dp, 18.dp)),
    ) { content() }
}
