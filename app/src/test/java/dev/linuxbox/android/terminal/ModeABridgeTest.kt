package dev.linuxbox.android.terminal

import dev.linuxbox.android.debug.DebugCallbackClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class ModeABridgeTest {
    @Test
    fun extraKeysEncoderProducesExpectedAnsiSequences() {
        assertEquals("\u001B", ExtraKeysEncoder.encodeKey(ExtraKey.ESC))
        assertEquals("\t", ExtraKeysEncoder.encodeKey(ExtraKey.TAB))
        assertEquals("\u001B[A", ExtraKeysEncoder.encodeKey(ExtraKey.UP))
        assertEquals("\u001B[B", ExtraKeysEncoder.encodeKey(ExtraKey.DOWN))
        assertEquals("\u001B[C", ExtraKeysEncoder.encodeKey(ExtraKey.RIGHT))
        assertEquals("\u001B[D", ExtraKeysEncoder.encodeKey(ExtraKey.LEFT))
        assertEquals("\u0003", ExtraKeysEncoder.encodeModifiedChar('c', ctrl = true, alt = false))
        assertEquals("\u001Bx", ExtraKeysEncoder.encodeModifiedChar('x', ctrl = false, alt = true))
    }

    @Test(expected = IllegalArgumentException::class)
    fun bridgeRejectsPathTraversalOnlyNames() {
        val bridge = LinuxBoxBridgeCore(object : JsDispatcher {
            override fun evaluateJs(script: String) {}
        })
        bridge.sanitizeFileName("..")
    }

    @Test
    fun mockedIntegrationRoundTripEmitsPlannedCallbacksInSequence() {
        val executedScripts = mutableListOf<String>()
        val observedStates = mutableListOf<TerminalRuntimeState>()
        val emittedCallbacks = mutableListOf<String>()

        val bridge = LinuxBoxBridgeCore(
            dispatcher = object : JsDispatcher {
                override fun evaluateJs(script: String) {
                    executedScripts.add(script)
                }
            },
            onStateUpdated = { observedStates.add(it) },
            callbackEmitter = { label, text ->
                emittedCallbacks.add(label)
                DebugCallbackClient.emit(label, text)
            }
        )

        bridge.onWebViewReady("https://appassets.androidplatform.net/assets/web-runtime/index.html")
        bridge.onStateChanged("checking", "JSPI")
        bridge.onStateChanged("booting", "base")
        bridge.onStateChanged("running", "Linux 7.x (base)")

        bridge.sendTerminalInput(ExtraKeysEncoder.encodeKey(ExtraKey.UP))
        val guestPath = bridge.importStream(
            "../../notes.txt",
            ByteArrayInputStream("linuxbox-saf-payload".toByteArray())
        )

        assertEquals("/shared/notes.txt", guestPath)
        assertEquals("running", bridge.state.status)
        assertEquals(2, executedScripts.size)
        assertTrue(executedScripts[0].contains("window.linuxbox.sendInput"))
        assertTrue(executedScripts[1].contains("window.linuxbox.importFile(\"notes.txt\""))
        assertEquals(
            listOf("android:webview-ready", "android:unkernel-booted", "android:file-bridge-ok"),
            emittedCallbacks
        )
    }

    @Test
    fun bridgeDispatchesToolkitInstallAndEmitsPlannedCallbacks() {
        val scripts = mutableListOf<String>()
        val callbacks = mutableListOf<String>()
        val bridge = LinuxBoxBridgeCore(
            dispatcher = object : JsDispatcher {
                override fun evaluateJs(script: String) {
                    scripts.add(script)
                }
            },
            callbackEmitter = { label, text ->
                callbacks.add(label)
                DebugCallbackClient.emit(label, text)
            }
        )
        bridge.onStateChanged("running", "Alpine Linux 3.24")
        bridge.installDevTools("auto")
        bridge.onToolkitInstalled("python3, curl, wget, git verified")

        assertTrue(scripts.any { it.contains("window.linuxbox.installDevTools(\"auto\")") })
        assertTrue(callbacks.contains("toolkit:alpine-booted"))
        assertTrue(callbacks.contains("toolkit:packages-installed"))
    }

    @Test
    fun bridgeDispatchesGuiDisplayViewModeAndOpenboxXfceLaunch() {
        val scripts = mutableListOf<String>()
        val callbacks = mutableListOf<String>()
        val bridge = LinuxBoxBridgeCore(
            dispatcher = object : JsDispatcher {
                override fun evaluateJs(script: String) {
                    scripts.add(script)
                }
            },
            callbackEmitter = { label, text ->
                callbacks.add(label)
                DebugCallbackClient.emit(label, text)
            }
        )

        bridge.setViewMode("display")
        bridge.setMouseButton("right")
        bridge.launchDesktop("openbox")
        bridge.launchDesktop("xfce")
        bridge.stopDesktop()

        assertTrue(scripts.any { it.contains("setViewMode(\"display\")") })
        assertTrue(scripts.any { it.contains("setMouseButton(\"right\")") })
        assertTrue(scripts.any { it.contains("launchDesktop(\"openbox\")") })
        assertTrue(scripts.any { it.contains("launchDesktop(\"xfce\")") })
        assertTrue(scripts.any { it.contains("stopDesktop()") })
        assertTrue(callbacks.contains("gui:android-bridge-ok"))
    }

    @Test
    fun bridgeDispatchesMultitoolInstallAndEmitsPlannedCallbacks() {
        val scripts = mutableListOf<String>()
        val callbacks = mutableListOf<String>()
        val bridge = LinuxBoxBridgeCore(
            dispatcher = object : JsDispatcher {
                override fun evaluateJs(script: String) {
                    scripts.add(script)
                }
            },
            callbackEmitter = { label, text ->
                callbacks.add(label)
                DebugCallbackClient.emit(label, text)
            }
        )

        bridge.installMultitool()
        bridge.onMultitoolInstalled("Harness Multitool installed and verified")

        assertTrue(scripts.any { it.contains("window.linuxbox.installMultitool()") })
        assertTrue(callbacks.contains("multitool:bridge-ok"))
        assertTrue(callbacks.contains("multitool:installed"))
    }

    @Test
    fun bridgeDispatchesCompilersSuiteAndEmitsPlannedCallbacks() {
        val scripts = mutableListOf<String>()
        val callbacks = mutableListOf<String>()
        val bridge = LinuxBoxBridgeCore(
            dispatcher = object : JsDispatcher {
                override fun evaluateJs(script: String) {
                    scripts.add(script)
                }
            },
            callbackEmitter = { label, text ->
                callbacks.add(label)
                DebugCallbackClient.emit(label, text)
            }
        )

        bridge.installCompilersSuite("auto")
        bridge.onCompilersVerified("Verified C/C++ (OpenSSL+SQLite3+zlib), Go, Rust, CMake, rg, tmux")

        assertTrue(scripts.any { it.contains("window.linuxbox.installCompilersSuite(\"auto\")") })
        assertTrue(callbacks.contains("compilers:bridge-ok"))
        assertTrue(callbacks.contains("compilers:verified"))
    }
}
