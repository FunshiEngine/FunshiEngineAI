package app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chat.UiBinario

/**
 * Estado de un binario oficial (llama.cpp / whisper.cpp): versión activa,
 * anterior (respaldo), pendiente (se aplica al próximo arranque), rotas,
 * hardware detectado y selector de variante. Los botones los pone quien la usa.
 */
@Composable
internal fun BinarioCard(
    titulo: String,
    estado: UiBinario?,
    /** Variante configurada ("auto" o una fija). */
    variante: String,
    /** null = binario propio: no hay versiones que mostrar. */
    propio: String?,
    onVariante: (String) -> Unit,
    acciones: @Composable () -> Unit,
) {
    val tenue = MaterialTheme.colorScheme.onSurfaceVariant
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(titulo, style = MaterialTheme.typography.titleSmall)
            when {
                propio != null -> Text(
                    "Binario propio: $propio. La app no lo actualiza; vacía la ruta para usar el oficial.",
                    fontSize = 12.sp, color = tenue,
                )
                estado == null -> Text("Leyendo el estado…", fontSize = 12.sp, color = tenue)
                else -> {
                    Linea("En uso", estado.activa?.let { it + if (estado.validada) "" else " (sin probar todavía)" }
                        ?: "ninguno: se descarga la primera vez que haga falta")
                    estado.pendiente?.let { Linea("Pendiente", "$it · se aplica en el próximo arranque") }
                    estado.anterior?.let { Linea("Respaldo", "$it · se vuelve a ella si la nueva falla") }
                    estado.rotas.forEach { Linea("Rota", it, error = true) }
                    estado.descartadas.forEach { Linea("Variante descartada", it, error = true) }
                    Linea("Equipo", estado.hardware)
                    Linea("Variante para este equipo", estado.variante ?: "ninguna disponible")
                }
            }
            if (propio == null && estado != null && estado.candidatas.size > 1) {
                Spacer(Modifier.height(4.dp))
                Text("Variante", fontSize = 12.sp, color = tenue)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (listOf("auto") + estado.candidatas).forEach { v ->
                        FilterChip(
                            selected = variante == v,
                            onClick = { if (variante != v) onVariante(v) },
                            label = { Text(v, fontSize = 12.sp) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            acciones()
        }
    }
}

@Composable
private fun Linea(etiqueta: String, valor: String, error: Boolean = false) {
    Text(
        "$etiqueta: $valor",
        fontSize = 12.sp,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
