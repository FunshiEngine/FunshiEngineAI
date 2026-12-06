package app.chat

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.ImageNotSupported
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.shell.Atajo
import java.awt.FileDialog
import java.awt.Frame
import java.awt.datatransfer.DataFlavor
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import llm.vision.ImagePrep

/** Carga una imagen guardada (ruta relativa al `app-home`) fuera del hilo de UI. */
@Composable
private fun rememberImagen(rel: String): State<ImageBitmap?> = produceState<ImageBitmap?>(null, rel) {
    value = withContext(Dispatchers.IO) {
        runCatching {
            org.jetbrains.skia.Image.makeFromEncoded(Files.readAllBytes(rutaImagen(rel))).toComposeImageBitmap()
        }.getOrNull()
    }
}

/** Miniatura cuadrada recortada; clic = abrir en grande. */
@Composable
internal fun Miniatura(rel: String, lado: Dp, onClick: (() -> Unit)? = null, completa: Boolean = false) {
    val img by rememberImagen(rel)
    val cs = MaterialTheme.colorScheme
    Box(
        (if (completa) Modifier.heightIn(max = lado).widthIn(max = lado * 1.6f) else Modifier.size(lado))
            .clip(RoundedCornerShape(10.dp))
            .background(cs.surfaceContainerHighest)
            .border(1.dp, cs.outlineVariant, RoundedCornerShape(10.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = img
        if (bmp != null) {
            if (completa) {
                // Una sola imagen: entera, con su proporción (no se recorta el texto).
                Image(
                    bmp, contentDescription = "Imagen adjunta", contentScale = ContentScale.Fit,
                    modifier = Modifier.aspectRatio(bmp.width.toFloat() / bmp.height.coerceAtLeast(1)),
                )
            } else {
                Image(bmp, contentDescription = "Imagen adjunta", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        } else if (!Files.exists(rutaImagen(rel))) {
            Icon(Icons.Outlined.BrokenImage, "Imagen no encontrada", tint = cs.onSurfaceVariant)
        }
    }
}

/** Visor ampliado (clic fuera o Esc para cerrar). */
@Composable
internal fun VisorImagen(rel: String, onClose: () -> Unit) {
    val img by rememberImagen(rel)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().clickable(onClick = onClose).padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            img?.let { Image(it, "Imagen ampliada", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
            IconButton(
                onClick = onClose,
                modifier = Modifier.align(Alignment.TopEnd).background(MaterialTheme.colorScheme.surface, CircleShape),
            ) { Icon(Icons.Default.Close, "Cerrar") }
        }
    }
}

/** Imágenes de un mensaje enviado (en fila, clic para ampliar). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ImagenesMensaje(images: List<String>) {
    if (images.isEmpty()) return
    var abierta by remember { mutableStateOf<String?>(null) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        images.forEach { rel ->
            if (images.size == 1) Miniatura(rel, 240.dp, onClick = { abierta = rel }, completa = true)
            else Miniatura(rel, 120.dp, onClick = { abierta = rel })
        }
    }
    abierta?.let { VisorImagen(it) { abierta = null } }
}

/** Adjuntos del redactor: miniaturas con quitar y girar. */
@Composable
internal fun AdjuntosPendientes(vm: ChatViewModel) {
    if (vm.adjuntos.isEmpty()) return
    var abierta by remember { mutableStateOf<String?>(null) }
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        vm.adjuntos.forEach { rel ->
            Box {
                Miniatura(rel, 64.dp, onClick = { abierta = rel })
                Row(Modifier.align(Alignment.TopEnd).padding(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    BotonMini(Icons.Outlined.RotateRight, "Girar 90°") { vm.rotarAdjunto(rel) }
                    BotonMini(Icons.Default.Close, "Quitar") { vm.quitarAdjunto(rel) }
                }
            }
        }
    }
    if (!vm.puedeVerImagenes()) {
        Text(
            vm.motivoSinVision(),
            Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp),
            style = MaterialTheme.typography.bodySmall,
            color = cs.error,
        )
    }
    abierta?.let { VisorImagen(it) { abierta = null } }
}

@Composable
private fun BotonMini(icono: androidx.compose.ui.graphics.vector.ImageVector, titulo: String, onClick: () -> Unit) {
    Atajo(titulo, null) {
        Box(
            Modifier
                .size(20.dp)
                .background(MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.8f), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(icono, titulo, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.inverseOnSurface) }
    }
}

/**
 * Botón de adjuntar imágenes (diálogo de archivos del sistema).
 *
 * Si el modelo activo no lee imágenes, el botón queda apagado con un ícono de
 * "imagen no soportada": al tocarlo explica el motivo en vez de abrir el
 * diálogo. El tooltip también muestra la explicación completa.
 */
@Composable
internal fun BotonAdjuntar(vm: ChatViewModel, modifier: Modifier = Modifier) {
    val puede = vm.puedeVerImagenes()
    Atajo(if (puede) "Adjuntar imágenes (también arrastrar o Ctrl+V)" else vm.motivoSinVision(), null) {
        IconButton(
            onClick = {
                if (puede) elegirImagenes()?.let(vm::adjuntarArchivos)
                else vm.error = vm.motivoSinVision()
            },
            enabled = vm.ready,
            modifier = modifier,
        ) {
            Icon(
                if (puede) Icons.Outlined.AttachFile else Icons.Outlined.ImageNotSupported,
                "Adjuntar imágenes",
                tint = if (puede) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                },
            )
        }
    }
}

/** Diálogo nativo para elegir imágenes (null = cancelado). */
private fun elegirImagenes(): List<java.nio.file.Path>? {
    val d = FileDialog(null as Frame?, "Adjuntar imágenes", FileDialog.LOAD)
    d.isMultipleMode = true
    d.setFilenameFilter { _, name -> name.substringAfterLast('.', "").lowercase() in ImagePrep.EXTENSIONES }
    d.isVisible = true
    val files = d.files?.toList().orEmpty()
    return files.map(File::toPath).ifEmpty { null }
}

/**
 * Zona de soltar imágenes: todo el chat. Mientras se arrastra encima se
 * marca con un borde del color de acento.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.soltarImagenes(vm: ChatViewModel, encima: MutableState<Boolean>): Modifier {
    val target = remember(vm) {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) { encima.value = true }
            override fun onExited(event: DragAndDropEvent) { encima.value = false }
            override fun onEnded(event: DragAndDropEvent) { encima.value = false }
            override fun onDrop(event: DragAndDropEvent): Boolean {
                encima.value = false
                val t = event.awtTransferable
                if (!t.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) return false
                if (!vm.puedeVerImagenes()) {
                    vm.error = vm.motivoSinVision()
                    return true
                }
                @Suppress("UNCHECKED_CAST")
                val files = (t.getTransferData(DataFlavor.javaFileListFlavor) as List<File>).map { it.toPath() }
                if (files.isEmpty()) return false
                vm.adjuntarArchivos(files)
                return true
            }
        }
    }
    return dragAndDropTarget(
        shouldStartDragAndDrop = { e -> e.awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor) },
        target = target,
    )
}
