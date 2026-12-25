package com.andreaserick.multiversechess.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import com.andreaserick.multiversechess.AppLog
import com.andreaserick.multiversechess.DesktopPlatform
import com.andreaserick.multiversechess.GameViewModel
import com.andreaserick.multiversechess.MadnessChess
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.Toolkit
import java.io.File
import javax.imageio.ImageIO
import kotlin.system.exitProcess
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.jetbrains.skiko.SystemTheme
import org.jetbrains.skiko.currentSystemTheme

/** The pictures of the icon there are, in pixels (docs/icon/render.mjs makes them). */
private val ICON_SIZES = listOf(16, 24, 32, 48, 64, 128, 256)

fun main() {
    // Apart from the program itself, so that saved games are still there after it's removed or updated.
    val dir = File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "Madness Chess")
    var window: ComposeWindow? = null
    val instance = SingleInstance(dir)
    letOthersComeToFront()
    if (!instance.claim(onSecond = { EventQueue.invokeLater { window?.showInFront() } })) return

    AppLog.sink = { record, cause ->
        System.err.println(record.format())
        cause?.printStackTrace()
    }
    AppLog.installCrashTrap(dir)
    val platform = DesktopPlatform(dir, System.getProperty("relay.url", ""))
    val memory = WindowMemory(platform.values("window"))
    instance.use {
        application(exitProcessOnExit = false) {
            GameWindow(remember { GameViewModel(platform) }, memory, onOpen = { window = it }, onClosed = ::exitApplication)
        }
    }
    // The connection to an online game would keep it running unseen, and the friend would still see this player there.
    exitProcess(0)
}

@Composable
private fun GameWindow(viewModel: GameViewModel, memory: WindowMemory, onOpen: (ComposeWindow) -> Unit, onClosed: () -> Unit) {
    val opened = remember { memory.load(screens()) }
    val state = remember {
        with(opened.bounds) {
            WindowState(
                placement = if (opened.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
                position = WindowPosition(x.dp, y.dp),
                size = DpSize(width.dp, height.dp),
            )
        }
    }
    val placed = remember { Placed(opened) }
    val scope = rememberCoroutineScope()
    // Windows repeats a key that's held down.
    var f11Held by remember { mutableStateOf(false) }
    Window(
        onCloseRequest = {
            scope.launch {
                memory.save(placed.now(state))
                viewModel.finishSaving()
                onClosed()
            }
        },
        state = state,
        title = "Madness Chess",
        onKeyEvent = { event ->
            when {
                event.key != Key.F11 -> false
                event.type == KeyEventType.KeyDown -> {
                    if (!f11Held) placed.toggleFullScreen(state)
                    f11Held = true
                    true
                }
                else -> {
                    f11Held = false
                    true
                }
            }
        },
    ) {
        LaunchedEffect(Unit) {
            window.minimumSize = Dimension(420, 600)
            window.iconImages = ICON_SIZES.map { ImageIO.read(ComposeWindow::class.java.getResource("/icon/$it.png")) }
            placed.fullScreen = FullScreen(window.windowHandle)
            onOpen(window)
        }
        LaunchedEffect(Unit) {
            // Once it has been still for a moment, as maximizing changes the size and the placement one after the other.
            snapshotFlow { listOf(state.placement, state.position, state.size, state.isMinimized) }.collectLatest {
                delay(500)
                memory.save(placed.now(state))
            }
        }
        // The Inferno's clock stops while the window is out of sight.
        LaunchedEffect(state.isMinimized) { viewModel.setAppInForeground(!state.isMinimized) }
        // Windows' own setting, looked at again whenever the player returns to the window.
        val focused = LocalWindowInfo.current.isWindowFocused
        // Let go of in another window, it isn't heard here.
        LaunchedEffect(focused) { if (!focused) f11Held = false }
        val systemDark = remember(focused) { currentSystemTheme == SystemTheme.DARK }
        MadnessChess(viewModel, systemDark, onDark = { setTitleBarDark(window.windowHandle, it) })
    }
}

/** Keeps track of where the window goes back to from being maximized or filling the screen. */
private class Placed(opened: Placement) {
    private var last = opened
    private var fillsScreen = false
    var fullScreen: FullScreen? = null

    /** Where the window is now, by its [state]. Filling the screen isn't remembered: it's for as long as the game is open. */
    fun now(state: WindowState): Placement {
        val position = state.position
        if (!state.isMinimized && !fillsScreen) {
            last = when {
                state.placement != WindowPlacement.Floating -> last.copy(maximized = true)
                position is WindowPosition.Absolute -> Placement(bounds(position, state.size), maximized = false)
                else -> last
            }
        }
        return last
    }

    fun toggleFullScreen(state: WindowState) {
        val fullScreen = fullScreen ?: return
        if (fillsScreen) {
            fullScreen.leave()
        } else {
            now(state)
            fullScreen.enter()
        }
        fillsScreen = !fillsScreen
    }

    private fun bounds(position: WindowPosition.Absolute, size: DpSize) =
        Rectangle(position.x.value.toInt(), position.y.value.toInt(), size.width.value.toInt(), size.height.value.toInt())
}

/** What the taskbar leaves of each screen, the main one first. */
private fun screens(): List<Rectangle> {
    val environment = GraphicsEnvironment.getLocalGraphicsEnvironment()
    return environment.screenDevices.sortedBy { it != environment.defaultScreenDevice }.map { screen ->
        val area = screen.defaultConfiguration
        val taken = Toolkit.getDefaultToolkit().getScreenInsets(area)
        with(area.bounds) { Rectangle(x + taken.left, y + taken.top, width - taken.left - taken.right, height - taken.top - taken.bottom) }
    }
}

private fun ComposeWindow.showInFront() {
    extendedState = extendedState and Frame.ICONIFIED.inv()
    toFront()
}
