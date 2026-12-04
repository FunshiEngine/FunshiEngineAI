package app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chat.ChatViewModel
import app.chat.quitarClaveProveedor
import app.chat.setClaveProveedor
import llm.provider.KeySource

/**
 * Clave de API de un proveedor ([keyId] en `credentials.json`): muestra el
 * estado **enmascarado** y deja escribir una clave nueva (o una referencia
 * `{env:VAR}` / `{file:ruta}`) en un campo tipo contraseña con "Mostrar".
 * La clave guardada nunca vuelve al campo: sólo se reemplaza o se borra.
 */
@Composable
internal fun ClaveField(vm: ChatViewModel, keyId: String, titulo: String) {
    // Leer `proveedores` suscribe a sus cambios: tras guardar o borrar se repinta.
    vm.proveedores
    val cred = vm.llmService.credentials
    val source = cred.source(keyId)
    val masked = cred.masked(keyId)
    var nueva by remember(keyId) { mutableStateOf("") }
    var mostrar by remember(keyId) { mutableStateOf(false) }
    val tenue = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "$titulo: " + when (source) {
                KeySource.NINGUNA -> "sin clave"
                KeySource.VARIABLE_ENTORNO -> "$masked (variable ${cred.envVarInUse(keyId)})"
                else -> "$masked (${source.descripcion})"
            },
            fontSize = 12.sp,
            color = if (source == KeySource.NINGUNA) MaterialTheme.colorScheme.error else tenue,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = nueva,
                onValueChange = { nueva = it },
                label = { Text(if (source == KeySource.NINGUNA) "Clave o {env:VAR}" else "Reemplazar clave") },
                singleLine = true,
                visualTransformation = if (mostrar) VisualTransformation.None else PasswordVisualTransformation(),
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { mostrar = !mostrar }) { Text(if (mostrar) "Ocultar" else "Mostrar", fontSize = 12.sp) }
            OutlinedButton(
                onClick = {
                    vm.setClaveProveedor(keyId, nueva)
                    nueva = ""
                    mostrar = false
                },
                enabled = nueva.isNotBlank(),
            ) { Text("Guardar", fontSize = 12.sp) }
            if (cred.stored(keyId) != null) {
                TextButton(onClick = { vm.quitarClaveProveedor(keyId) }) { Text("Borrar", fontSize = 12.sp) }
            }
        }
    }
}
