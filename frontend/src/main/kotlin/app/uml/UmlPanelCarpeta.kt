package app.uml

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.nio.file.Path

/**
 * Estado del panel de una carpeta de contexto (P17): lo marcado y la carpeta
 * que se está mirando. [cupoArchivos] y [cupoBytes] son lo que dejan libre
 * los demás chips; [otrosBytes] lo que ya ocupan.
 */
class PanelCarpeta(
    val grupo: String,
    val raiz: Path,
    val candidatos: List<Candidato>,
    marcadosIniciales: Set<String>,
    val cupoArchivos: Int,
    val cupoBytes: Long,
    val otrosBytes: Long,
    val local: Boolean,
    /** Se abrió solo al agregar la carpeta (no entró entera), no con doble clic. */
    val recienAgregada: Boolean = false,
) {
    var marcados by mutableStateOf(marcadosIniciales)
    var dir by mutableStateOf("")

    val nombreRaiz: String get() = raiz.fileName?.toString() ?: raiz.toString()
    val uso: UsoContexto get() = usoDe(candidatos, marcados)
    val entra: Boolean get() = entraEnCupo(uso, cupoArchivos, cupoBytes)

    fun alternar(entrada: EntradaCarpeta) {
        marcados = when {
            entrada.carpeta -> alternarCarpeta(candidatos, entrada.relativa, marcados)
            entrada.relativa in marcados -> marcados - entrada.relativa
            else -> marcados + entrada.relativa
        }
    }

    /** Casilla de "todo lo de esta carpeta". */
    fun alternarActual() {
        marcados = alternarCarpeta(candidatos, dir, marcados)
    }

    fun truncar() {
        marcados = truncarSeleccion(candidatos, marcados, cupoArchivos, cupoBytes)
    }

    fun subir() {
        dir = dir.substringBeforeLast('/', "")
    }
}

private fun tamanio(bytes: Long): String = if (bytes < 1024) "$bytes B" else "${(bytes + 1023) / 1024} KB"

private fun estadoDe(marcados: Int, total: Int): ToggleableState = when {
    marcados == 0 -> ToggleableState.Off
    marcados == total -> ToggleableState.On
    else -> ToggleableState.Indeterminate
}

/** Panel encima de la pantalla UML: navegar la carpeta y marcar qué entra al contexto. */
@Composable
fun PanelCarpetaDialogo(state: UmlState) {
    val panel = state.panelCarpeta ?: return
    val cs = MaterialTheme.colorScheme
    Dialog(onDismissRequest = state::cerrarPanelCarpeta, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.width(780.dp).heightIn(max = 640.dp).fillMaxHeight(0.85f),
            color = cs.surfaceContainerHigh,
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(Modifier.fillMaxSize().padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Folder, null, Modifier.size(22.dp), tint = cs.primary)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Contexto: ${panel.nombreRaiz}/",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                    )
                    IconButton(onClick = state::cerrarPanelCarpeta) { Icon(Icons.Filled.Close, "Cerrar") }
                }
                Text(
                    "Marcá lo que querés que lea la IA. Clic en una carpeta para entrar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Migas(panel)
                Spacer(Modifier.height(6.dp))
                Lista(panel, Modifier.weight(1f).fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                Presupuesto(panel)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!panel.entra) {
                        Text(
                            "No entra: sacá archivos o tocá Truncar.",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.error,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = panel::truncar, enabled = !panel.entra, shape = RoundedCornerShape(10.dp)) {
                        Text("Truncar")
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = state::cerrarPanelCarpeta) { Text("Cancelar") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = state::aplicarPanelCarpeta, enabled = panel.entra, shape = RoundedCornerShape(10.dp)) {
                        Text("Aplicar")
                    }
                }
            }
        }
    }
}

/** Ruta de arriba: cada tramo vuelve a esa carpeta, como en el buscador de archivos. */
@Composable
private fun Migas(panel: PanelCarpeta) {
    val cs = MaterialTheme.colorScheme
    val todos = rutasBajo(panel.candidatos, panel.dir)
    Row(verticalAlignment = Alignment.CenterVertically) {
        TriStateCheckbox(
            state = estadoDe(todos.count { it in panel.marcados }, todos.size),
            onClick = panel::alternarActual,
            enabled = todos.isNotEmpty(),
        )
        migasDe(panel.nombreRaiz, panel.dir).forEachIndexed { i, (etiqueta, dir) ->
            if (i > 0) Text("/", color = cs.onSurfaceVariant)
            TextButton(onClick = { panel.dir = dir }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text(etiqueta, maxLines = 1)
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            "${todos.count { it in panel.marcados }} de ${todos.size} marcados aquí",
            style = MaterialTheme.typography.labelSmall,
            color = cs.onSurfaceVariant,
        )
    }
}

@Composable
private fun Lista(panel: PanelCarpeta, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val entradas = entradasDe(panel.candidatos, panel.dir, panel.marcados)
    Surface(modifier, color = cs.surfaceContainer, shape = RoundedCornerShape(10.dp)) {
        LazyColumn(Modifier.fillMaxSize().padding(vertical = 4.dp)) {
            if (panel.dir.isNotEmpty()) {
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable(onClick = panel::subir).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Spacer(Modifier.width(48.dp))
                        Icon(Icons.Outlined.ArrowUpward, null, Modifier.size(18.dp), tint = cs.onSurfaceVariant)
                        Spacer(Modifier.width(10.dp))
                        Text("..", color = cs.onSurfaceVariant)
                    }
                }
            }
            if (entradas.isEmpty()) {
                item {
                    Text(
                        "No hay archivos de código o diagramas en esta carpeta.",
                        Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            items(entradas, key = { it.relativa }) { e -> Fila(panel, e) }
        }
    }
}

@Composable
private fun Fila(panel: PanelCarpeta, e: EntradaCarpeta) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { if (e.carpeta) panel.dir = e.relativa else panel.alternar(e) }
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TriStateCheckbox(state = estadoDe(e.marcados, e.archivos), onClick = { panel.alternar(e) })
        Icon(
            if (e.carpeta) Icons.Outlined.Folder else Icons.Outlined.Description,
            null,
            Modifier.size(18.dp),
            tint = if (e.carpeta) cs.primary else cs.onSurfaceVariant,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            if (e.carpeta) "${e.nombre}/" else e.nombre,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            when {
                e.carpeta -> "${e.marcados} de ${e.archivos} · ${tamanio(e.bytes)}"
                e.bytes > MAX_BYTES_ARCHIVO -> "${tamanio(e.bytes)} (se corta en ${MAX_BYTES_ARCHIVO / 1024} KB)"
                else -> tamanio(e.bytes)
            },
            style = MaterialTheme.typography.labelSmall,
            color = cs.onSurfaceVariant,
        )
        if (e.carpeta) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Entrar", Modifier.padding(start = 4.dp, end = 8.dp).size(18.dp))
        } else {
            Spacer(Modifier.width(30.dp))
        }
    }
}

/** Barra de lo usado: el tope duro es [MAX_BYTES_CONTEXTO]; con modelo local, una marca en ~20 KB. */
@Composable
private fun Presupuesto(panel: PanelCarpeta) {
    val cs = MaterialTheme.colorScheme
    val uso = panel.uso
    val total = panel.otrosBytes + uso.bytes
    val color = if (panel.entra) cs.primary else cs.error
    Column {
        Text(
            "Esta carpeta: ${uso.archivos} archivo(s) de ${panel.cupoArchivos.coerceAtLeast(0)} libres · " +
                "Contexto total: ${tamanio(total)} de ${MAX_BYTES_CONTEXTO / 1024} KB",
            style = MaterialTheme.typography.labelMedium,
            color = if (panel.entra) cs.onSurface else cs.error,
        )
        Spacer(Modifier.height(6.dp))
        val colorMarca = cs.tertiary
        LinearProgressIndicator(
            progress = { (total.toFloat() / MAX_BYTES_CONTEXTO).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .drawWithContent {
                    drawContent()
                    if (panel.local) {
                        val x = size.width * (BYTES_AVISO_LOCAL.toFloat() / MAX_BYTES_CONTEXTO)
                        drawRect(colorMarca, Offset(x, 0f), Size(2.dp.toPx(), size.height))
                    }
                },
            color = color,
            trackColor = cs.surfaceVariant,
        )
        if (panel.local) {
            Spacer(Modifier.height(4.dp))
            Text(
                "La marca es lo que entra cómodo en el modelo local (unos ${BYTES_AVISO_LOCAL / 1024} KB)" +
                    if (total > BYTES_AVISO_LOCAL) ": con más, puede que no lea todo." else ".",
                style = MaterialTheme.typography.labelSmall,
                color = if (total > BYTES_AVISO_LOCAL) cs.tertiary else cs.onSurfaceVariant,
            )
        }
    }
}
