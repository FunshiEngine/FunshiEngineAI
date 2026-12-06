package app.chat

/**
 * Catálogo de comandos del chat: nombre, argumentos y descripción corta.
 *
 * Lo usan `/help` y la lista de sugerencias del redactor, así que la ayuda y
 * el autocompletado no se desincronizan. Los comandos se ejecutan al instante
 * y no tocan el modelo ([handleCommand]).
 */
internal data class ChatCommand(
    val name: String,
    /** Sufijo de uso que se muestra después del nombre ("" = sin argumentos). */
    val args: String = "",
    val help: String,
)

internal val CHAT_COMMANDS = listOf(
    ChatCommand("help", help = "muestra esta ayuda."),
    ChatCommand("model", "[id]", "lista los modelos del servicio activo o cambia el activo."),
    ChatCommand("thinking", "[off|low|medium|high]", "nivel de razonamiento del modelo."),
    ChatCommand("power", "[low|medium|high]", "potencia de la respuesta (tokens de salida)."),
    ChatCommand("tools", help = "lista las herramientas que el modelo puede usar."),
    ChatCommand("mcp", help = "estado de los servidores MCP declarados."),
    ChatCommand("voz", help = "arranca el chat por voz (escuchar → responder → hablar)."),
    ChatCommand("dictar", help = "dicta un mensaje al redactor (no lo envía solo)."),
    ChatCommand("voz-off", help = "corta el chat por voz o el dictado en curso."),
    ChatCommand("permisos", help = "estado de los permisos de herramientas de este chat."),
    ChatCommand("permitir-archivos", help = "concede permiso FILES en este chat."),
    ChatCommand("permitir-web", help = "concede permiso WEB en este chat."),
    ChatCommand("permitir-mcp", help = "concede permiso MCP en este chat."),
    ChatCommand("revocar-archivos", help = "quita el permiso FILES de este chat."),
    ChatCommand("revocar-web", help = "quita el permiso WEB de este chat."),
    ChatCommand("revocar-mcp", help = "quita el permiso MCP de este chat."),
)

/** Texto de uso del comando (`/model [id]`). */
internal fun ChatCommand.uso(): String = if (args.isBlank()) "/$name" else "/$name $args"

/**
 * Sugerencias para el redactor según lo escrito.
 *
 * Con "/" solo (o con pocas letras) devuelve hasta [limite] comandos que
 * empiezan con lo tecleado. El orden es **por uso** (más usados primero) y,
 * a igualdad de uso, alfabético; sin historial queda alfabético. Si ya se
 * escribió un espacio (argumentos) no hay sugerencias: el comando ya está
 * elegido.
 */
internal fun comandosSugeridos(
    entrada: String,
    usos: Map<String, Int>,
    limite: Int = 5,
): List<ChatCommand> {
    val texto = entrada.trimStart()
    if (!texto.startsWith("/")) return emptyList()
    val consulta = texto.removePrefix("/")
    if (consulta.any { it.isWhitespace() }) return emptyList()
    val q = consulta.lowercase()
    return CHAT_COMMANDS
        .filter { it.name.startsWith(q) }
        .sortedWith(compareByDescending<ChatCommand> { usos[it.name] ?: 0 }.thenBy { it.name })
        .take(limite)
}
