package com.fastios.keyboard.ime

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.fastios.keyboard.data.FastKeyboardDb
import com.fastios.keyboard.dict.PredictionEngine
import com.fastios.keyboard.dict.SuggestionItem
import com.fastios.keyboard.theme.ThemePrefs
import com.fastios.keyboard.ui.SettingsActivity

/**
 * FastIOS Keyboard InputMethodService:
 * - Zero autocorrect, zero auto-capital
 * - Bilingual (ID + EN) mmap prediction + self-learning + Text Shortcuts
 * - Spacebar cursor control + Swipe Backspace word delete with Undo
 * - Lazy-loaded Pinned Clipboard & Emoji Search panels
 */
class FastImeService : InputMethodService(), KeyboardCanvasView.Listener {

    private lateinit var db: FastKeyboardDb
    private lateinit var prefs: ThemePrefs
    private lateinit var predictor: PredictionEngine
    private lateinit var panels: PanelsController

    private var rootContainer: LinearLayout? = null
    private var topBar: LinearLayout? = null
    private var suggestionRow: LinearLayout? = null
    private var bodySlot: FrameLayout? = null
    private var keyboardView: KeyboardCanvasView? = null
    private var activeOverlayPanel: View? = null
    private var activePanelType: PanelType = PanelType.KEYS

    private var layoutMode: LayoutMode = LayoutMode.ALPHA
    private var shifted: Boolean = false
    private var lastDeletedUndo: String = ""

    private var clipboardManager: ClipboardManager? = null
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        captureCurrentClipboard()
    }

    private enum class PanelType { KEYS, CLIPBOARD, EMOJI }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate() {
        super.onCreate()
        db = FastKeyboardDb(this)
        prefs = ThemePrefs(this)
        predictor = PredictionEngine(this, db)
        panels = PanelsController(
            context = this,
            db = db,
            onCommitText = { text ->
                currentInputConnection?.commitText(text, 1)
                refreshSuggestions()
            },
            onClosePanel = { showPanel(PanelType.KEYS) }
        )

        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboardManager?.addPrimaryClipChangedListener(clipListener)
    }

    override fun onCreateInputView(): View {
        val theme = prefs.currentTheme()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setBackgroundColor(theme.bgColor)
        }

        // Top Suggestion + Quick Toolbar
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(4))
            setBackgroundColor(theme.topBarBg)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(42)
            )
        }

        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        val sugRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        scroll.addView(sugRow)
        bar.addView(scroll)

        // Compact right-side action buttons: Clipboard, Emoji, Settings
        bar.addView(makeTopIcon("📋") { togglePanel(PanelType.CLIPBOARD) })
        bar.addView(makeTopIcon("☺") { togglePanel(PanelType.EMOJI) })
        bar.addView(makeTopIcon("⚙") { openSettings() })

        val slot = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val kb = KeyboardCanvasView(this).apply {
            listener = this@FastImeService
            applyConfig(
                newTheme = theme,
                borders = prefs.keyBorders,
                heightDp = prefs.keyHeightDp(),
                wallPath = prefs.wallpaperPath,
                wallBrightness = prefs.wallpaperBrightness
            )
            setKeyboardState(layoutMode, shifted)
        }
        slot.addView(kb)

        root.addView(bar)
        root.addView(slot)

        rootContainer = root
        topBar = bar
        suggestionRow = sugRow
        bodySlot = slot
        keyboardView = kb

        refreshSuggestions()
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // Strictly NO auto-capital: always start lowercase
        shifted = false
        layoutMode = LayoutMode.ALPHA
        lastDeletedUndo = ""
        showPanel(PanelType.KEYS)
        applyCurrentTheme()
        predictor.reloadCachesAsync()
        captureCurrentClipboard()
        refreshSuggestions()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        // Release overlay panels immediately when keyboard hides to keep RAM ultra-low
        showPanel(PanelType.KEYS)
    }

    override fun onDestroy() {
        super.onDestroy()
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        keyboardView?.releaseBitmaps()
        predictor.close()
        db.close()
    }

    private fun applyCurrentTheme() {
        val theme = prefs.currentTheme()
        rootContainer?.setBackgroundColor(theme.bgColor)
        topBar?.setBackgroundColor(theme.topBarBg)
        keyboardView?.applyConfig(
            newTheme = theme,
            borders = prefs.keyBorders,
            heightDp = prefs.keyHeightDp(),
            wallPath = prefs.wallpaperPath,
            wallBrightness = prefs.wallpaperBrightness
        )
        keyboardView?.setKeyboardState(layoutMode, shifted)
    }

    private fun makeTopIcon(symbol: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = symbol
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(prefs.currentTheme().keyFg)
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            setOnClickListener { onClick() }
        }
    }

    private fun togglePanel(target: PanelType) {
        if (activePanelType == target) {
            showPanel(PanelType.KEYS)
        } else {
            showPanel(target)
        }
    }

    private fun showPanel(target: PanelType) {
        val slot = bodySlot ?: return
        val kb = keyboardView ?: return

        activeOverlayPanel?.let {
            slot.removeView(it)
            activeOverlayPanel = null
        }

        activePanelType = target
        if (target == PanelType.KEYS) {
            kb.visibility = View.VISIBLE
            return
        }

        val panelH = if (kb.height > 0) kb.height else dp(245)
        val theme = prefs.currentTheme()
        val overlay = when (target) {
            PanelType.CLIPBOARD -> panels.buildClipboardPanel(theme, panelH)
            PanelType.EMOJI -> panels.buildEmojiPanel(theme, panelH)
            PanelType.KEYS -> null
        }
        if (overlay != null) {
            kb.visibility = View.GONE
            slot.addView(overlay)
            activeOverlayPanel = overlay
        }
    }

    private fun openSettings() {
        val intent = Intent(this, SettingsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    private fun captureCurrentClipboard() {
        val cm = clipboardManager ?: return
        try {
            val clip = cm.primaryClip ?: return
            if (clip.itemCount == 0) return

            // Privacy: skip sensitive passwords/OTPs on Android 13+
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val isSensitive = clip.description.extras?.getBoolean(
                    ClipDescription.EXTRA_IS_SENSITIVE, false
                ) == true
                if (isSensitive) return
            }

            val text = clip.getItemAt(0).coerceToText(this)?.toString()?.trim().orEmpty()
            if (text.isNotEmpty() && text.length <= 20_000) {
                db.addClipboardItem(text, pinned = false)
            }
        } catch (_: Throwable) {
        }
    }

    // ---------- KEYBOARD CALLBACKS ----------

    override fun onKeyPress(key: KeySpec) {
        val ic = currentInputConnection ?: return
        when (key.type) {
            KeyType.SHIFT -> {
                shifted = !shifted
                keyboardView?.setKeyboardState(layoutMode, shifted)
            }

            KeyType.SYMBOLS -> {
                layoutMode = LayoutMode.SYMBOLS_1
                shifted = false
                keyboardView?.setKeyboardState(layoutMode, shifted)
            }

            KeyType.SYMBOLS_MORE -> {
                layoutMode = LayoutMode.SYMBOLS_2
                keyboardView?.setKeyboardState(layoutMode, shifted)
            }

            KeyType.ALPHA -> {
                layoutMode = LayoutMode.ALPHA
                shifted = false
                keyboardView?.setKeyboardState(layoutMode, shifted)
            }

            KeyType.EMOJI -> togglePanel(PanelType.EMOJI)

            KeyType.BACKSPACE -> {
                lastDeletedUndo = ""
                ic.deleteSurroundingText(1, 0)
                refreshSuggestions()
            }

            KeyType.SPACE -> {
                // Strictly NO autocorrect: commit exact space and learn the word the user typed
                val (curr, prev) = readWordContext()
                if (curr.isNotEmpty()) {
                    predictor.learnWordAsync(curr, prev)
                }
                lastDeletedUndo = ""
                ic.commitText(" ", 1)
                refreshSuggestions()
            }

            KeyType.ENTER -> {
                val (curr, prev) = readWordContext()
                if (curr.isNotEmpty()) {
                    predictor.learnWordAsync(curr, prev)
                }
                lastDeletedUndo = ""
                val action = currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)
                    ?: EditorInfo.IME_ACTION_NONE
                if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                    ic.performEditorAction(action)
                } else {
                    ic.commitText("\n", 1)
                }
                refreshSuggestions()
            }

            KeyType.CHAR -> {
                lastDeletedUndo = ""
                ic.commitText(key.output, 1)
                // Single-shot shift release (never auto-re-enables)
                if (shifted) {
                    shifted = false
                    keyboardView?.setKeyboardState(layoutMode, shifted)
                }
                refreshSuggestions()
            }
        }
    }

    override fun onCursorMove(deltaSteps: Int) {
        val ic = currentInputConnection ?: return
        val keyCode = if (deltaSteps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        val count = kotlin.math.abs(deltaSteps).coerceAtMost(6)
        repeat(count) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }

    override fun onSwipeDeleteWord() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(64, 0)?.toString() ?: return
        if (before.isEmpty()) return

        var i = before.length - 1
        // Skip trailing spaces first
        while (i >= 0 && before[i].isWhitespace()) i--
        // Then delete until previous whitespace
        while (i >= 0 && !before[i].isWhitespace()) i--

        val deleteCount = before.length - (i + 1)
        if (deleteCount > 0) {
            val removed = before.substring(before.length - deleteCount)
            lastDeletedUndo = removed + lastDeletedUndo
            ic.deleteSurroundingText(deleteCount, 0)
            refreshSuggestions()
        }
    }

    override fun onBackspaceRepeat() {
        currentInputConnection?.deleteSurroundingText(1, 0)
        refreshSuggestions()
    }

    // ---------- PREDICTIONS & SUGGESTION BAR ----------

    private fun readWordContext(): Pair<String, String?> {
        val ic = currentInputConnection ?: return "" to null
        val before = ic.getTextBeforeCursor(80, 0)?.toString() ?: return "" to null
        if (before.isEmpty()) return "" to null

        if (before.last().isWhitespace()) {
            val tokens = before.trimEnd().split(Regex("\\s+"))
            val prev = tokens.lastOrNull()?.takeIf { it.isNotEmpty() }
            return "" to prev
        } else {
            val tokens = before.split(Regex("\\s+"))
            val curr = tokens.lastOrNull().orEmpty()
            val prev = if (tokens.size >= 2) tokens[tokens.size - 2] else null
            return curr to prev
        }
    }

    private fun refreshSuggestions() {
        val row = suggestionRow ?: return
        val theme = prefs.currentTheme()
        val (curr, prev) = readWordContext()
        val items = predictor.suggest(curr, prev, lastDeletedUndo.ifEmpty { null }, limit = 4)

        row.removeAllViews()
        for (item in items) {
            val chip = TextView(this).apply {
                text = item.display
                setTextColor(theme.chipFg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(10), dp(5), dp(10), dp(5))
                background = GradientDrawable().apply {
                    setColor(theme.chipBg)
                    cornerRadius = dp(7).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
                setOnClickListener { applySuggestion(item, curr, prev) }
            }
            row.addView(chip)
        }
    }

    private fun applySuggestion(item: SuggestionItem, currentWord: String, prevWord: String?) {
        val ic = currentInputConnection ?: return
        if (item.isUndo) {
            ic.commitText(item.insertText, 1)
            lastDeletedUndo = ""
            refreshSuggestions()
            return
        }
        if (item.replaceCurrentWord && currentWord.isNotEmpty()) {
            ic.deleteSurroundingText(currentWord.length, 0)
        }
        ic.commitText(item.insertText, 1)
        if (!item.isShortcut) {
            predictor.learnWordAsync(item.insertText.trim(), prevWord)
        }
        refreshSuggestions()
    }
}
