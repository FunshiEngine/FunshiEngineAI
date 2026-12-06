package app.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import app.chat.ChatViewModel
import app.chat.deleteNode
import app.chat.dropOnto
import app.chat.newChat
import app.chat.newFolder
import app.chat.nodeIsFolder
import app.chat.nodeName
import app.chat.openChat
import app.chat.renameNode
import app.chat.subtreeCounts
import app.chat.toggleFolder
import app.chat.visibleChatRows
import app.core.ChatRow
import app.core.Screen
import app.ui.ThemedVerticalScrollbar

// ---------------------------------------------------------------------------
// Árbol de chats de la barra lateral: carpetas, click derecho (o el botón
// "…" al pasar el mouse), renombrar, borrar y arrastrar para ordenar y anidar.
// Con texto en el buscador muestra los chats que coinciden, en lista plana.
// ---------------------------------------------------------------------------

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun ChatTreeList(vm: ChatViewModel, modifier: Modifier = Modifier) {
    val rows = vm.visibleChatRows()
    val buscando = vm.chatQuery.isNotBlank()
    /** Menú de click derecho: sobre qué fila (null = sobre el fondo vacío). */
    var menuRowId by remember { mutableStateOf<String?>(null) }
    var menuOnEmpty by remember { mutableStateOf(false) }
    var menuOffset by remember { mutableStateOf(Offset.Zero) }

    /** Diálogo de renombrar. */
    var renameId by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }

    /** Diálogo de borrado con confirmación. */
    var deleteId by remember { mutableStateOf<String?>(null) }

    /** Arrastre en curso. */
    var draggedId by remember { mutableStateOf<String?>(null) }
    var hoverId by remember { mutableStateOf<String?>(null) }

    // Arrastre manual: cada fila publica sus límites (en coordenadas de raíz)
    // y el puntero arrastrado se hit-testea contra ellos para saber dónde
    // soltar. boxOrigin es el origen del sidebar para convertir posiciones.
    val rowBounds = remember { mutableStateMapOf<String, Rect>() }
    var boxOrigin by remember { mutableStateOf(Offset.Zero) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }

    fun openMenu(rowId: String?, pos: Offset) {
        menuRowId = rowId
        menuOnEmpty = rowId == null
        menuOffset = pos
    }

    fun hoverTargetAt(pos: Offset): String? =
        rows.firstOrNull {
            it.id != draggedId && rowBounds[it.id]?.contains(pos) == true
        }?.id

    Box(
        modifier
            .onGloballyPositioned { boxOrigin = it.positionInRoot() }
            // Click derecho sobre el FONDO vacío: sólo si el punto NO cayó
            // sobre una fila (las filas abren su propio menú y pisan este).
            .onPointerEvent(PointerEventType.Press) { e ->
                if (e.button != PointerButton.Secondary) return@onPointerEvent
                val posRoot = e.changes.first().position + boxOrigin
                val overRow = rows.any { rowBounds[it.id]?.contains(posRoot) == true }
                if (!overRow) openMenu(null, e.changes.first().position)
            },
    ) {
        val listState = rememberLazyListState()

        if (rows.isEmpty()) {
            Text(
                if (buscando) "Ningún chat coincide con \"${vm.chatQuery.trim()}\"." else "Todavía no hay chats.",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 8.dp, end = 10.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            items(rows, key = { it.id }) { row ->
                ChatRowItem(
                    vm = vm,
                    row = row,
                    isDragging = draggedId == row.id,
                    isHover = hoverId == row.id && draggedId != null && draggedId != row.id,
                    // En la búsqueda no se arrastra: las filas no reflejan el árbol.
                    draggable = !buscando,
                    onClick = {
                        if (row.isFolder) vm.toggleFolder(row.id) else vm.openChat(row.id)
                    },
                    onContextMenu = { posRoot -> openMenu(row.id, posRoot - boxOrigin) },
                    onBounds = { rect -> rowBounds[row.id] = rect },
                    onDragStart = { pos ->
                        draggedId = row.id
                        dragPos = pos
                        hoverId = null
                    },
                    onDragMove = { pos ->
                        dragPos = pos
                        hoverId = hoverTargetAt(pos)
                    },
                    onDragEnd = {
                        val id = draggedId
                        val target = hoverId
                        if (id != null && target != null) {
                            val intoFolder = rows
                                .firstOrNull { it.id == target }?.isFolder == true
                            vm.dropOnto(id, target, intoFolder)
                        }
                        draggedId = null
                        hoverId = null
                    },
                    onDragCancel = { draggedId = null; hoverId = null },
                )
            }
        }

        // Barra de desplazamiento de la lista de chats (visible con muchos chats).
        ThemedVerticalScrollbar(
            adapter = rememberScrollbarAdapter(listState),
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
        )

        // Fantasma del item arrastrado, siguiendo al puntero.
        draggedId?.let { id ->
            val row = rows.firstOrNull { it.id == id } ?: return@let
            val start = rowBounds[id]?.topLeft ?: Offset.Zero
            Box(
                Modifier
                    .offset {
                        IntOffset(
                            (dragPos.x - start.x + 8f).toInt(),
                            (dragPos.y - start.y + 8f).toInt(),
                        )
                    }
                    .background(
                        MaterialTheme.colorScheme.primaryContainer,
                        RoundedCornerShape(8.dp),
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(row.name, fontSize = 12.sp, maxLines = 1)
            }
        }

        // Menú contextual (sobre un item o sobre el fondo).
        val menuRow = rows.firstOrNull { it.id == menuRowId }
        // Ancla de 1 dp en el punto del clic: el menú se abre ahí mismo (con
        // la lista entera como ancla se abría arriba, lejos de la fila).
        Box(
            Modifier.offset {
                IntOffset(menuOffset.x.toInt(), menuOffset.y.toInt())
            }.size(1.dp),
        ) {
        DropdownMenu(
            expanded = menuRowId != null || menuOnEmpty,
            onDismissRequest = { menuRowId = null; menuOnEmpty = false },
        ) {
            when {
                menuRow == null && menuOnEmpty -> {
                    DropdownMenuItem(
                        text = { Text("Nuevo chat") },
                        onClick = { menuOnEmpty = false; vm.newChat(null) },
                    )
                    DropdownMenuItem(
                        text = { Text("Nueva carpeta") },
                        onClick = { menuOnEmpty = false; vm.newFolder(null) },
                    )
                }

                menuRow != null && menuRow.isFolder -> {
                    DropdownMenuItem(
                        text = { Text("Nuevo chat aquí") },
                        onClick = { menuRowId = null; vm.newChat(menuRow.id) },
                    )
                    DropdownMenuItem(
                        text = { Text("Nueva carpeta aquí") },
                        onClick = { menuRowId = null; vm.newFolder(menuRow.id) },
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Renombrar") },
                        onClick = { renameText = vm.nodeName(menuRow.id); renameId = menuRow.id; menuRowId = null },
                    )
                    DropdownMenuItem(
                        text = { Text("Borrar") },
                        onClick = { deleteId = menuRow.id; menuRowId = null },
                    )
                }

                menuRow != null -> {
                    DropdownMenuItem(
                        text = { Text("Renombrar") },
                        onClick = { renameText = vm.nodeName(menuRow.id); renameId = menuRow.id; menuRowId = null },
                    )
                    DropdownMenuItem(
                        text = { Text("Borrar") },
                        onClick = { deleteId = menuRow.id; menuRowId = null },
                    )
                }
            }
        }

        }

        // Diálogo de renombrar (chats y carpetas).
        renameId?.let { id ->
            AlertDialog(
                onDismissRequest = { renameId = null },
                title = { Text(if (vm.nodeIsFolder(id)) "Renombrar carpeta" else "Renombrar chat") },
                text = {
                    OutlinedTextField(
                        value = renameText,
                        onValueChange = { renameText = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { vm.renameNode(id, renameText); renameId = null },
                        enabled = renameText.isNotBlank(),
                    ) { Text("Guardar") }
                },
                dismissButton = { OutlinedButton(onClick = { renameId = null }) { Text("Cancelar") } },
            )
        }

        // Diálogo de borrado: para carpetas con contenido pide confirmación.
        deleteId?.let { id ->
            val isFolder = vm.nodeIsFolder(id)
            val name = vm.nodeName(id)
            val (chats, folders) = vm.subtreeCounts(id)
            AlertDialog(
                onDismissRequest = { deleteId = null },
                title = { Text(if (isFolder) "Borrar carpeta" else "Borrar chat") },
                text = {
                    Text(
                        if (isFolder) {
                            "La carpeta \"$name\" contiene $chats chat(s) y " +
                                "${folders - 1} carpeta(s). Se eliminará todo su contenido. ¿Continuar?"
                        } else {
                            "¿Borrar el chat \"$name\"?"
                        }
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { vm.deleteNode(id); deleteId = null },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) { Text("Borrar") }
                },
                dismissButton = { OutlinedButton(onClick = { deleteId = null }) { Text("Cancelar") } },
            )
        }
    }
}

/** Fila del árbol de chats (chat o carpeta). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun ChatRowItem(
    vm: ChatViewModel,
    row: ChatRow,
    isDragging: Boolean,
    isHover: Boolean,
    draggable: Boolean,
    onClick: () -> Unit,
    onContextMenu: (Offset) -> Unit,
    onBounds: (Rect) -> Unit,
    onDragStart: (Offset) -> Unit,
    onDragMove: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    // Fuera de la pantalla del chat nada queda marcado: la opción enfocada de
    // la navegación es la única resaltada (evita dos selecciones a la vez).
    val activo = row.active && vm.screen == Screen.CHAT
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // Seleccionado: fondo tenue del acento con texto de contraste pleno
    // (antes era violeta sobre violeta y no se leía).
    val bg = when {
        activo -> cs.secondaryContainer
        isHover -> cs.secondaryContainer.copy(alpha = 0.6f)
        hovered -> cs.surfaceContainerHigh
        else -> Color.Transparent
    }
    val fg = if (activo) cs.onSecondaryContainer else cs.onSurface
    // Origen de la fila en coordenadas de raíz: sirve para convertir la
    // posición local del gesto de arrastre a coordenadas globales.
    var origin by remember(row.id) { mutableStateOf(Offset.Zero) }
    var size by remember(row.id) { mutableStateOf(Rect.Zero) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(34.dp)
            .onGloballyPositioned { coords ->
                val r = coords.boundsInRoot()
                origin = r.topLeft
                size = r
                onBounds(r)
            }
            .onPointerEvent(PointerEventType.Press) { e ->
                if (e.button == PointerButton.Secondary) {
                    // En coordenadas de raíz, para que la lista las convierta.
                    onContextMenu(origin + e.changes.first().position)
                }
            }
            .then(
                if (draggable) Modifier.pointerInput(row.id) {
                    detectDragGestures(
                        onDragStart = { offset -> onDragStart(origin + offset) },
                        onDrag = { change, _ -> onDragMove(origin + change.position) },
                        onDragEnd = { onDragEnd() },
                        onDragCancel = { onDragCancel() },
                    )
                } else Modifier
            )
            .background(bg, RoundedCornerShape(8.dp))
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .alpha(if (isDragging) 0.35f else 1f)
            .padding(start = 8.dp + 16.dp * row.depth, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val icono = when {
            !row.isFolder -> Icons.Outlined.ChatBubbleOutline
            row.expanded -> Icons.Outlined.FolderOpen
            else -> Icons.Outlined.Folder
        }
        if (row.isFolder) {
            Icon(
                if (row.expanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = cs.onSurfaceVariant,
            )
            Spacer(Modifier.width(2.dp))
        }
        Icon(
            icono,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = if (activo) cs.onSecondaryContainer else cs.onSurfaceVariant,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            row.name,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (activo) androidx.compose.ui.text.font.FontWeight.Medium else null,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = fg,
        )
        // Acciones al pasar el mouse: el mismo menú que el click derecho.
        if (hovered || activo) {
            IconButton(
                onClick = { onContextMenu(Offset(size.right - 8f, size.bottom)) },
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    Icons.Default.MoreHoriz,
                    contentDescription = "Opciones",
                    modifier = Modifier.size(16.dp),
                    tint = if (activo) cs.onSecondaryContainer else cs.onSurfaceVariant,
                )
            }
        }
    }
}
