package dev.linuxbox.android.terminal

import android.webkit.JavascriptInterface
import dev.linuxbox.android.debug.DebugCallbackClient
import java.io.InputStream
import java.util.Base64

data class TerminalRuntimeState(
    val status: String = "idle",
    val detail: String = "LINUX 7.x • BASE",
    val supportJson: String? = null,
    val lastImportedGuestPath: String? = null,
    val telemetryJson: String? = null,
    val directoryJson: String? = null,
    val filePreviewJson: String? = null,
    val guiSession: String? = null,
    val displayActive: Boolean = false
)

interface JsDispatcher {
    fun evaluateJs(script: String)
}

class LinuxBoxBridgeCore(
    private val dispatcher: JsDispatcher,
    private val onStateUpdated: (TerminalRuntimeState) -> Unit = {},
    private val callbackEmitter: (String, String) -> Unit = { label, text ->
        DebugCallbackClient.emitAsync(label, text)
    }
) {
    companion object {
        const val MAX_IMPORT_BYTES = 16 * 1024 * 1024
    }

    @Volatile
    var state: TerminalRuntimeState = TerminalRuntimeState()
        private set

    private val logs = mutableListOf<String>()

    fun getLogs(): List<String> = synchronized(logs) { logs.toList() }

    fun onWebViewReady(url: String) {
        callbackEmitter("android:webview-ready", "WebView loaded $url")
    }

    fun onStateChanged(newStatus: String, detail: String) {
        val normalized = newStatus.trim().ifEmpty { "unknown" }
        val updated = state.copy(
            status = normalized,
            detail = detail.ifBlank { state.detail }
        )
        state = updated
        onStateUpdated(updated)
        if (normalized == "running") {
            callbackEmitter("android:unkernel-booted", "Android WebView unkernel running: ${updated.detail}")
            if (updated.detail.contains("Alpine", ignoreCase = true)) {
                callbackEmitter("toolkit:alpine-booted", "Alpine Linux booted: ${updated.detail}")
            }
        }
    }

    fun onSupportReport(reportJson: String) {
        val updated = state.copy(supportJson = reportJson)
        state = updated
        onStateUpdated(updated)
    }

    fun onRuntimeLog(message: String) {
        synchronized(logs) {
            if (logs.size >= 200) logs.removeAt(0)
            logs.add(message)
        }
        if (message.contains("error", ignoreCase = true) || message.contains("failed", ignoreCase = true)) {
            callbackEmitter("app:webview-error", message)
        }
    }

    fun onDesktopTelemetry(telemetryJson: String) {
        val updated = state.copy(telemetryJson = telemetryJson)
        state = updated
        onStateUpdated(updated)
    }

    fun onDirectoryListing(listingJson: String) {
        val updated = state.copy(directoryJson = listingJson)
        state = updated
        onStateUpdated(updated)
    }

    fun onFileContent(payloadJson: String) {
        val updated = state.copy(filePreviewJson = payloadJson)
        state = updated
        onStateUpdated(updated)
    }

    fun requestTelemetry() {
        dispatcher.evaluateJs("window.linuxbox && window.linuxbox.requestTelemetry();")
    }

    fun requestDirectory(path: String) {
        val escaped = DebugCallbackClient.jsonEscape(path)
        dispatcher.evaluateJs("window.linuxbox && window.linuxbox.requestDirectory($escaped);")
    }

    fun requestReadFile(path: String) {
        val escaped = DebugCallbackClient.jsonEscape(path)
        dispatcher.evaluateJs("window.linuxbox && window.linuxbox.requestReadFile($escaped);")
    }

    fun bootDistro(distroUrl: String?, distroName: String) {
        val urlArg = if (distroUrl == null) "undefined" else DebugCallbackClient.jsonEscape(distroUrl)
        val nameArg = DebugCallbackClient.jsonEscape(distroName)
        dispatcher.evaluateJs("window.linuxbox && window.linuxbox.reset($urlArg, $nameArg);")
    }

    fun installDevTools(mode: String = "auto") {
        val modeArg = DebugCallbackClient.jsonEscape(mode)
        dispatcher.evaluateJs("window.linuxbox && window.linuxbox.installDevTools($modeArg);")
    }

    fun onToolkitInstalled(summary: String) {
        callbackEmitter("toolkit:packages-installed", summary)
    }

    fun installMultitool() {
        dispatcher.evaluateJs("window.linuxbox && window.linuxbox.installMultitool();")
        callbackEmitter("multitool:bridge-ok", "Dispatched installMultitool()")
    }

    fun onMultitoolInstalled(summary: String) {
        callbackEmitter("multitool:installed", summary)
    }

    fun installCompilersSuite(mode: String = "auto") {
        val modeArg = DebugCallbackClient.jsonEscape(mode)
        dispatcher.evaluateJs("window.linuxbox && window.linuxbox.installCompilersSuite($modeArg);")
        callbackEmitter("compilers:bridge-ok", "Dispatched installCompilersSuite($mode)")
    }

    fun onCompilersVerified(summary: String) {
        callbackEmitter("compilers:verified", summary)
    }

    fun setViewMode(mode: String) {
        val safe = if (mode == "display") "display" else "terminal"
        dispatcher.evaluateJs("window.linuxbox && window.linuxbox.setViewMode(\"$safe\");")
        if (safe == "display") {
            callbackEmitter("gui:android-bridge-ok", "Switched WebView to /dev/fb0 display canvas")
        }
    }

    fun setMouseButton(button: String) {
        val safe = if (button == "right") "right" else "left"
        dispatcher.evaluateJs("window.linuxbox && window.linuxbox.setMouseButton(\"$safe\");")
    }

    fun installDesktop(env: String) {
        val safe = if (env == "xfce") "xfce" else "openbox"
        dispatcher.evaluateJs("window.linuxbox && window.linuxbox.installDesktop(\"$safe\");")
    }

    fun launchDesktop(env: String) {
        val safe = if (env == "xfce") "xfce" else "openbox"
        dispatcher.evaluateJs("window.linuxbox && window.linuxbox.launchDesktop(\"$safe\");")
        callbackEmitter("gui:android-bridge-ok", "Dispatched launchDesktop($safe)")
    }

    fun stopDesktop() {
        dispatcher.evaluateJs("window.linuxbox && window.linuxbox.stopDesktop();")
        val updated = state.copy(guiSession = null, displayActive = false)
        state = updated
        onStateUpdated(updated)
    }

    fun onGuiSessionStarted(env: String) {
        val updated = state.copy(guiSession = env)
        state = updated
        onStateUpdated(updated)
        callbackEmitter("gui:session-started", "Linux GUI session started: $env")
    }

    fun onDisplayActive(active: Boolean, width: Int, height: Int) {
        val updated = state.copy(displayActive = active)
        state = updated
        onStateUpdated(updated)
        if (active) {
            callbackEmitter("gui:fb0-rendered", "Live /dev/fb0 frame rendered (${width}x${height})")
        }
    }

    fun sendTerminalInput(sequence: String) {
        if (sequence.isEmpty()) return
        val script = buildSendInputJs(sequence)
        dispatcher.evaluateJs(script)
    }

    fun resetSandbox() {
        dispatcher.evaluateJs("window.linuxbox && window.linuxbox.reset();")
    }

    fun importStream(rawFileName: String, input: InputStream): String {
        val safeName = sanitizeFileName(rawFileName)
        val bytes = input.readNBytes(MAX_IMPORT_BYTES + 1)
        require(bytes.size <= MAX_IMPORT_BYTES) {
            "File exceeds max import size of $MAX_IMPORT_BYTES bytes"
        }
        val script = buildImportJs(safeName, bytes)
        dispatcher.evaluateJs(script)
        val guestPath = "/shared/$safeName"
        val updated = state.copy(lastImportedGuestPath = guestPath)
        state = updated
        onStateUpdated(updated)
        callbackEmitter("android:file-bridge-ok", "Imported $safeName (${bytes.size} bytes) to $guestPath")
        return guestPath
    }

    fun sanitizeFileName(rawName: String): String {
        val leaf = rawName.replace('\\', '/').substringAfterLast('/').trim()
        require(leaf.isNotEmpty() && leaf != "." && leaf != "..") {
            "Invalid file name: $rawName"
        }
        require(leaf.none { it.code < 0x20 || it == '\u007F' }) {
            "File name contains control characters"
        }
        return leaf
    }

    fun buildSendInputJs(sequence: String): String {
        val escaped = DebugCallbackClient.jsonEscape(sequence)
        return "window.linuxbox && window.linuxbox.sendInput($escaped);"
    }

    fun buildImportJs(safeName: String, bytes: ByteArray): String {
        val base64 = Base64.getEncoder().encodeToString(bytes)
        val escapedName = DebugCallbackClient.jsonEscape(safeName)
        val escapedB64 = DebugCallbackClient.jsonEscape(base64)
        return "window.linuxbox && window.linuxbox.importFile($escapedName, $escapedB64);"
    }
}

class LinuxBoxJavascriptInterface(
    private val core: LinuxBoxBridgeCore
) {
    @JavascriptInterface
    fun onStateChanged(state: String, detail: String) {
        core.onStateChanged(state, detail)
    }

    @JavascriptInterface
    fun onSupportReport(reportJson: String) {
        core.onSupportReport(reportJson)
    }

    @JavascriptInterface
    fun onRuntimeLog(message: String) {
        core.onRuntimeLog(message)
    }

    @JavascriptInterface
    fun onDesktopTelemetry(telemetryJson: String) {
        core.onDesktopTelemetry(telemetryJson)
    }

    @JavascriptInterface
    fun onDirectoryListing(listingJson: String) {
        core.onDirectoryListing(listingJson)
    }

    @JavascriptInterface
    fun onFileContent(payloadJson: String) {
        core.onFileContent(payloadJson)
    }

    @JavascriptInterface
    fun onToolkitInstalled(summary: String) {
        core.onToolkitInstalled(summary)
    }

    @JavascriptInterface
    fun onMultitoolInstalled(summary: String) {
        core.onMultitoolInstalled(summary)
    }

    @JavascriptInterface
    fun onCompilersVerified(summary: String) {
        core.onCompilersVerified(summary)
    }

    @JavascriptInterface
    fun onGuiSessionStarted(env: String) {
        core.onGuiSessionStarted(env)
    }

    @JavascriptInterface
    fun onDisplayActive(active: Boolean, width: Int, height: Int) {
        core.onDisplayActive(active, width, height)
    }
}
