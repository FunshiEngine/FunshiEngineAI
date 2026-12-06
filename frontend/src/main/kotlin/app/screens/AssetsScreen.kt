package app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * "Assets" (P10): por ahora un marcador de posición.
 *
 * La idea es que acá vivan las imágenes, fuentes y sonidos que el asistente
 * produce o recibe; hasta que exista el gestor, la pantalla sólo lo anuncia.
 */
@Composable
fun AssetsPane() {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            color = cs.surfaceContainer,
            shape = RoundedCornerShape(18.dp),
        ) {
            Column(
                Modifier.padding(horizontal = 40.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Outlined.Widgets, null, Modifier.size(44.dp), tint = cs.primary)
                Text(
                    "Assets",
                    Modifier.padding(top = 14.dp),
                    style = MaterialTheme.typography.headlineSmall,
                    color = cs.onSurface,
                )
                Text(
                    "En preparación: acá van a vivir las imágenes, fuentes y sonidos del proyecto.",
                    Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                )
                Text(
                    "Por ahora esta pantalla no hace nada.",
                    Modifier.padding(top = 12.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}
