package app.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Refresh
import app.ui.ThemedVerticalScrollbar
import app.shell.Atajo

/** Pixeles "de más" al hacer scroll-to-bottom: el último mensaje suele ser más alto que el viewport. */
private const val SCROLL_PX_TO_END = 1_000_000f

/** Chat activo: cabecera, mensajes, redactor y estado (la lista de chats vive en la barra lateral). */
@Composable
fun ChatPane(vm: ChatViewModel) {
    val listState = rememberLazyListState()
    val scrollbarAdapter = rememberStableChatScrollbarAdapter(listState, vm.activeChatId)
    val focusRequester = remember { FocusRequester() }
    val clipboard = LocalClipboardManager.current
    /** Índice del mensaje de usuario que se está editando (-1 = ninguno). */
    var editingIndex by remember { mutableStateOf(-1) }
    var editText by remember { mutableStateOf("") }

    /**
     * ¿Seguir el pie del chat mientras la IA escribe? El flag sólo cambia cuando
     * la POSICIÓN de scroll se mueve (scroll del usuario o nuestro): NO cuando el
     * último mensaje crece. Con el chequeo anterior («último ítem a la vista») una
     * respuesta más alta que el viewport mantenía el flag en true y cada token
     * arrastraba al usuario al fondo: era imposible leer una respuesta larga
     * mientras se escribía.
     */
    val followToBottom = remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        var prev = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collect { pos ->
            if (pos != prev) {
                val subio = pos.first < prev.first ||
                    (pos.first == prev.first && pos.second < prev.second)
                // Subió = dejó de seguir; bajó = sólo sigue si llegó al pie real.
                followToBottom.value = if (subio) false else !listState.canScrollForward
                prev = pos
            }
        }
    }

    /**
     * Baja hasta el final real de la lista (el último mensaje puede ser más
     * alto que el viewport). Usa el índice de los DATOS (vm.messages), no el
     * de layoutInfo: justo después de enviar, layoutInfo todavía no midió los
     * mensajes nuevos y apuntaba al final VIEJO de la conversación.
     */
    suspend fun scrollToBottom() {
        val last = vm.messages.lastIndex
        if (last < 0) return
        listState.scrollToItem(last)
        listState.scroll { scrollBy(SCROLL_PX_TO_END) }
    }

    // Al entrar al chat, al llegar un mensaje nuevo o al crecer el último durante
    // el streaming: baja hasta el final sin recomponer ChatPane en cada token.
    LaunchedEffect(listState, vm.activeChatId) {
        var ultimoConteo = -1
        snapshotFlow { vm.messages.size to (vm.messages.lastOrNull()?.text?.length ?: 0) }
            .collect { (conteo, _) ->
                if (conteo == 0) {
                    ultimoConteo = 0
                    return@collect
                }
                val cambioConteo = conteo != ultimoConteo
                ultimoConteo = conteo
                if (cambioConteo || followToBottom.value) {
                    scrollToBottom()
                }
            }
    }

    // Arrastrar imágenes sobre el chat las adjunta (P4).
    val soltando = remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .soltarImagenes(vm, soltando)
            .then(
                if (soltando.value) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                else Modifier
            ),
    ) {
        ChatTopBar(vm)
        if (!vm.ready) LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))

        // Estado del micrófono y del chat por voz (V1).
        VoiceBar(vm)

        // Mensajes: weight(1f) deja SIEMPRE espacio para la barra de envío.
        val estaVacio by remember { derivedStateOf { vm.messages.isEmpty() } }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (estaVacio) {
                EstadoVacio(vm, focusRequester)
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 20.dp, bottom = 20.dp, start = 24.dp, end = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                itemsIndexed(
                    items = vm.messages,
                    key = { index, m -> "${vm.activeChatId}:$index:${m.role}" },
                ) { index, m ->
                    // Columna de lectura centrada y con ancho máximo: en
                    // pantallas anchas las líneas no se vuelven ilegibles.
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        Box(Modifier.widthIn(max = ANCHO_LECTURA).fillMaxWidth()) {
                            val esUltimoMensaje = index == vm.messages.lastIndex
                            val generandoEste = m.role == "assistant" && esUltimoMensaje && (vm.busy || vm.queued)
                            MessageBubble(
                                m = m,
                                editable = !vm.busy && !vm.queued &&
                                    m.role == "user" && m.text.isNotBlank() && m.text != "…",
                                editableNow = editingIndex == index,
                                editText = editText,
                                onEditTextChange = { editText = it },
                                onEdit = {
                                    editingIndex = index
                                    editText = m.text
                                },
                                onCancelEdit = { editingIndex = -1 },
                                onSaveEdit = {
                                    vm.editAndResend(index, editText)
                                    editingIndex = -1
                                },
                                onDelete = { vm.deleteMessage(index) },
                                // Copiar: útil sobre todo en la respuesta de la IA.
                                onCopy = { clipboard.setText(AnnotatedString(m.text)) },
                                // Reiniciar: sólo sobre la última respuesta entregada.
                                onRegenerate = if (
                                    m.role == "assistant" && esUltimoMensaje &&
                                    !vm.busy && !vm.queued && m.text.isNotBlank() && m.text != "…"
                                ) {
                                    { vm.regenerate(index) }
                                } else null,
                                // Leer la respuesta con el motor de locución.
                                onSpeak = if (
                                    m.role == "assistant" && !generandoEste && m.text.isNotBlank() && m.text != "…"
                                ) {
                                    { vm.leerEnVozAlta(m.text) }
                                } else null,
                                onOpenUml = if (m.role == "assistant") {
                                    { codigo, lenguaje -> vm.abrirEnUml(codigo, lenguaje) }
                                } else null,
                                esUltimo = esUltimoMensaje,
                                generando = generandoEste,
                                estadoGeneracion = if (generandoEste) vm.estadoGeneracion else "",
                            )
                        }
                    }
                }
            }
            ThemedVerticalScrollbar(
                adapter = scrollbarAdapter,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            )
        }

        // Redactor (con el mismo ancho que la lectura) y línea de estado.
        Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = ANCHO_LECTURA).fillMaxWidth()) {
                ComposerBar(vm, focusRequester)
                LineaEstado(vm)
            }
        }
    }

    // Diálogo de permiso: el modelo pide una herramienta sensible (F3).
    PermissionDialog(vm)
}

/** Ancho máximo de la columna de lectura (mensajes y redactor). */
private val ANCHO_LECTURA = 860.dp

/**
 * Cabecera del chat: título (doble clic o lápiz para renombrar), modo
 * General/Docs y el menú ⋮ (reindexar, permisos concedidos).
 */
@Composable
private fun ChatTopBar(vm: ChatViewModel) {
    val cs = MaterialTheme.colorScheme
    var renombrando by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    // El nombre vive en el árbol (no es estado de Compose): chatRows cambia
    // cuando se renombra o el LLM titula, y esta llave fuerza el repintado.
    val titulo = remember(vm.chatRows, vm.activeChatId) {
        vm.nodeName(vm.activeChatId).ifBlank { "Chat nuevo" }
    }
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(start = 24.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Atajo(
                titulo,
                if (vm.chatAutoName()) "Título automático · se puede editar" else null,
                Modifier.weight(1f, fill = false),
            ) {
                Text(
                    titulo,
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = { renombrando = true }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.Edit, "Renombrar chat", Modifier.size(16.dp), tint = cs.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(12.dp))
        ChatModeToggle(vm)
        Spacer(Modifier.width(8.dp))
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Default.MoreVert, "Más opciones", tint = cs.onSurfaceVariant)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Regenerar título") },
                    leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                    enabled = vm.ready && !vm.busy && vm.messages.any { it.role == "user" },
                    onClick = { menu = false; vm.regenerarTitulo() },
                )
                DropdownMenuItem(
                    text = { Text("Reindexar documentación") },
                    leadingIcon = { Icon(Icons.Outlined.Refresh, null) },
                    enabled = vm.ready && !vm.busy,
                    onClick = { menu = false; vm.reindex() },
                )
                HorizontalDivider()
                val concedidos = vm.grantedCategories(vm.activeChatId).sortedBy { it.ordinal }
                DropdownMenuItem(
                    text = {
                        Text(
                            if (concedidos.isEmpty()) "Permisos de este chat: ninguno" else "Permisos de este chat",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    enabled = false,
                    onClick = {},
                )
                concedidos.forEach { cat ->
                    DropdownMenuItem(
                        text = { Text("Quitar permiso: ${cat.label}") },
                        leadingIcon = { Icon(Icons.Outlined.LockOpen, null) },
                        onClick = { menu = false; vm.revokeCategory(vm.activeChatId, cat) },
                    )
                }
            }
        }
    }
    HorizontalDivider(color = cs.outlineVariant)

    if (renombrando) {
        var texto by remember { mutableStateOf(titulo) }
        AlertDialog(
            onDismissRequest = { renombrando = false },
            title = { Text("Renombrar chat") },
            text = {
                OutlinedTextField(value = texto, onValueChange = { texto = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                Button(
                    onClick = { vm.renameNode(vm.activeChatId, texto); renombrando = false },
                    enabled = texto.isNotBlank(),
                ) { Text("Guardar") }
            },
            dismissButton = { OutlinedButton(onClick = { renombrando = false }) { Text("Cancelar") } },
        )
    }
}

/** Línea discreta bajo el redactor: estado del motor y permisos del chat. */
@Composable
private fun LineaEstado(vm: ChatViewModel) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (vm.busy || !vm.ready) vm.status else app.shell.resumenMotor(vm),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            "Permisos: ${vm.grantedCategoriesLabel()}",
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** Chat sin mensajes: saludo y sugerencias que llenan el redactor. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.EstadoVacio(vm: ChatViewModel, focus: FocusRequester) {
    val cs = MaterialTheme.colorScheme
    val sugerencias = if (vm.chatMode == "DOCS") {
        listOf(
            "¿Qué temas cubre la documentación?",
            "Resumí la arquitectura del proyecto",
            "¿Cómo se configura un proveedor de API?",
        )
    } else {
        listOf(
            "Explicame un concepto paso a paso",
            "Revisá este código y sugerí mejoras",
            "Escribí un borrador de correo",
            "/help",
        )
    }
    Column(
        Modifier.align(Alignment.Center).widthIn(max = 560.dp).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Hola, soy ${vm.nombreAsistente()}. ¿En qué te ayudo?",
            style = MaterialTheme.typography.headlineSmall,
            color = cs.onSurface,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (vm.chatMode == "DOCS") "Modo Docs: las respuestas citan la documentación indexada."
            else "Modo General. Cambiá a Docs arriba para preguntar sobre la documentación.",
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            sugerencias.forEach { s ->
                SuggestionChip(
                    onClick = {
                        vm.setComposerInput(s)
                        runCatching { focus.requestFocus() }
                    },
                    label = { Text(s) },
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Toggle de modo del chat: General / Documentación.
// ---------------------------------------------------------------------------

@Composable
private fun ChatModeToggle(vm: ChatViewModel) {
    val isGeneral = vm.chatMode != "DOCS"
    Row(
        Modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ModeChip("General", selected = isGeneral) { vm.changeChatMode("GENERAL") }
        ModeChip("Docs", selected = !isGeneral) { vm.changeChatMode("DOCS") }
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .background(if (selected) cs.surface else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) cs.onSurface else cs.onSurfaceVariant,
        )
    }
}
