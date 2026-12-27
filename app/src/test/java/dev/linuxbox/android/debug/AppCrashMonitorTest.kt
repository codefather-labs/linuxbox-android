package dev.linuxbox.android.debug

import android.content.ComponentCallbacks2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppCrashMonitorTest {
    @Test
    fun formatsCrashAndEmitsPlannedAppTelemetryCallbacks() {
        val emitted = mutableListOf<Pair<String, String>>()
        val emitter: (String, String) -> Unit = { label, text ->
            emitted.add(label to text)
            DebugCallbackClient.emit(label, text)
        }

        AppCrashMonitor.reportProcessStarted(
            pid = 4242,
            model = "Medium_Phone_API_37.0",
            sdkInt = 37,
            maxHeapMb = 512,
            emitter = emitter
        )
        AppCrashMonitor.reportActivityResumed("MainActivity", emitter = emitter)

        assertNull(AppCrashMonitor.shouldReportMemoryTrim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertFalse(AppCrashMonitor.reportMemoryTrim(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, emitter))
        assertTrue(AppCrashMonitor.reportMemoryTrim(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, emitter))

        val crashSummary = AppCrashMonitor.emitCrashBlocking(
            threadName = "main",
            throwable = IllegalStateException("Simulated OOM crash"),
            emitter = emitter
        )
        assertTrue(crashSummary.contains("IllegalStateException"))
        assertTrue(crashSummary.contains("Simulated OOM crash"))

        AppCrashMonitor.reportWebViewCrash(
            didCrash = true,
            rendererPriorityAtExit = 2,
            emitter = emitter
        )

        assertEquals(
            listOf(
                "app:process-started",
                "app:activity-resumed",
                "app:memory-trim",
                "app:crash",
                "app:webview-crash"
            ),
            emitted.map { it.first }
        )
    }
}
