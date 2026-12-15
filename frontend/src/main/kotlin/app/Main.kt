package app

import androidx.compose.runtime.*
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.chat.ChatViewModel
import app.chat.saveWindow
import app.shell.AppShell
import app.shell.ShellUi
import app.theme.AppTheme
import rag.assets.AssetWorkerMain
import java.awt.Dimension
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    if ("--asset-worker" in args) {
        exitProcess(AssetWorkerMain.run(args))
    }
    // Evita que AWT borre el fondo en cada frame al redimensionar la ventana.
    System.setProperty("sun.awt.noerasebackground", "true")
    application {
    val vm = remember { ChatViewModel() }
    val shell = remember { ShellUi() }
    // Tamaño y posición del último cierre (P3); la primera vez, 1280x800 centrada.
    val ui = vm.config.ui
    val state = rememberWindowState(
        placement = if (ui.windowMaximized) WindowPlacement.Maximized else WindowPlacement.Floating,
        size = DpSize(ui.windowWidth.coerceAtLeast(MIN_W).dp, ui.windowHeight.coerceAtLeast(MIN_H).dp),
        position = if (ui.windowX >= 0 && ui.windowY >= 0) WindowPosition(ui.windowX.dp, ui.windowY.dp)
        else WindowPosition.PlatformDefault,
    )
    Window(
        onCloseRequest = {
            val pos = state.position
            vm.saveWindow(
                width = state.size.width.value.toInt(),
                height = state.size.height.value.toInt(),
                x = if (pos.isSpecified) pos.x.value.toInt() else -1,
                y = if (pos.isSpecified) pos.y.value.toInt() else -1,
                maximized = state.placement == WindowPlacement.Maximized,
            )
            vm.shutdown()
            exitApplication()
        },
        title = "FunshiEngineAI",
        icon = painterResource("icon.png"),
        state = state,
        onPreviewKeyEvent = { e: KeyEvent -> shell.atajo(vm, e) },
    ) {
        LaunchedEffect(Unit) { window.minimumSize = Dimension(MIN_W, MIN_H) }
        // Tema dinámico: cualquier cambio (setTheme) repinta todo al instante.
        AppTheme.Tema(dark = vm.isDark, accentArgb = vm.accentColor) {
            AppShell(vm, shell)
        }
    }
    }
}

private const val MIN_W = 900
private const val MIN_H = 600
