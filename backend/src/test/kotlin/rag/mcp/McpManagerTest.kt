package rag.mcp

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlinx.coroutines.launch
import rag.test.runTest

/**
 * Tests del administrador de servidores MCP (F7).
 *
 * El manager no sabe de transporte: pide conexiones al conector. Acá se prueba
 * con un conector falso, así no hace falta ningún servidor MCP de verdad.
 */
class McpManagerTest {

    private class FakeConnection(
        override val serverId: String,
        override val displayName: String,
        private val tools: List<McpToolDescriptor> = listOf(McpToolDescriptor("buscar")),
    ) : McpConnection {
        var closed = false
        override suspend fun listTools(): List<McpToolDescriptor> = tools
        override suspend fun callTool(name: String, args: kotlinx.serialization.json.JsonObject) =
            McpToolResult.Ok(listOf(McpContent.Text("ok")))

        override suspend fun close() {
            closed = true
        }
    }

    @Test
    fun `sin servidores no hay herramientas`() = runTest {
        val manager = McpManager()
        assertTrue(manager.tools().isEmpty())
        assertTrue(manager.refresh().isEmpty())
    }

    @Test
    fun `las herramientas del servidor se registran`() = runTest {
        val server = McpServerConfig(id = "docs", name = "Documentación", command = "docs-server")
        val manager = McpManager(
            connector = { FakeConnection("docs", "Documentación", listOf(McpToolDescriptor("buscar"))) },
            servers = listOf(server),
        )
        val tools = manager.refresh()
        assertEquals(1, tools.size)
        assertEquals("mcp__docs__buscar", tools[0].spec.name)
    }

    @Test
    fun `el estado dice cuantos servidores conectaron`() = runTest {
        val servers = listOf(
            McpServerConfig(id = "a", command = "x"),
            McpServerConfig(id = "b", command = "y"),
        )
        val manager = McpManager(
            connector = { server -> FakeConnection(server.id, server.id) },
            servers = servers,
        )
        manager.refresh()
        val estados = manager.statuses()
        assertEquals(2, estados.size)
        assertTrue(estados.all { it.connected })
        assertEquals(1, estados[0].toolCount)
    }

    @Test
    fun `un servidor deshabilitado no se conecta`() = runTest {
        var conectado = false
        val manager = McpManager(
            connector = { conectado = true; FakeConnection(it.id, it.id) },
            servers = listOf(McpServerConfig(id = "a", command = "x", enabled = false)),
        )
        manager.refresh()
        assertFalse(conectado, "un servidor deshabilitado no se toca")
        assertFalse(manager.statuses()[0].connected)
        assertTrue(manager.statuses()[0].error.contains("Deshabilitado"))
    }

    @Test
    fun `un servidor que falla no tira abajo a los demas`() = runTest {
        val manager = McpManager(
            connector = { server ->
                if (server.id == "malo") throw McpUnavailableException("no se pudo abrir")
                FakeConnection(server.id, server.id)
            },
            servers = listOf(
                McpServerConfig(id = "malo", command = "x"),
                McpServerConfig(id = "bueno", command = "y"),
            ),
        )
        val tools = manager.refresh()
        assertEquals(1, tools.size, "el servidor bueno sigue dando herramientas")
        val estados = manager.statuses()
        assertFalse(estados[0].connected)
        assertTrue(estados[0].error.contains("no se pudo abrir"))
        assertTrue(estados[1].connected)
    }

    @Test
    fun `un servidor sin comando se marca como incompleto`() = runTest {
        val manager = McpManager(servers = listOf(McpServerConfig(id = "a", command = "")))
        manager.refresh()
        val estado = manager.statuses()[0]
        assertFalse(estado.connected)
        assertTrue(estado.error.contains("comando"), "el error tiene que decir qué falta: ${estado.error}")
    }

    @Test
    fun `un servidor http sin url se marca como incompleto`() = runTest {
        val manager = McpManager(servers = listOf(McpServerConfig(id = "a", transport = "http", url = "")))
        manager.refresh()
        assertTrue(manager.statuses()[0].error.contains("URL"))
    }

    @Test
    fun `refrescar cierra las conexiones viejas`() = runTest {
        val conexiones = mutableListOf<FakeConnection>()
        val manager = McpManager(
            connector = { FakeConnection(it.id, it.id).also { c -> conexiones += c } },
            servers = listOf(McpServerConfig(id = "a", command = "x")),
        )
        manager.refresh()
        manager.refresh()
        assertTrue(conexiones[0].closed, "la conexión anterior se cierra al refrescar")
        assertFalse(conexiones[1].closed)
    }

    @Test
    fun `si listar herramientas falla la conexion se cierra`() = runTest {
        val conexion = object : McpConnection {
            override val serverId = "a"
            override val displayName = "a"
            var closed = false
            override suspend fun listTools(): List<McpToolDescriptor> = throw McpTimeoutException("tools/list no respondió")
            override suspend fun callTool(name: String, args: kotlinx.serialization.json.JsonObject) =
                McpToolResult.Ok(emptyList())
            override suspend fun close() { closed = true }
        }
        val manager = McpManager(
            connector = { conexion },
            servers = listOf(McpServerConfig(id = "a", command = "x")),
        )
        manager.refresh()
        assertFalse(manager.statuses()[0].connected)
        assertTrue(conexion.closed, "el proceso del servidor no puede quedar vivo si tools/list falla")
    }

    @Test
    fun `al refrescar nunca hay dos conexiones abiertas al mismo servidor`() = runTest {
        var abiertas = 0
        var maximo = 0
        val manager = McpManager(
            connector = {
                abiertas++
                maximo = maxOf(maximo, abiertas)
                object : McpConnection {
                    override val serverId = it.id
                    override val displayName = it.id
                    override suspend fun listTools() = listOf(McpToolDescriptor("buscar"))
                    override suspend fun callTool(name: String, args: kotlinx.serialization.json.JsonObject) =
                        McpToolResult.Ok(emptyList())
                    override suspend fun close() { abiertas-- }
                }
            },
            servers = listOf(McpServerConfig(id = "a", command = "x")),
        )
        repeat(5) { manager.refresh() }
        assertEquals(1, maximo, "la conexión vieja se cierra antes de abrir la nueva")
        assertEquals(1, abiertas)
        manager.close()
        assertEquals(0, abiertas)
    }

    @Test
    fun `un refresh cancelado cierra lo que alcanzo a abrir`() = runTest {
        val conexiones = mutableListOf<FakeConnection>()
        val listo = kotlinx.coroutines.CompletableDeferred<Unit>()
        val manager = McpManager(
            connector = { server ->
                if (server.id == "lento") {
                    listo.complete(Unit)
                    kotlinx.coroutines.awaitCancellation()
                }
                FakeConnection(server.id, server.id).also { conexiones += it }
            },
            servers = listOf(
                McpServerConfig(id = "rapido", command = "x"),
                McpServerConfig(id = "lento", command = "y"),
            ),
        )
        kotlinx.coroutines.coroutineScope {
            val job = launch { manager.refresh() }
            listo.await()
            job.cancel()
            job.join()
        }
        assertEquals(1, conexiones.size)
        assertTrue(conexiones[0].closed, "la conexión abierta antes de cancelar no puede quedar viva")
    }

    @Test
    fun `los servidores arrancan en paralelo y el estado sale en orden`() = runTest {
        // Cada conector espera a que el otro haya arrancado: en serie, el
        // primero esperaría para siempre y el timeout del test lo corta.
        val arrancados = java.util.concurrent.atomic.AtomicInteger()
        val ambos = kotlinx.coroutines.CompletableDeferred<Unit>()
        val manager = McpManager(
            connector = { server ->
                if (arrancados.incrementAndGet() == 2) ambos.complete(Unit)
                ambos.await()
                if (server.id == "a") kotlinx.coroutines.delay(50) // "a" termina último
                FakeConnection(server.id, server.id)
            },
            servers = listOf(
                McpServerConfig(id = "a", command = "x"),
                McpServerConfig(id = "b", command = "y"),
            ),
        )
        val tools = kotlinx.coroutines.withTimeout(5_000) { manager.refresh() }
        assertEquals(listOf("mcp__a__buscar", "mcp__b__buscar"), tools.map { it.spec.name })
        assertEquals(listOf("a", "b"), manager.statuses().map { it.serverId })
        assertTrue(manager.statuses().all { it.connected })
    }

    @Test
    fun `cerrar cierra las conexiones`() = runTest {
        val conexiones = mutableListOf<FakeConnection>()
        val manager = McpManager(
            connector = { FakeConnection(it.id, it.id).also { c -> conexiones += c } },
            servers = listOf(McpServerConfig(id = "a", command = "x")),
        )
        manager.refresh()
        manager.close()
        assertTrue(conexiones[0].closed)
        assertTrue(manager.tools().isEmpty())
    }

    @Test
    fun `el conector por defecto dice que falta el transporte`() = runTest {
        val manager = McpManager(servers = listOf(McpServerConfig(id = "a", command = "x")))
        manager.refresh()
        val estado = manager.statuses()[0]
        assertFalse(estado.connected)
        assertTrue(
            estado.error.contains("todavía no está implementado"),
            "el estado tiene que explicar por qué no conecta: ${estado.error}",
        )
    }

    @Test
    fun `la config de un servidor se valida`() {
        assertTrue(McpServerConfig(id = "a", command = "x").problems().isEmpty())
        assertTrue(McpServerConfig(id = "a", command = "").problems().isNotEmpty())
        assertTrue(McpServerConfig(id = "", command = "x").problems().isNotEmpty())
        assertTrue(McpServerConfig(id = "a", transport = "http", url = "http://x").problems().isEmpty())
    }
}
