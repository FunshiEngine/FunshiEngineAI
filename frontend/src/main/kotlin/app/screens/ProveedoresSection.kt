package app.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chat.ChatViewModel
import app.chat.UiProveedor
import app.chat.listarModelosProveedor
import app.chat.refreshProveedores
import app.chat.usarModeloProveedor
import llm.provider.KeySource

/**
 * Proveedores de API: **una clave por proveedor** (en `credentials.json`,
 * enmascarada), compartida por todas sus APIs guardadas, la voz y la visión.
 * Cada fila deja cargar la clave (o `{env:VAR}` / `{file:ruta}`), probarla
 * listando los modelos y usar uno de esos modelos sin escribirlo.
 */
@Composable
internal fun ProveedoresSection(vm: ChatViewModel) {
    LaunchedEffect(Unit) { vm.refreshProveedores() }
    var abierto by remember { mutableStateOf<String?>(null) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Proveedores", style = MaterialTheme.typography.titleMedium)
            Text(
                "Una clave por proveedor, guardada aparte de la configuración (config/credentials.json). " +
                    "También sirve {env:VARIABLE}, {file:ruta} o la variable estándar (OPENAI_API_KEY, GEMINI_API_KEY…).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            vm.proveedores.forEachIndexed { i, p ->
                if (i > 0) HorizontalDivider()
                ProveedorFila(vm, p, abierto == p.keyId) {
                    abierto = if (abierto == p.keyId) null else p.keyId
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProveedorFila(vm: ChatViewModel, p: UiProveedor, abierto: Boolean, onToggle: () -> Unit) {
    val tenue = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(p.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(
                when {
                    // Una clave guardada se muestra siempre, aunque el servidor sea local.
                    p.source == KeySource.NINGUNA && !p.needsKey -> "sin clave (local)"
                    p.source == KeySource.NINGUNA -> "sin clave"
                    p.source == KeySource.VARIABLE_ENTORNO -> "${p.masked} · ${p.envVar}"
                    else -> "${p.masked} · ${p.source.descripcion}"
                } + if (p.apis > 0) " · ${p.apis} API(s)" else "",
                fontSize = 12.sp,
                color = if (p.needsKey && p.source == KeySource.NINGUNA) MaterialTheme.colorScheme.error else tenue,
            )
            Text(if (abierto) "  ▲" else "  ▼", fontSize = 12.sp, color = tenue)
        }
        if (!abierto) return@Column
        Spacer(Modifier.height(4.dp))
        // Los locales no la piden, pero un servidor propio puede exigirla (--api-key).
        ClaveField(vm, p.keyId, if (p.needsKey) "Clave" else "Clave (opcional)")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { vm.listarModelosProveedor(p) },
                enabled = vm.proveedorOcupado == null && p.baseUrl.isNotBlank(),
            ) { Text(if (vm.proveedorOcupado == p.keyId) "Consultando…" else "Probar y ver modelos", fontSize = 12.sp) }
            if (p.baseUrl.isNotBlank()) Text(p.baseUrl, fontSize = 11.sp, color = tenue, maxLines = 1)
        }
        vm.mensajeProveedor?.takeIf { it.first == p.keyId }?.let { (_, texto) ->
            Text(texto, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
        }
        val modelos = vm.modelosProveedor[p.keyId].orEmpty()
        if (modelos.isNotEmpty()) {
            var filtro by remember(p.keyId) { mutableStateOf("") }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = filtro,
                onValueChange = { filtro = it },
                label = { Text("Filtrar modelos (${modelos.size})") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            val visibles = modelos.filter { filtro.isBlank() || it.contains(filtro.trim(), ignoreCase = true) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                visibles.take(MAX_CHIPS).forEach { m ->
                    AssistChip(
                        onClick = { vm.usarModeloProveedor(p, m) },
                        enabled = !vm.busy,
                        label = { Text(m, fontSize = 11.sp) },
                    )
                }
            }
            if (visibles.size > MAX_CHIPS) {
                Text("…y ${visibles.size - MAX_CHIPS} más: filtra para encontrarlos.", fontSize = 11.sp, color = tenue)
            }
            Text("Clic en un modelo = usarlo en el chat (crea o activa su API).", fontSize = 11.sp, color = tenue)
        }
    }
}

private const val MAX_CHIPS = 40
