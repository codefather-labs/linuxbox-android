package dev.linuxbox.android.qemu

import dev.linuxbox.android.debug.DebugCallbackClient
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

enum class VmRunState {
    STOPPED,
    STARTING,
    RUNNING,
    ERROR
}

class QemuProcessManager(
    private val onStateChange: (VmRunState, String) -> Unit = { _, _ -> },
    private val onLogLine: (String) -> Unit = {},
    private val callbackEmitter: (String, String) -> Unit = { label, text ->
        DebugCallbackClient.emit(label, text)
    }
) {
    @Volatile
    var state: VmRunState = VmRunState.STOPPED
        private set

    @Volatile
    private var process: Process? = null

    private val logLines = mutableListOf<String>()

    fun getLogs(): List<String> = synchronized(logLines) { logLines.toList() }

    fun isRunning(): Boolean = process?.isAlive == true

    fun start(command: List<String>, workingDir: File? = null): Boolean {
        require(command.isNotEmpty()) { "Command must not be empty" }
        if (isRunning()) return false

        updateState(VmRunState.STARTING, "Launching ${command.first()}")
        return try {
            val pb = ProcessBuilder(command).redirectErrorStream(true)
            if (workingDir != null) pb.directory(workingDir)
            val proc = pb.start()
            process = proc
            updateState(VmRunState.RUNNING, "PID active")
            callbackEmitter("qemu:process-started", "Started VM process: ${command.first()}")

            thread(name = "qemu-log-reader", isDaemon = true) {
                try {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val text = line!!
                            synchronized(logLines) {
                                if (logLines.size >= 500) logLines.removeAt(0)
                                logLines.add(text)
                            }
                            onLogLine(text)
                        }
                    }
                } catch (_: Throwable) {
                    // stream closed during shutdown
                }
            }
            true
        } catch (t: Throwable) {
            updateState(VmRunState.ERROR, t.message ?: "Failed to start process")
            false
        }
    }

    fun stop(timeoutMs: Long = 3000L): Boolean {
        val active = process ?: run {
            updateState(VmRunState.STOPPED, "Already stopped")
            return true
        }
        process = null
        active.destroy()
        val exited = active.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!exited && active.isAlive) {
            active.destroyForcibly()
            active.waitFor(1500L, TimeUnit.MILLISECONDS)
        }
        updateState(VmRunState.STOPPED, "Stopped cleanly")
        callbackEmitter("qemu:process-stopped", "VM process stopped cleanly")
        return !active.isAlive
    }

    private fun updateState(next: VmRunState, detail: String) {
        state = next
        onStateChange(next, detail)
    }
}
