package app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.chat.ChatViewModel
import app.chat.addMcpServer
import app.chat.mcpArgsText
import app.chat.parseMcpArgs
import app.chat.refreshMcpTools
import app.chat.removeMcpServer
import app.chat.setMcpTimeoutSeconds
import app.chat.updateMcpServer
import app.ui.ThemedVerticalScrollbar
import rag.agent.ToolOrigin
import rag.mcp.McpServerConfig

/**
 * Pantalla MCP (P11): establecer conexiones con servidores MCP.
 *
 * Muestra el estado de cada servidor declarado, deja conectarlos y editar su
 * declaración sin salir de la pantalla. Las herramientas descubiertas quedan
 * registradas con el resto (origin MCP) y piden permiso por chat
 * (`/permitir-mcp`).
 */
@Composable
fun McpPane(vm: ChatViewModel) {
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp),
        ) {
            EncabezadoMcp(vm)
            Spacer(Modifier.height(16.dp))

            Text("Ajustes de conexión", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            NumberField(
                label = "Timeout de las peticiones MCP (segundos)",
                value = vm.config.mcp.timeoutMs / 1000,
                onValue = { vm.setMcpTimeoutSeconds(it) },
            )

            Spacer(Modifier.height(20.dp))
            Text("Servidores", style = MaterialTheme.typography.titleSmall)
            val servidores = vm.config.mcp.servers
            if (servidores.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "No hay servidores declarados. Agregá uno con el botón de abajo: " +
                        "un comando local (transporte stdio) cuya salida MCP habla JSON-RPC.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))

            servidores.forEachIndexed { index, server ->
                ServidorMcpCard(vm, index, server)
                Spacer(Modifier.height(12.dp))
            }

            Button(onClick = { vm.addMcpServer() }) {
                Text("Agregar servidor MCP")
            }
            Spacer(Modifier.height(16.dp))
        }
        ThemedVerticalScrollbar(
            adapter = rememberScrollbarAdapter(scroll),
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
        )
    }
}

/** Resumen: cuántos servidores conectaron y cuántas herramientas hay. */
@Composable
private fun EncabezadoMcp(vm: ChatViewModel) {
    val declarados = vm.config.mcp.servers
    val conectados = vm.mcpEstados.count { it.connected }
    val herramientas = vm.tools.byOrigin(ToolOrigin.MCP).size

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Conexiones MCP", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "El modelo puede usar las herramientas que expone un servidor MCP. " +
                    "Sólo el transporte stdio está implementado: el comando se lanza como " +
                    "proceso local y se le habla JSON-RPC. Las herramientas piden permiso " +
                    "aparte en cada chat (`/permitir-mcp`).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            val resumen = when {
                declarados.isEmpty() -> "Sin servidores declarados."
                else -> "$conectados de ${declarados.size} conectados · $herramientas herramienta(s)"
            }
            Text(resumen, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { vm.refreshMcpTools() },
                    enabled = !vm.mcpConectando,
                ) {
                    Text(if (vm.mcpConectando) "Conectando…" else "Conectar todos")
                }
                if (vm.mcpConectando) {
                    CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
                }
            }
        }
    }
}

/** Tarjeta de un servidor: estado, declaración editable y herramientas. */
@Composable
private fun ServidorMcpCard(vm: ChatViewModel, index: Int, server: McpServerConfig) {
    var id by remember(server) { mutableStateOf(server.id) }
    var nombre by remember(server) { mutableStateOf(server.name) }
    var comando by remember(server) { mutableStateOf(server.command) }
    var argumentos by remember(server) { mutableStateOf(mcpArgsText(server.args)) }
    var url by remember(server) { mutableStateOf(server.url) }
    var transporte by remember(server) { mutableStateOf(server.transport) }
    var habilitado by remember(server) { mutableStateOf(server.enabled) }

    fun guardar() {
        vm.updateMcpServer(index) {
            it.copy(
                id = id.trim(),
                name = nombre.trim(),
                command = comando.trim(),
                args = parseMcpArgs(argumentos),
                url = url.trim(),
                transport = transporte.trim().ifBlank { "stdio" },
                enabled = habilitado,
            )
        }
    }

    val estado = vm.mcpEstados.firstOrNull { it.serverId == server.id }
    val prefijo = "mcp__${ident(server.id)}__"
    val herramientas = vm.tools.byOrigin(ToolOrigin.MCP)
        .map { it.spec.name }
        .filter { it.startsWith(prefijo) }
        .map { it.removePrefix(prefijo) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        server.displayName.ifBlank { "Servidor nuevo" },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        estadoTexto(vm, server, estado),
                        style = MaterialTheme.typography.bodySmall,
                        color = estadoColor(vm, server, estado),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = habilitado,
                        onCheckedChange = {
                            habilitado = it
                            guardar()
                        },
                    )
                    IconButton(onClick = { vm.removeMcpServer(index) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Quitar servidor")
                    }
                }
            }

            if (herramientas.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Herramientas: " + herramientas.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = id,
                    onValueChange = { id = it },
                    label = { Text("Id") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = nombre,
                    onValueChange = { nombre = it },
                    label = { Text("Nombre") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { transporte = "stdio" }) {
                    Text(if (transporte.equals("stdio", true)) "stdio (activo)" else "stdio")
                }
                TextButton(onClick = { transporte = "http" }) {
                    Text(if (transporte.equals("http", true)) "http (activo)" else "http")
                }
            }

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = comando,
                onValueChange = { comando = it },
                label = { Text("Comando (transporte stdio)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = argumentos,
                onValueChange = { argumentos = it },
                label = { Text("Argumentos (uno por línea)") },
                minLines = 1,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("URL (transporte http, todavía no implementado)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = ::guardar) {
                    Text("Guardar y conectar")
                }
                if (server.problems().isNotEmpty()) {
                    Text(
                        server.problems().joinToString(" "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

/** Estado legible del servidor. */
private fun estadoTexto(vm: ChatViewModel, server: McpServerConfig, estado: rag.mcp.McpServerStatus?): String = when {
    !server.enabled -> "Deshabilitado en la configuración."
    vm.mcpConectando -> "Conectando…"
    estado == null -> "Sin conectar."
    estado.connected -> "Conectado · ${estado.toolCount} herramienta(s)."
    else -> estado.error
}

@Composable
private fun estadoColor(vm: ChatViewModel, server: McpServerConfig, estado: rag.mcp.McpServerStatus?) = when {
    !server.enabled -> MaterialTheme.colorScheme.onSurfaceVariant
    estado?.connected == true && !vm.mcpConectando -> MaterialTheme.colorScheme.primary
    estado != null && !vm.mcpConectando -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** Mismo saneado que el adaptador usa para los nombres calificados. */
private fun ident(raw: String): String =
    raw.trim().map { c -> if (c.isLetterOrDigit() || c == '_' || c == '-') c else '_' }
        .joinToString("")
        .ifBlank { "tool" }

/** Campo numérico: sólo guarda si el número es válido. */
@Composable
private fun NumberField(
    label: String,
    value: Long,
    onValue: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var texto by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = texto,
        onValueChange = { nuevo ->
            texto = nuevo
            val n = nuevo.toLongOrNull()
            if (n != null && n >= 0) onValue(n)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = KeyboardType.Number,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}
