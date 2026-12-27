package dev.linuxbox.android.desktop

import dev.linuxbox.android.debug.DebugCallbackClient

enum class DesktopApp(val title: String, val shortLabel: String) {
    MONITOR("System Monitor", "Monitor"),
    FILES("Files", "Files"),
    DISTROS("Distros", "Distros"),
    QEMU_VNC("QEMU / VNC", "VNC"),
    TERMINAL("Terminal", "Term")
}

data class DesktopWindowState(
    val openWindows: List<DesktopApp> = listOf(DesktopApp.MONITOR, DesktopApp.FILES),
    val activeWindow: DesktopApp = DesktopApp.MONITOR
)

class DesktopWindowManager(
    private val callbackEmitter: (String, String) -> Unit = { label, text ->
        DebugCallbackClient.emit(label, text)
    }
) {
    var state: DesktopWindowState = DesktopWindowState()
        private set

    fun openOrFocus(app: DesktopApp): DesktopWindowState {
        val nextList = if (app in state.openWindows) state.openWindows else state.openWindows + app
        state = DesktopWindowState(openWindows = nextList, activeWindow = app)
        return state
    }

    fun close(app: DesktopApp): DesktopWindowState {
        val remaining = state.openWindows.filterNot { it == app }
        val nextActive = when {
            remaining.isEmpty() -> DesktopApp.MONITOR
            state.activeWindow == app -> remaining.last()
            else -> state.activeWindow
        }
        state = DesktopWindowState(
            openWindows = if (remaining.isEmpty()) listOf(DesktopApp.MONITOR) else remaining,
            activeWindow = nextActive
        )
        return state
    }

    fun markUiReady(distroName: String) {
        callbackEmitter("desktop:ui-ready", "Ubuntu-style Desktop Overlay ready ($distroName)")
    }
}
