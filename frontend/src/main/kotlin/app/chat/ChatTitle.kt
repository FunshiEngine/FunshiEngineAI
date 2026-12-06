package app.chat

import app.core.ChatNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import llm.api.LlmGateway
import llm.config.ChatMessage

/**
 * Títulos de chat (P9).
 *
 * Primero un título heurístico local con el primer mensaje del usuario; luego,
 * una sola vez por chat, el modelo propone otro más descriptivo (3-6 palabras,
 * en el idioma del usuario). Si el usuario renombra a mano, no se vuelve a
 * tocar. Un fallo del modelo nunca molesta: el heurístico ya dejó un nombre.
 */

internal const val TITULO_MAX_CHARS = 48
internal const val TITULO_MAX_PALABRAS = 8
internal const val TITULO_LLM_MAX_PALABRAS = 6
private const val TITULO_LLM_TIMEOUT_MS = 20_000L
private const val TITULO_LLM_INTENTOS = 2

/**
 * Recorta [texto] a lo sumo [maxChars] caracteres y [maxPalabras] palabras,
 * cortando SIEMPRE en un espacio. La elipsis aparece sólo si hubo recorte.
 */
internal fun recortarEnPalabra(
    texto: String,
    maxChars: Int = TITULO_MAX_CHARS,
    maxPalabras: Int = TITULO_MAX_PALABRAS,
): String {
    val palabras = texto.trim().replace(Regex("\\s+"), " ").split(' ').filter { it.isNotEmpty() }
    if (palabras.isEmpty()) return ""
    val completo = palabras.joinToString(" ")
    val sb = StringBuilder()
    var usadas = 0
    for (p in palabras) {
        if (usadas >= maxPalabras) break
        val extra = if (sb.isEmpty()) p.length else p.length + 1
        if (sb.length + extra > maxChars) break
        if (sb.isNotEmpty()) sb.append(' ')
        sb.append(p)
        usadas++
    }
    if (sb.toString() == completo) return completo
    if (sb.isEmpty()) {
        // Una sola palabra más larga que el tope: se corta a la fuerza.
        return completo.take((maxChars - 1).coerceAtLeast(1)).trimEnd() + "…"
    }
    return "$sb…"
}

/** Primer nombre automático: primera frase del mensaje, sin marcas Markdown. */
internal fun tituloHeuristico(texto: String): String {
    val primeraLinea = texto.lineSequence()
        .map(::limpiarLineaMarkdown)
        .firstOrNull { it.isNotBlank() }
        ?: return "Chat nuevo"
    val frase = primeraFrase(primeraLinea)
        .trim()
        .trim('"', '\'', '`', '*', '_', ' ')
        .trimEnd('.', ':', ';', ',')
    if (frase.isBlank()) return "Chat nuevo"
    return recortarEnPalabra(frase).ifBlank { "Chat nuevo" }
}

/** Quita los adornos Markdown que no aportan a un título. */
private fun limpiarLineaMarkdown(linea: String): String {
    var t = linea.trim()
    t = t.replace(Regex("^#{1,6}\\s+"), "")
    t = t.replace(Regex("^>\\s?"), "")
    t = t.replace(Regex("^[-*+]\\s+"), "")
    t = t.replace(Regex("^\\d+[.)]\\s+"), "")
    t = t.replace(Regex("!\\[([^]]*)]\\([^)]*\\)"), "$1")
    t = t.replace(Regex("\\[([^]]*)]\\([^)]*\\)"), "$1")
    t = t.replace("`", "")
    t = t.replace(Regex("[*_]{1,3}"), "")
    return t.trim()
}

/** Texto hasta el primer punto/interrogación/exclamación que cierra la frase. */
private fun primeraFrase(linea: String): String {
    for (i in linea.indices) {
        if (linea[i] in ".!?") {
            val siguiente = linea.getOrNull(i + 1)
            if (siguiente == null || siguiente.isWhitespace()) return linea.substring(0, i)
        }
    }
    return linea
}

/**
 * Limpia la respuesta del modelo: una línea, sin comillas, sin "Título:" y
 * sin punto final. Devuelve null si no queda nada usable.
 */
internal fun sanearTituloLlm(raw: String): String? {
    var t = raw.lineSequence().firstOrNull { it.isNotBlank() } ?: return null
    t = t.trim().trim('"', '\'', '`', '*', '_', ' ')
    t = t.replace(Regex("(?i)^t[ií]tulo\\s*:\\s*"), "")
    t = t.trim().trim('"', '\'', '`', '*', '_', ' ', '.', ':', ';', ',', '¡', '!', '¿', '?')
    t = t.replace(Regex("\\s+"), " ")
    if (t.isBlank()) return null
    return recortarEnPalabra(t, TITULO_MAX_CHARS, TITULO_LLM_MAX_PALABRAS)
}

/** Conversación resumida que se le pasa al modelo para titular (≤1200 chars). */
internal fun promptTitulo(usuario: String, respuesta: String): List<ChatMessage> {
    val sistema = "Devuelve SOLO un título de 3 a 6 palabras, en el idioma del usuario, " +
        "sin comillas ni punto final."
    val cuerpo = buildString {
        append("Mensaje del usuario:\n")
        append(usuario.take(600))
        if (respuesta.isNotBlank()) {
            append("\n\nRespuesta:\n")
            append(respuesta.take(600))
        }
    }
    return listOf(
        ChatMessage("system", sistema),
        ChatMessage("user", cuerpo),
    )
}

/**
 * Pide el título al gateway con timeout y saneado. Cualquier fallo (red,
 * modelo, respuesta vacía) devuelve null: el nombre heurístico se queda.
 */
internal suspend fun tituloDesdeGateway(
    gateway: LlmGateway,
    usuario: String,
    respuesta: String,
): String? = withTimeoutOrNull(TITULO_LLM_TIMEOUT_MS) {
    runCatching { gateway.chat(promptTitulo(usuario, respuesta)) }.getOrNull()
}?.let(::sanearTituloLlm)

/**
 * Tras una respuesta exitosa: si el nombre sigue siendo automático y no se
 * agotaron los intentos, pide un título al modelo en segundo plano. El
 * heurístico ya está puesto, así que un fallo no se nota.
 */
internal fun ChatViewModel.quizasGenerarTitulo(chatId: String, respuestaOk: Boolean) {
    if (!respuestaOk) return
    val chat = tree.nodeOf(chatId) as? ChatNode.Chat ?: return
    if (!chat.autoName) return
    if ((titleAttempts[chatId] ?: 0) >= TITULO_LLM_INTENTOS) return
    val usuario = chat.messages.firstOrNull { it.role == "user" && it.text.isNotBlank() } ?: return
    val asistente = chat.messages.lastOrNull { it.role == "assistant" && it.text.isNotBlank() } ?: return
    generarTituloConLlm(chatId, usuario.text, asistente.text)
}

/** Acción "Regenerar título": ignora los intentos previos y el flag autoName. */
internal fun ChatViewModel.regenerarTitulo(chatId: String = activeChatId) {
    val chat = tree.nodeOf(chatId) as? ChatNode.Chat ?: return
    val usuario = chat.messages.firstOrNull { it.role == "user" && it.text.isNotBlank() }
    if (usuario == null) {
        error = "Este chat todavía no tiene un mensaje del usuario para titular."
        return
    }
    val asistente = chat.messages.lastOrNull { it.role == "assistant" && it.text.isNotBlank() }
    titleAttempts.remove(chatId)
    if (engine == null || !ready) {
        status = "El título se genera cuando el motor esté listo."
        return
    }
    generarTituloConLlm(chatId, usuario.text, asistente?.text.orEmpty())
}

private fun ChatViewModel.generarTituloConLlm(chatId: String, usuario: String, respuesta: String) {
    val gateway = engine?.gateway ?: return
    titleAttempts[chatId] = (titleAttempts[chatId] ?: 0) + 1
    val nombreAntes = (tree.nodeOf(chatId) as? ChatNode.Chat)?.name ?: return
    scope.launch(Dispatchers.IO) {
        val titulo = tituloDesdeGateway(gateway, usuario, respuesta) ?: return@launch
        withContext(Dispatchers.Main) {
            // El usuario pudo renombrar o borrar el chat mientras titulábamos.
            val chat = tree.nodeOf(chatId) as? ChatNode.Chat ?: return@withContext
            if (chat.name != nombreAntes) return@withContext
            chat.name = titulo
            chat.autoName = false
            persistTree()
            refreshRows()
        }
    }
}
