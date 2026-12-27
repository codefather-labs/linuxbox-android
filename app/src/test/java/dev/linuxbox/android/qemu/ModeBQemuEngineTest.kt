package dev.linuxbox.android.qemu

import dev.linuxbox.android.debug.DebugCallbackClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest

class ModeBQemuEngineTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun repositoryCrudPersistsAndReloadsProfiles() {
        val storage = File(tempFolder.root, "profiles.json")
        val callbacks = mutableListOf<String>()
        val repo = VmProfileRepository(storage) { label, text ->
            callbacks.add(label)
            DebugCallbackClient.emit(label, text)
        }

        val profile = VmProfile(
            id = "alpine-desktop",
            name = "Alpine XFCE",
            arch = VmArch.AARCH64,
            cpuCores = 4,
            memoryMb = 1536,
            diskImagePath = "/data/alpine.qcow2",
            vncDisplay = 2
        )
        repo.save(profile)

        val reloaded = VmProfileRepository(storage)
        val loaded = reloaded.get("alpine-desktop")
        assertEquals("Alpine XFCE", loaded?.name)
        assertEquals(VmArch.AARCH64, loaded?.arch)
        assertEquals(1536, loaded?.memoryMb)
        assertEquals(5902, loaded?.vncPort)
        assertEquals(listOf("qemu:profile-saved"), callbacks)

        assertTrue(reloaded.delete("alpine-desktop"))
        assertTrue(reloaded.list().isEmpty())
    }

    @Test
    fun commandBuilderGeneratesSafeArgsForAarch64AndX86() {
        val aarchProfile = VmProfile(
            name = "ARM64 Desktop",
            arch = VmArch.AARCH64,
            cpuCores = 2,
            memoryMb = 1024,
            diskImagePath = "/vm/disk.qcow2",
            vncDisplay = 3
        )
        val armArgs = QemuCommandBuilder.build(File("/bin/qemu-system-aarch64"), aarchProfile)
        assertTrue(armArgs.contains("virt"))
        assertTrue(armArgs.contains("cortex-a57"))
        assertTrue(armArgs.contains("127.0.0.1:3"))
        assertTrue(armArgs.any { it.contains("file=/vm/disk.qcow2,if=virtio,format=qcow2") })

        val x86Profile = aarchProfile.copy(arch = VmArch.X86_64, vncDisplay = 1)
        val x86Args = QemuCommandBuilder.build(File("/bin/qemu-system-x86_64"), x86Profile)
        assertTrue(x86Args.contains("q35"))
        assertTrue(x86Args.contains("127.0.0.1:1"))
    }

    @Test
    fun runtimeInstallerVerifiesSha256AndRejectsCorruptBundle() {
        val payload = "fake-qemu-binary-bytes".toByteArray()
        val expectedHash = MessageDigest.getInstance("SHA-256")
            .digest(payload)
            .joinToString("") { "%02x".format(it) }

        val targetDir = tempFolder.newFolder("qemu-bin")
        val installed = QemuRuntimeInstaller.installBinary(
            ByteArrayInputStream(payload),
            targetDir,
            QemuBundleManifest("9.0.0", VmArch.AARCH64, "qemu-system-aarch64", expectedHash)
        )
        assertTrue(installed.exists())
        assertEquals(expectedHash, QemuRuntimeInstaller.computeSha256(installed))

        var rejected = false
        try {
            QemuRuntimeInstaller.installBinary(
                ByteArrayInputStream("tampered".toByteArray()),
                targetDir,
                QemuBundleManifest("9.0.0", VmArch.AARCH64, "qemu-system-bad", expectedHash)
            )
        } catch (_: SecurityException) {
            rejected = true
        }
        assertTrue(rejected)
        assertFalse(File(targetDir, "qemu-system-bad").exists())
    }

    @Test
    fun mockedProcessManagerLifecycleStreamsLogsAndStopsCleanly() {
        val callbacks = mutableListOf<String>()
        val logs = mutableListOf<String>()
        val manager = QemuProcessManager(
            onLogLine = { synchronized(logs) { logs.add(it) } },
            callbackEmitter = { label, text ->
                callbacks.add(label)
                DebugCallbackClient.emit(label, text)
            }
        )

        val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
        val cmd = if (isWindows) {
            listOf("cmd", "/c", "echo QEMU_MOCK_READY & ping -n 6 127.0.0.1 >nul")
        } else {
            listOf("sh", "-c", "echo QEMU_MOCK_READY; sleep 5")
        }

        assertTrue(manager.start(cmd))
        assertEquals(VmRunState.RUNNING, manager.state)

        val deadline = System.currentTimeMillis() + 3000L
        while (System.currentTimeMillis() < deadline) {
            if (manager.getLogs().any { it.contains("QEMU_MOCK_READY") }) break
            Thread.sleep(50)
        }
        assertTrue(manager.getLogs().any { it.contains("QEMU_MOCK_READY") })

        assertTrue(manager.stop(2000L))
        assertFalse(manager.isRunning())
        assertEquals(VmRunState.STOPPED, manager.state)
        assertEquals(listOf("qemu:process-started", "qemu:process-stopped"), callbacks)
    }
}
