package com.m57.hermescontrol.data.display

import okio.Buffer
import okio.BufferedSource
import okio.ByteString

/**
 * RFB 3.8 for the gateway's ticket-authenticated Xvnc bridge. WebSocket messages are arbitrary
 * fragments of the byte stream. Ask for little-endian RGB565 and lossless Hextile or raw rectangles.
 * No clipboard, file transfer, browser code, server-directed navigation or desktop resizing.
 */
internal class RemoteFramebuffer(
    private val source: BufferedSource,
    private val write: (ByteString) -> Unit,
) {
    var width = 0
        private set
    var height = 0
        private set
    private lateinit var pixels: ShortArray

    fun handshake() {
        val version = "RFB 003.008\n"
        require(source.readUtf8(12) == version)
        write(Buffer().writeUtf8(version).readByteString())
        val types = source.readByteArray(byte().toLong())
        require(1.toByte() in types)
        write(Buffer().writeByte(1).readByteString())
        require(source.readInt() == 0)
        write(Buffer().writeByte(1).readByteString())
        width = unsignedShort()
        height = unsignedShort()
        require(width in 1..8192 && height in 1..8192 && width * height <= 8_388_608)
        pixels = ShortArray(width * height)
        source.skip(16)
        skipText()
        write(
            Buffer()
                .writeInt(0)
                .writeByte(16)
                .writeByte(16)
                .writeByte(0)
                .writeByte(1)
                .writeShort(31)
                .writeShort(63)
                .writeShort(31)
                .writeByte(11)
                .writeByte(5)
                .writeInt(0)
                .writeByte(2)
                .writeByte(0)
                .writeShort(2)
                .writeInt(5)
                .writeInt(0)
                .readByteString(),
        )
    }

    /** The caller consumes the frame before requesting the next incremental update. */
    fun nextFrame(incremental: Boolean): ShortArray {
        write(
            Buffer()
                .writeByte(3)
                .writeByte(if (incremental) 1 else 0)
                .writeInt(0)
                .writeShort(width)
                .writeShort(height)
                .readByteString(),
        )
        while (true) {
            when (byte()) {
                0 -> {
                    source.skip(1)
                    val count = unsignedShort()
                    require(count <= 8192)
                    repeat(count) {
                        val x = unsignedShort()
                        val y = unsignedShort()
                        val w = unsignedShort()
                        val h = unsignedShort()
                        require(w > 0 && h > 0 && x + w <= width && y + h <= height)
                        when (source.readInt()) {
                            0 -> raw(x, y, w, h)
                            5 -> hextile(x, y, w, h)
                            else -> error("Unsupported screen encoding")
                        }
                    }
                    return pixels
                }

                // Ignore the remote bell.
                2 -> {
                    continue
                }

                3 -> {
                    source.skip(3)
                    skipText()
                }

                else -> {
                    error("Unsupported screen message")
                }
            }
        }
    }

    private fun byte() = source.readByte().toInt() and 255

    private fun unsignedShort() = source.readShort().toInt() and 65535

    private fun skipText() {
        val length = source.readInt()
        require(length in 0..262144)
        source.skip(length.toLong())
    }

    private fun raw(
        x: Int,
        y: Int,
        w: Int,
        h: Int,
    ) {
        for (row in y until y + h) {
            var index = row * width + x
            repeat(w) { pixels[index++] = source.readShortLe() }
        }
    }

    private fun fill(
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        color: Short,
    ) {
        for (row in y until y + h) {
            val start = row * width + x
            pixels.fill(color, start, start + w)
        }
    }

    private fun hextile(
        left: Int,
        top: Int,
        w: Int,
        h: Int,
    ) {
        var background: Short = 0
        var foreground: Short = 0
        for (y in top until top + h step 16) {
            val rows = minOf(16, top + h - y)
            for (x in left until left + w step 16) {
                val cols = minOf(16, left + w - x)
                val mask = byte()
                if (mask and 1 != 0) {
                    raw(x, y, cols, rows)
                    continue
                }
                if (mask and 2 != 0) background = source.readShortLe()
                fill(x, y, cols, rows, background)
                if (mask and 4 != 0) foreground = source.readShortLe()
                if (mask and 8 == 0) continue
                repeat(byte()) {
                    val color = if (mask and 16 != 0) source.readShortLe() else foreground
                    val point = byte()
                    val size = byte()
                    val dx = point shr 4
                    val dy = point and 15
                    val sw = (size shr 4) + 1
                    val sh = (size and 15) + 1
                    require(dx + sw <= cols && dy + sh <= rows)
                    fill(x + dx, y + dy, sw, sh, color)
                }
            }
        }
    }
}

internal fun pointerClick(
    x: Int,
    y: Int,
    button: Int,
): ByteString {
    val packet = Buffer()
    for (mask in intArrayOf(button, 0)) {
        packet
            .writeByte(5)
            .writeByte(mask)
            .writeShort(x)
            .writeShort(y)
    }
    return packet.readByteString()
}

internal fun keyPress(keysym: Int): ByteString {
    val packet = Buffer()
    for (down in intArrayOf(1, 0)) {
        packet
            .writeByte(4)
            .writeByte(down)
            .writeShort(0)
            .writeInt(keysym)
    }
    return packet.readByteString()
}

internal fun remoteCharacter(code: Int): Int? =
    when (code) {
        9 -> 0xff09
        10, 13 -> 0xff0d
        in 32..126, in 160..255 -> code
        in 256..0xd7ff, in 0xe000..0x10ffff -> 0x01000000 or code
        else -> null
    }
