package app.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.core.ChatNode
import app.core.ChatRow
import app.core.ChatSearchHit
import app.core.ChatTree
import app.core.Screen
import app.core.UiDocsFile
import app.core.UiMessage
import app.core.UiProgress
import app.core.UiToolCall
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.*
import llm.api.OpenAiCompatibleGateway
import llm.catalog.HfGgufFile
import llm.catalog.HfRepoHit
import llm.catalog.HuggingFaceDownloader
import llm.catalog.ModelEntry
import llm.catalog.ModelManager
import llm.catalog.ModelOpProgress
import llm.config.ApiPreset
import llm.config.ChatMessage
import llm.config.LlmMode
import llm.config.ModelPreset
import llm.error.LlmException
import llm.service.LlmService
import rag.agent.AgentEvent
import rag.agent.AgentLoop
import rag.agent.ToolContext
import rag.agent.ToolRegistry
import rag.agent.tools.GetTimeTool
import rag.config.AppConfig
import rag.config.AppPaths
import rag.config.ColorProfile
import rag.engine.RagEngine
import rag.retrieval.KnowledgeBase
import rag.store.ChatStore
import rag.store.StoredMessage
import rag.store.StoredToolCall

/**
 * Biblioteca de chats: árbol de carpetas y persistencia.
 *
 * Operaciones sobre el árbol de chats (crear, renombrar, mover, borrar) y su
 * guardado en `config/chats.json`. Son funciones de extensión sobre el
 * ViewModel, que sigue siendo el dueño del estado.
 */
// ---- árbol de chats/carpetas ----

/** Recalcula las filas visibles del sidebar a partir del árbol. */
internal fun ChatViewModel.refreshRows() {
    chatRows = tree.flatten(expandedIds, activeChatId)
}

/** Guarda el árbol completo en disco, en segundo plano y juntando guardados seguidos. */
internal fun ChatViewModel.persistTree() {
    ChatStore.saveLater(tree.toStored())
}

/** Guarda los mensajes del chat activo en el árbol y en disco. */
internal fun ChatViewModel.persistActiveChat() {
    val chat = tree.nodeOf(activeChatId) as? ChatNode.Chat ?: return
    val stored = messages
        .filter { (it.text.isNotBlank() || it.images.isNotEmpty()) && it.text != "…" }
        .map { ChatMessages.toStored(it) }
    // El nombre sigue derivándose del primer mensaje sólo si el usuario
    // nunca lo renombró a mano. El LLM puede refinarlo después (ChatTitle).
    if (chat.autoName) {
        stored.firstOrNull { it.role == "user" }
            ?.text
            ?.let(::tituloHeuristico)
            ?.let { if (it != "Chat nuevo") chat.name = it }
    }
    chat.messages = stored
    persistTree()
    refreshRows()
}

/** Crea un chat nuevo bajo [parentId] (null = raíz) y lo deja activo. */
internal fun ChatViewModel.newChat(parentId: String? = null) {
    persistActiveChat()
    val id = newChatId()
    tree.addChild(parentId, ChatNode.Chat(id, "Chat nuevo"))
    activeChatId = id
    messages = emptyList()
    error = ""
    testResult = ""
    persistTree()
    refreshRows()
}

/** Crea una carpeta nueva bajo [parentId] (null = raíz) y la deja expandida. */
internal fun ChatViewModel.newFolder(parentId: String? = null) {
    persistActiveChat()
    val id = newChatId()
    tree.addChild(parentId, ChatNode.Folder(id, "Carpeta nueva"))
    expandedIds = expandedIds + id
    persistTree()
    refreshRows()
}

/** Alterna el expandido/colapsado de la carpeta [id]. */
internal fun ChatViewModel.toggleFolder(id: String) {
    expandedIds = if (id in expandedIds) expandedIds - id else expandedIds + id
    refreshRows()
}

/**
 * Renombra un chat o carpeta. El chat renombrado deja de auto-titularse
 * por el primer mensaje.
 */
internal fun ChatViewModel.renameNode(id: String, newName: String) {
    val n = newName.trim()
    if (n.isEmpty()) return
    val node = tree.nodeOf(id) ?: return
    node.name = n
    if (node is ChatNode.Chat) node.autoName = false
    persistTree()
    refreshRows()
}

/** ¿El nodo [id] (o su subárbol) contiene al chat activo? */
internal fun ChatViewModel.containsActive(id: String): Boolean =
    activeChatId == id || tree.isSelfOrDescendant(activeChatId, id)

/** Mueve el nodo [id] dentro del árbol (drag & drop). */
internal fun ChatViewModel.moveNode(id: String, newParentId: String?, index: Int) {
    if (id == newParentId || (newParentId != null && tree.isSelfOrDescendant(newParentId, id))) {
        error = "No podés soltar una carpeta dentro de sí misma."
        return
    }
    tree.move(id, newParentId, index)
    persistTree()
    refreshRows()
}

/**
 * Suelta el nodo [draggedId] sobre [targetId]: si el destino es una carpeta
 * entra al FINAL de esa carpeta (y se expande); si es un chat, queda justo
 * después de él en el mismo nivel. Soltar sobre el propio nodo o su rama no
 * hace nada: mover un padre dentro de un hijo corrompería el árbol.
 */
internal fun ChatViewModel.dropOnto(draggedId: String, targetId: String, intoFolder: Boolean) {
    if (busy || !puedeSoltarEn(draggedId, targetId)) return
    if (intoFolder) {
        moveNode(draggedId, targetId, Int.MAX_VALUE)
        expandedIds = expandedIds + targetId
        refreshRows()
    } else {
        val parentId = tree.parentIdOf(targetId)
        val siblings = tree.childrenOf(parentId)
        val index = siblings.indexOfFirst { it.id == targetId } + 1
        moveNode(draggedId, parentId, index)
    }
}

/** ¿Se puede soltar [draggedId] sobre [targetId]? No sobre sí mismo ni sobre su rama. */
internal fun ChatViewModel.puedeSoltarEn(draggedId: String, targetId: String): Boolean =
    draggedId != targetId && !tree.isSelfOrDescendant(targetId, draggedId)

/** (chats, carpetas) del subárbol [id], para el diálogo de confirmación. */
internal fun ChatViewModel.subtreeCounts(id: String): Pair<Int, Int> = tree.subtreeCounts(id)

internal fun ChatViewModel.nodeIsFolder(id: String): Boolean = tree.isFolder(id)

internal fun ChatViewModel.nodeName(id: String): String = tree.nameOf(id)

/** ¿El nombre del chat [id] sigue siendo automático (heurístico o por LLM)? */
internal fun ChatViewModel.chatAutoName(id: String = activeChatId): Boolean =
    (tree.nodeOf(id) as? ChatNode.Chat)?.autoName == true

/**
 * Borra el subárbol [id]. Si el chat activo estaba ahí, salta a otro.
 * Mientras la IA responde SÓLO se corta la generación si el subárbol
 * contiene al chat activo: borrar un chat ajeno no interrumpe la
 * respuesta (antes el borrado entero fallaba en silencio con busy=true).
 */
internal fun ChatViewModel.deleteNode(id: String) {
    val wasInside = containsActive(id)
    if (busy && wasInside) {
        // Corta la generación del chat que se va a borrar: cancel() limpia
        // la cola y el finally del job pone busy=false solo.
        cancel()
    }
    val borrados = tree.chatIdsIn(id)
    tree.remove(id)
    // Las imágenes adjuntas de esos chats (P4) se van con ellos.
    scope.launch(Dispatchers.IO) { borrarImagenesDe(borrados) }
    // Garantiza que siempre quede al menos un chat visible.
    if (tree.firstChatId() == null) {
        tree.addChild(null, ChatNode.Chat(newChatId(), "Chat nuevo"))
    }
    if (wasInside) {
        activeChatId = tree.firstChatId() ?: ""
        messages = (tree.nodeOf(activeChatId) as? ChatNode.Chat)
            ?.messages?.map { ChatMessages.toUi(it) } ?: emptyList()
        error = ""
        testResult = ""
    }
    persistTree()
    refreshRows()
}

/** Cambia al chat con el id dado (guarda el actual y carga el destino). */
internal fun ChatViewModel.switchChat(id: String) {
    if (id == activeChatId || busy) return
    val target = tree.nodeOf(id) as? ChatNode.Chat ?: return
    persistActiveChat()
    activeChatId = id
    messages = target.messages.map { ChatMessages.toUi(it) }
    error = ""
    testResult = ""
    refreshRows()
}

/** Cambia el modo del chat (GENERAL u DOCS) y lo persiste. */
internal fun ChatViewModel.changeChatMode(mode: String) {
    val m = if (mode == "DOCS") "DOCS" else "GENERAL"
    chatMode = m
    config = config.copy(llm = config.llm.copy(chatMode = m)).saveLater()
}

/** Filtra los chats de la barra lateral (vacío = árbol normal). */
internal fun ChatViewModel.setChatQuery(q: String) {
    chatQuery = q
    searchSel = 0
}

/** Coincidencias del buscador con ranking y contexto (vacío = no se busca). */
internal fun ChatViewModel.visibleChatHits(): List<ChatSearchHit> =
    if (chatQuery.isBlank()) emptyList() else tree.searchHits(chatQuery, activeChatId)

/** Filas a mostrar: el árbol, o los resultados de la búsqueda. */
internal fun ChatViewModel.visibleChatRows(): List<ChatRow> =
    if (chatQuery.isBlank()) chatRows else visibleChatHits().map { it.row }

/** Mueve la selección del buscador (↑/↓), con vuelta circular. */
internal fun ChatViewModel.moverSeleccionBusqueda(delta: Int) {
    val n = visibleChatHits().size
    if (n == 0) return
    searchSel = Math.floorMod(searchSel + delta, n)
}

/** Enter en el buscador: abre el resultado seleccionado y limpia la consulta. */
internal fun ChatViewModel.abrirSeleccionBusqueda() {
    val hit = visibleChatHits().getOrNull(searchSel) ?: return
    chatQuery = ""
    searchSel = 0
    openChat(hit.row.id)
}

/** Abre un chat desde cualquier pantalla (vuelve a la del chat). */
internal fun ChatViewModel.openChat(id: String) {
    switchChat(id)
    if (screen != Screen.CHAT && screen != Screen.LOADING) go(Screen.CHAT)
}

/** Chat nuevo desde cualquier pantalla (botón o Ctrl+N). */
internal fun ChatViewModel.newChatAndShow() {
    if (busy) return
    chatQuery = ""
    newChat(null)
    if (screen != Screen.LOADING) go(Screen.CHAT)
}

/** Colapsa o expande la barra lateral y lo recuerda. */
internal fun ChatViewModel.setSidebarCollapsed(collapsed: Boolean) {
    sidebarCollapsed = collapsed
    config = config.copy(ui = config.ui.copy(sidebarCollapsed = collapsed)).saveLater()
}

/** Guarda tamaño y posición de la ventana (al cerrar). */
internal fun ChatViewModel.saveWindow(width: Int, height: Int, x: Int, y: Int, maximized: Boolean) {
    val ui = config.ui
    val nuevo = if (maximized) ui.copy(windowMaximized = true)
    else ui.copy(windowWidth = width, windowHeight = height, windowX = x, windowY = y, windowMaximized = false)
    if (nuevo != ui) config = config.copy(ui = nuevo).saveLater()
}

/**
 * Agrega una respuesta a un chat que **no** es el activo (el usuario se fue a
 * otro mientras la IA respondía). Si el chat se borró, no hace nada.
 */
internal fun ChatViewModel.guardarRespuestaEn(chatId: String, m: UiMessage) {
    val chat = tree.nodeOf(chatId) as? ChatNode.Chat ?: return
    if (m.text.isBlank()) return
    chat.messages = chat.messages + ChatMessages.toStored(m)
    persistTree()
}
