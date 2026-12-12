package rag.mcp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import rag.agent.Tool

/**
 * Abre una conexión con un servidor MCP declarado en la configuración.
 *
 * Es EL seam del transporte: la app no sabe cómo se habla MCP, sólo pide
 * conexiones. Cuando llegue el SDK oficial, se implementa esta interfaz
 * (stdio o HTTP) y el resto de la app no cambia.
 */
fun interface McpConnector {
    /** Abre la conexión. Si no puede, lanza una excepción con el motivo. */
    suspend fun connect(server: McpServerConfig): McpConnection
}

/**
 * Conector **sin transporte**: la conexión falla siempre.
 *
 * Sirve para probar el manager sin ningún servidor de verdad, y para
 * declarar un transporte sin inventar una conexión: el estado muestra el
 * motivo, así el usuario no cree que hay un servidor conectado que no
 * responde. El transporte real (stdio) está en [McpStdioConnector].
 */
object PendingMcpConnector : McpConnector {
    override suspend fun connect(server: McpServerConfig): McpConnection = throw McpUnavailableException(
        "El transporte MCP todavía no está implementado para '${server.displayName}': " +
            "este conector no abre conexiones.",
    )
}

/** Error de transporte MCP: la conexión no se pudo abrir. */
open class McpUnavailableException(message: String) : Exception(message)

/** Estado de un servidor MCP para mostrarlo en la UI. */
data class McpServerStatus(
    val serverId: String,
    val displayName: String,
    /** ¿Se pudo conectar y listar sus herramientas? */
    val connected: Boolean,
    /** Cuántas herramientas expone (0 si no se conectó). */
    val toolCount: Int = 0,
    /** Motivo del fallo (vacío si todo bien). */
    val error: String = "",
)

/**
 * Administra los servidores MCP y expone sus herramientas como [Tool].
 *
 * El manager no sabe de transporte: pide conexiones al [McpConnector] y de
 * ahí arma los adaptadores. Así se puede probar con dobles sin ningún
 * servidor real, y el día que haya SDK sólo cambia el conector.
 */
class McpManager(
    private val connector: McpConnector = PendingMcpConnector,
    private val servers: List<McpServerConfig> = emptyList(),
) {

    private val mutex = Mutex()

    /** Adaptadores de las herramientas descubiertas (vacío hasta el primer refresh). */
    private var adapters: List<Tool> = emptyList()

    /** Conexiones abiertas (se cierran al apagar). */
    private var connections: List<McpConnection> = emptyList()

    /** Estado por servidor (para la UI). */
    private var statuses: List<McpServerStatus> = emptyList()

    /** Herramientas MCP listas para registrar. */
    fun tools(): List<Tool> = adapters

    /** Estado de cada servidor declarado. */
    fun statuses(): List<McpServerStatus> = statuses

    /**
     * Conecta con los servidores habilitados y vuelve a listar sus
     * herramientas. Un servidor que falla no impide que los demás funcionen:
     * su error queda en el estado.
     */
    suspend fun refresh(): List<Tool> = mutex.withLock {
        // Las conexiones viejas se cierran antes de abrir las nuevas: con
        // servidores que toman un puerto, un archivo de bloqueo o una base
        // SQLite, la copia nueva puede fallar al arrancar si la vieja sigue
        // viva. Durante el refresh no hay herramientas MCP (corte breve).
        closeAll(connections)
        connections = emptyList()
        adapters = emptyList()

        val nuevos = mutableListOf<Tool>()
        val estados = mutableListOf<McpServerStatus>()
        val abiertas = mutableListOf<McpConnection>()
        var publicado = false

        try {
            for (server in servers) {
                if (!server.enabled) {
                    estados += McpServerStatus(
                        serverId = server.id,
                        displayName = server.displayName,
                        connected = false,
                        error = "Deshabilitado en la configuración.",
                    )
                    continue
                }

                val problemas = server.problems()
                if (problemas.isNotEmpty()) {
                    estados += McpServerStatus(
                        serverId = server.id,
                        displayName = server.displayName,
                        connected = false,
                        error = problemas.joinToString(" "),
                    )
                    continue
                }

                try {
                    val connection = connector.connect(server)
                    // Desde acá el proceso del servidor está vivo: si algo falla
                    // antes de registrarla, hay que cerrarla o queda huérfano.
                    val descriptores = try {
                        connection.listTools()
                    } catch (e: Throwable) {
                        closeQuietly(connection)
                        throw e
                    }
                    abiertas += connection
                    nuevos += descriptores.map { McpToolAdapter(connection, it) }
                    estados += McpServerStatus(
                        serverId = server.id,
                        displayName = server.displayName,
                        connected = true,
                        toolCount = descriptores.size,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    estados += McpServerStatus(
                        serverId = server.id,
                        displayName = server.displayName,
                        connected = false,
                        error = e.message ?: e.javaClass.simpleName,
                    )
                }
            }

            connections = abiertas
            adapters = nuevos
            statuses = estados
            publicado = true
            nuevos
        } finally {
            // Refresh cancelado a mitad: lo que se abrió y no llegó a
            // publicarse no lo cierra nadie más.
            if (!publicado) {
                abiertas.forEach { closeQuietly(it) }
            }
        }
    }

    /** Cierra todas las conexiones abiertas. */
    suspend fun close() = mutex.withLock {
        closeAll(connections)
        connections = emptyList()
        adapters = emptyList()
        statuses = emptyList()
    }

    /**
     * Cierra una conexión sin propagar fallos. Corre aunque la coroutine esté
     * cancelada: es justamente cuando más importa no dejar el proceso vivo.
     */
    private suspend fun closeQuietly(connection: McpConnection) {
        withContext(NonCancellable) {
            try {
                connection.close()
            } catch (_: Exception) {
                // Un servidor que no cierra bien no puede tapar el error original.
            }
        }
    }

    /** Cierra las conexiones sin propagar fallos (apagar no puede fallar). */
    private suspend fun closeAll(lista: List<McpConnection>) {
        for (connection in lista) {
            try {
                connection.close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Al apagar, un servidor que no cierra bien no puede romper la app.
            }
        }
    }
}
