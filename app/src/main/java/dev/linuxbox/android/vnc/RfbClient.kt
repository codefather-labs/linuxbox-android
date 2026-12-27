package dev.linuxbox.android.vnc

import dev.linuxbox.android.debug.DebugCallbackClient
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket

data class VncSessionInfo(
    val desktopName: String,
    val width: Int,
    val height: Int,
    val pixelFormat: RfbPixelFormat
)

class RfbClient(
    private val callbackEmitter: (String, String) -> Unit = { label, text ->
        DebugCallbackClient.emit(label, text)
    }
) {
    private var socket: Socket? = null
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null

    var sessionInfo: VncSessionInfo? = null
        private set
    var framebuffer: RfbFramebuffer? = null
        private set

    private var frameCallbackSent = false
    private var inputCallbackSent = false

    val isConnected: Boolean
        get() = socket?.isConnected == true && socket?.isClosed == false

    fun connect(
        host: String,
        port: Int,
        password: String? = null,
        timeoutMs: Int = 5000
    ): VncSessionInfo {
        val sock = Socket()
        sock.connect(InetSocketAddress(host, port), timeoutMs)
        sock.soTimeout = timeoutMs
        val din = DataInputStream(BufferedInputStream(sock.getInputStream()))
        val dout = DataOutputStream(BufferedOutputStream(sock.getOutputStream()))

        socket = sock
        input = din
        output = dout

        val versionBanner = ByteArray(12)
        din.readFully(versionBanner)
        RfbProtocol.parseServerVersion(versionBanner)

        dout.write(RfbProtocol.VERSION_3_8.toByteArray(Charsets.US_ASCII))
        dout.flush()

        val numSecTypes = din.readUnsignedByte()
        require(numSecTypes > 0) { "VNC server rejected connection (0 security types)" }
        val secTypes = ByteArray(numSecTypes)
        din.readFully(secTypes)

        val chosen = when {
            secTypes.contains(RfbProtocol.SECURITY_NONE.toByte()) -> RfbProtocol.SECURITY_NONE
            secTypes.contains(RfbProtocol.SECURITY_VNC_AUTH.toByte()) -> RfbProtocol.SECURITY_VNC_AUTH
            else -> throw IllegalStateException("No supported VNC security type offered")
        }
        dout.writeByte(chosen)
        dout.flush()

        if (chosen == RfbProtocol.SECURITY_VNC_AUTH) {
            val challenge = ByteArray(16)
            din.readFully(challenge)
            val response = RfbProtocol.desEncryptVncChallenge(challenge, password ?: "")
            dout.write(response)
            dout.flush()
        }

        val secResult = din.readInt()
        require(secResult == 0) { "VNC security handshake failed (code=$secResult)" }

        // ClientInit: shared = 1
        dout.writeByte(1)
        dout.flush()

        val width = din.readUnsignedShort()
        val height = din.readUnsignedShort()
        val pfBytes = ByteArray(16)
        din.readFully(pfBytes)
        val pixelFormat = RfbPixelFormat.fromBytes(pfBytes)
        val nameLen = din.readInt()
        val nameBytes = ByteArray(nameLen.coerceIn(0, 4096))
        din.readFully(nameBytes)
        val desktopName = String(nameBytes, Charsets.UTF_8)

        val info = VncSessionInfo(desktopName, width, height, pixelFormat)
        sessionInfo = info
        framebuffer = RfbFramebuffer(width, height)

        dout.write(
            RfbProtocol.encodeSetEncodings(
                intArrayOf(RfbProtocol.ENCODING_RAW, RfbProtocol.ENCODING_COPYRECT)
            )
        )
        dout.flush()

        callbackEmitter(
            "vnc:handshake-ok",
            "RFB 3.8 connected to '$desktopName' (${width}x${height})"
        )
        return info
    }

    fun requestAndReadFrame(incremental: Boolean): RfbFramebuffer {
        val info = requireNotNull(sessionInfo) { "Not connected" }
        val fb = requireNotNull(framebuffer) { "Framebuffer not initialized" }
        val din = requireNotNull(input)
        val dout = requireNotNull(output)

        dout.write(
            RfbProtocol.encodeFramebufferUpdateRequest(
                incremental = incremental,
                x = 0,
                y = 0,
                width = info.width,
                height = info.height
            )
        )
        dout.flush()

        val messageType = din.readUnsignedByte()
        require(messageType == 0) { "Expected FramebufferUpdate (0), got $messageType" }
        din.readUnsignedByte() // padding
        val rectCount = din.readUnsignedShort()

        for (i in 0 until rectCount) {
            val rx = din.readUnsignedShort()
            val ry = din.readUnsignedShort()
            val rw = din.readUnsignedShort()
            val rh = din.readUnsignedShort()
            val encoding = din.readInt()

            when (encoding) {
                RfbProtocol.ENCODING_RAW -> {
                    val byteCount = rw * rh * info.pixelFormat.bytesPerPixel
                    val raw = ByteArray(byteCount)
                    din.readFully(raw)
                    fb.applyRawRect(rx, ry, rw, rh, raw, info.pixelFormat)
                }
                RfbProtocol.ENCODING_COPYRECT -> {
                    val srcX = din.readUnsignedShort()
                    val srcY = din.readUnsignedShort()
                    fb.applyCopyRect(rx, ry, rw, rh, srcX, srcY)
                }
                else -> throw UnsupportedOperationException("Unsupported RFB encoding: $encoding")
            }
        }

        if (!frameCallbackSent) {
            frameCallbackSent = true
            callbackEmitter(
                "vnc:frame-rendered",
                "Rendered VNC frame (${fb.width}x${fb.height}, $rectCount rects)"
            )
        }
        return fb
    }

    fun sendPointerEvent(buttonMask: Int, x: Int, y: Int) {
        val dout = requireNotNull(output) { "Not connected" }
        dout.write(RfbProtocol.encodePointerEvent(buttonMask, x, y))
        dout.flush()
        emitInputOnce("pointer($x,$y,mask=$buttonMask)")
    }

    fun sendKeyEvent(down: Boolean, keysym: Int) {
        val dout = requireNotNull(output) { "Not connected" }
        dout.write(RfbProtocol.encodeKeyEvent(down, keysym))
        dout.flush()
        emitInputOnce("key(down=$down,sym=0x${keysym.toString(16)})")
    }

    private fun emitInputOnce(summary: String) {
        if (!inputCallbackSent) {
            inputCallbackSent = true
            callbackEmitter("vnc:input-sent", "Sent VNC input: $summary")
        }
    }

    fun close() {
        try {
            socket?.close()
        } catch (_: Throwable) {
            // ignore close error
        } finally {
            socket = null
            input = null
            output = null
        }
    }
}
