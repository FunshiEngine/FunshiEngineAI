package app.shell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import app.chat.ChatViewModel
import app.chat.deleteNode
import app.chat.dropOnto
import app.chat.newChat
import app.chat.newFolder
import app.chat.nodeIsFolder
import app.chat.nodeName
import app.chat.openChat
import app.chat.puedeSoltarEn
import app.chat.regenerarTitulo
import app.chat.renameNode
import app.chat.setChatQuery
import app.chat.subtreeCounts
import app.chat.toggleFolder
import app.chat.visibleChatHits
import app.chat.visibleChatRows
import app.core.ChatRow
import app.core.ChatSearchHit
import app.core.Screen
import app.ui.ThemedVerticalScrollbar
import kotlinx.coroutines.delay

// ---------------------------------------------------------------------------
// Árbol de chats de la barra lateral: carpetas, click derecho (o el botón
// "…" al pasar el mouse), renombrar, borrar y arrastrar para ordenar y anidar.
// Con texto en el buscador muestra los chats que coinciden, en lista plana.
// ---------------------------------------------------------------------------

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun ChatTreeList(vm: ChatViewModel, modifier: Modifier = Modifier) {
    val buscando = vm.chatQuery.isNotBlank()
    // chatRows cambia al renombrar o titular: invalida los resultados en vivo.
    val versionFilas = vm.chatRows
    val hits = remember(vm.chatQuery, versionFilas, vm.activeChatId) {
        if (buscando) vm.visibleChatHits() else emptyList()
    }
    val rows = if (buscando) hits.map { it.row } else vm.visibleChatRows()
    val hitPorId = remember(hits) { hits.associateBy { it.row.id } }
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

    // Destino que tendría soltar sobre la fila apuntada: se pinta en la lista
    // y en la ayuda de abajo, así se entiende antes de soltar.
    val filaApuntada = rows.firstOrNull { it.id == hoverId }
    val modoDestino = when {
        draggedId == null || filaApuntada == null -> ModoDestino.NINGUNO
        !vm.puedeSoltarEn(draggedId!!, filaApuntada.id) -> ModoDestino.INVALIDO
        filaApuntada.isFolder -> ModoDestino.DENTRO
        else -> ModoDestino.DESPUES
    }

    // Una carpeta cerrada apuntada durante el arrastre se abre sola a los
    // 650 ms: permite anidar en subcarpetas sin soltar el botón.
    LaunchedEffect(draggedId, hoverId) {
        val id = draggedId ?: return@LaunchedEffect
        val fila = rows.firstOrNull { it.id == hoverId } ?: return@LaunchedEffect
        if (!fila.isFolder || fila.expanded) return@LaunchedEffect
        if (!vm.puedeSoltarEn(id, fila.id)) return@LaunchedEffect
        delay(650)
        vm.toggleFolder(fila.id)
    }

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
                if (buscando) "Sin resultados para «${vm.chatQuery.trim()}»" else "Todavía no hay chats.",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // La selección del teclado (↑/↓) siempre queda a la vista.
        LaunchedEffect(vm.searchSel, vm.chatQuery, rows.size) {
            if (buscando && rows.isNotEmpty()) {
                listState.animateScrollToItem(vm.searchSel.coerceIn(0, rows.lastIndex))
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 8.dp, end = 10.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            itemsIndexed(rows, key = { _, row -> row.id }) { index, row ->
                ChatRowItem(
                    vm = vm,
                    row = row,
                    hit = hitPorId[row.id],
                    seleccionada = buscando && index == vm.searchSel,
                    isDragging = draggedId == row.id,
                    // Qué pasaría al soltar sobre esta fila (sólo con arrastre).
                    destino = if (hoverId == row.id) modoDestino else ModoDestino.NINGUNO,
                    // En la búsqueda no se arrastra: las filas no reflejan el árbol.
                    draggable = !buscando,
                    onClick = {
                        if (buscando) {
                            vm.setChatQuery("")
                            vm.openChat(row.id)
                        } else if (row.isFolder) {
                            vm.toggleFolder(row.id)
                        } else {
                            vm.openChat(row.id)
                        }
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

        // Fantasma del item arrastrado, siguiendo al puntero: ícono + nombre
        // para saber qué se arrastra; el borde lo despega del fondo.
        draggedId?.let { id ->
            val row = rows.firstOrNull { it.id == id } ?: return@let
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .offset {
                        // dragPos y boxOrigin están en coordenadas de raíz: el
                        // offset es respecto del contenedor, no de la fila.
                        IntOffset(
                            (dragPos.x - boxOrigin.x + 8f).toInt(),
                            (dragPos.y - boxOrigin.y + 8f).toInt(),
                        )
                    }
                    .widthIn(max = 220.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (row.isFolder) Icons.Outlined.Folder else Icons.Outlined.ChatBubbleOutline,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(row.name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // Ayuda del destino: dice qué va a pasar si se suelta ahora mismo.
        if (draggedId != null) {
            val texto = when (modoDestino) {
                ModoDestino.NINGUNO ->
                    "Soltá sobre una carpeta para anidar, o sobre un chat para ubicar justo debajo."
                ModoDestino.DENTRO -> "Soltar aquí anida dentro de «${filaApuntada?.name}»"
                ModoDestino.DESPUES -> "Soltar aquí ubica justo debajo de «${filaApuntada?.name}»"
                ModoDestino.INVALIDO -> "Acá no: un árbol no puede anidarse dentro de sí mismo."
            }
            val invalido = modoDestino == ModoDestino.INVALIDO
            Surface(
                color = if (invalido) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.inverseSurface,
                contentColor = if (invalido) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.inverseOnSurface,
                shape = RoundedCornerShape(10.dp),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 8.dp, vertical = 10.dp),
            ) {
                Text(texto, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), fontSize = 11.sp)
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
                        text = { Text("Regenerar título") },
                        onClick = { menuRowId = null; vm.regenerarTitulo(menuRow.id) },
                    )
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

/** Texto con los rangos coincidentes resaltados (búsqueda de chats, P9). */
private fun resaltar(texto: String, rangos: List<IntRange>, color: Color): AnnotatedString =
    buildAnnotatedString {
        append(texto)
        rangos.forEach { r ->
            val ini = r.first.coerceIn(0, texto.length)
            val fin = (r.last + 1).coerceIn(ini, texto.length)
            if (fin > ini) addStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold), ini, fin)
        }
    }

/** Qué pasaría al soltar el nodo arrastrado sobre una fila. */
private enum class ModoDestino { NINGUNO, DENTRO, DESPUES, INVALIDO }

/** Fila del árbol de chats (chat o carpeta). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun ChatRowItem(
    vm: ChatViewModel,
    row: ChatRow,
    hit: ChatSearchHit?,
    seleccionada: Boolean,
    isDragging: Boolean,
    destino: ModoDestino,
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
    // El destino del arrastre manda sobre el resto: "dentro" se pinta como
    // carpeta receptora y "inválido" como prohibido, con borde para que se
    // distinga de la selección normal.
    val bg = when {
        destino == ModoDestino.DENTRO -> cs.primaryContainer
        destino == ModoDestino.INVALIDO -> cs.errorContainer
        seleccionada -> cs.primaryContainer
        activo -> cs.secondaryContainer
        hovered -> cs.surfaceContainerHigh
        else -> Color.Transparent
    }
    val fg = when {
        destino == ModoDestino.DENTRO -> cs.onPrimaryContainer
        destino == ModoDestino.INVALIDO -> cs.onErrorContainer
        seleccionada -> cs.onPrimaryContainer
        activo -> cs.onSecondaryContainer
        else -> cs.onSurface
    }
    val borde = when (destino) {
        ModoDestino.DENTRO -> BorderStroke(1.5.dp, cs.primary)
        ModoDestino.INVALIDO -> BorderStroke(1.5.dp, cs.error)
        else -> null
    }
    // Origen de la fila en coordenadas de raíz: sirve para convertir la
    // posición local del gesto de arrastre a coordenadas globales.
    var origin by remember(row.id) { mutableStateOf(Offset.Zero) }
    var size by remember(row.id) { mutableStateOf(Rect.Zero) }
    Box(
        Modifier
            .fillMaxWidth()
            .height(if (hit != null) 48.dp else 34.dp)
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
            .then(if (borde != null) Modifier.border(borde, RoundedCornerShape(8.dp)) else Modifier)
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .alpha(if (isDragging) 0.35f else 1f),
    ) {
        Row(
            Modifier
                .fillMaxSize()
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
                tint = when {
                    destino == ModoDestino.DENTRO -> cs.onPrimaryContainer
                    destino == ModoDestino.INVALIDO -> cs.onErrorContainer
                    seleccionada -> cs.onPrimaryContainer
                    activo -> cs.onSecondaryContainer
                    else -> cs.onSurfaceVariant
                },
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Atajo(row.name, null) {
                    Text(
                        resaltar(row.name, hit?.nameRanges.orEmpty(), if (seleccionada) cs.onPrimaryContainer else cs.primary),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (activo) FontWeight.Medium else null,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = fg,
                    )
                }
                hit?.snippet?.let { texto ->
                    Text(
                        resaltar(
                            texto,
                            hit.snippetRanges,
                            if (seleccionada) cs.onPrimaryContainer else cs.onSurfaceVariant,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (seleccionada) cs.onPrimaryContainer else cs.onSurfaceVariant,
                    )
                }
            }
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
        // Línea de inserción: soltar acá deja el nodo justo debajo de esta fila.
        if (destino == ModoDestino.DESPUES) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(cs.primary, RoundedCornerShape(1.dp)),
            )
        }
    }
}
