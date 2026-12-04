package app.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.chat.ChatViewModel
import app.chat.guardarPerfil
import app.chat.leerPerfil
import app.chat.restaurarPerfil
import app.chat.setPerfil

/**
 * Perfil del asistente: nombre e identidad que el modelo recibe antes de
 * cada conversación (por defecto, Silvy de FunshiEngine).
 */
@Composable
internal fun PerfilSettings(vm: ChatViewModel) {
    val p = vm.config.perfil
    var nombre by remember(p.nombre) { mutableStateOf(p.nombre) }
    var texto by remember { mutableStateOf(vm.leerPerfil()) }
    var guardado by remember { mutableStateOf(texto) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Perfil del asistente", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Quién es el asistente y cómo responde. Se antepone a las instrucciones de cada modo " +
                            "(General, Docs y voz), así el modelo sabe su nombre y no se presenta como el producto " +
                            "de otra empresa. Archivo: ${p.archivo}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = p.activo, onCheckedChange = { vm.setPerfil(p.copy(activo = it)) })
            }
            if (!p.activo) return@Column
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = nombre,
                    onValueChange = { nombre = it },
                    label = { Text("Nombre") },
                    singleLine = true,
                    modifier = Modifier.width(240.dp),
                )
                OutlinedButton(
                    onClick = { vm.setPerfil(p.copy(nombre = nombre.trim().ifEmpty { "Silvy" })) },
                    enabled = nombre.trim() != p.nombre,
                ) { Text("Guardar nombre") }
            }
            OutlinedTextField(
                value = texto,
                onValueChange = { texto = it },
                label = { Text("Texto del perfil ({nombre} se reemplaza por el nombre)") },
                minLines = 8,
                maxLines = 20,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.guardarPerfil(texto); guardado = texto }, enabled = texto != guardado && texto.isNotBlank()) {
                    Text("Guardar perfil")
                }
                TextButton(onClick = { texto = vm.restaurarPerfil(); guardado = texto }) { Text("Restaurar el original") }
            }
        }
    }
}
