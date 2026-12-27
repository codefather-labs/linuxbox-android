package dev.linuxbox.android.desktop

import dev.linuxbox.android.debug.DebugCallbackClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.security.MessageDigest

class DesktopOverlayTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun windowManagerOpensFocusesClosesAndEmitsUiReady() {
        val callbacks = mutableListOf<String>()
        val wm = DesktopWindowManager { label, text ->
            callbacks.add(label)
            DebugCallbackClient.emit(label, text)
        }

        wm.markUiReady("Ubuntu Overlay • Linux 7.3")
        assertEquals(DesktopApp.MONITOR, wm.state.activeWindow)

        wm.openOrFocus(DesktopApp.DISTROS)
        assertEquals(DesktopApp.DISTROS, wm.state.activeWindow)
        assertTrue(DesktopApp.DISTROS in wm.state.openWindows)

        wm.close(DesktopApp.DISTROS)
        assertEquals(DesktopApp.FILES, wm.state.activeWindow)
        assertEquals(listOf("desktop:ui-ready"), callbacks)
    }

    @Test
    fun distroManagerVerifiesSha256CachesAndRejectsCorruptImage() {
        val payload = "mock-erofs-image-bytes".toByteArray()
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(payload)
            .joinToString("") { "%02x".format(it) }

        val spec = DistroSpec(
            id = "alpine-test",
            displayName = "Alpine 3.24 Test",
            subtitle = "test",
            fileName = "alpine-test.erofs",
            downloadUrl = "https://example.invalid/alpine.erofs",
            sizeBytes = payload.size.toLong(),
            expectedSha256 = hash
        )

        val callbacks = mutableListOf<String>()
        val cacheDir = tempFolder.newFolder("distros")
        val manager = DistroDownloadManager(cacheDir) { label, text ->
            callbacks.add(label)
            DebugCallbackClient.emit(label, text)
        }

        assertNull(manager.cachedFile(spec))
        val progressEvents = mutableListOf<DistroInstallProgress>()
        val installed = manager.installFromStream(spec, ByteArrayInputStream(payload)) { event ->
            progressEvents.add(event)
        }
        assertTrue(installed.exists())
        assertNotNull(manager.cachedFile(spec))
        assertEquals(listOf("app:distro-start", "desktop:distro-verified"), callbacks)
        assertTrue(progressEvents.any { it.stage == DistroInstallStage.DOWNLOADING })
        assertTrue(progressEvents.any { it.stage == DistroInstallStage.VERIFYING })
        assertTrue(progressEvents.any { it.stage == DistroInstallStage.FINALIZING })
        assertEquals(DistroInstallStage.DONE, progressEvents.last().stage)
        assertEquals(100, progressEvents.last().percent)

        // Multi-chunk streaming progress check (~160 KB)
        val bigPayload = ByteArray(160 * 1024) { (it % 251).toByte() }
        val bigHash = MessageDigest.getInstance("SHA-256")
            .digest(bigPayload)
            .joinToString("") { "%02x".format(it) }
        val bigSpec = spec.copy(
            id = "alpine-big",
            fileName = "alpine-big.erofs",
            sizeBytes = bigPayload.size.toLong(),
            expectedSha256 = bigHash
        )
        val bigEvents = mutableListOf<DistroInstallProgress>()
        manager.installFromStream(bigSpec, ByteArrayInputStream(bigPayload)) { bigEvents.add(it) }
        val downloadReads = bigEvents
            .filter { it.stage == DistroInstallStage.DOWNLOADING }
            .map { it.bytesRead }
        assertTrue("Expected multiple streaming progress ticks", downloadReads.size >= 3)
        assertEquals(downloadReads.sorted(), downloadReads)
        assertEquals(bigPayload.size.toLong(), downloadReads.last())

        var rejected = false
        try {
            manager.installFromStream(
                spec.copy(id = "bad", fileName = "bad.erofs"),
                ByteArrayInputStream("corrupt".toByteArray())
            )
        } catch (_: SecurityException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun sequentialInstallAndRangeAssetHandlerWorkEndToEnd() {
        val dir = tempFolder.newFolder("distros-seq")
        val p1 = "ALPHA_PAYLOAD_0123456789".toByteArray()
        val p2 = "BETA_PAYLOAD_ABCDEFGHIJ".toByteArray()
        fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

        val s1 = DistroSpec("alpine", "Alpine", "s", "alpine.erofs", "http://x/1", p1.size.toLong(), sha(p1))
        val s2 = DistroSpec("debian", "Debian", "s", "debian.erofs", "http://x/2", p2.size.toLong(), sha(p2))
        val queueOrder = mutableListOf<String>()
        val manager = DistroDownloadManager(dir) { _, _ -> }

        val installed = manager.installAllSequential(
            specs = listOf(DistroCatalog.BASE, s1, s2),
            downloader = { spec, cb ->
                val bytes = if (spec.id == "alpine") p1 else p2
                manager.installFromStream(spec, ByteArrayInputStream(bytes), onProgress = cb)
            },
            onQueueProgress = { idx, total, spec -> queueOrder.add("$idx/$total:${spec.id}") }
        )
        assertEquals(2, installed.size)
        assertEquals(listOf("1/2:alpine", "2/2:debian"), queueOrder)

        val rangeHandler = DistroRangeAssetHandler(dir)
        val head = rangeHandler.handle("alpine.erofs", "HEAD", null)
        assertEquals(200, head?.statusCode)
        assertEquals(p1.size.toString(), head?.headers?.get("Content-Length"))

        val partial = rangeHandler.handle("alpine.erofs", "GET", "bytes=6-12")
        assertEquals(206, partial?.statusCode)
        assertEquals("bytes 6-12/${p1.size}", partial?.headers?.get("Content-Range"))
        assertEquals("PAYLOAD", partial?.body?.readBytes()?.toString(Charsets.UTF_8))

        val oob = rangeHandler.handle("alpine.erofs", "GET", "bytes=999-1000")
        assertEquals(416, oob?.statusCode)

        // Verify real localhost HTTP/1.1 Range server (no WebView header stripping)
        val server = DistroLocalHttpServer(dir)
        server.start()
        try {
            val conn = (java.net.URL(server.distroUrl("alpine.erofs")).openConnection() as java.net.HttpURLConnection).apply {
                setRequestProperty("Range", "bytes=6-12")
            }
            assertEquals(206, conn.responseCode)
            assertEquals("bytes 6-12/${p1.size}", conn.getHeaderField("Content-Range"))
            assertEquals("7", conn.getHeaderField("Content-Length"))
            assertEquals("PAYLOAD", conn.inputStream.readBytes().toString(Charsets.UTF_8))
            conn.disconnect()
        } finally {
            server.stop()
        }
    }
}
