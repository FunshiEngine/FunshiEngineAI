package app.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.Image
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.toComposeImageBitmap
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.assets.AssetsState
import app.assets.DocumentoAsset
import app.assets.distintivosPestaniasAsset
import app.chat.ChatViewModel
import app.ui.ThemedVerticalScrollbar
import app.ui.themedScrollbarStyle
import assets.config.PixelGenerationMode
import assets.config.PixelSpriteType
import assets.diffusion.ImageModelCatalog
import org.jetbrains.skia.Image as SkiaImage
import java.nio.file.Files

private const val PASO_RUEDA_PESTANIAS_ASSETS = 60f

/**
 * Pantalla "Assets" (P19): estudio de pixel art multi-pestaña con persistencia
 * de sesión, historial de versiones, agente pintor y difusión local Pixel Art XL.
 *
 * Réplica fiel de la estructura y ergonomía de `UmlPane` (P16):
 * cabecera fija -> barra de acciones -> panel de IA horizontal -> fila de
 * pestañas con scroll, punto de sin guardar y confirmación al cerrar -> espacio
 * de trabajo en 2 tarjetas limpias.
 */
@Composable
fun AssetsPane(vm: ChatViewModel, state: AssetsState) {
    LaunchedEffect(Unit) { state.iniciar() }

    Column(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { e -> atajoAssets(state, e) }
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CabeceraAssets(state)
        BarraAssets(state)
        PanelIaAssets(state)

        Column(Modifier.weight(1f).fillMaxWidth()) {
            PestaniasAssets(state)
            val doc = state.activo
            if (doc == null) {
                SinPestaniasAssets(state, Modifier.weight(1f).fillMaxWidth())
            } else {
                Row(
                    Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    key(doc.id) {
                        PanelLienzo(state, doc, Modifier.weight(0.62f).fillMaxHeight())
                        PanelPaletaYActividad(state, doc, Modifier.weight(0.38f).fillMaxHeight())
                    }
                }
            }
        }

        if (state.errorMessage.isNotBlank()) {
            AvisoAssets(state.errorMessage, esError = true) { state.limpiarMensajes() }
        } else if (state.statusMessage.isNotBlank()) {
            AvisoAssets(state.statusMessage, esError = false) { state.limpiarMensajes() }
        }
        state.licenseWarning?.let { warn ->
            Text(
                warn,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }

    // Confirmación al cerrar una pestaña con cambios sin guardar (igual que UmlPane)
    state.cerrando?.let { doc ->
        AlertDialog(
            onDismissRequest = state::cancelarCerrar,
            title = { Text("¿Guardar ${doc.nombre}?") },
            text = {
                Text(
                    if (doc.ruta != null) {
                        "Tiene cambios sin guardar. Si la cerrás sin guardar, queda una copia en el historial."
                    } else {
                        "Nunca se guardó en un archivo. Si la cerrás sin guardar, queda una copia en el historial."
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

    if (state.historialAbierto) DialogoHistorialAssets(state)
    if (state.dialogoDifusionAbierto) DialogoDifusionSdxl(state)
    if (state.dialogoExportarAbierto) DialogoExportarProyecto(state)
}

/** Ctrl+S guardar, Ctrl+Shift+S guardar como, Ctrl+W cerrar pestaña, Ctrl+Tab cambiar, Ctrl+Z/Y deshacer/rehacer. */
private fun atajoAssets(state: AssetsState, e: KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown || !(e.isCtrlPressed || e.isMetaPressed)) return false
    return when {
        e.key == Key.S -> { if (e.isShiftPressed) state.guardarComo() else state.guardar(); true }
        e.key == Key.W -> { state.pedirCerrar(state.activaId); true }
        e.key == Key.Tab -> { state.pestaniaSiguiente(if (e.isShiftPressed) -1 else 1); true }
        e.key == Key.Z && !e.isShiftPressed -> { state.undo(); true }
        e.key == Key.Y || (e.key == Key.Z && e.isShiftPressed) -> { state.redo(); true }
        else -> false
    }
}

@Composable
private fun CabeceraAssets(state: AssetsState) {
    val cs = MaterialTheme.colorScheme
    val doc = state.activo
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Widgets, null, Modifier.size(22.dp), tint = cs.primary)
        Spacer(Modifier.width(10.dp))
        Text(
            "Assets",
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge,
            color = cs.onSurface,
        )
        if (doc != null) {
            AssistChip(
                onClick = {},
                label = { Text("${doc.canvasSize}×${doc.canvasSize} · ${etiquetaTipo(doc.spriteType)}") },
            )
            Spacer(Modifier.width(8.dp))
        }
        if (doc?.editado == true) {
            AssistChip(onClick = {}, label = { Text("Sin guardar") })
            Spacer(Modifier.width(8.dp))
        }
        AssistChip(
            onClick = { state.refreshEnvironment() },
            label = {
                Text(if (state.assetsBinaryPath != null) "FunshiAssets listo" else "FunshiAssets no detectado")
            },
            leadingIcon = {
                Icon(
                    if (state.assetsBinaryPath != null) Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber,
                    null,
                    Modifier.size(16.dp),
                    tint = if (state.assetsBinaryPath != null) cs.primary else cs.error,
                )
            },
        )
    }
}

@Composable
private fun BarraAssets(state: AssetsState) {
    var menuNuevo by remember { mutableStateOf(false) }
    var menuExportar by remember { mutableStateOf(false) }
    var menuTipo by remember { mutableStateOf(false) }
    val hayDoc = state.activo != null

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // Nuevo -> abre una pestaña nueva sin pisar lo que estás editando
        Box {
            Button(onClick = { menuNuevo = true }, shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Nuevo")
            }
            DropdownMenu(expanded = menuNuevo, onDismissRequest = { menuNuevo = false }) {
                listOf(16, 24, 32, 48, 64, 128).forEach { sz ->
                    DropdownMenuItem(
                        text = { Text("Nueva pestaña ${sz}×${sz} px") },
                        onClick = {
                            menuNuevo = false
                            state.nuevaPestania(sz)
                        },
                    )
                }
            }
        }

        OutlinedButton(onClick = state::abrirImagenEnPestania, shape = RoundedCornerShape(10.dp)) {
            Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Abrir")
        }

        OutlinedButton(onClick = state::guardar, enabled = hayDoc, shape = RoundedCornerShape(10.dp)) {
            Icon(Icons.Outlined.Save, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Guardar")
        }

        OutlinedButton(onClick = state::guardarComo, enabled = hayDoc, shape = RoundedCornerShape(10.dp)) {
            Text("Guardar como")
        }

        // Exportar (Autotile 16 / Proyecto MCP)
        Box {
            OutlinedButton(onClick = { menuExportar = true }, enabled = hayDoc, shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Exportar")
            }
            DropdownMenu(expanded = menuExportar, onDismissRequest = { menuExportar = false }) {
                DropdownMenuItem(
                    text = { Text("Generar Autotile (16 variantes + Tiled JSON)") },
                    onClick = {
                        menuExportar = false
                        state.generateAutotiles()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Enviar a proyecto FunshiEngine (MCP)") },
                    onClick = {
                        menuExportar = false
                        state.refreshMcpProjects()
                        state.dialogoExportarAbierto = true
                    },
                )
            }
        }

        // Tipo de sprite de la pestaña activa
        if (hayDoc) {
            Box {
                OutlinedButton(onClick = { menuTipo = true }, shape = RoundedCornerShape(10.dp)) {
                    Text(etiquetaTipo(state.activo!!.spriteType))
                }
                DropdownMenu(expanded = menuTipo, onDismissRequest = { menuTipo = false }) {
                    PixelSpriteType.entries.forEach { t ->
                        DropdownMenuItem(
                            text = { Text(etiquetaTipo(t)) },
                            onClick = {
                                menuTipo = false
                                state.cambiarTipo(t)
                            },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.weight(1f))

        OutlinedButton(onClick = { state.dialogoDifusionAbierto = true }, shape = RoundedCornerShape(10.dp)) {
            Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Difusión SDXL")
        }

        OutlinedButton(onClick = state::abrirHistorial, shape = RoundedCornerShape(10.dp)) {
            Icon(Icons.Outlined.History, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Historial")
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun PestaniasAssets(state: AssetsState) {
    val cs = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    val distintivos = distintivosPestaniasAsset(state.documentos.map { it.nombre to (it.ruta ?: it.origen) })
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .onPointerEvent(PointerEventType.Scroll, PointerEventPass.Initial) { e ->
                    val d = e.changes.firstOrNull()?.scrollDelta ?: return@onPointerEvent
                    if (d.y == 0f || d.x != 0f) return@onPointerEvent
                    scroll.dispatchRawDelta(d.y * PASO_RUEDA_PESTANIAS_ASSETS)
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
                        border = if (activa) null else BorderStroke(1.dp, cs.outlineVariant),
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
        if (scroll.maxValue > 0) {
            HorizontalScrollbar(
                rememberScrollbarAdapter(scroll),
                Modifier.fillMaxWidth().padding(top = 3.dp),
                style = themedScrollbarStyle(),
            )
        }
    }
}

@Composable
private fun SinPestaniasAssets(state: AssetsState, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(modifier = modifier, color = cs.surfaceContainer, shape = RoundedCornerShape(12.dp)) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("No hay assets abiertos", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            Spacer(Modifier.height(6.dp))
            Text(
                "Creá un lienzo nuevo, abrí una imagen o pedile un sprite a la IA.",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { state.nuevaPestania(32) }, shape = RoundedCornerShape(10.dp)) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Nuevo sprite 32×32")
                }
                OutlinedButton(onClick = state::abrirImagenEnPestania, shape = RoundedCornerShape(10.dp)) {
                    Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Abrir")
                }
            }
        }
    }
}

@Composable
private fun PanelIaAssets(state: AssetsState) {
    val cs = MaterialTheme.colorScheme
    var menuModo by remember { mutableStateOf(false) }

    Surface(
        color = cs.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Filled.AutoAwesome, null, Modifier.size(18.dp), tint = cs.primary)
                OutlinedTextField(
                    value = state.prompt,
                    onValueChange = { state.prompt = it },
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text("Describí un sprite o un cambio: \"espada medieval con contorno oscuro\"…")
                    },
                    singleLine = true,
                    enabled = !state.running,
                )
                if (state.running) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }

                OutlinedButton(
                    onClick = state::seleccionarImagenReferencia,
                    enabled = !state.running,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(Icons.Outlined.AttachFile, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Referencia")
                }

                Box {
                    OutlinedButton(
                        onClick = { menuModo = true },
                        enabled = !state.running,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(etiquetaModo(state.mode))
                    }
                    DropdownMenu(expanded = menuModo, onDismissRequest = { menuModo = false }) {
                        PixelGenerationMode.entries.forEach { m ->
                            DropdownMenuItem(
                                text = { Text(etiquetaModoLarga(m)) },
                                onClick = {
                                    menuModo = false
                                    state.mode = m
                                },
                            )
                        }
                    }
                }

                if (state.running) {
                    OutlinedButton(onClick = state::cancelGeneration, shape = RoundedCornerShape(10.dp)) {
                        Text("Detener")
                    }
                } else {
                    Button(onClick = state::generate, shape = RoundedCornerShape(10.dp)) {
                        Text("Generar")
                    }
                    OutlinedButton(
                        onClick = state::refineWithChat,
                        enabled = state.activo?.tieneContenido == true && state.prompt.isNotBlank(),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Refinar")
                    }
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                state.sourceImagePath?.let { img ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = cs.surfaceContainerHigh,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                    ) {
                        Row(
                            Modifier.padding(start = 10.dp).height(30.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Image, null, Modifier.size(14.dp), tint = cs.primary)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                img.fileName.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 180.dp),
                            )
                            IconButton(onClick = state::quitarImagenReferencia, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Filled.Close, "Quitar imagen", Modifier.size(14.dp))
                            }
                        }
                    }
                }

                FilterChip(
                    selected = state.removeBackground == "border_flood",
                    onClick = {
                        state.removeBackground = if (state.removeBackground == "border_flood") "none" else "border_flood"
                    },
                    label = { Text("Sin fondo") },
                )
                if (state.mode == PixelGenerationMode.DIFFUSION || state.mode == PixelGenerationMode.HYBRID) {
                    FilterChip(
                        selected = state.isometric,
                        onClick = { state.isometric = !state.isometric },
                        label = { Text("Isométrico") },
                    )
                    FilterChip(
                        selected = state.useLcm,
                        onClick = { state.useLcm = !state.useLcm },
                        label = { Text("LCM 8 pasos") },
                    )
                }
            }
        }
    }
}

@Composable
private fun PanelLienzo(state: AssetsState, doc: DocumentoAsset, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        color = cs.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, cs.outlineVariant),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PestaniaPildora(
                    etiqueta = "Lienzo",
                    activa = !doc.vistaAutotile,
                    onClick = { doc.vistaAutotile = false },
                )
                PestaniaPildora(
                    etiqueta = "Autotile (16)",
                    activa = doc.vistaAutotile,
                    onClick = { doc.vistaAutotile = true },
                )

                Spacer(Modifier.weight(1f))

                if (!doc.vistaAutotile) {
                    IconButton(onClick = state::undo, enabled = doc.puedeDeshacer, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, "Deshacer (Ctrl+Z)", Modifier.size(18.dp))
                    }
                    IconButton(onClick = state::redo, enabled = doc.puedeRehacer, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.Redo, "Rehacer (Ctrl+Y)", Modifier.size(18.dp))
                    }
                    IconButton(onClick = { state.showGrid = !state.showGrid }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Outlined.GridOn,
                            "Mostrar u ocultar grilla",
                            Modifier.size(18.dp),
                            tint = if (state.showGrid) cs.primary else cs.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = state::alejar, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.ZoomOut, "Alejar", Modifier.size(18.dp), tint = cs.onSurfaceVariant)
                    }
                    Text(
                        if (doc.ajustarVista) "Ajustado" else "${(doc.zoom * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                    IconButton(onClick = state::acercar, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.ZoomIn, "Acercar", Modifier.size(18.dp), tint = cs.onSurfaceVariant)
                    }
                    IconButton(onClick = state::ajustarAlLienzo, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.FitScreen, "Ajustar a la ventana", Modifier.size(18.dp), tint = cs.onSurfaceVariant)
                    }
                }
            }

            Box(
                Modifier.weight(1f).fillMaxWidth().background(cs.surfaceContainerLowest),
                contentAlignment = Alignment.Center,
            ) {
                if (doc.vistaAutotile) {
                    VistaAutotile(state, doc)
                } else {
                    LienzoPixelInteractivo(state, doc)
                }
            }

            Text(
                if (doc.vistaAutotile) {
                    "16 variantes de máscara de 4 bits (N=1, E=2, S=4, O=8) · compatible con Tiled JSON"
                } else {
                    "${doc.canvasSize}×${doc.canvasSize} px · ${doc.palette.size} colores · clic o arrastre para pintar"
                },
                Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PestaniaPildora(etiqueta: String, activa: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        color = if (activa) cs.secondaryContainer else cs.surfaceContainer,
        contentColor = if (activa) cs.onSecondaryContainer else cs.onSurfaceVariant,
        shape = RoundedCornerShape(8.dp),
        border = if (activa) null else BorderStroke(1.dp, cs.outlineVariant),
    ) {
        Text(
            etiqueta,
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun LienzoPixelInteractivo(state: AssetsState, doc: DocumentoAsset) {
    val cs = MaterialTheme.colorScheme
    val grid = doc.pixels
    val dim = grid.size.coerceAtLeast(1)
    val colors = remember(doc.palette) { doc.palette.map { parsearHex(it) } }
    val cuadroA = cs.surfaceContainer
    val cuadroB = cs.surfaceContainerHigh
    val lineaGrilla = cs.outline.copy(alpha = 0.25f)

    val densidad = LocalDensity.current
    var ladoBasePx by remember { mutableStateOf(0) }
    val tamanoCanvas = if (doc.ajustarVista || ladoBasePx <= 0) {
        Modifier.fillMaxSize().aspectRatio(1f)
    } else {
        val baseLado = with(densidad) { ladoBasePx.toDp() }
        Modifier.size((baseLado * doc.zoom).coerceAtLeast(160.dp))
    }

    Box(
        Modifier
            .fillMaxSize()
            .padding(16.dp)
            .onSizeChanged { tam ->
                if (!doc.ajustarVista) {
                    val m = minOf(tam.width, tam.height)
                    if (m > 0 && m != ladoBasePx) ladoBasePx = m
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = tamanoCanvas
                .border(1.dp, cs.outlineVariant)
                .pointerInput(doc.id, dim) {
                    detectTapGestures { offset ->
                        val cell = size.width.toFloat() / dim
                        state.paintPixel((offset.x / cell).toInt(), (offset.y / cell).toInt(), recordUndo = true)
                    }
                }
                .pointerInput(doc.id, dim) {
                    detectDragGestures { change, _ ->
                        val cell = size.width.toFloat() / dim
                        state.paintPixel((change.position.x / cell).toInt(), (change.position.y / cell).toInt(), recordUndo = false)
                    }
                },
        ) {
            val cellW = size.width / dim
            val cellH = size.height / dim
            for (y in 0 until dim) {
                val row = grid.getOrNull(y) ?: continue
                for (x in 0 until dim) {
                    val idx = row.getOrElse(x) { -1 }
                    val fill = if (idx in colors.indices) colors[idx] else if ((x + y) % 2 == 0) cuadroA else cuadroB
                    drawRect(
                        color = fill,
                        topLeft = Offset(x * cellW, y * cellH),
                        size = Size(cellW + 0.5f, cellH + 0.5f),
                    )
                }
            }
            if (state.showGrid && dim <= 64) {
                for (i in 1 until dim) {
                    drawLine(lineaGrilla, Offset(i * cellW, 0f), Offset(i * cellW, size.height), strokeWidth = 1f)
                    drawLine(lineaGrilla, Offset(0f, i * cellH), Offset(size.width, i * cellH), strokeWidth = 1f)
                }
            }
        }
    }
}

@Composable
private fun VistaAutotile(state: AssetsState, doc: DocumentoAsset) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val sheet = doc.autotileSheetPath
        if (sheet != null && Files.isRegularFile(sheet)) {
            val bitmap = remember(sheet, Files.getLastModifiedTime(sheet)) {
                runCatching { SkiaImage.makeFromEncoded(Files.readAllBytes(sheet)).toComposeImageBitmap() }.getOrNull()
            }
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "Hoja de 16 variantes autotile",
                    modifier = Modifier.size(300.dp).border(1.dp, cs.outlineVariant),
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.None,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(sheet.fileName.toString(), style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
            doc.autotileJsonPath?.let {
                Text("Tiled JSON: ${it.fileName}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
            Spacer(Modifier.height(14.dp))
            OutlinedButton(onClick = state::generateAutotiles, enabled = !state.running, shape = RoundedCornerShape(10.dp)) {
                Text("Regenerar desde el lienzo")
            }
        } else {
            Text("Todavía no hay variantes autotile", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
            Spacer(Modifier.height(6.dp))
            Text(
                "Dibujá o generá un bloque base en el lienzo y generá las 16 combinaciones listas para Tilemap.",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = state::generateAutotiles, enabled = !state.running, shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Outlined.ViewModule, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Generar Autotile (16)")
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PanelPaletaYActividad(state: AssetsState, doc: DocumentoAsset, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    var menuPaleta by remember { mutableStateOf(false) }
    val scrollLog = rememberScrollState()

    Surface(
        modifier = modifier,
        color = cs.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Paleta", style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
                Spacer(Modifier.weight(1f))
                Box {
                    TextButton(onClick = { menuPaleta = true }) {
                        Text(etiquetaPaleta(doc.palettePreset))
                    }
                    DropdownMenu(expanded = menuPaleta, onDismissRequest = { menuPaleta = false }) {
                        listOf("endesga16", "pico8", "gb4", "dungeon16", "terreno16").forEach { p ->
                            DropdownMenuItem(
                                text = { Text(etiquetaPaleta(p)) },
                                onClick = {
                                    menuPaleta = false
                                    state.loadPresetPalette(p)
                                },
                            )
                        }
                    }
                }
                TextButton(onClick = state::extractPaletteFromSource, enabled = state.sourceImagePath != null) {
                    Text("Extraer")
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val borradorActivo = state.selectedColorIndex == -1
                Surface(
                    onClick = { state.selectedColorIndex = -1 },
                    color = if (borradorActivo) cs.secondaryContainer else cs.surfaceContainerHigh,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(if (borradorActivo) 1.5.dp else 1.dp, if (borradorActivo) cs.primary else cs.outlineVariant),
                ) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Clear, null, Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Borrador", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Text(
                    if (borradorActivo) "Transparente (-1)"
                    else "Índice ${state.selectedColorIndex} · ${doc.palette.getOrElse(state.selectedColorIndex) { "" }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                doc.palette.chunked(8).forEachIndexed { rowIdx, fila ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        fila.forEachIndexed { colIdx, hex ->
                            val idx = rowIdx * 8 + colIdx
                            val activo = state.selectedColorIndex == idx
                            TooltipArea(
                                modifier = Modifier.weight(1f),
                                tooltip = {
                                    Surface(color = cs.inverseSurface, shape = RoundedCornerShape(6.dp)) {
                                        Text(
                                            "#$idx · $hex",
                                            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.inverseOnSurface,
                                        )
                                    }
                                },
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(parsearHex(hex))
                                        .border(
                                            width = if (activo) 2.5.dp else 1.dp,
                                            color = if (activo) cs.primary else cs.outlineVariant,
                                            shape = RoundedCornerShape(6.dp),
                                        )
                                        .clickable { state.selectedColorIndex = idx },
                                )
                            }
                        }
                        repeat(8 - fila.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            HorizontalDivider(color = cs.outlineVariant)

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Actividad del agente", style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
                Spacer(Modifier.weight(1f))
                if (state.stepLogs.isNotEmpty()) {
                    Text("${state.stepLogs.size} evento(s)", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                }
            }

            Surface(
                color = cs.surfaceContainerLowest,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                Box(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(scrollLog).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (state.stepLogs.isEmpty()) {
                            Text(
                                "Cuando generes o refines un sprite con IA vas a ver acá cada herramienta que usa el agente.",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        } else {
                            state.stepLogs.forEach { linea ->
                                Text(
                                    linea,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.5.sp,
                                    color = cs.onSurface,
                                )
                            }
                        }
                    }
                    ThemedVerticalScrollbar(
                        adapter = rememberScrollbarAdapter(scrollLog),
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@Composable
private fun DialogoHistorialAssets(state: AssetsState) {
    AlertDialog(
        onDismissRequest = state::cerrarHistorial,
        title = { Text("Historial de versiones") },
        text = {
            if (state.historial.isEmpty()) {
                Text(
                    "Todavía no hay versiones. Se archiva el sprite anterior cada vez que la IA lo " +
                        "reemplaza y cuando cerrás una pestaña sin guardar, así no se pierde lo hecho.",
                )
            } else {
                Column(Modifier.widthIn(min = 420.dp).heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    state.historial.forEach { version ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    version.fecha,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    "${version.nombre} · ${version.canvasSize}×${version.canvasSize} px",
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
                            TextButton(onClick = { state.restaurarVersion(version) }) { Text("Abrir en pestaña") }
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
private fun DialogoDifusionSdxl(state: AssetsState) {
    val cs = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    AlertDialog(
        onDismissRequest = { state.dialogoDifusionAbierto = false },
        title = { Text("Difusión local · Pixel Art XL (SDXL)") },
        text = {
            Column(
                Modifier.widthIn(min = 520.dp, max = 640.dp).heightIn(max = 460.dp).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Motor stable-diffusion.cpp", style = MaterialTheme.typography.titleSmall)
                        Text("Equipo: ${state.hardwareSummary}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        Text(
                            if (state.sdBinaryPath != null) "Binario listo: ${state.sdBinaryPath}" else "Sin instalar: se descarga por release oficial.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                        if (state.sdProgress.isNotBlank()) {
                            Text(state.sdProgress, style = MaterialTheme.typography.labelMedium, color = cs.primary)
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = state::installSdBinary,
                                enabled = !state.sdBusy,
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text(if (state.sdBinaryPath != null) "Verificar binario" else "Instalar stable-diffusion.cpp")
                            }
                            OutlinedButton(
                                onClick = {
                                    AssetsState.elegirArchivo(
                                        guardar = false,
                                        titulo = "Importar LoRA .safetensors (Civitai v1.1)",
                                    )?.let { state.importExternalLora(it) }
                                },
                                enabled = !state.sdBusy,
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("Importar .safetensors")
                            }
                        }
                    }
                }

                Text("Modelos oficiales (Hugging Face)", style = MaterialTheme.typography.titleSmall)
                ImageModelCatalog.presets.forEach { preset ->
                    val instalado = preset.id in state.installedPresets
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(preset.name, style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "${preset.sizeMb} MB · Licencia: ${preset.license}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                )
                                Text(preset.notes, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            }
                            if (instalado) {
                                AssistChip(onClick = {}, label = { Text("Instalado") })
                            } else {
                                OutlinedButton(
                                    onClick = { state.downloadImagePreset(preset) },
                                    enabled = !state.sdBusy,
                                    shape = RoundedCornerShape(10.dp),
                                ) { Text("Descargar") }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { state.dialogoDifusionAbierto = false }) { Text("Cerrar") }
        },
    )
}

@Composable
private fun DialogoExportarProyecto(state: AssetsState) {
    val cs = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = { state.dialogoExportarAbierto = false },
        title = { Text("Enviar a proyecto FunshiEngine (MCP)") },
        text = {
            Column(Modifier.widthIn(min = 400.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Guarda el sprite activo directo en la carpeta src/ del proyecto usando el servidor MCP funshi-engine.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
                if (state.mcpProjects.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        state.mcpProjects.forEach { p ->
                            FilterChip(
                                selected = state.selectedProject == p,
                                onClick = { state.selectedProject = p },
                                label = { Text(p) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = state.selectedProject,
                    onValueChange = { state.selectedProject = it },
                    label = { Text("Proyecto") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = state.exportRelPath,
                    onValueChange = { state.exportRelPath = it },
                    label = { Text("Ruta relativa en src/") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    state.exportToFunshiProject()
                    state.dialogoExportarAbierto = false
                },
                enabled = state.selectedProject.isNotBlank() && state.exportRelPath.isNotBlank(),
                shape = RoundedCornerShape(10.dp),
            ) { Text("Enviar") }
        },
        dismissButton = {
            TextButton(onClick = { state.dialogoExportarAbierto = false }) { Text("Cancelar") }
        },
    )
}

@Composable
private fun AvisoAssets(texto: String, esError: Boolean, onCerrar: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = if (esError) cs.errorContainer else cs.secondaryContainer,
        shape = RoundedCornerShape(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                texto,
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = if (esError) cs.onErrorContainer else cs.onSecondaryContainer,
                maxLines = 3,
            )
            IconButton(onClick = onCerrar, modifier = Modifier.size(30.dp)) {
                Icon(
                    Icons.Filled.Close,
                    "Cerrar aviso",
                    Modifier.size(16.dp),
                    tint = if (esError) cs.onErrorContainer else cs.onSecondaryContainer,
                )
            }
        }
    }
}

private fun etiquetaTipo(t: PixelSpriteType): String = when (t) {
    PixelSpriteType.BLOCK -> "Bloque / Tile"
    PixelSpriteType.ICON -> "Ícono"
    PixelSpriteType.CHARACTER -> "Personaje"
    PixelSpriteType.FREEFORM -> "Libre"
}

private fun etiquetaModo(m: PixelGenerationMode): String = when (m) {
    PixelGenerationMode.AGENT -> "Agente"
    PixelGenerationMode.DIFFUSION -> "Pixel Art XL"
    PixelGenerationMode.HYBRID -> "Híbrido"
    PixelGenerationMode.FROM_IMAGE -> "Imagen"
}

private fun etiquetaModoLarga(m: PixelGenerationMode): String = when (m) {
    PixelGenerationMode.AGENT -> "Agente pintor (herramientas sobre paleta)"
    PixelGenerationMode.DIFFUSION -> "Pixel Art XL (difusión local SDXL)"
    PixelGenerationMode.HYBRID -> "Híbrido (Pixel Art XL + refinado por agente)"
    PixelGenerationMode.FROM_IMAGE -> "Desde imagen (cuantizar foto a paleta)"
}

private fun etiquetaPaleta(id: String): String = when (id) {
    "endesga16" -> "Endesga 16"
    "pico8" -> "PICO-8"
    "gb4" -> "Game Boy 4"
    "dungeon16" -> "Dungeon 16"
    "terreno16" -> "Terreno 16"
    else -> id
}

private fun parsearHex(hex: String): Color {
    val clean = hex.trim().removePrefix("#")
    val value = clean.toLongOrNull(16) ?: return Color.Magenta
    return when (clean.length) {
        6 -> Color(0xFF000000L or value)
        8 -> Color(
            red = ((value shr 24) and 0xFF).toInt(),
            green = ((value shr 16) and 0xFF).toInt(),
            blue = ((value shr 8) and 0xFF).toInt(),
            alpha = (value and 0xFF).toInt(),
        )
        else -> Color.Magenta
    }
}
