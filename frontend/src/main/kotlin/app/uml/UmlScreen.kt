package app.uml

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chat.ChatViewModel
import app.ui.themedScrollbarStyle
import uml.model.UmlKind

/**
 * Pantalla "Diagramas UML" (P10).
 *
 * El editor Mermaid es la fuente de verdad: cada tecla reparsea y mueve la
 * vista previa. La IA propone un diagrama completo (o una corrección), pero
 * siempre entra al editor: nada se descarga sin pasar por los ojos del usuario.
 */
@Composable
fun UmlPane(vm: ChatViewModel, state: UmlState) {
    val cs = MaterialTheme.colorScheme

    LaunchedEffect(Unit) { state.iniciar() }

    Column(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { e -> atajoUml(state, e) }
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Cabecera(state)
        Barra(state)
        PanelIa(state)
        Column(Modifier.weight(1f).fillMaxWidth()) {
            Pestanias(state)
            if (state.activo == null) {
                SinPestanias(state, Modifier.weight(1f).fillMaxWidth())
            } else {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    key(state.activaId) {
                        Editor(state, Modifier.weight(0.42f).fillMaxHeight())
                        VistaPrevia(state, Modifier.weight(0.58f).fillMaxHeight())
                    }
                }
            }
        }
        if (state.aviso.isNotBlank()) Aviso(state.aviso) { state.limpiarAviso() }
        if (state.resultado.avisos.isNotEmpty()) {
            Text(
                "${state.resultado.avisos.size} línea(s) ignorada(s) al parsear: " +
                    state.resultado.avisos.take(2).joinToString(" · ") { "l${it.linea} ${it.mensaje}" },
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }

    state.cerrando?.let { doc ->
        AlertDialog(
            onDismissRequest = state::cancelarCerrar,
            title = { Text("¿Guardar ${doc.nombre}?") },
            text = {
                Text(
                    if (doc.ruta != null) {
                        "Tiene cambios sin guardar. Si la cerrás sin guardar, el texto queda en el historial."
                    } else {
                        "Nunca se guardó en un archivo. Si la cerrás sin guardar, el texto queda en el historial."
                    },
                )
            },
            confirmButton = { TextButton(onClick = state::guardarYCerrar) { Text("Guardar") } },
            dismissButton = {
                Row {
                    TextButton(onClick = state::descartarYCerrar) { Text("Cerrar sin guardar") }
                    TextButton(onClick = state::cancelarCerrar) { Text("Cancelar") }
                }
            },
        )
    }
    if (state.historialAbierto) DialogoHistorial(state)
    PanelCarpetaDialogo(state)
}

/** Ctrl+S guardar, Ctrl+Shift+S guardar como, Ctrl+W cerrar pestaña, Ctrl+Tab / Ctrl+Shift+Tab cambiar. */
private fun atajoUml(state: UmlState, e: KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown || !(e.isCtrlPressed || e.isMetaPressed)) return false
    return when (e.key) {
        Key.S -> { if (e.isShiftPressed) state.guardarComo() else state.guardar(); true }
        Key.W -> { state.pedirCerrar(state.activaId); true }
        Key.Tab -> { state.pestaniaSiguiente(if (e.isShiftPressed) -1 else 1); true }
        else -> false
    }
}

/** Ctrl+Z deshacer; Ctrl+Y o Ctrl+Shift+Z rehacer (reemplazan al deshacer interno del campo). */
private fun atajoEdicion(state: UmlState, e: KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown || !(e.isCtrlPressed || e.isMetaPressed)) return false
    return when {
        e.key == Key.Z && !e.isShiftPressed -> { state.deshacer(); true }
        e.key == Key.Y || (e.key == Key.Z && e.isShiftPressed) -> { state.rehacer(); true }
        else -> false
    }
}

/** Lugar del editor cuando se cerraron todas las pestañas. */
@Composable
private fun SinPestanias(state: UmlState, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(modifier = modifier, color = cs.surfaceContainer, shape = RoundedCornerShape(12.dp)) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("No hay diagramas abiertos", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            Spacer(Modifier.height(6.dp))
            Text(
                "Creá uno nuevo, abrí un archivo o pedile uno a la IA.",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { state.nuevo(UmlKind.CLASES) }, shape = RoundedCornerShape(10.dp)) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Nuevo diagrama de clases")
                }
                OutlinedButton(onClick = state::abrir, shape = RoundedCornerShape(10.dp)) {
                    Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Abrir")
                }
            }
        }
    }
}

/**
 * Fila de pestañas de los archivos abiertos (P16), pegada al editor. Con
 * muchas pestañas se desplaza: con la rueda del mouse, con la barra de abajo,
 * y sola hasta la activa cuando cambia (Ctrl+Tab, abrir, cerrar).
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun Pestanias(state: UmlState) {
    val cs = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    val distintivos = distintivosPestanias(state.documentos.map { it.nombre to (it.ruta ?: it.origen) })
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                // La rueda vertical mueve la fila en horizontal; se toma antes que
                // el scroll propio, que sólo atiende Shift+rueda o el touchpad.
                .onPointerEvent(PointerEventType.Scroll, PointerEventPass.Initial) { e ->
                    val d = e.changes.firstOrNull()?.scrollDelta ?: return@onPointerEvent
                    if (d.y == 0f || d.x != 0f) return@onPointerEvent
                    scroll.dispatchRawDelta(d.y * PASO_RUEDA_PESTANIAS)
                    e.changes.forEach { it.consume() }
                }
                .horizontalScroll(scroll),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            state.documentos.forEachIndexed { i, doc ->
                val activa = doc.id == state.activaId
                val alVista = remember(doc.id) { BringIntoViewRequester() }
                LaunchedEffect(activa, state.documentos.size) { if (activa) alVista.bringIntoView() }
                TooltipArea(
                    modifier = Modifier.bringIntoViewRequester(alVista),
                    tooltip = {
                        Surface(color = cs.inverseSurface, shape = RoundedCornerShape(6.dp)) {
                            Text(
                                (doc.ruta ?: doc.origen)?.toString() ?: "Sin guardar en un archivo",
                                Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.inverseOnSurface,
                            )
                        }
                    },
                ) {
                    Surface(
                        onClick = { state.activar(doc.id) },
                        color = if (activa) cs.secondaryContainer else cs.surfaceContainer,
                        contentColor = if (activa) cs.onSecondaryContainer else cs.onSurfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        border = if (activa) null else androidx.compose.foundation.BorderStroke(1.dp, cs.outlineVariant),
                    ) {
                        Row(
                            Modifier.padding(start = 12.dp, end = 2.dp).height(32.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                doc.nombre,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 220.dp),
                            )
                            // Con nombres repetidos, la carpeta que la distingue.
                            distintivos.getOrNull(i)?.let { carpeta ->
                                Text(
                                    " · $carpeta",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = (if (activa) cs.onSecondaryContainer else cs.onSurfaceVariant).copy(alpha = 0.7f),
                                    maxLines = 1,
                                    overflow = TextOverflow.StartEllipsis,
                                    modifier = Modifier.widthIn(max = 200.dp),
                                )
                            }
                            if (doc.editado) {
                                Spacer(Modifier.width(6.dp))
                                Box(Modifier.size(7.dp).background(cs.primary, CircleShape))
                            }
                            IconButton(onClick = { state.pedirCerrar(doc.id) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Filled.Close, "Cerrar ${doc.nombre}", Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
        }
        // La barra aparece sólo si las pestañas no entran.
        if (scroll.maxValue > 0) {
            HorizontalScrollbar(
                rememberScrollbarAdapter(scroll),
                Modifier.fillMaxWidth().padding(top = 3.dp),
                style = themedScrollbarStyle(),
            )
        }
    }
}

/** Píxeles por paso de la rueda en la fila de pestañas. */
private const val PASO_RUEDA_PESTANIAS = 60f

@Composable
private fun Cabecera(state: UmlState) {
    val cs = MaterialTheme.colorScheme
    // Alto fijo: los chips de tipo y "Sin guardar" aparecen y desaparecen sin mover la pantalla.
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.AccountTree, null, Modifier.size(22.dp), tint = cs.primary)
        Spacer(Modifier.width(10.dp))
        Text(
            "Diagramas UML",
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge,
            color = cs.onSurface,
        )
        val tipo = state.resultado.tipo
        if (tipo != null) {
            AssistChip(onClick = {}, label = { Text(tipo.etiqueta) })
            Spacer(Modifier.width(8.dp))
        }
        if (state.editado) {
            AssistChip(
                onClick = {},
                label = { Text("Sin guardar") },
                leadingIcon = null,
            )
        }
    }
}

@Composable
private fun Barra(state: UmlState) {
    var menuNuevo by remember { mutableStateOf(false) }
    var menuDescargar by remember { mutableStateOf(false) }
    val hayDocumento = state.activo != null
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            Button(onClick = { menuNuevo = true }, shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Nuevo")
            }
            DropdownMenu(expanded = menuNuevo, onDismissRequest = { menuNuevo = false }) {
                UmlKind.entries.forEach { kind ->
                    DropdownMenuItem(
                        text = { Text("${kind.etiqueta} (${kind.cabecera})") },
                        onClick = {
                            menuNuevo = false
                            state.nuevo(kind)
                        },
                    )
                }
            }
        }
        OutlinedButton(onClick = state::abrir, shape = RoundedCornerShape(10.dp)) {
            Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Abrir")
        }
        OutlinedButton(onClick = state::guardar, enabled = hayDocumento, shape = RoundedCornerShape(10.dp)) {
            Icon(Icons.Outlined.Save, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Guardar")
        }
        OutlinedButton(onClick = state::guardarComo, enabled = hayDocumento, shape = RoundedCornerShape(10.dp)) {
            Text("Guardar como")
        }
        Box {
            OutlinedButton(
                onClick = { menuDescargar = true },
                enabled = hayDocumento,
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Descargar")
            }
            DropdownMenu(expanded = menuDescargar, onDismissRequest = { menuDescargar = false }) {
                FormatoUml.entries.forEach { formato ->
                    DropdownMenuItem(
                        text = { Text(formato.etiqueta) },
                        onClick = {
                            menuDescargar = false
                            state.descargar(formato)
                        },
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        OutlinedButton(onClick = state::abrirHistorial, shape = RoundedCornerShape(10.dp)) {
            Icon(Icons.Outlined.History, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Historial")
        }
    }
}

@Composable
private fun DialogoHistorial(state: UmlState) {
    AlertDialog(
        onDismissRequest = state::cerrarHistorial,
        title = { Text("Historial de versiones") },
        text = {
            if (state.historial.isEmpty()) {
                Text(
                    "Todavía no hay versiones. Se archiva el diagrama anterior cada vez que la IA lo " +
                        "reemplaza y cuando cerrás una pestaña sin guardar, así no se pierde lo hecho.",
                )
            } else {
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    state.historial.forEach { version ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    version.fecha.ifBlank { version.archivo.fileName.toString() },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    version.titulo,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                                Text(
                                    if (version.bytes < 1024) "${version.bytes} B" else "${version.bytes / 1024} KB",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { state.restaurar(version) }) { Text("Abrir en pestaña") }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = state::cerrarHistorial) { Text("Cerrar") } },
    )
}

@Composable
private fun PanelIa(state: UmlState) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Filled.AutoAwesome, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                OutlinedTextField(
                    value = state.instruccion,
                    onValueChange = { state.instruccion = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Pedile un diagrama o una corrección: \"secuencia de inicio de sesión\"…") },
                    singleLine = true,
                    enabled = !state.generando,
                )
                if (state.generando) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                OutlinedButton(
                    onClick = state::agregarContexto,
                    enabled = !state.generando,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(Icons.Outlined.AttachFile, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Contexto")
                }
                Button(
                    onClick = state::generar,
                    enabled = !state.generando,
                    shape = RoundedCornerShape(10.dp),
                ) { Text("Generar") }
                OutlinedButton(
                    onClick = state::corregir,
                    enabled = !state.generando && state.activo != null,
                    shape = RoundedCornerShape(10.dp),
                ) { Text("Corregir") }
            }
            if (state.adjuntos.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    gruposDe(state.adjuntos).forEach { grupo -> ChipContexto(state, grupo) }
                }
            }
        }
    }
}

/** Chip de contexto: la × lo quita; una carpeta con doble clic abre su panel (P17). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChipContexto(state: UmlState, grupo: GrupoContexto) {
    val cs = MaterialTheme.colorScheme
    val chip = @Composable {
        Surface(
            modifier = if (grupo.carpeta) {
                Modifier.combinedClickable(onClick = {}, onDoubleClick = { state.abrirPanelCarpeta(grupo.grupo) })
            } else {
                Modifier
            },
            shape = RoundedCornerShape(8.dp),
            color = cs.surfaceContainerHigh,
            border = androidx.compose.foundation.BorderStroke(1.dp, cs.outlineVariant),
        ) {
            Row(Modifier.padding(start = 10.dp).height(32.dp), verticalAlignment = Alignment.CenterVertically) {
                if (grupo.carpeta) {
                    Icon(Icons.Outlined.Folder, null, Modifier.size(14.dp), tint = cs.primary)
                    Spacer(Modifier.width(6.dp))
                }
                Text(grupo.etiqueta, style = MaterialTheme.typography.labelMedium, color = cs.onSurface, maxLines = 1)
                IconButton(onClick = { state.quitarContexto(grupo.grupo) }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Filled.Close, "Quitar ${grupo.etiqueta}", Modifier.size(14.dp))
                }
            }
        }
    }
    if (!grupo.carpeta) {
        chip()
        return
    }
    TooltipArea(
        tooltip = {
            Surface(color = cs.inverseSurface, shape = RoundedCornerShape(6.dp)) {
                Text(
                    "Doble clic para elegir qué archivos entran",
                    Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.inverseOnSurface,
                )
            }
        },
    ) { chip() }
}

@Composable
private fun Editor(state: UmlState, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        color = cs.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.fillMaxSize().padding(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Editor Mermaid", style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
                Spacer(Modifier.weight(1f))
                val doc = state.activo
                IconButton(onClick = state::deshacer, enabled = doc?.puedeDeshacer == true, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, "Deshacer (Ctrl+Z)", Modifier.size(16.dp))
                }
                IconButton(onClick = state::rehacer, enabled = doc?.puedeRehacer == true, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.Redo, "Rehacer (Ctrl+Y)", Modifier.size(16.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    "${state.codigo.lineSequence().count()} líneas",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            // TextFieldValue local para poder ubicar el cursor cuando el texto
            // cambia desde afuera (deshacer, rehacer, IA). El key(activaId) de
            // UmlPane lo recrea al cambiar de pestaña.
            var campo by remember { mutableStateOf(TextFieldValue(state.codigo)) }
            if (campo.text != state.codigo) {
                campo = TextFieldValue(state.codigo, TextRange(cursorTrasCambio(campo.text, state.codigo)))
            }
            OutlinedTextField(
                value = campo,
                onValueChange = { nuevo ->
                    campo = nuevo
                    if (nuevo.text != state.codigo) state.cambiarTexto(nuevo.text)
                },
                modifier = Modifier.weight(1f).fillMaxWidth().onPreviewKeyEvent { e -> atajoEdicion(state, e) },
                textStyle = androidx.compose.ui.text.TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                ),
                placeholder = { Text("classDiagram …") },
            )
            val errores = state.resultado.errores
            if (errores.isEmpty()) {
                Row(
                    Modifier.padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Sintaxis válida",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary,
                    )
                    if (state.resultado.avisos.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${state.resultado.avisos.size} aviso(s)",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Column(Modifier.padding(top = 6.dp)) {
                    errores.take(3).forEach { problema ->
                        Text(
                            "Línea ${problema.linea}: ${problema.mensaje}",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.error,
                            maxLines = 2,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VistaPrevia(state: UmlState, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        color = cs.surface,
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, cs.outlineVariant),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Vista previa", style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = state::alejar) {
                    Icon(Icons.Outlined.ZoomOut, "Alejar", Modifier.size(18.dp), tint = cs.onSurfaceVariant)
                }
                Text(
                    if (state.ajustar) "Ajustada" else "${(state.zoom * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
                IconButton(onClick = state::acercar) {
                    Icon(Icons.Outlined.ZoomIn, "Acercar", Modifier.size(18.dp), tint = cs.onSurfaceVariant)
                }
                IconButton(onClick = state::ajustarVista) {
                    Icon(Icons.Outlined.FitScreen, "Ajustar a la ventana", Modifier.size(18.dp), tint = cs.onSurfaceVariant)
                }
            }
            Box(
                Modifier.weight(1f).fillMaxWidth().background(cs.surfaceContainerLowest),
            ) {
                EscenaCanvas(
                    escena = state.escena,
                    colores = coloresDelTema(cs),
                    modifier = Modifier.fillMaxSize().padding(8.dp),
                    escalaFija = if (state.ajustar) null else state.zoom,
                    arrastrable = !state.ajustar,
                    onZoom = state::fijarZoom,
                )
                if (state.resultado.errores.isNotEmpty()) {
                    Text(
                        "Hay errores: se muestra el último diagrama válido.",
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                            .background(cs.errorContainer, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onErrorContainer,
                    )
                }
            }
            Text(
                textoResumen(state) +
                    if (state.ajustar) " · rueda del mouse para acercar" else " · arrastrá para mover",
                Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

private fun textoResumen(state: UmlState): String {
    val d = state.resultado.diagrama ?: return "El texto todavía no es un diagrama reconocible."
    return when (d) {
        is uml.model.ClassDiagram -> "${d.clases.size} clase(s) · ${d.relaciones.size} relación(es)"
        is uml.model.SequenceDiagram ->
            "${d.participantes.size} participante(s) · ${d.mensajes.size} mensaje(s) · ${d.marcos.size} marco(s)"
        is uml.model.StateDiagram -> "${d.estados.size} estado(s) · ${d.transiciones.size} transición(es)"
        is uml.model.FlowDiagram -> "${d.nodos.size} nodo(s) · ${d.aristas.size} arista(s)"
    }
}

@Composable
private fun Aviso(texto: String, onCerrar: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(color = cs.secondaryContainer, shape = RoundedCornerShape(10.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                texto,
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSecondaryContainer,
                maxLines = 3,
            )
            IconButton(onClick = onCerrar, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Filled.Close, "Cerrar aviso", Modifier.size(16.dp), tint = cs.onSecondaryContainer)
            }
        }
    }
}
