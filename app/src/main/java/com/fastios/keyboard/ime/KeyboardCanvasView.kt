package com.fastios.keyboard.ime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import java.io.File
import kotlin.math.abs

/**
 * Single-View Canvas Keyboard engineered for extreme speed and minimal RAM:
 * - Caches static key grid into an offscreen Bitmap (RGB_565 in Fast Mode)
 * - Redraws ONLY pressed highlight/popup during typing (zero view-hierarchy overhead)
 * - Supports Spacebar cursor control & Swipe Backspace word deletion
 */
class KeyboardCanvasView(context: Context) : View(context) {

    interface Listener {
        fun onKeyPress(key: KeySpec)
        fun onCursorMove(deltaSteps: Int)
        fun onSwipeDeleteWord()
        fun onBackspaceRepeat()
    }

    private data class KeyBox(val spec: KeySpec, val rect: RectF)

    var listener: Listener? = null

    private var theme: KeyboardTheme = ThemePresets.presets.first()
    private var keyBorders: Boolean = true
    private var keyHeightDp: Float = 46f
    private var wallpaperPath: String? = null
    private var wallpaperBrightness: Int = 55

    private var layoutMode: LayoutMode = LayoutMode.ALPHA
    private var shifted: Boolean = false

    private val density = resources.displayMetrics.density
    private val keyBoxes = ArrayList<KeyBox>(40)

    // Offscreen static cache (rebuilt only on size/theme/layout/shift change)
    private var staticCache: Bitmap? = null
    private var wallpaperBitmap: Bitmap? = null
    private var loadedWallpaperPath: String? = null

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

    private val repeatHandler = Handler(Looper.getMainLooper())
    private val backspaceRepeater = object : Runnable {
        override fun run() {
            if (activeKey?.spec?.type == KeyType.BACKSPACE && !isBackspaceSwiping) {
                listener?.onBackspaceRepeat()
                repeatHandler.postDelayed(this, 55L)
            }
        }
    }

    fun applyConfig(
        newTheme: KeyboardTheme,
        borders: Boolean,
        heightDp: Float,
        wallPath: String?,
        wallBrightness: Int
    ) {
        val heightChanged = abs(keyHeightDp - heightDp) > 0.1f
        theme = newTheme
        keyBorders = borders
        keyHeightDp = heightDp
        wallpaperPath = wallPath
        wallpaperBrightness = wallBrightness

        if (wallPath != loadedWallpaperPath || newTheme.id != ThemePresets.ID_CUSTOM_IMAGE) {
            wallpaperBitmap?.recycle()
            wallpaperBitmap = null
            loadedWallpaperPath = null
        }

        invalidateCache()
        if (heightChanged) {
            requestLayout()
        } else {
            invalidate()
        }
    }

    fun setKeyboardState(mode: LayoutMode, isShifted: Boolean) {
        if (layoutMode == mode && shifted == isShifted) return
        layoutMode = mode
        shifted = isShifted
        buildKeyGeometry(width, height)
        invalidateCache()
        invalidate()
    }

    fun releaseBitmaps() {
        staticCache?.recycle()
        staticCache = null
        wallpaperBitmap?.recycle()
        wallpaperBitmap = null
        loadedWallpaperPath = null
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
        val rows = GboardUsLayout.rows(layoutMode, shifted)

        // Exact 10-column Gboard unit width so letter keys in rows 1, 2, 3 have identical width
        val innerW = w - 2 * padH
        val unitKeyW = (innerW - 9 * keyGapX) / 10f

        var y = padTop
        for ((rowIdx, row) in rows.withIndex()) {
            val isStaggeredRow2 = (layoutMode == LayoutMode.ALPHA && rowIdx == 1)
            if (isStaggeredRow2) {
                // 9 keys of exact unitKeyW centered with exact half-key offset on each side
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

        // Use 16-bit RGB_565 in Fast Mode to cut bitmap RAM in half!
        val config = if (theme.isFastMode) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        val bmp = Bitmap.createBitmap(w, h, config)
        val c = Canvas(bmp)

        // 1. Background (Custom photo / gradient / solid)
        if (theme.id == ThemePresets.ID_CUSTOM_IMAGE && !wallpaperPath.isNullOrBlank()) {
            drawWallpaper(c, w, h)
        } else if (theme.bgGradientEnd != null) {
            bgPaint.shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                theme.bgColor, theme.bgGradientEnd!!, Shader.TileMode.CLAMP
            )
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
            bgPaint.shader = null
        } else {
            c.drawColor(theme.bgColor)
        }

        // 2. Keys
        val radius = dp(theme.cornerRadiusDp)
        val shadowOffset = if (theme.isFastMode || theme.keyShadowColor == Color.TRANSPARENT) 0f else dp(1.2f)

        for (box in keyBoxes) {
            drawKeyOnCanvas(c, box, pressed = false, radius = radius, shadowOffset = shadowOffset)
        }

        staticCache = bmp
    }

    private fun drawWallpaper(c: Canvas, w: Int, h: Int) {
        val path = wallpaperPath
        if (wallpaperBitmap == null && path != null && File(path).exists()) {
            wallpaperBitmap = decodeDownscaled(path, w, h)
            loadedWallpaperPath = path
        }
        val wb = wallpaperBitmap
        if (wb != null) {
            val scale = maxOf(w.toFloat() / wb.width, h.toFloat() / wb.height)
            val drawW = wb.width * scale
            val drawH = wb.height * scale
            val left = (w - drawW) / 2f
            val top = (h - drawH) / 2f
            tempRect.set(left, top, left + drawW, top + drawH)
            c.drawBitmap(wb, null, tempRect, null)
            // Brightness dimmer (like Gboard)
            val dimAlpha = ((100 - wallpaperBrightness) * 2.55f).toInt().coerceIn(25, 220)
            c.drawColor(Color.argb(dimAlpha, 0, 0, 0))
        } else {
            c.drawColor(theme.bgColor)
        }
    }

    private fun decodeDownscaled(path: String, reqW: Int, reqH: Int): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, opts)
            var sample = 1
            while (opts.outWidth / sample > reqW * 2 && opts.outHeight / sample > reqH * 2) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(path, decodeOpts)
        } catch (_: Throwable) {
            null
        }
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
        val isAction = spec.type != KeyType.CHAR && spec.type != KeyType.SPACE && !isEnter

        val bg = when {
            isEnter -> if (pressed) theme.keyPressedBg else theme.enterKeyBg
            spec.type == KeyType.SHIFT && shifted -> theme.keyBg
            pressed -> theme.keyPressedBg
            !keyBorders && spec.type != KeyType.SPACE -> Color.TRANSPARENT
            isAction -> theme.actionKeyBg
            !keyBorders && spec.type == KeyType.SPACE -> theme.actionKeyBg
            else -> theme.keyBg
        }

        val fg = when {
            isEnter -> theme.enterKeyFg
            spec.type == KeyType.SHIFT && shifted -> theme.enterKeyBg
            isAction && keyBorders -> theme.actionKeyFg
            else -> theme.keyFg
        }

        if (bg != Color.TRANSPARENT) {
            if (shadowOffset > 0f && !pressed && (keyBorders || isEnter)) {
                shadowPaint.color = theme.keyShadowColor
                tempRect.set(r.left, r.top + shadowOffset, r.right, r.bottom + shadowOffset)
                c.drawRoundRect(tempRect, radius, radius, shadowPaint)
            }
            keyPaint.color = bg
            c.drawRoundRect(r, radius, radius, keyPaint)
        }

        // Label
        textPaint.color = fg
        textPaint.textSize = when (spec.type) {
            KeyType.SPACE -> dp(12.5f)
            KeyType.SYMBOLS, KeyType.ALPHA, KeyType.SYMBOLS_MORE -> dp(13.5f)
            KeyType.ENTER, KeyType.SHIFT, KeyType.BACKSPACE, KeyType.EMOJI -> dp(18.5f)
            KeyType.CHAR -> dp(20.5f)
        }
        textPaint.isFakeBoldText = spec.type == KeyType.SYMBOLS || spec.type == KeyType.ALPHA || isEnter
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

        // Draw pressed state only for the active key
        drawKeyOnCanvas(canvas, pressed, pressed = true, radius = radius, shadowOffset = 0f)

        // iOS floating key popup (explicitly disabled in Fast Theme for zero overdraw)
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
        // Direct hit first
        for (box in keyBoxes) {
            if (box.rect.contains(x, y)) return box
        }
        // Nearest key fallback (handles taps on tiny gaps between keys)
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
                // If another char key was already held during fast typing, commit it immediately
                val prev = activeKey
                if (prev != null && prev.spec.type == KeyType.CHAR) {
                    listener?.onKeyPress(prev.spec)
                }
                repeatHandler.removeCallbacks(backspaceRepeater)

                activePointerId = event.getPointerId(idx)
                touchDownX = event.getX(idx)
                lastGestureX = touchDownX
                isSpaceCursorDragging = false
                isBackspaceSwiping = false

                val hit = findKeyAt(event.getX(idx), event.getY(idx))
                activeKey = hit
                if (hit?.spec?.type == KeyType.BACKSPACE) {
                    repeatHandler.postDelayed(backspaceRepeater, 380L)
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

                // Feature #1: Spacebar Cursor Control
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

                // Feature #2: Swipe Backspace (delete word-by-word)
                if (current.spec.type == KeyType.BACKSPACE) {
                    val wordStepPx = dp(28f)
                    if (!isBackspaceSwiping && (touchDownX - x) > dp(24f)) {
                        isBackspaceSwiping = true
                        repeatHandler.removeCallbacks(backspaceRepeater)
                        lastGestureX = x
                        listener?.onSwipeDeleteWord()
                    } else if (isBackspaceSwiping && (lastGestureX - x) >= wordStepPx) {
                        listener?.onSwipeDeleteWord()
                        lastGestureX -= wordStepPx
                    }
                    return true
                }

                // Slide finger onto neighboring key smoothly
                val movedHit = findKeyAt(x, y)
                if (movedHit != null && movedHit != activeKey) {
                    activeKey = movedHit
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                if (event.getPointerId(idx) != activePointerId) return true
                repeatHandler.removeCallbacks(backspaceRepeater)

                val key = activeKey
                if (key != null && !isSpaceCursorDragging && !isBackspaceSwiping) {
                    listener?.onKeyPress(key.spec)
                }
                activeKey = null
                activePointerId = MotionEvent.INVALID_POINTER_ID
                isSpaceCursorDragging = false
                isBackspaceSwiping = false
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                repeatHandler.removeCallbacks(backspaceRepeater)
                activeKey = null
                activePointerId = MotionEvent.INVALID_POINTER_ID
                isSpaceCursorDragging = false
                isBackspaceSwiping = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
