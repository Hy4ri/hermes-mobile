package com.m57.hermescontrol.assistant

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ScreenCaptureTest {
    @get:Rule
    val folder = TemporaryFolder()

    @After
    fun tearDown() = ScreenCaptures.resetForTest()

    @Test
    fun `a screenshot is allowed once, for the token from this tap, and a gesture cannot spend it`() {
        val permit = ScreenCapturePermit()
        val token = permit.issue()

        assertFalse(permit.claim(null))
        assertFalse(permit.claim("other"))
        assertTrue(permit.allows(token))
        assertTrue(permit.claim(token))
        assertFalse(permit.claim(token))
        assertFalse(permit.allows(token))
    }

    @Test
    fun `assist data stays off and a gesture also turns the screenshot off`() {
        assertEquals(1, disabledShowContext(allowScreenshot = true, assistFlag = 1, screenshotFlag = 2))
        assertEquals(3, disabledShowContext(allowScreenshot = false, assistFlag = 1, screenshotFlag = 2))
    }

    @Test
    fun `screen is offered only for the active assistant while the phone is unlocked`() {
        assertTrue(canOfferScreenCapture(isActiveAssistant = true, isPhoneUnlocked = true))
        assertFalse(canOfferScreenCapture(isActiveAssistant = false, isPhoneUnlocked = true))
        assertFalse(canOfferScreenCapture(isActiveAssistant = true, isPhoneUnlocked = false))
    }

    @Test
    fun `the picture is written only in the private folder and only that file is deleted`() {
        val cache = folder.newFolder("cache")
        val directory = screenCaptureDirectory(cache)
        val id = "550e8400-e29b-41d4-a716-446655440000"
        val file = writeScreenCapture(directory, byteArrayOf(1, 2, 3), newId = { id })

        assertEquals(File(directory, "$id.jpg"), file)
        val uri = "content://app/camera/screen_captures/$id.jpg"
        assertEquals(file, screenCaptureFileFromUri(cache, uri))
        assertTrue(deleteScreenCaptureFile(requireNotNull(file)))
        assertFalse(file.exists())

        assertNull(writeScreenCapture(directory, byteArrayOf()))
        assertNull(writeScreenCapture(cache, byteArrayOf(1), newId = { id }))
        assertNull(writeScreenCapture(directory, byteArrayOf(1), newId = { "../escape" }))

        val other = folder.newFile("notes.txt")
        assertFalse(deleteScreenCaptureFile(other))
        assertTrue(other.isFile)
        assertNull(screenCaptureFileFromUri(cache, "content://app/camera/shared_in/$id.jpg"))
        assertFalse(isScreenCapturePath("content://app/camera/screen_captures/not-a-picture.jpg"))
    }

    @Test
    fun `dropping a screen chip deletes that file and leaves every other file`() {
        val cache = folder.newFolder("cache")
        val id = "550e8400-e29b-41d4-a716-446655440000"
        val shot =
            writeScreenCapture(screenCaptureDirectory(cache), byteArrayOf(1, 2, 3), newId = { id })
        val other = folder.newFile("notes.txt")
        val uri = "content://app/camera/screen_captures/$id.jpg"

        discardScreenCaptureUris(cache, listOf("content://photos/one.jpg"))
        assertTrue(requireNotNull(shot).isFile)

        discardScreenCaptureUris(cache, listOf(uri, uri))
        assertFalse(shot.exists())
        assertTrue(other.isFile)
    }

    @Test
    fun `one capture delivers once and a gesture is blocked until it ends`() {
        var bytes: ByteArray? = byteArrayOf(9)
        var broughtBack: Boolean? = null
        var done = 0
        val token =
            ScreenCaptures.arm(
                onBytes = { bytes = it },
                onDone = { done += 1 },
            )

        assertFalse(ScreenCaptures.claim(null))
        assertTrue(ScreenCaptures.blocksGesture())
        assertTrue(ScreenCaptures.markLaunch())
        assertFalse(ScreenCaptures.markLaunch())
        assertTrue(ScreenCaptures.claim(token))
        ScreenCaptures.attachSession { bringBack -> broughtBack = bringBack }

        ScreenCaptures.deliver(byteArrayOf(4, 5))
        ScreenCaptures.deliver(byteArrayOf(6))

        assertTrue(byteArrayOf(4, 5).contentEquals(requireNotNull(bytes)))
        assertEquals(true, broughtBack)
        assertEquals(0, done)
        assertFalse(ScreenCaptures.blocksGesture())
    }

    @Test
    fun `giving up without a session brings the panel back and does not keep a picture`() {
        var bytes: ByteArray? = byteArrayOf(9)
        var done = 0
        ScreenCaptures.arm(
            onBytes = { bytes = it },
            onDone = { done += 1 },
        )

        ScreenCaptures.abandon(bringBack = true)
        ScreenCaptures.abandon(bringBack = true)

        assertNull(bytes)
        assertEquals(1, done)
    }

    @Test
    fun `closing during a capture does not open the panel again`() {
        var done = 0
        var broughtBack: Boolean? = null
        ScreenCaptures.arm(onBytes = {}, onDone = { done += 1 })
        ScreenCaptures.attachSession { broughtBack = it }

        ScreenCaptures.abandon(bringBack = false)

        assertEquals(false, broughtBack)
        assertEquals(0, done)
    }
}
