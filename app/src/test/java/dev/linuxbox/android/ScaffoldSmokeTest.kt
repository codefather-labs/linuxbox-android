package dev.linuxbox.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ScaffoldSmokeTest {
    @Test
    fun sandboxModesContainBothTerminalAndDesktop() {
        val labels = SandboxMode.entries.map { it.label }
        assertEquals(3, labels.size)
        assertTrue(labels.any { it.contains("unkernel") })
        assertTrue(labels.any { it.contains("Display") })
        assertTrue(labels.any { it.contains("Desktop") })
    }

    @Test
    fun webRuntimeAssetsSyncedIntoAndroidAssets() {
        val assetIndex = File("src/main/assets/web-runtime/index.html")
        assertTrue(
            "Expected synced web-runtime/index.html at ${assetIndex.absolutePath}",
            assetIndex.exists() && assetIndex.length() > 0
        )
    }
}
