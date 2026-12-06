package app.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.core.Screen
import app.shell.Atajo
import llm.config.LlmMode

/**
 * Selector de modelo de la franja inferior del redactor: muestra el modelo en
 * uso y permite cambiar a otro ya montado sin salir de la conversación.
 *
 * Sólo lista modelos locales **descargados** y APIs guardadas. Si no hay
 * ninguno, el botón lleva directo a Modelos para descargar o configurar.
 */
@Composable
internal fun ModeloButton(vm: ChatViewModel) {
    val cs = MaterialTheme.colorScheme
    var abierto by remember { mutableStateOf(false) }
    val locales = vm.modelEntries.filter { it.downloaded }
    val apis = vm.apiPresets
    val hayOpciones = locales.isNotEmpty() || apis.isNotEmpty()

    fun irAModelos() {
        abierto = false
        vm.go(Screen.MODELS)
    }

    Atajo("Cambiar modelo", null) {
        Box {
            Row(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(cs.surfaceContainerHigh, RoundedCornerShape(10.dp))
                    .clickable {
                        if (hayOpciones) {
                            abierto = true
                        } else {
                            vm.status = "No hay modelos montados: descargá o configurá uno en Modelos."
                            irAModelos()
                        }
                    }
                    .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Memory, null, Modifier.size(15.dp), tint = cs.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(
                    vm.modeloActualEtiqueta(),
                    Modifier.widthIn(max = 240.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp), tint = cs.onSurfaceVariant)
            }
            DropdownMenu(
                expanded = abierto && hayOpciones,
                onDismissRequest = { abierto = false },
                modifier = Modifier.width(360.dp).heightIn(max = 460.dp),
            ) {
                if (locales.isNotEmpty()) {
                    Encabezado("Modelos locales")
                    locales.forEach { entry ->
                        val activo = vm.config.llm.mode == LlmMode.LOCAL && entry.active
                        OpcionModelo(
                            titulo = entry.preset.label,
                            detalle = entry.preset.file,
                            icono = Icons.Outlined.Memory,
                            activo = activo,
                            vision = entry.preset.vision,
                            enabled = !vm.busy,
                        ) {
                            abierto = false
                            vm.activateModel(entry)
                        }
                    }
                }
                if (locales.isNotEmpty() && apis.isNotEmpty()) HorizontalDivider()
                if (apis.isNotEmpty()) {
                    Encabezado("APIs remotas")
                    apis.forEach { api ->
                        val activo = vm.config.llm.mode == LlmMode.REMOTE && api.id == vm.activeApiId
                        OpcionModelo(
                            titulo = api.label,
                            detalle = api.model,
                            icono = Icons.Outlined.Cloud,
                            activo = activo,
                            vision = modeloRemotoVe(api.model),
                            enabled = !vm.busy,
                        ) {
                            abierto = false
                            vm.activateApi(api)
                        }
                    }
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Descargar o configurar modelos…") },
                    leadingIcon = { Icon(Icons.Outlined.Tune, null) },
                    onClick = ::irAModelos,
                )
            }
        }
    }
}

@Composable
private fun Encabezado(texto: String) {
    Text(
        texto.uppercase(),
        Modifier.padding(start = 14.dp, top = 8.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun OpcionModelo(
    titulo: String,
    detalle: String,
    icono: androidx.compose.ui.graphics.vector.ImageVector,
    activo: Boolean,
    vision: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    DropdownMenuItem(
        enabled = enabled,
        onClick = onClick,
        leadingIcon = { Icon(icono, null, tint = if (activo) cs.primary else cs.onSurfaceVariant) },
        trailingIcon = { if (activo) Icon(Icons.Filled.Check, "Activo", tint = cs.primary) },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        titulo,
                        Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (activo) cs.primary else cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (vision) {
                        Spacer(Modifier.width(6.dp))
                        Surface(color = cs.secondaryContainer, shape = RoundedCornerShape(4.dp)) {
                            Text(
                                "visión",
                                Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                fontSize = 9.sp,
                                color = cs.onSecondaryContainer,
                            )
                        }
                    }
                }
                Text(
                    detalle,
                    fontSize = 11.sp,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    )
}

/** Etiqueta corta del modelo en uso, para el botón de la cabecera. */
internal fun ChatViewModel.modeloActualEtiqueta(): String = when (config.llm.mode) {
    LlmMode.LOCAL -> modelEntries.firstOrNull { it.active }?.preset?.label
        ?: config.llm.localModelLabel()
    LlmMode.REMOTE -> apiPresets.firstOrNull { it.id == activeApiId }?.label
        ?: config.llm.modelName.ifBlank { "API remota" }
}
