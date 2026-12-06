package app.core

import app.chat.subtreeCounts
import estructuras.arboles.ArbolEnlazado
import estructuras.posicion.Position
import rag.agent.ToolCategory
import rag.store.StoredMessage
import rag.store.StoredNode

/** Nodo del árbol de chats: una carpeta o un chat. */
sealed class ChatNode {
    abstract val id: String
    abstract var name: String

    /** Carpeta: contenedor de chats y otras carpetas (anidadas). */
    data class Folder(override val id: String, override var name: String) : ChatNode()

    /** Chat: hoja del árbol con sus mensajes. */
    class Chat(
        override val id: String,
        override var name: String,
        var messages: List<StoredMessage> = emptyList(),
        /** true mientras el nombre siga derivándose del primer mensaje del usuario. */
        var autoName: Boolean = true,
        /**
         * Categorías de herramientas concedidas en este chat (permisos por
         * chat: `FILES`, `WEB`…). Vacío = todo apagado (el default).
         */
        var grantedCats: Set<ToolCategory> = emptySet(),
    ) : ChatNode()
}

/** Fila visible de la barra lateral (un nodo aplanado del árbol). */
data class ChatRow(
    val id: String,
    val name: String,
    val isFolder: Boolean,
    val expanded: Boolean,
    val depth: Int,
    val active: Boolean,
    val hasChildren: Boolean,
)

/**
 * Árbol de chats/carpetas apoyado en [ArbolEnlazado] (módulo `estructuras`).
 * Mantiene un índice id → posición para acceso directo a cada nodo.
 * La raíz es virtual (no se muestra en la GUI): sus hijos son los items de
 * nivel superior de la barra lateral.
 */
class ChatTree {
    private val tree = ArbolEnlazado<ChatNode>()
    private val pos = HashMap<String, Position<ChatNode>>()
    private val rootPos: Position<ChatNode>
    /**
     * Índice de búsqueda por chat: se reutiliza mientras no cambien el nombre,
     * las carpetas ancestras ni la lista de mensajes (comparada por identidad).
     */
    private val cacheBusqueda = HashMap<String, IndiceBusqueda>()

    init {
        rootPos = tree.createRoot(ChatNode.Folder(ROOT_ID, ""))
        pos[ROOT_ID] = rootPos
    }

    fun nodeOf(id: String): ChatNode? = pos[id]?.getElement()

    fun nameOf(id: String): String = nodeOf(id)?.name ?: ""

    fun isFolder(id: String): Boolean = nodeOf(id) is ChatNode.Folder

    /** Padre de un nodo (null si es de nivel superior). */
    fun parentIdOf(id: String): String? =
        pos[id]?.let { tree.parent(it) }?.getElement()?.id?.takeIf { it != ROOT_ID }

    /** Hijos de un nodo (de la raíz si [id] es null). */
    fun childrenOf(id: String?): List<ChatNode> {
        val p = if (id == null) rootPos else pos[id] ?: return emptyList()
        return tree.children(p).map { it.getElement() }
    }

    /** Agrega un nodo hijo bajo [parentId] (null = raíz). */
    fun addChild(parentId: String?, node: ChatNode) {
        val p = if (parentId == null) rootPos else pos[parentId] ?: rootPos
        pos[node.id] = tree.addChild(p, node)
    }

    /**
     * Mueve [id] para quedar en la posición [index] bajo [newParentId] (null =
     * raíz). Lanza error si el destino es el propio nodo o un descendiente.
     */
    fun move(id: String, newParentId: String?, index: Int) {
        val p = pos[id] ?: return
        val np = if (newParentId == null) rootPos else pos[newParentId] ?: return
        tree.move(p, np, index)
    }

    /** ¿[id] es el propio [ancestor] o un descendiente suyo? */
    fun isSelfOrDescendant(id: String, ancestor: String): Boolean {
        var cur: String? = id
        while (cur != null) {
            if (cur == ancestor) return true
            cur = parentIdOf(cur)
        }
        return false
    }

    /** Borra el subárbol [id] y devuelve el nodo removido. */
    fun remove(id: String): ChatNode {
        val p = pos[id] ?: error("Nodo inexistente: $id")
        fun collect(x: Position<ChatNode>) {
            val n = x.getElement()
            cacheBusqueda.remove(n.id)
            pos.remove(n.id)
            tree.children(x).forEach { collect(it) }
        }
        collect(p)
        return tree.remove(p)
    }

    /** Ids de todos los chats del subárbol [id] (incluido él si es un chat). */
    fun chatIdsIn(id: String): List<String> {
        val out = ArrayList<String>()
        fun walk(x: Position<ChatNode>) {
            if (x.getElement() is ChatNode.Chat) out += x.getElement().id
            tree.children(x).forEach { walk(it) }
        }
        pos[id]?.let { walk(it) }
        return out
    }

    /** (chats, carpetas) de todo el subárbol [id], incluido el propio nodo. */
    fun subtreeCounts(id: String): Pair<Int, Int> {
        var chats = 0
        var folders = 0
        fun walk(x: Position<ChatNode>) {
            val n = x.getElement()
            if (n is ChatNode.Chat) chats++ else folders++
            tree.children(x).forEach { walk(it) }
        }
        pos[id]?.let { walk(it) }
        return chats to folders
    }

    /** Aplana las filas visibles respetando qué carpetas están expandidas. */
    fun flatten(expanded: Set<String>, activeChatId: String): List<ChatRow> {
        val out = ArrayList<ChatRow>()
        fun walk(parent: Position<ChatNode>, depth: Int) {
            for (c in tree.children(parent)) {
                val n = c.getElement()
                val isFolder = n is ChatNode.Folder
                val isExpanded = isFolder && n.id in expanded
                out += ChatRow(
                    id = n.id,
                    name = n.name,
                    isFolder = isFolder,
                    expanded = isExpanded,
                    depth = depth,
                    active = n.id == activeChatId,
                    hasChildren = tree.children(c).isNotEmpty(),
                )
                if (isExpanded) walk(c, depth + 1)
            }
        }
        walk(rootPos, 0)
        return out
    }

    /**
     * Chats que coinciden con [query] (sin distinguir mayúsculas ni tildes),
     * como filas planas: el buscador de la barra lateral los muestra aunque
     * estén dentro de carpetas cerradas. Compatibilidad: devuelve sólo las
     * filas de [searchHits].
     */
    fun search(query: String, activeChatId: String): List<ChatRow> =
        searchHits(query, activeChatId).map { it.row }

    /**
     * Búsqueda tokenizada con AND, ranking y contexto (P9).
     *
     * Cada término debe aparecer en el nombre, en las carpetas ancestras o en
     * algún mensaje; los términos valen como prefijo de palabra. Se ordena por
     * relevancia (nombre exacto > prefijo > contiene > carpeta > contenido) y
     * se devuelve el snippet que explica la coincidencia.
     */
    fun searchHits(query: String, activeChatId: String): List<ChatSearchHit> {
        val tokens = tokensDeConsulta(query)
        if (tokens.isEmpty()) return emptyList()
        val consulta = tokens.joinToString(" ")
        val out = ArrayList<ChatSearchHit>()
        fun walk(parent: Position<ChatNode>, carpetas: List<String>) {
            for (c in tree.children(parent)) {
                when (val n = c.getElement()) {
                    is ChatNode.Folder -> walk(c, carpetas + n.name)
                    is ChatNode.Chat -> buscar(n, carpetas, tokens, consulta, activeChatId)?.let { out += it }
                }
            }
        }
        walk(rootPos, emptyList())
        return out.sortedWith(
            compareByDescending<ChatSearchHit> { it.score }
                .thenBy { it.row.name.length }
                .thenBy { plegarConMapa(it.row.name).text },
        )
    }

    private fun buscar(
        chat: ChatNode.Chat,
        carpetas: List<String>,
        tokens: List<String>,
        consulta: String,
        activeChatId: String,
    ): ChatSearchHit? {
        val idx = indiceDe(chat, carpetas)
        val enNombre = BooleanArray(tokens.size)
        val enCarpeta = BooleanArray(tokens.size)
        val enMensaje = BooleanArray(tokens.size)
        val hitsMensaje = ArrayList<Pair<Int, IntRange>>()
        tokens.forEachIndexed { ti, token ->
            if (idx.nombrePlegado.primerPrefijo(token) != null) enNombre[ti] = true
            if (idx.carpetasPlegado.primerPrefijo(token) != null) enCarpeta[ti] = true
            idx.mensajesPlegados.forEachIndexed { mi, m ->
                m.primerPrefijo(token)?.let {
                    enMensaje[ti] = true
                    hitsMensaje += mi to it
                }
            }
        }
        if (!(0 until tokens.size).all { enNombre[it] || enCarpeta[it] || enMensaje[it] }) return null

        val nombre = idx.nombrePlegado.text
        val score = when {
            nombre == consulta -> 1000
            enNombre.all { it } || (consulta.isNotEmpty() && nombre.startsWith(consulta)) -> 600
            consulta.isNotEmpty() && nombre.contains(consulta) -> 400
            enCarpeta.any { it } -> 200
            else -> 50 + 10 * minOf(hitsMensaje.size, 5)
        }
        val nombreRangos = tokens
            .flatMap { t -> idx.nombrePlegado.prefijos(t).map(idx.nombrePlegado::aOriginal) }
            .distinct()

        // El snippet prefiere un mensaje del usuario: explica mejor por qué
        // apareció el chat que un fragmento cualquiera de la respuesta.
        val elegido = hitsMensaje.firstOrNull { idx.mensajes[it.first].role == "user" }
            ?: hitsMensaje.firstOrNull()
        val snippet = elegido?.let { (mi, _) ->
            snippetDe(idx.mensajes[mi].text, idx.mensajesPlegados[mi], tokens)
        } ?: carpetas.lastOrNull { carpeta -> tokens.any { plegarConMapa(carpeta).primerPrefijo(it) != null } }
            ?.let { carpeta -> "En $carpeta" to listOf("En ".length until ("En ".length + carpeta.length)) }

        return ChatSearchHit(
            row = ChatRow(chat.id, chat.name, false, false, 0, chat.id == activeChatId, false),
            score = score,
            nameRanges = nombreRangos,
            snippet = snippet?.first,
            snippetRanges = snippet?.second.orEmpty(),
        )
    }

    /** Índice plegado del chat, reconstruido sólo si cambió algo relevante. */
    private fun indiceDe(chat: ChatNode.Chat, carpetas: List<String>): IndiceBusqueda {
        val carpetaTxt = carpetas.joinToString(" / ")
        val previo = cacheBusqueda[chat.id]
        if (previo != null &&
            previo.nombre == chat.name &&
            previo.carpetas == carpetaTxt &&
            previo.mensajes === chat.messages
        ) {
            return previo
        }
        val nuevo = IndiceBusqueda(
            nombre = chat.name,
            carpetas = carpetaTxt,
            mensajes = chat.messages,
            nombrePlegado = plegarConMapa(chat.name),
            carpetasPlegado = plegarConMapa(carpetaTxt),
            mensajesPlegados = chat.messages.map { plegarConMapa(it.text) },
        )
        cacheBusqueda[chat.id] = nuevo
        return nuevo
    }

    private class IndiceBusqueda(
        val nombre: String,
        val carpetas: String,
        val mensajes: List<StoredMessage>,
        val nombrePlegado: FoldedText,
        val carpetasPlegado: FoldedText,
        val mensajesPlegados: List<FoldedText>,
    )

    /** Primer chat en recorrido profundidad-primero (para activar tras borrar). */
    fun firstChatId(): String? {
        fun walk(x: Position<ChatNode>): String? {
            for (c in tree.children(x)) {
                val n = c.getElement()
                if (n is ChatNode.Chat) return n.id
                walk(c)?.let { return it }
            }
            return null
        }
        return walk(rootPos)
    }

    /** Serializa los hijos de la raíz al esquema persistido. */
    fun toStored(): List<StoredNode> {
        fun toNode(n: ChatNode, kids: List<Position<ChatNode>>): StoredNode = when (n) {
            is ChatNode.Chat -> StoredNode(
                n.id,
                folder = false,
                name = n.name,
                messages = n.messages,
                grantedCats = n.grantedCats.map { it.name },
                autoName = n.autoName,
            )
            is ChatNode.Folder -> StoredNode(
                n.id,
                folder = true,
                name = n.name,
                children = kids.map { toNode(it.getElement(), tree.children(it)) },
            )
        }
        return tree.children(rootPos).map { toNode(it.getElement(), tree.children(it)) }
    }

    /** Reconstruye el árbol desde el esquema persistido. */
    fun loadFrom(nodes: List<StoredNode>) {
        fun add(parentId: String?, s: StoredNode) {
            val n: ChatNode = if (s.folder) {
                ChatNode.Folder(s.id, s.name.ifBlank { "Carpeta nueva" })
            } else {
                ChatNode.Chat(
                    s.id,
                    s.name.ifBlank { "Chat nuevo" },
                    s.messages,
                    autoName = s.autoName ?: (s.name.isBlank() || s.name == "Chat nuevo"),
                    grantedCats = s.grantedCats.mapNotNull { ToolCategory.fromName(it) }.toSet(),
                )
            }
            addChild(parentId, n)
            if (s.folder) s.children.forEach { add(s.id, it) }
        }
        cacheBusqueda.clear()
        nodes.forEach { add(null, it) }
    }

    companion object {
        const val ROOT_ID = "__raiz__"
    }
}

/** Minúsculas y sin tildes, para buscar "cancion" y encontrar "Canción". */
internal fun normalizar(s: String): String =
    java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
