package com.fastios.keyboard.ime

import android.content.Context
import android.content.res.Configuration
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
import com.fastios.keyboard.dict.TapPoint
import com.fastios.keyboard.theme.KeyLayoutStyle
import com.fastios.keyboard.theme.KeyboardTheme
import com.fastios.keyboard.theme.ThemePresets
import kotlin.math.abs

/**
 * Single-View Canvas Keyboard (v1.3.0):
 * - Caches static key grid into an offscreen Bitmap (RGB_565 in Fast Mode)
 * - Supports 4 KeyLayoutStyles (Classic, +Number Row, Wide Space, Soft Pill)
 * - Supports 1px glass/AMOLED keyStrokeColor & pill enterCornerRadiusDp
 * - Captures exact normalized (row, col) TapPoint for Exact (x, y) Spatial Decoder
 * - Dynamic Hit-Box (toggleable), Long-Press Shift -> CAPS LOCK (toggleable), Long-Press Emoji -> Clipboard
 */
class KeyboardCanvasView(context: Context) : View(context) {

    interface Listener {
        fun onKeyPress(key: KeySpec, tapPoint: TapPoint?)
        fun onShiftLongPress()
        fun onEmojiLongPress()
        fun onCursorMove(deltaSteps: Int)
        fun onSwipeDeleteWord()
        fun onBackspaceRepeat()
    }

    private data class KeyBox(val spec: KeySpec, val rect: RectF)

    var listener: Listener? = null

    private var theme: KeyboardTheme = ThemePresets.presets.first()
    private var layoutStyle: KeyLayoutStyle = KeyLayoutStyle.CLASSIC
    private var keyBorders: Boolean = true
    private var keyHeightDp: Float = 48f
    private var enableDynamicHitbox: Boolean = true
    private var enableSpatialDecoder: Boolean = true
    private var enableCapsLockHold: Boolean = true

    private var layoutMode: LayoutMode = LayoutMode.ALPHA
    private var shiftState: ShiftState = ShiftState.OFF
    private var likelyNextCharMask: Int = 0

    private val density = resources.displayMetrics.density
    private val keyBoxes = ArrayList<KeyBox>(52)
    private var alphaGridTop: Float = 0f
    private var alphaRowHeight: Float = 1f
    private var alphaRowGap: Float = 0f
    private var alphaLeftPad: Float = 0f
    private var alphaUnitW: Float = 1f
    private var alphaKeyGapX: Float = 0f

    private var staticCache: Bitmap? = null

    // Reusable Paints
    private val bgPaint = Paint()
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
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
    private var touchDownY: Float = 0f
    private var lastTouchX: Float = 0f
    private var lastTouchY: Float = 0f
    private var lastGestureX: Float = 0f
    private var isSpaceCursorDragging: Boolean = false
    private var isBackspaceSwiping: Boolean = false
    private var longPressFired: Boolean = false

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
        if (enableCapsLockHold && activeKey?.spec?.type == KeyType.SHIFT) {
            longPressFired = true
            listener?.onShiftLongPress()
        }
    }
    private val emojiLongPressRunner = Runnable {
        if (activeKey?.spec?.type == KeyType.EMOJI) {
            longPressFired = true
            listener?.onEmojiLongPress()
        }
    }

    fun applyConfig(
        newTheme: KeyboardTheme,
        style: KeyLayoutStyle,
        borders: Boolean,
        heightDp: Float,
        dynamicHitbox: Boolean,
        spatialDecoder: Boolean,
        capsLockHold: Boolean
    ) {
        val geomChanged = abs(keyHeightDp - heightDp) > 0.1f || layoutStyle != style
        val visualChanged = theme != newTheme || keyBorders != borders || geomChanged
        theme = newTheme
        layoutStyle = style
        keyBorders = borders
        keyHeightDp = heightDp
        enableDynamicHitbox = dynamicHitbox
        enableSpatialDecoder = spatialDecoder
        enableCapsLockHold = capsLockHold
        if (!dynamicHitbox) likelyNextCharMask = 0

        if (geomChanged && width > 0 && height > 0) {
            buildKeyGeometry(width, height)
        }
        if (visualChanged) {
            invalidateCache()
            if (geomChanged) requestLayout() else invalidate()
        }
    }

    fun onOrientationChanged() {
        invalidateCache()
        requestLayout()
    }

    fun setKeyboardState(mode: LayoutMode, newShiftState: ShiftState) {
        if (layoutMode == mode && shiftState == newShiftState) return
        val modeChanged = layoutMode != mode
        layoutMode = mode
        shiftState = newShiftState
        buildKeyGeometry(width, height)
        invalidateCache()
        if (modeChanged) requestLayout() else invalidate()
    }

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
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun effectiveKeyHeightDp(): Float =
        if (isLandscape()) (keyHeightDp * 0.68f).coerceIn(30f, 38f) else keyHeightDp

    private fun hasNumRow(): Boolean =
        layoutStyle == KeyLayoutStyle.NUMBER_ROW && layoutMode == LayoutMode.ALPHA

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val padTop = dp(8f)
        val padBottom = dp(8f)
        val rowGap = if (hasNumRow()) dp(7f) else dp(9f)
        val extraBottom = if (layoutStyle == KeyLayoutStyle.WIDE_SPACE) dp(4f) else 0f
        val mainKeyH = dp(effectiveKeyHeightDp())
        val numRowH = if (hasNumRow()) dp(35f) + rowGap else 0f
        val totalH = (padTop + padBottom + numRowH + 4 * mainKeyH + 3 * rowGap + extraBottom).toInt()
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

        val padH = dp(3.5f)
        val padTop = dp(8f)
        val padBottom = dp(8f)
        val keyGapX = when (layoutStyle) {
            KeyLayoutStyle.SOFT_PILL -> dp(3.5f)
            KeyLayoutStyle.WIDE_SPACE -> dp(4.5f)
            else -> dp(5f)
        }
        val rowGapY = if (hasNumRow()) dp(7f) else dp(9f)
        val extraBottom = if (layoutStyle == KeyLayoutStyle.WIDE_SPACE) dp(4f) else 0f
        val rows = GboardUsLayout.rows(layoutMode, shiftState, layoutStyle)

        val numRowHeight = if (hasNumRow()) dp(35f) else 0f
        val mainAreaH = h - padTop - padBottom - (if (hasNumRow()) numRowHeight + rowGapY else 0f) - 3 * rowGapY - extraBottom
        val mainRowH = mainAreaH / 4f

        val innerW = w - 2 * padH
        val unitKeyW = (innerW - 9 * keyGapX) / 10f

        alphaGridTop = padTop + if (hasNumRow()) numRowHeight + rowGapY else 0f
        alphaRowHeight = mainRowH
        alphaRowGap = rowGapY
        alphaLeftPad = padH
        alphaUnitW = unitKeyW
        alphaKeyGapX = keyGapX

        var y = padTop
        val alphaRow2Idx = if (hasNumRow()) 2 else 1
        for ((rowIdx, row) in rows.withIndex()) {
            val isNumRow = row.firstOrNull()?.isNumberRow == true
            val rH = if (isNumRow) numRowHeight else mainRowH
            val isLast = rowIdx == rows.size - 1
            if (isLast && extraBottom > 0f) y += extraBottom

            val isStaggeredRow2 = (layoutMode == LayoutMode.ALPHA && rowIdx == alphaRow2Idx)
            if (isStaggeredRow2) {
                val rowTotalW = 9 * unitKeyW + 8 * keyGapX
                var x = (w - rowTotalW) / 2f
                for (spec in row) {
                    keyBoxes.add(KeyBox(spec, RectF(x, y, x + unitKeyW, y + rH)))
                    x += unitKeyW + keyGapX
                }
            } else {
                val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
                val availW = innerW - (row.size - 1) * keyGapX
                var x = padH
                for (spec in row) {
                    val kw = availW * (spec.weight / totalWeight)
                    keyBoxes.add(KeyBox(spec, RectF(x, y, x + kw, y + rH)))
                    x += kw + keyGapX
                }
            }
            y += rH + rowGapY
        }
    }

    private fun toTapPoint(x: Float, y: Float): TapPoint? {
        if (!enableSpatialDecoder || layoutMode != LayoutMode.ALPHA || alphaUnitW <= 0f || alphaRowHeight <= 0f) return null
        // Subtract 0.5 so tapping the exact center of 'q' maps to (row=0.0, col=0.0), matching MmapDictionary.KEY_POS
        val row = (y - alphaGridTop) / (alphaRowHeight + alphaRowGap) - 0.5f
        val col = (x - alphaLeftPad) / (alphaUnitW + alphaKeyGapX) - 0.5f
        if (row < -0.6f || row > 2.7f) return null
        return TapPoint(row.coerceIn(-0.4f, 2.5f), col.coerceIn(-0.4f, 9.4f))
    }

    private fun ensureStaticCache(w: Int, h: Int) {
        if (staticCache != null || w <= 0 || h <= 0) return

        val config = if (theme.isFastMode) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        val bmp = Bitmap.createBitmap(w, h, config)
        val c = Canvas(bmp)

        if (theme.bgGradientEnd != null) {
            bgPaint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                theme.bgColor, theme.bgGradientEnd!!, Shader.TileMode.CLAMP
            )
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
            bgPaint.shader = null
        } else {
            c.drawColor(theme.bgColor)
        }

        val radius = dp(if (layoutStyle == KeyLayoutStyle.SOFT_PILL) 11f else theme.cornerRadiusDp)
        val enterRadius = dp(if (layoutStyle == KeyLayoutStyle.SOFT_PILL) 11f else theme.enterCornerRadiusDp)
        val shadowOffset = if (theme.isFastMode || theme.keyShadowColor == Color.TRANSPARENT) 0f else dp(1.2f)

        for (box in keyBoxes) {
            drawKeyOnCanvas(c, box, pressed = false, radius = radius, enterRadius = enterRadius, shadowOffset = shadowOffset)
        }

        staticCache = bmp
    }

    private fun drawKeyOnCanvas(
        c: Canvas,
        box: KeyBox,
        pressed: Boolean,
        radius: Float,
        enterRadius: Float,
        shadowOffset: Float
    ) {
        val spec = box.spec
        val r = box.rect
        val isEnter = spec.type == KeyType.ENTER
        val isShift = spec.type == KeyType.SHIFT
        val isAction = spec.type != KeyType.CHAR && spec.type != KeyType.SPACE && !isEnter
        val rad = if (isEnter) enterRadius else radius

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
                c.drawRoundRect(tempRect, rad, rad, shadowPaint)
            }
            keyPaint.color = bg
            c.drawRoundRect(r, rad, rad, keyPaint)

            if (!isEnter && keyBorders && theme.keyStrokeColor != Color.TRANSPARENT && !theme.isFastMode) {
                strokePaint.color = theme.keyStrokeColor
                c.drawRoundRect(r, rad, rad, strokePaint)
            }
        }

        textPaint.color = fg
        textPaint.textSize = when {
            spec.isNumberRow -> dp(15.5f)
            spec.type == KeyType.SPACE -> dp(12.5f)
            spec.type == KeyType.SYMBOLS || spec.type == KeyType.ALPHA || spec.type == KeyType.SYMBOLS_MORE -> dp(13.5f)
            spec.type == KeyType.ENTER || spec.type == KeyType.SHIFT || spec.type == KeyType.BACKSPACE || spec.type == KeyType.EMOJI -> dp(18.5f)
            else -> dp(20.5f)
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
        val radius = dp(if (layoutStyle == KeyLayoutStyle.SOFT_PILL) 11f else theme.cornerRadiusDp)
        val enterRadius = dp(if (layoutStyle == KeyLayoutStyle.SOFT_PILL) 11f else theme.enterCornerRadiusDp)

        drawKeyOnCanvas(canvas, pressed, pressed = true, radius = radius, enterRadius = enterRadius, shadowOffset = 0f)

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

    private fun findKeyAt(x: Float, y: Float): KeyBox? {
        var directHit: KeyBox? = null
        for (box in keyBoxes) {
            if (box.rect.contains(x, y)) {
                directHit = box
                break
            }
        }

        if (enableDynamicHitbox && layoutMode == LayoutMode.ALPHA && likelyNextCharMask != 0 &&
            (directHit == null || (directHit.spec.type == KeyType.CHAR && !directHit.spec.isNumberRow))
        ) {
            val edgeMarginX = dp(10f)
            val edgeMarginY = dp(10f)
            val isNearEdge = directHit == null ||
                x < directHit.rect.left + edgeMarginX ||
                x > directHit.rect.right - edgeMarginX ||
                y < directHit.rect.top + edgeMarginY ||
                y > directHit.rect.bottom - edgeMarginY

            if (isNearEdge) {
                var best: KeyBox? = null
                var bestScore = Float.MAX_VALUE
                for (box in keyBoxes) {
                    if (directHit != null && (box.spec.type != KeyType.CHAR || box.spec.isNumberRow)) continue
                    val dx = x - box.rect.centerX()
                    val dy = y - box.rect.centerY()
                    var distSq = dx * dx + dy * dy
                    if (box.spec.type == KeyType.CHAR && box.spec.output.length == 1) {
                        val c = box.spec.output[0].lowercaseChar() - 'a'
                        if (c in 0..25 && (likelyNextCharMask and (1 shl c)) != 0) {
                            // 0.28f shifts effective border by ~4-5dp into neighbor key for off-center slips
                            distSq *= 0.28f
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
                    listener?.onKeyPress(prev.spec, toTapPoint(lastTouchX, lastTouchY))
                }
                holdHandler.removeCallbacks(backspaceRepeater)
                holdHandler.removeCallbacks(shiftLongPressRunner)
                holdHandler.removeCallbacks(emojiLongPressRunner)

                activePointerId = event.getPointerId(idx)
                touchDownX = event.getX(idx)
                touchDownY = event.getY(idx)
                lastTouchX = touchDownX
                lastTouchY = touchDownY
                lastGestureX = touchDownX
                isSpaceCursorDragging = false
                isBackspaceSwiping = false
                longPressFired = false

                val hit = findKeyAt(touchDownX, touchDownY)
                activeKey = hit
                when (hit?.spec?.type) {
                    KeyType.BACKSPACE -> holdHandler.postDelayed(backspaceRepeater, 380L)
                    KeyType.SHIFT -> if (enableCapsLockHold) holdHandler.postDelayed(shiftLongPressRunner, 380L)
                    KeyType.EMOJI -> holdHandler.postDelayed(emojiLongPressRunner, 380L)
                    else -> Unit
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(activePointerId)
                if (idx < 0) return true
                val x = event.getX(idx)
                val y = event.getY(idx)
                lastTouchX = x
                lastTouchY = y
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
                    holdHandler.removeCallbacks(shiftLongPressRunner)
                    holdHandler.removeCallbacks(emojiLongPressRunner)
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
                holdHandler.removeCallbacks(emojiLongPressRunner)

                val key = activeKey
                if (key != null && !isSpaceCursorDragging && !isBackspaceSwiping && !longPressFired) {
                    listener?.onKeyPress(key.spec, toTapPoint(lastTouchX, lastTouchY))
                }
                activeKey = null
                activePointerId = MotionEvent.INVALID_POINTER_ID
                isSpaceCursorDragging = false
                isBackspaceSwiping = false
                longPressFired = false
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                holdHandler.removeCallbacks(backspaceRepeater)
                holdHandler.removeCallbacks(shiftLongPressRunner)
                holdHandler.removeCallbacks(emojiLongPressRunner)
                activeKey = null
                activePointerId = MotionEvent.INVALID_POINTER_ID
                isSpaceCursorDragging = false
                isBackspaceSwiping = false
                longPressFired = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
