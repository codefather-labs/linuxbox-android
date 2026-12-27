package dev.linuxbox.android.vnc

import dev.linuxbox.android.debug.DebugCallbackClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class ModeBVncClientTest {
    @Test
    fun parsesRfbVersionAndDecodes32BitBgraPixels() {
        assertEquals(3 to 8, RfbProtocol.parseServerVersion("RFB 003.008\n".toByteArray()))

        // Little-endian BGRA: B=0x11, G=0x22, R=0x33, X=0x00 -> ARGB 0xFF332211
        val pf = RfbPixelFormat(
            bitsPerPixel = 32,
            depth = 24,
            bigEndian = false,
            trueColor = true,
            redMax = 255,
            greenMax = 255,
            blueMax = 255,
            redShift = 16,
            greenShift = 8,
            blueShift = 0
        )
        val rawPixel = byteArrayOf(0x11, 0x22, 0x33, 0x00)
        assertEquals(0xFF332211.toInt(), RfbProtocol.decodePixelToArgb(rawPixel, 0, pf))

        val ptr = RfbProtocol.encodePointerEvent(1, 320, 240)
        assertEquals(6, ptr.size)
        assertEquals(5.toByte(), ptr[0])
        assertEquals(1.toByte(), ptr[1])

        val key = RfbProtocol.encodeKeyEvent(true, 0xFF0D)
        assertEquals(8, key.size)
        assertEquals(4.toByte(), key[0])
        assertEquals(1.toByte(), key[1])
    }

    @Test
    fun loopbackMockRfbServerHandshakeFrameAndInputRoundTrip() {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val receivedPointer = ByteArray(6)
        val receivedKey = ByteArray(8)
        var serverError: Throwable? = null

        val serverThread = thread(name = "mock-rfb-server") {
            try {
                server.accept().use { sock ->
                    val din = DataInputStream(sock.getInputStream())
                    val dout = DataOutputStream(sock.getOutputStream())

                    // 1. Version
                    dout.write("RFB 003.008\n".toByteArray(Charsets.US_ASCII))
                    dout.flush()
                    val clientVer = ByteArray(12)
                    din.readFully(clientVer)

                    // 2. Security: None (1)
                    dout.writeByte(1)
                    dout.writeByte(RfbProtocol.SECURITY_NONE)
                    dout.flush()
                    val chosen = din.readUnsignedByte()
                    require(chosen == RfbProtocol.SECURITY_NONE)
                    dout.writeInt(0) // OK
                    dout.flush()

                    // 3. ClientInit -> ServerInit (4x2 framebuffer)
                    din.readUnsignedByte() // shared
                    dout.writeShort(4)
                    dout.writeShort(2)
                    dout.write(RfbPixelFormat().toBytes())
                    val name = "LinuxBox-XFCE".toByteArray(Charsets.UTF_8)
                    dout.writeInt(name.size)
                    dout.write(name)
                    dout.flush()

                    // 4. Read SetEncodings
                    val setEncType = din.readUnsignedByte()
                    require(setEncType == 2)
                    din.readUnsignedByte()
                    val encCount = din.readUnsignedShort()
                    repeat(encCount) { din.readInt() }

                    // 5. Read FramebufferUpdateRequest
                    val fbReqType = din.readUnsignedByte()
                    require(fbReqType == 3)
                    din.readFully(ByteArray(9))

                    // 6. Send 2 rects: Raw 2x2 at (0,0) red + CopyRect 2x2 to (2,0) from (0,0)
                    dout.writeByte(0) // FramebufferUpdate
                    dout.writeByte(0)
                    dout.writeShort(2) // 2 rectangles

                    // Rect 1: Raw 2x2 at (0,0) -> BGRA for pure cyan (B=238, G=211, R=34)
                    dout.writeShort(0)
                    dout.writeShort(0)
                    dout.writeShort(2)
                    dout.writeShort(2)
                    dout.writeInt(RfbProtocol.ENCODING_RAW)
                    val pixel = byteArrayOf(0xEE.toByte(), 0xD3.toByte(), 0x22, 0x00)
                    repeat(4) { dout.write(pixel) }

                    // Rect 2: CopyRect 2x2 to (2,0) from (0,0)
                    dout.writeShort(2)
                    dout.writeShort(0)
                    dout.writeShort(2)
                    dout.writeShort(2)
                    dout.writeInt(RfbProtocol.ENCODING_COPYRECT)
                    dout.writeShort(0)
                    dout.writeShort(0)
                    dout.flush()

                    // 7. Read PointerEvent (6 bytes) + KeyEvent (8 bytes)
                    din.readFully(receivedPointer)
                    din.readFully(receivedKey)
                }
            } catch (t: Throwable) {
                serverError = t
            } finally {
                server.close()
            }
        }

        val callbacks = mutableListOf<String>()
        val client = RfbClient { label, text ->
            callbacks.add(label)
            DebugCallbackClient.emit(label, text)
        }
        try {
            val info = client.connect("127.0.0.1", port)
            assertEquals("LinuxBox-XFCE", info.desktopName)
            assertEquals(4, info.width)
            assertEquals(2, info.height)

            val fb = client.requestAndReadFrame(incremental = false)
            val expectedCyan = 0xFF22D3EE.toInt()
            assertEquals(expectedCyan, fb.pixels[0]) // Raw (0,0)
            assertEquals(expectedCyan, fb.pixels[2]) // CopyRect (2,0)
            assertEquals(expectedCyan, fb.pixels[7]) // CopyRect (3,1)

            client.sendPointerEvent(1, 2, 1)
            client.sendKeyEvent(true, 0x0061)
            serverThread.join(3000)

            assertTrue("Mock RFB server failed: $serverError", serverError == null)
            assertArrayEquals(RfbProtocol.encodePointerEvent(1, 2, 1), receivedPointer)
            assertArrayEquals(RfbProtocol.encodeKeyEvent(true, 0x0061), receivedKey)
            assertEquals(
                listOf("vnc:handshake-ok", "vnc:frame-rendered", "vnc:input-sent"),
                callbacks
            )
        } finally {
            client.close()
        }
    }
}
