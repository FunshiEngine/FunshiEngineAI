package rag.agent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import llm.api.ToolSpec

/**
 * Registro de herramientas disponibles para el modelo.
 *
 * Acepta herramientas locales (implementadas acá) y adaptadas de servidores
 * MCP, indistintamente: quien usa el registro ve un `Tool` y nada más. El
 * origen queda disponible para(listarlos y mostrarlos, no para decidir cómo
 * se ejecutan.
 *
 * Las herramientas se pueden reemplazar en caliente (las MCP se descubren al
 * conectar y el servidor puede cambiar su catálogo), pero el registro nunca
 * se modifica en el lugar: cada cambio arma una instantánea nueva y la
 * publica de un golpe. Así el bucle del agente, que lee desde otro hilo,
 * nunca ve una lista a medio llenar (antes `replaceOrigin` la vaciaba y la
 * volvía a llenar mientras el agente la recorría).
 */
class ToolRegistry(tools: List<Tool> = emptyList()) {

    /** Lista inmutable más un índice por nombre, publicados juntos. */
    private class Snapshot(val tools: List<Tool>) {
        val byName: Map<String, Tool> = buildMap { tools.forEach { putIfAbsent(it.spec.name, it) } }
    }

    @Volatile
    private var snapshot = Snapshot(tools.toList())

    /** Serializa los cambios entre sí (las lecturas no lo necesitan). */
    private val writeLock = Any()

    val isEmpty: Boolean get() = snapshot.tools.isEmpty()

    /** Todas las herramientas registradas. */
    fun all(): List<Tool> = snapshot.tools

    /** Especificaciones para el catálogo que se le pasa al gateway. */
    fun specs(): List<ToolSpec> = snapshot.tools.map { it.spec }

    fun byName(name: String): Tool? = snapshot.byName[name]

    /** Origen de una herramienta por nombre (null si no existe). */
    fun originOf(name: String): ToolOrigin? = byName(name)?.origin

    /** Herramientas de un origen dado. */
    fun byOrigin(origin: ToolOrigin): List<Tool> = snapshot.tools.filter { it.origin == origin }

    /** Agrega herramientas (las MCP se registran cuando se descubren). */
    fun addAll(tools: List<Tool>) = synchronized(writeLock) {
        snapshot = Snapshot(snapshot.tools + tools)
    }

    /**
     * Reemplaza todas las herramientas de un origen por otras.
     * Se usa al refrescar los servidores MCP: las tools viejas (de un catálogo
     * que ya no existe) se van y entran las nuevas.
     */
    fun replaceOrigin(origin: ToolOrigin, tools: List<Tool>) = synchronized(writeLock) {
        snapshot = Snapshot(snapshot.tools.filter { it.origin != origin } + tools)
    }

    /** Listado legible para el comando /tools. */
    fun describe(): String = snapshot.tools.joinToString("\n") { tool ->
        val origen = if (tool.origin == ToolOrigin.LOCAL) "" else " _(MCP)_"
        "· `${tool.spec.name}`$origen — ${tool.spec.description}"
    }

    /** Parsea los argumentos crudos del modelo a JsonObject ({} si vienen vacíos). */
    fun parseArgs(argsJson: String): JsonObject = try {
        val el = Json.parseToJsonElement(argsJson.ifBlank { "{}" })
        el as? JsonObject ?: JsonObject(emptyMap())
    } catch (_: Exception) {
        JsonObject(emptyMap())
    }
}
