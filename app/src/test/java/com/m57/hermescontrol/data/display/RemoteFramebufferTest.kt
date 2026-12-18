package com.m57.hermescontrol.data.display

import com.m57.hermescontrol.data.ws.contract.DisplayLease
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.decodeHex
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RemoteFramebufferTest {
    private fun handshake(
        w: Int = 2,
        h: Int = 2,
    ) = Buffer()
        .writeUtf8("RFB 003.008\n")
        .writeByte(1)
        .writeByte(1)
        .writeInt(0)
        .writeShort(w)
        .writeShort(h)
        .write(ByteArray(16))
        .writeInt(3)
        .writeUtf8("Bot")

    @Test
    fun fragmentedHandshakeMixedUpdatesAndClipboardSuppression() {
        val input =
            handshake()
                .write("030000000000000378797a02".decodeHex()) // Ignored clipboard, then bell.
                .write("00000001000000000002000200000000".decodeHex())
                .write("00f8e0071f00ffff".decodeHex())
                .write("00000001000100000001000200000005".decodeHex())
                .write("0e0000ffff010100".decodeHex())
        val fragmented =
            object : ForwardingSource(input) {
                override fun read(
                    sink: Buffer,
                    byteCount: Long,
                ) = super.read(sink, minOf(1, byteCount))
            }
        val outgoing = mutableListOf<ByteString>()
        val rfb = RemoteFramebuffer(fragmented.buffer()) { outgoing.add(it) }
        rfb.handshake()
        assertArrayEquals(shortArrayOf(-2048, 2016, 31, -1), rfb.nextFrame(false))
        assertArrayEquals(shortArrayOf(-2048, 0, 31, -1), rfb.nextFrame(true))
        assertEquals("RFB 003.008\n", outgoing.first().utf8())
        assertEquals("01", outgoing[2].hex())
        assertEquals("03010000000000020002", outgoing.last().hex())
    }

    @Test
    fun invalidDesktopAndEscapingRectanglesAreRejectedBeforeWritingPixels() {
        assertThrows(IllegalArgumentException::class.java) { RemoteFramebuffer(handshake(8192, 8192)) {}.handshake() }
        for (frame in listOf("00000001000100010002000200000000", "0000000100000000000200020000000508012000")) {
            val rfb = RemoteFramebuffer(handshake().write(frame.decodeHex())) {}
            rfb.handshake()
            assertThrows(IllegalArgumentException::class.java) { rfb.nextFrame(false) }
        }
    }

    @Test
    fun controlNeedsTheExactServerMintedViewerAndHumanLease() {
        val lease = DisplayLease("human", "ba7816bf8f01", 1)
        assertEquals(ScreenMode.CONTROL, lease.modeFor("abc"))
        assertEquals(ScreenMode.OTHER_VIEWER, lease.modeFor("abd"))
        assertEquals(ScreenMode.OTHER_VIEWER, lease.copy(viewerHash = null).modeFor("abc"))
        assertEquals(ScreenMode.WATCHING, lease.copy(holder = "agent").modeFor("abc"))
        assertEquals(ScreenMode.OTHER_VIEWER, lease.copy(holder = "unexpected").modeFor("abc"))
    }
}
