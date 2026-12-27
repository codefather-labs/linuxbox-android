package dev.linuxbox.android.vnc

import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

data class RfbPixelFormat(
    val bitsPerPixel: Int = 32,
    val depth: Int = 24,
    val bigEndian: Boolean = false,
    val trueColor: Boolean = true,
    val redMax: Int = 255,
    val greenMax: Int = 255,
    val blueMax: Int = 255,
    val redShift: Int = 16,
    val greenShift: Int = 8,
    val blueShift: Int = 0
) {
    val bytesPerPixel: Int get() = bitsPerPixel / 8

    fun toBytes(): ByteArray {
        val buf = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
        buf.put(bitsPerPixel.toByte())
        buf.put(depth.toByte())
        buf.put(if (bigEndian) 1 else 0)
        buf.put(if (trueColor) 1 else 0)
        buf.putShort(redMax.toShort())
        buf.putShort(greenMax.toShort())
        buf.putShort(blueMax.toShort())
        buf.put(redShift.toByte())
        buf.put(greenShift.toByte())
        buf.put(blueShift.toByte())
        buf.put(0)
        buf.put(0)
        buf.put(0)
        return buf.array()
    }

    companion object {
        fun fromBytes(data: ByteArray, offset: Int = 0): RfbPixelFormat {
            val buf = ByteBuffer.wrap(data, offset, 16).order(ByteOrder.BIG_ENDIAN)
            return RfbPixelFormat(
                bitsPerPixel = buf.get().toInt() and 0xFF,
                depth = buf.get().toInt() and 0xFF,
                bigEndian = buf.get().toInt() != 0,
                trueColor = buf.get().toInt() != 0,
                redMax = buf.short.toInt() and 0xFFFF,
                greenMax = buf.short.toInt() and 0xFFFF,
                blueMax = buf.short.toInt() and 0xFFFF,
                redShift = buf.get().toInt() and 0xFF,
                greenShift = buf.get().toInt() and 0xFF,
                blueShift = buf.get().toInt() and 0xFF
            )
        }
    }
}

class RfbFramebuffer(val width: Int, val height: Int) {
    val pixels: IntArray = IntArray(width * height)

    fun applyRawRect(
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        rawBytes: ByteArray,
        format: RfbPixelFormat
    ) {
        val bpp = format.bytesPerPixel
        var srcOffset = 0
        for (row in 0 until h) {
            val dy = y + row
            if (dy !in 0 until height) {
                srcOffset += w * bpp
                continue
            }
            for (col in 0 until w) {
                val dx = x + col
                if (dx in 0 until width) {
                    pixels[dy * width + dx] = RfbProtocol.decodePixelToArgb(rawBytes, srcOffset, format)
                }
                srcOffset += bpp
            }
        }
    }

    fun applyCopyRect(destX: Int, destY: Int, w: Int, h: Int, srcX: Int, srcY: Int) {
        val temp = IntArray(w * h)
        for (row in 0 until h) {
            val sy = srcY + row
            if (sy !in 0 until height) continue
            for (col in 0 until w) {
                val sx = srcX + col
                if (sx in 0 until width) {
                    temp[row * w + col] = pixels[sy * width + sx]
                }
            }
        }
        for (row in 0 until h) {
            val dy = destY + row
            if (dy !in 0 until height) continue
            for (col in 0 until w) {
                val dx = destX + col
                if (dx in 0 until width) {
                    pixels[dy * width + dx] = temp[row * w + col]
                }
            }
        }
    }
}

object RfbProtocol {
    const val VERSION_3_8 = "RFB 003.008\n"
    const val SECURITY_NONE = 1
    const val SECURITY_VNC_AUTH = 2
    const val ENCODING_RAW = 0
    const val ENCODING_COPYRECT = 1

    fun parseServerVersion(versionBytes: ByteArray): Pair<Int, Int> {
        val text = String(versionBytes, Charsets.US_ASCII)
        val match = Regex("^RFB (\\d{3})\\.(\\d{3})\n$").matchEntire(text)
            ?: throw IllegalArgumentException("Invalid RFB version banner: $text")
        return match.groupValues[1].toInt() to match.groupValues[2].toInt()
    }

    fun decodePixelToArgb(bytes: ByteArray, offset: Int, format: RfbPixelFormat): Int {
        val raw = when (format.bytesPerPixel) {
            4 -> if (format.bigEndian) {
                ((bytes[offset].toInt() and 0xFF) shl 24) or
                    ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
                    ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
                    (bytes[offset + 3].toInt() and 0xFF)
            } else {
                (bytes[offset].toInt() and 0xFF) or
                    ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                    ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                    ((bytes[offset + 3].toInt() and 0xFF) shl 24)
            }
            2 -> if (format.bigEndian) {
                ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
            } else {
                (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
            }
            else -> bytes[offset].toInt() and 0xFF
        }

        val r = scaleChannel((raw ushr format.redShift) and format.redMax, format.redMax)
        val g = scaleChannel((raw ushr format.greenShift) and format.greenMax, format.greenMax)
        val b = scaleChannel((raw ushr format.blueShift) and format.blueMax, format.blueMax)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun scaleChannel(value: Int, max: Int): Int {
        if (max <= 0) return 0
        if (max == 255) return value and 0xFF
        return ((value * 255) / max).coerceIn(0, 255)
    }

    fun encodeSetEncodings(encodings: IntArray): ByteArray {
        val buf = ByteBuffer.allocate(4 + encodings.size * 4).order(ByteOrder.BIG_ENDIAN)
        buf.put(2) // SetEncodings
        buf.put(0) // padding
        buf.putShort(encodings.size.toShort())
        encodings.forEach { buf.putInt(it) }
        return buf.array()
    }

    fun encodeFramebufferUpdateRequest(
        incremental: Boolean,
        x: Int,
        y: Int,
        width: Int,
        height: Int
    ): ByteArray {
        val buf = ByteBuffer.allocate(10).order(ByteOrder.BIG_ENDIAN)
        buf.put(3) // FramebufferUpdateRequest
        buf.put(if (incremental) 1 else 0)
        buf.putShort(x.toShort())
        buf.putShort(y.toShort())
        buf.putShort(width.toShort())
        buf.putShort(height.toShort())
        return buf.array()
    }

    fun encodeKeyEvent(down: Boolean, keysym: Int): ByteArray {
        val buf = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
        buf.put(4) // KeyEvent
        buf.put(if (down) 1 else 0)
        buf.putShort(0) // padding
        buf.putInt(keysym)
        return buf.array()
    }

    fun encodePointerEvent(buttonMask: Int, x: Int, y: Int): ByteArray {
        val buf = ByteBuffer.allocate(6).order(ByteOrder.BIG_ENDIAN)
        buf.put(5) // PointerEvent
        buf.put((buttonMask and 0xFF).toByte())
        buf.putShort(x.coerceIn(0, 65535).toShort())
        buf.putShort(y.coerceIn(0, 65535).toShort())
        return buf.array()
    }

    fun desEncryptVncChallenge(challenge16: ByteArray, password: String): ByteArray {
        require(challenge16.size == 16) { "VNC challenge must be 16 bytes" }
        val keyBytes = ByteArray(8)
        val pwBytes = password.toByteArray(Charsets.ISO_8859_1)
        for (i in 0 until minOf(8, pwBytes.size)) {
            keyBytes[i] = reverseBits(pwBytes[i])
        }
        val cipher = Cipher.getInstance("DES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "DES"))
        return cipher.doFinal(challenge16)
    }

    private fun reverseBits(b: Byte): Byte {
        var v = b.toInt() and 0xFF
        var r = 0
        for (i in 0 until 8) {
            r = (r shl 1) or (v and 1)
            v = v ushr 1
        }
        return r.toByte()
    }
}
