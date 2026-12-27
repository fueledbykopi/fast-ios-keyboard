package com.fastios.keyboard.ime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import com.fastios.keyboard.theme.KeyboardTheme
import com.fastios.keyboard.theme.ThemePresets
import kotlin.math.abs

/**
 * Single-View Canvas Keyboard engineered for extreme speed and minimal RAM:
 * - Caches static key grid into an offscreen Bitmap (RGB_565 in Fast Mode)
 * - Invisible Dynamic Hit-Box (4-byte bitmask) expands target area of likely next letters
 * - Long-Press Shift (~380ms) activates CAPS LOCK
 * - Spacebar cursor control & Swipe Backspace word deletion
 */
class KeyboardCanvasView(context: Context) : View(context) {

    interface Listener {
        fun onKeyPress(key: KeySpec)
        fun onShiftLongPress()
        fun onCursorMove(deltaSteps: Int)
        fun onSwipeDeleteWord()
        fun onBackspaceRepeat()
    }

    private data class KeyBox(val spec: KeySpec, val rect: RectF)

    var listener: Listener? = null

    private var theme: KeyboardTheme = ThemePresets.presets.first()
    private var keyBorders: Boolean = true
    private var keyHeightDp: Float = 48f

    private var layoutMode: LayoutMode = LayoutMode.ALPHA
    private var shiftState: ShiftState = ShiftState.OFF
    private var likelyNextCharMask: Int = 0

    private val density = resources.displayMetrics.density
    private val keyBoxes = ArrayList<KeyBox>(40)

    private var staticCache: Bitmap? = null

    // Reusable Paints (zero allocations in onDraw)
    private val bgPaint = Paint()
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val popupPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val popupShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#44000000")
    }
    private val tempRect = RectF()

    // Touch & gesture state
    private var activeKey: KeyBox? = null
    private var activePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var touchDownX: Float = 0f
    private var lastGestureX: Float = 0f
    private var isSpaceCursorDragging: Boolean = false
    private var isBackspaceSwiping: Boolean = false
    private var shiftLongPressFired: Boolean = false

    private val holdHandler = Handler(Looper.getMainLooper())
    private val backspaceRepeater = object : Runnable {
        override fun run() {
            if (activeKey?.spec?.type == KeyType.BACKSPACE && !isBackspaceSwiping) {
                listener?.onBackspaceRepeat()
                holdHandler.postDelayed(this, 55L)
            }
        }
    }
    private val shiftLongPressRunner = Runnable {
        if (activeKey?.spec?.type == KeyType.SHIFT) {
            shiftLongPressFired = true
            listener?.onShiftLongPress()
        }
    }

    fun applyConfig(
        newTheme: KeyboardTheme,
        borders: Boolean,
        heightDp: Float
    ) {
        val heightChanged = abs(keyHeightDp - heightDp) > 0.1f
        theme = newTheme
        keyBorders = borders
        keyHeightDp = heightDp

        invalidateCache()
        if (heightChanged) {
            requestLayout()
        } else {
            invalidate()
        }
    }

    fun setKeyboardState(mode: LayoutMode, newShiftState: ShiftState) {
        if (layoutMode == mode && shiftState == newShiftState) return
        layoutMode = mode
        shiftState = newShiftState
        buildKeyGeometry(width, height)
        invalidateCache()
        invalidate()
    }

    /** Updates invisible Dynamic Hit-Box bitmask (a=bit0 .. z=bit25) with zero allocations. */
    fun setLikelyNextCharMask(mask: Int) {
        likelyNextCharMask = mask
    }

    fun releaseBitmaps() {
        staticCache?.recycle()
        staticCache = null
    }

    private fun invalidateCache() {
        staticCache?.recycle()
        staticCache = null
    }

    private fun dp(v: Float): Float = v * density

    private fun isLandscape(): Boolean =
        resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    fun onOrientationChanged() {
        invalidateCache()
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val landscape = isLandscape()
        val padTop = dp(if (landscape) 4f else 8f)
        val padBottom = dp(if (landscape) 4f else 8f)
        val rowGap = dp(if (landscape) 5f else 9f)
        val effRowH = if (landscape) {
            val maxCanvasPx = resources.displayMetrics.heightPixels * 0.40f
            val maxRowPx = ((maxCanvasPx - padTop - padBottom - 3 * rowGap) / 4f).coerceIn(dp(24f), dp(33f))
            dp(keyHeightDp * 0.62f).coerceIn(dp(24f), maxRowPx)
        } else {
            dp(keyHeightDp)
        }
        val totalH = (padTop + padBottom + 4 * effRowH + 3 * rowGap).toInt()
        setMeasuredDimension(w, totalH)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        buildKeyGeometry(w, h)
        invalidateCache()
    }

    private fun buildKeyGeometry(w: Int, h: Int) {
        keyBoxes.clear()
        if (w <= 0 || h <= 0) return

        val landscape = isLandscape()
        val padH = dp(if (landscape) 24f else 3.5f)
        val padTop = dp(if (landscape) 4f else 8f)
        val padBottom = dp(if (landscape) 4f else 8f)
        val keyGapX = dp(if (landscape) 6f else 5f)
        val rowGapY = dp(if (landscape) 5f else 9f)
        val rowH = (h - padTop - padBottom - 3 * rowGapY) / 4f
        val rows = GboardUsLayout.rows(layoutMode, shiftState)

        val innerW = w - 2 * padH
        val unitKeyW = (innerW - 9 * keyGapX) / 10f

        var y = padTop
        for ((rowIdx, row) in rows.withIndex()) {
            val isStaggeredRow2 = (layoutMode == LayoutMode.ALPHA && rowIdx == 1)
            if (isStaggeredRow2) {
                val rowTotalW = 9 * unitKeyW + 8 * keyGapX
                var x = (w - rowTotalW) / 2f
                for (spec in row) {
                    keyBoxes.add(KeyBox(spec, RectF(x, y, x + unitKeyW, y + rowH)))
                    x += unitKeyW + keyGapX
                }
            } else {
                val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
                val availW = innerW - (row.size - 1) * keyGapX
                var x = padH
                for (spec in row) {
                    val kw = availW * (spec.weight / totalWeight)
                    keyBoxes.add(KeyBox(spec, RectF(x, y, x + kw, y + rowH)))
                    x += kw + keyGapX
                }
            }
            y += rowH + rowGapY
        }
    }

    private fun ensureStaticCache(w: Int, h: Int) {
        if (staticCache != null || w <= 0 || h <= 0) return

        val config = if (theme.isFastMode) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        val bmp = Bitmap.createBitmap(w, h, config)
        val c = Canvas(bmp)

        if (theme.bgGradientEnd != null) {
            bgPaint.shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                theme.bgColor, theme.bgGradientEnd!!, Shader.TileMode.CLAMP
            )
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
            bgPaint.shader = null
        } else {
            c.drawColor(theme.bgColor)
        }

        val radius = dp(theme.cornerRadiusDp)
        val shadowOffset = if (theme.isFastMode || theme.keyShadowColor == Color.TRANSPARENT) 0f else dp(1.2f)

        for (box in keyBoxes) {
            drawKeyOnCanvas(c, box, pressed = false, radius = radius, shadowOffset = shadowOffset)
        }

        staticCache = bmp
    }

    private fun drawKeyOnCanvas(
        c: Canvas,
        box: KeyBox,
        pressed: Boolean,
        radius: Float,
        shadowOffset: Float
    ) {
        val spec = box.spec
        val r = box.rect
        val isEnter = spec.type == KeyType.ENTER
        val isShift = spec.type == KeyType.SHIFT
        val isAction = spec.type != KeyType.CHAR && spec.type != KeyType.SPACE && !isEnter

        val bg = when {
            isEnter -> if (pressed) theme.keyPressedBg else theme.enterKeyBg
            isShift && shiftState == ShiftState.CAPS_LOCK -> theme.enterKeyBg
            isShift && shiftState == ShiftState.SHIFTED -> theme.keyBg
            pressed -> theme.keyPressedBg
            !keyBorders && spec.type != KeyType.SPACE -> Color.TRANSPARENT
            isAction -> theme.actionKeyBg
            !keyBorders && spec.type == KeyType.SPACE -> theme.actionKeyBg
            else -> theme.keyBg
        }

        val fg = when {
            isEnter -> theme.enterKeyFg
            isShift && shiftState == ShiftState.CAPS_LOCK -> theme.enterKeyFg
            isShift && shiftState == ShiftState.SHIFTED -> theme.enterKeyBg
            isAction && keyBorders -> theme.actionKeyFg
            else -> theme.keyFg
        }

        if (bg != Color.TRANSPARENT) {
            if (shadowOffset > 0f && !pressed && (keyBorders || isEnter || (isShift && shiftState == ShiftState.CAPS_LOCK))) {
                shadowPaint.color = theme.keyShadowColor
                tempRect.set(r.left, r.top + shadowOffset, r.right, r.bottom + shadowOffset)
                c.drawRoundRect(tempRect, radius, radius, shadowPaint)
            }
            keyPaint.color = bg
            c.drawRoundRect(r, radius, radius, keyPaint)
        }

        textPaint.color = fg
        textPaint.textSize = when (spec.type) {
            KeyType.SPACE -> dp(12.5f)
            KeyType.SYMBOLS, KeyType.ALPHA, KeyType.SYMBOLS_MORE -> dp(13.5f)
            KeyType.ENTER, KeyType.SHIFT, KeyType.BACKSPACE, KeyType.EMOJI -> dp(18.5f)
            KeyType.CHAR -> dp(20.5f)
        }
        textPaint.isFakeBoldText = spec.type == KeyType.SYMBOLS || spec.type == KeyType.ALPHA || isEnter ||
            (isShift && shiftState == ShiftState.CAPS_LOCK)
        val fm = textPaint.fontMetrics
        val baseline = r.centerY() - (fm.ascent + fm.descent) / 2f
        c.drawText(spec.label, r.centerX(), baseline, textPaint)
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return
        ensureStaticCache(width, height)
        staticCache?.let { canvas.drawBitmap(it, 0f, 0f, null) }

        val pressed = activeKey ?: return
        val radius = dp(theme.cornerRadiusDp)

        drawKeyOnCanvas(canvas, pressed, pressed = true, radius = radius, shadowOffset = 0f)

        if (!theme.isFastMode && pressed.spec.type == KeyType.CHAR) {
            val r = pressed.rect
            val popW = maxOf(r.width() * 1.35f, dp(42f))
            val popH = dp(48f)
            val cx = r.centerX().coerceIn(popW / 2f + dp(2f), width - popW / 2f - dp(2f))
            val top = (r.top - popH - dp(6f)).coerceAtLeast(dp(2f))
            val popRadius = dp(9f)

            tempRect.set(cx - popW / 2f, top + dp(2f), cx + popW / 2f, top + popH + dp(2f))
            canvas.drawRoundRect(tempRect, popRadius, popRadius, popupShadowPaint)

            popupPaint.color = theme.popupBg
            tempRect.set(cx - popW / 2f, top, cx + popW / 2f, top + popH)
            canvas.drawRoundRect(tempRect, popRadius, popRadius, popupPaint)

            textPaint.color = theme.popupFg
            textPaint.textSize = dp(24f)
            textPaint.isFakeBoldText = false
            val fm = textPaint.fontMetrics
            val baseline = tempRect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(pressed.spec.label, tempRect.centerX(), baseline, textPaint)
        }
    }

    /**
     * Dynamic Hit-Box target resolution:
     * - Direct center hits always win cleanly
     * - Near key edges, likely next characters (from 4-byte FKB2 bitmask) get a subtle ~26%
     *   effective target boost to prevent thumb misses without altering visual layout
     */
    private fun findKeyAt(x: Float, y: Float): KeyBox? {
        var directHit: KeyBox? = null
        for (box in keyBoxes) {
            if (box.rect.contains(x, y)) {
                directHit = box
                break
            }
        }

        // If Dynamic Hit-Box is active on Alpha layout and tap is near the outer edge of a letter key,
        // allow a slightly expanded magnetic pull to an immediately adjacent likely-next letter
        if (layoutMode == LayoutMode.ALPHA && likelyNextCharMask != 0 &&
            (directHit == null || directHit.spec.type == KeyType.CHAR)
        ) {
            val edgeMarginX = dp(9f)
            val edgeMarginY = dp(8f)
            val isNearEdge = directHit == null ||
                x < directHit.rect.left + edgeMarginX ||
                x > directHit.rect.right - edgeMarginX ||
                y < directHit.rect.top + edgeMarginY ||
                y > directHit.rect.bottom - edgeMarginY

            if (isNearEdge) {
                var best: KeyBox? = null
                var bestScore = Float.MAX_VALUE
                for (box in keyBoxes) {
                    if (directHit != null && box.spec.type != KeyType.CHAR) continue
                    val dx = x - box.rect.centerX()
                    val dy = y - box.rect.centerY()
                    var distSq = dx * dx + dy * dy
                    if (box.spec.type == KeyType.CHAR && box.spec.output.length == 1) {
                        val c = box.spec.output[0].lowercaseChar() - 'a'
                        if (c in 0..25 && (likelyNextCharMask and (1 shl c)) != 0) {
                            distSq *= 0.56f // ~25% invisible hit-box radius expansion
                        }
                    }
                    if (distSq < bestScore) {
                        bestScore = distSq
                        best = box
                    }
                }
                if (best != null) return best
            }
        }

        if (directHit != null) return directHit

        var best: KeyBox? = null
        var bestDist = Float.MAX_VALUE
        for (box in keyBoxes) {
            val dx = x - box.rect.centerX()
            val dy = y - box.rect.centerY()
            val d = dx * dx + dy * dy
            if (d < bestDist) {
                bestDist = d
                best = box
            }
        }
        return best
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val prev = activeKey
                if (prev != null && prev.spec.type == KeyType.CHAR) {
                    listener?.onKeyPress(prev.spec)
                }
                holdHandler.removeCallbacks(backspaceRepeater)
                holdHandler.removeCallbacks(shiftLongPressRunner)

                activePointerId = event.getPointerId(idx)
                touchDownX = event.getX(idx)
                lastGestureX = touchDownX
                isSpaceCursorDragging = false
                isBackspaceSwiping = false
                shiftLongPressFired = false

                val hit = findKeyAt(event.getX(idx), event.getY(idx))
                activeKey = hit
                if (hit?.spec?.type == KeyType.BACKSPACE) {
                    holdHandler.postDelayed(backspaceRepeater, 380L)
                } else if (hit?.spec?.type == KeyType.SHIFT) {
                    holdHandler.postDelayed(shiftLongPressRunner, 380L)
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(activePointerId)
                if (idx < 0) return true
                val x = event.getX(idx)
                val y = event.getY(idx)
                val current = activeKey ?: return true

                if (current.spec.type == KeyType.SPACE) {
                    val stepPx = dp(14f)
                    if (!isSpaceCursorDragging && abs(x - touchDownX) > dp(16f)) {
                        isSpaceCursorDragging = true
                        lastGestureX = x
                    }
                    if (isSpaceCursorDragging) {
                        val delta = x - lastGestureX
                        val steps = (delta / stepPx).toInt()
                        if (steps != 0) {
                            listener?.onCursorMove(steps)
                            lastGestureX += steps * stepPx
                        }
                    }
                    return true
                }

                if (current.spec.type == KeyType.BACKSPACE) {
                    val wordStepPx = dp(28f)
                    if (!isBackspaceSwiping && (touchDownX - x) > dp(24f)) {
                        isBackspaceSwiping = true
                        holdHandler.removeCallbacks(backspaceRepeater)
                        lastGestureX = x
                        listener?.onSwipeDeleteWord()
                    } else if (isBackspaceSwiping && (lastGestureX - x) >= wordStepPx) {
                        listener?.onSwipeDeleteWord()
                        lastGestureX -= wordStepPx
                    }
                    return true
                }

                val movedHit = findKeyAt(x, y)
                if (movedHit != null && movedHit != activeKey) {
                    if (activeKey?.spec?.type == KeyType.SHIFT) {
                        holdHandler.removeCallbacks(shiftLongPressRunner)
                    }
                    activeKey = movedHit
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                if (event.getPointerId(idx) != activePointerId) return true
                holdHandler.removeCallbacks(backspaceRepeater)
                holdHandler.removeCallbacks(shiftLongPressRunner)

                val key = activeKey
                if (key != null && !isSpaceCursorDragging && !isBackspaceSwiping && !shiftLongPressFired) {
                    listener?.onKeyPress(key.spec)
                }
                activeKey = null
                activePointerId = MotionEvent.INVALID_POINTER_ID
                isSpaceCursorDragging = false
                isBackspaceSwiping = false
                shiftLongPressFired = false
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                holdHandler.removeCallbacks(backspaceRepeater)
                holdHandler.removeCallbacks(shiftLongPressRunner)
                activeKey = null
                activePointerId = MotionEvent.INVALID_POINTER_ID
                isSpaceCursorDragging = false
                isBackspaceSwiping = false
                shiftLongPressFired = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
