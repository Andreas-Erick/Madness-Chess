package com.andreaserick.multiversechess.desktop

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary

private interface DesktopWindowManager : StdCallLibrary {
    fun DwmSetWindowAttribute(window: HWND, attribute: Int, value: IntByReference, size: Int): Int
}

private const val DWMWA_USE_IMMERSIVE_DARK_MODE = 20

private val windowManager by lazy { Native.load("dwmapi", DesktopWindowManager::class.java) }

/** Has Windows draw the title bar of the window with this [handle] dark or light, like the game. */
internal fun setTitleBarDark(handle: Long, dark: Boolean) {
    windowManager.DwmSetWindowAttribute(HWND(Pointer(handle)), DWMWA_USE_IMMERSIVE_DARK_MODE, IntByReference(if (dark) 1 else 0), Int.SIZE_BYTES)
}

/**
 * Has the window with this handle fill its screen, and go back. Compose's own full screen leaves the
 * title bar in place on Windows.
 */
internal class FullScreen(handle: Long) {
    private val window = HWND(Pointer(handle))
    private val before = WinUser.WINDOWPLACEMENT()

    fun enter() {
        val windows = User32.INSTANCE
        windows.GetWindowPlacement(window, before)
        val monitor = WinUser.MONITORINFO()
        windows.GetMonitorInfo(windows.MonitorFromWindow(window, WinUser.MONITOR_DEFAULTTONEAREST), monitor)
        windows.SetWindowLong(window, WinUser.GWL_STYLE, windows.GetWindowLong(window, WinUser.GWL_STYLE) and WinUser.WS_OVERLAPPEDWINDOW.inv())
        with(monitor.rcMonitor) {
            windows.SetWindowPos(window, null, left, top, right - left, bottom - top, WinUser.SWP_NOZORDER or WinUser.SWP_FRAMECHANGED)
        }
    }

    fun leave() {
        val windows = User32.INSTANCE
        windows.SetWindowLong(window, WinUser.GWL_STYLE, windows.GetWindowLong(window, WinUser.GWL_STYLE) or WinUser.WS_OVERLAPPEDWINDOW)
        // By way of its normal size: straight back to maximized, the window isn't told its new size.
        val maximized = before.showCmd == WinUser.SW_SHOWMAXIMIZED
        before.showCmd = WinUser.SW_SHOWNORMAL
        windows.SetWindowPlacement(window, before)
        if (maximized) windows.ShowWindow(window, WinUser.SW_SHOWMAXIMIZED)
        val keep = WinUser.SWP_NOMOVE or WinUser.SWP_NOSIZE or WinUser.SWP_NOZORDER or WinUser.SWP_FRAMECHANGED
        windows.SetWindowPos(window, null, 0, 0, 0, 0, keep)
    }
}

private interface Foreground : StdCallLibrary {
    fun AllowSetForegroundWindow(process: Int): Boolean
}

private const val ASFW_ANY = -1

/**
 * Lets the app that's already open come to the front. Windows only lets the program the player is
 * using do that, which is this one: it has just been opened.
 */
internal fun letOthersComeToFront() {
    Native.load("user32", Foreground::class.java).AllowSetForegroundWindow(ASFW_ANY)
}
