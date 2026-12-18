package com.m57.hermescontrol.ui.chat.display

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.text.InputType
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.display.keyPress
import com.m57.hermescontrol.data.display.pointerClick
import com.m57.hermescontrol.data.display.remoteCharacter
import okio.ByteString
import java.nio.ShortBuffer

/** A remote keyboard endpoint. No editable text, saved view state, autofill, selection or clipboard. */
internal class ScreenView(
    context: Context,
    private val send: (ByteString) -> Unit,
) : View(context) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var bitmap: Bitmap? = null
    private var zoom = 1f
    private var dx = 0f
    private var dy = 0f
    private var scroll = 0f
    private val keyboard get() = context.getSystemService(InputMethodManager::class.java)

    var control = false
        set(value) {
            if (field && !value) {
                keyboard.hideSoftInputFromWindow(windowToken, 0)
                clearFocus()
            }
            field = value
        }

    init {
        isFocusableInTouchMode = true
        isSaveEnabled = false
        filterTouchesWhenObscured = true
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        contentDescription = context.getString(R.string.phone_screen)
    }

    fun present(
        width: Int,
        height: Int,
        pixels: ShortArray,
    ) {
        val image = bitmap ?: Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565).also { bitmap = it }
        image.copyPixelsFromBuffer(ShortBuffer.wrap(pixels))
        invalidate()
    }

    fun showKeyboard() {
        if (control && requestFocus()) keyboard.showSoftInput(this, 0)
    }

    private fun ratio(image: Bitmap) = minOf(width.toFloat() / image.width, height.toFloat() / image.height) * zoom

    override fun onDraw(canvas: Canvas) {
        val image = bitmap ?: return
        val scale = ratio(image)
        val maxX = ((image.width * scale - width) / 2f).coerceAtLeast(0f)
        val maxY = ((image.height * scale - height) / 2f).coerceAtLeast(0f)
        dx = dx.coerceIn(-maxX, maxX)
        dy = dy.coerceIn(-maxY, maxY)
        canvas.translate(width / 2f + dx, height / 2f + dy)
        canvas.scale(scale, scale)
        canvas.drawBitmap(image, -image.width / 2f, -image.height / 2f, paint)
    }

    private fun point(
        e: MotionEvent,
        mask: Int,
    ) {
        val image = bitmap ?: return
        if (!control || width == 0 || height == 0) return
        val x = (e.x - width / 2f - dx) / ratio(image) + image.width / 2f
        val y = (e.y - height / 2f - dy) / ratio(image) + image.height / 2f
        if (x >= 0 && y >= 0 && x < image.width && y < image.height) send(pointerClick(x.toInt(), y.toInt(), mask))
    }

    private val scaleDetector =
        ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val before = zoom
                    zoom = (zoom * detector.scaleFactor).coerceIn(1f, 8f)
                    dx += (detector.focusX - width / 2f - dx) * (1f - zoom / before)
                    dy += (detector.focusY - height / 2f - dy) * (1f - zoom / before)
                    invalidate()
                    return true
                }
            },
        )

    private val detector =
        GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean {
                    scroll = 0f
                    return true
                }

                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    point(e, 1)
                    return performClick()
                }

                override fun onScroll(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    distanceX: Float,
                    distanceY: Float,
                ): Boolean {
                    if (scaleDetector.isInProgress || e2.pointerCount > 1) return true
                    if (zoom > 1f) {
                        dx -= distanceX
                        dy -= distanceY
                        invalidate()
                    } else if (control) {
                        scroll += distanceY / resources.displayMetrics.density
                        if (kotlin.math.abs(scroll) > 18f) {
                            point(e2, if (scroll > 0) 16 else 8)
                            scroll = 0f
                        }
                    }
                    return true
                }
            },
        )

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        detector.onTouchEvent(event)
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onCheckIsTextEditor() = control

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        if (!control) return null
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        return object : BaseInputConnection(this, false) {
            override fun commitText(
                text: CharSequence?,
                newCursorPosition: Int,
            ): Boolean {
                if (text == null || !control || text.length > 1024) return false
                text.codePoints().forEach { code -> remoteCharacter(code)?.let { send(keyPress(it)) } }
                return true
            }

            override fun deleteSurroundingText(
                beforeLength: Int,
                afterLength: Int,
            ): Boolean {
                if (!control) return false
                repeat(beforeLength.coerceIn(0, 128)) { send(keyPress(0xff08)) }
                repeat(afterLength.coerceIn(0, 128)) { send(keyPress(0xffff)) }
                return true
            }

            override fun performEditorAction(actionCode: Int): Boolean = control.also { if (it) send(keyPress(0xff0d)) }
        }
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (!control) return super.onKeyDown(keyCode, event)
        val key =
            when (keyCode) {
                KeyEvent.KEYCODE_DEL -> 0xff08
                KeyEvent.KEYCODE_TAB -> 0xff09
                KeyEvent.KEYCODE_ENTER -> 0xff0d
                else -> remoteCharacter(event.unicodeChar) ?: return super.onKeyDown(keyCode, event)
            }
        send(keyPress(key))
        return true
    }
}
