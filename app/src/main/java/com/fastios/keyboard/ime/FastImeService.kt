package com.fastios.keyboard.ime

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.util.Size
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.widget.inline.InlinePresentationSpec
import androidx.annotation.RequiresApi
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.v1.InlineSuggestionUi
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.fastios.keyboard.data.EmojiRepository
import com.fastios.keyboard.data.FastKeyboardDb
import com.fastios.keyboard.dict.PredictionEngine
import com.fastios.keyboard.dict.SuggestionItem
import com.fastios.keyboard.dict.TapPoint
import com.fastios.keyboard.theme.SuggestionMode
import com.fastios.keyboard.theme.ThemePrefs
import com.fastios.keyboard.ui.SettingsActivity

/**
 * FastIOS Keyboard InputMethodService (v1.3.0):
 * - 100% clean full-width top suggestion bar (3 / 4 / 5 / 6 compact / 6 scroll / 6 two-row)
 * - Clipboard & Settings moved neatly inside the ☺ Unified Drawer (+ long-press ☺ -> Clipboard)
 * - Exact (x, y) Spatial Touch Decoder + FKB3 Trigrams + Beam Search Highlight/Selection Typo Repair
 * - 1,852 Unicode CLDR ID+EN emojis (lazy-loaded) + Google Inline Autofill
 */
class FastImeService : InputMethodService(), KeyboardCanvasView.Listener {

    private lateinit var db: FastKeyboardDb
    private lateinit var prefs: ThemePrefs
    private lateinit var emojiRepo: EmojiRepository
    private lateinit var predictor: PredictionEngine
    private lateinit var panels: PanelsController

    private var rootContainer: LinearLayout? = null
    private var topBar: FrameLayout? = null
    private var suggestionContainer: FrameLayout? = null
    private var autofillScroll: HorizontalScrollView? = null
    private var autofillRow: LinearLayout? = null
    private var hasActiveAutofill: Boolean = false
    private var inlineSearchSlot: FrameLayout? = null
    private var bodySlot: FrameLayout? = null
    private var bottomInsetSpacer: View? = null
    private var keyboardView: KeyboardCanvasView? = null
    private var activeOverlayPanel: View? = null

    private var activePanelType: PanelType = PanelType.KEYS
    private var inlineSearchMode: InlineSearchMode = InlineSearchMode.NONE
    private var inlineSearchHolder: PanelsController.InlineSearchHolder? = null
    private val inlineSearchQuery = StringBuilder()

    private var layoutMode: LayoutMode = LayoutMode.ALPHA
    private var shiftState: ShiftState = ShiftState.OFF
    private var lastShiftTapMs: Long = 0L
    private var lastDeletedUndo: String = ""
    private var lastNavInsetBottomPx: Int = 0

    // Exact (x, y) tap coordinates for the active word
    private val currentWordTaps = ArrayList<TapPoint>(24)

    private var clipboardManager: ClipboardManager? = null
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        captureCurrentClipboard()
    }

    private enum class PanelType { KEYS, CLIPBOARD, EMOJI }
    private enum class InlineSearchMode { NONE, EMOJI, CLIPBOARD }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate() {
        super.onCreate()
        db = FastKeyboardDb(this)
        prefs = ThemePrefs(this)
        emojiRepo = EmojiRepository(this)
        predictor = PredictionEngine(this, db)
        panels = PanelsController(
            context = this,
            db = db,
            emojiRepo = emojiRepo,
            onCommitText = { text ->
                currentWordTaps.clear()
                currentInputConnection?.commitText(text, 1)
                if (inlineSearchMode == InlineSearchMode.NONE) refreshSuggestions()
            },
            onEmojiPicked = { emoji ->
                currentWordTaps.clear()
                currentInputConnection?.commitText(emoji, 1)
                try { db.recordEmojiUsage(emoji) } catch (_: Throwable) {}
            },
            onClosePanel = {
                exitInlineSearch()
                showPanel(PanelType.KEYS)
            },
            onOpenSettings = { openSettings() },
            onSwitchDrawerTab = { openClip ->
                showPanel(if (openClip) PanelType.CLIPBOARD else PanelType.EMOJI)
            },
            onStartInlineSearch = { isEmoji ->
                startInlineSearch(if (isEmoji) InlineSearchMode.EMOJI else InlineSearchMode.CLIPBOARD)
            }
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

        // 100% Clean Full-Width Top Bar (no Clipboard/Settings icons here!)
        val bar = FrameLayout(this).apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            setBackgroundColor(theme.topBarBg)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val sugWrap = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val afRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(40)
            )
        }
        val afScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(40)
            )
            addView(afRow)
        }

        bar.addView(sugWrap)
        bar.addView(afScroll)
        autofillScroll = afScroll
        autofillRow = afRow

        val searchSlot = FrameLayout(this).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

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
                style = prefs.keyLayoutStyle,
                borders = prefs.keyBorders,
                heightDp = prefs.keyHeightDp(),
                dynamicHitbox = prefs.enableDynamicHitbox,
                capsLockHold = prefs.enableCapsLockHold
            )
            setKeyboardState(layoutMode, shiftState)
        }
        slot.addView(kb)

        val spacer = View(this).apply {
            setBackgroundColor(theme.bgColor)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                computeBottomClearancePx(0)
            )
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val navBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            val safeBottom = computeBottomClearancePx(navBottom)
            if (spacer.layoutParams.height != safeBottom) {
                spacer.layoutParams.height = safeBottom
                spacer.requestLayout()
            }
            insets
        }

        root.addView(bar)
        root.addView(searchSlot)
        root.addView(slot)
        root.addView(spacer)

        rootContainer = root
        topBar = bar
        suggestionContainer = sugWrap
        inlineSearchSlot = searchSlot
        bodySlot = slot
        bottomInsetSpacer = spacer
        keyboardView = kb

        refreshSuggestions()
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        shiftState = ShiftState.OFF
        layoutMode = LayoutMode.ALPHA
        lastDeletedUndo = ""
        currentWordTaps.clear()
        clearAutofillStrip()
        exitInlineSearch()
        showPanel(PanelType.KEYS)
        applyCurrentTheme()
        predictor.reloadCachesAsync()
        captureCurrentClipboard()
        refreshSuggestions()
        rootContainer?.requestApplyInsets()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (newSelStart != newSelEnd) {
            currentWordTaps.clear()
            if (inlineSearchMode == InlineSearchMode.NONE && !hasActiveAutofill) {
                refreshSuggestions()
            }
        } else if (oldSelStart != oldSelEnd) {
            currentWordTaps.clear()
            if (inlineSearchMode == InlineSearchMode.NONE && !hasActiveAutofill) {
                refreshSuggestions()
            }
        }
    }

    private fun isLandscape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyCurrentTheme()
        keyboardView?.onOrientationChanged()
        rootContainer?.requestApplyInsets()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        currentWordTaps.clear()
        clearAutofillStrip()
        exitInlineSearch()
        showPanel(PanelType.KEYS)
        emojiRepo.release()
    }

    override fun onDestroy() {
        super.onDestroy()
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        keyboardView?.releaseBitmaps()
        emojiRepo.release()
        predictor.close()
        db.close()
    }

    private fun computeBottomClearancePx(navInsetBottom: Int): Int {
        if (navInsetBottom > 0) lastNavInsetBottomPx = navInsetBottom
        if (isLandscape()) return lastNavInsetBottomPx.coerceAtMost(dp(12))
        val systemNavPx = if (lastNavInsetBottomPx > 0) {
            lastNavInsetBottomPx
        } else {
            val resId = resources.getIdentifier("navigation_bar_height", "dimen", "android")
            if (resId > 0) resources.getDimensionPixelSize(resId).coerceAtMost(dp(44)) else dp(24)
        }
        return systemNavPx + dp(prefs.bottomPaddingDp)
    }

    private fun applyCurrentTheme() {
        val theme = prefs.currentTheme()
        rootContainer?.setBackgroundColor(theme.bgColor)
        topBar?.setBackgroundColor(theme.topBarBg)
        bottomInsetSpacer?.let { sp ->
            sp.setBackgroundColor(theme.bgColor)
            val targetH = computeBottomClearancePx(lastNavInsetBottomPx)
            if (sp.layoutParams.height != targetH) {
                sp.layoutParams.height = targetH
                sp.requestLayout()
            }
        }
        keyboardView?.applyConfig(
            newTheme = theme,
            style = prefs.keyLayoutStyle,
            borders = prefs.keyBorders,
            heightDp = prefs.keyHeightDp(),
            dynamicHitbox = prefs.enableDynamicHitbox,
            capsLockHold = prefs.enableCapsLockHold
        )
        keyboardView?.setKeyboardState(layoutMode, shiftState)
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
            emojiRepo.release()
            return
        }

        val panelH = if (kb.height > 0) kb.height else dp(252)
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

    private fun startInlineSearch(mode: InlineSearchMode) {
        val searchSlot = inlineSearchSlot ?: return
        // Keep KeyboardCanvasView visible so user can type into search!
        activeOverlayPanel?.let {
            bodySlot?.removeView(it)
            activeOverlayPanel = null
        }
        activePanelType = PanelType.KEYS
        keyboardView?.visibility = View.VISIBLE

        inlineSearchMode = mode
        inlineSearchQuery.setLength(0)
        keyboardView?.setLikelyNextCharMask(0)

        topBar?.visibility = View.GONE
        searchSlot.removeAllViews()
        val holder = panels.buildInlineSearchStrip(
            theme = prefs.currentTheme(),
            isEmoji = mode == InlineSearchMode.EMOJI,
            onClearQuery = {
                inlineSearchQuery.setLength(0)
                inlineSearchHolder?.updateQuery("")
            },
            onExitSearch = { exitInlineSearch() }
        )
        inlineSearchHolder = holder
        searchSlot.addView(holder.container)
        searchSlot.visibility = View.VISIBLE
    }

    private fun exitInlineSearch() {
        if (inlineSearchMode == InlineSearchMode.NONE) return
        inlineSearchMode = InlineSearchMode.NONE
        inlineSearchQuery.setLength(0)
        inlineSearchHolder = null
        inlineSearchSlot?.removeAllViews()
        inlineSearchSlot?.visibility = View.GONE
        topBar?.visibility = View.VISIBLE
        emojiRepo.release()
        refreshSuggestions()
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

    // ---------- SHIFT & CAPS LOCK ----------

    private fun handleShiftTap() {
        val now = System.currentTimeMillis()
        shiftState = when (shiftState) {
            ShiftState.CAPS_LOCK -> ShiftState.OFF
            ShiftState.SHIFTED -> if (prefs.enableCapsLockHold && now - lastShiftTapMs <= 340L) {
                ShiftState.CAPS_LOCK
            } else {
                ShiftState.OFF
            }
            ShiftState.OFF -> ShiftState.SHIFTED
        }
        lastShiftTapMs = now
        keyboardView?.setKeyboardState(layoutMode, shiftState)
    }

    override fun onShiftLongPress() {
        if (!prefs.enableCapsLockHold) return
        shiftState = if (shiftState == ShiftState.CAPS_LOCK) ShiftState.OFF else ShiftState.CAPS_LOCK
        keyboardView?.setKeyboardState(layoutMode, shiftState)
    }

    override fun onEmojiLongPress() {
        exitInlineSearch()
        showPanel(PanelType.CLIPBOARD)
    }

    // ---------- KEYBOARD CALLBACKS ----------

    override fun onKeyPress(key: KeySpec, tapPoint: TapPoint?) {
        if (inlineSearchMode != InlineSearchMode.NONE) {
            when (key.type) {
                KeyType.SHIFT -> handleShiftTap()
                KeyType.SYMBOLS -> {
                    layoutMode = LayoutMode.SYMBOLS_1
                    shiftState = ShiftState.OFF
                    keyboardView?.setKeyboardState(layoutMode, shiftState)
                }
                KeyType.SYMBOLS_MORE -> {
                    layoutMode = LayoutMode.SYMBOLS_2
                    keyboardView?.setKeyboardState(layoutMode, shiftState)
                }
                KeyType.ALPHA -> {
                    layoutMode = LayoutMode.ALPHA
                    shiftState = ShiftState.OFF
                    keyboardView?.setKeyboardState(layoutMode, shiftState)
                }
                KeyType.BACKSPACE -> {
                    if (inlineSearchQuery.isNotEmpty()) {
                        inlineSearchQuery.deleteCharAt(inlineSearchQuery.length - 1)
                        inlineSearchHolder?.updateQuery(inlineSearchQuery.toString())
                    }
                }
                KeyType.SPACE -> {
                    inlineSearchQuery.append(' ')
                    inlineSearchHolder?.updateQuery(inlineSearchQuery.toString())
                }
                KeyType.ENTER, KeyType.EMOJI -> exitInlineSearch()
                KeyType.CHAR -> {
                    inlineSearchQuery.append(key.output)
                    if (shiftState == ShiftState.SHIFTED) {
                        shiftState = ShiftState.OFF
                        keyboardView?.setKeyboardState(layoutMode, shiftState)
                    }
                    inlineSearchHolder?.updateQuery(inlineSearchQuery.toString())
                }
            }
            return
        }

        val ic = currentInputConnection ?: return
        when (key.type) {
            KeyType.SHIFT -> handleShiftTap()

            KeyType.SYMBOLS -> {
                layoutMode = LayoutMode.SYMBOLS_1
                shiftState = ShiftState.OFF
                keyboardView?.setKeyboardState(layoutMode, shiftState)
            }

            KeyType.SYMBOLS_MORE -> {
                layoutMode = LayoutMode.SYMBOLS_2
                keyboardView?.setKeyboardState(layoutMode, shiftState)
            }

            KeyType.ALPHA -> {
                layoutMode = LayoutMode.ALPHA
                shiftState = ShiftState.OFF
                keyboardView?.setKeyboardState(layoutMode, shiftState)
            }

            KeyType.EMOJI -> {
                exitInlineSearch()
                showPanel(if (activePanelType == PanelType.KEYS) PanelType.EMOJI else PanelType.KEYS)
            }

            KeyType.BACKSPACE -> {
                lastDeletedUndo = ""
                val selected = ic.getSelectedText(0)
                if (!selected.isNullOrEmpty()) {
                    currentWordTaps.clear()
                    ic.commitText("", 1)
                } else {
                    if (currentWordTaps.isNotEmpty()) currentWordTaps.removeAt(currentWordTaps.size - 1)
                    ic.deleteSurroundingText(1, 0)
                }
                refreshSuggestions()
            }

            KeyType.SPACE -> {
                val (curr, prev, prev2) = readWordContext()
                if (curr.isNotEmpty()) {
                    predictor.learnWordAsync(curr, prev, prev2, prefs.enableSelfLearning)
                }
                currentWordTaps.clear()
                lastDeletedUndo = ""
                ic.commitText(" ", 1)
                refreshSuggestions()
            }

            KeyType.ENTER -> {
                val (curr, prev, prev2) = readWordContext()
                if (curr.isNotEmpty()) {
                    predictor.learnWordAsync(curr, prev, prev2, prefs.enableSelfLearning)
                }
                currentWordTaps.clear()
                lastDeletedUndo = ""
                handleEnterKey(ic)
                refreshSuggestions()
            }

            KeyType.CHAR -> {
                lastDeletedUndo = ""
                if (tapPoint != null && key.output.length == 1 && key.output[0].isLetter()) {
                    if (currentWordTaps.size < 26) currentWordTaps.add(tapPoint)
                } else {
                    currentWordTaps.clear()
                }
                ic.commitText(key.output, 1)
                if (shiftState == ShiftState.SHIFTED) {
                    shiftState = ShiftState.OFF
                    keyboardView?.setKeyboardState(layoutMode, shiftState)
                }
                refreshSuggestions()
            }
        }
    }

    private fun handleEnterKey(ic: android.view.inputmethod.InputConnection) {
        val info = currentInputEditorInfo
        val imeOptions = info?.imeOptions ?: 0
        val action = imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val isMultiLine = info != null &&
            (info.inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT &&
            (info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0

        if (!noEnterAction &&
            action != EditorInfo.IME_ACTION_NONE &&
            action != EditorInfo.IME_ACTION_UNSPECIFIED &&
            (!isMultiLine || action == EditorInfo.IME_ACTION_SEND || action == EditorInfo.IME_ACTION_SEARCH || action == EditorInfo.IME_ACTION_GO)
        ) {
            if (!ic.performEditorAction(action)) {
                ic.commitText("\n", 1)
            }
        } else {
            ic.commitText("\n", 1)
        }
    }

    override fun onCursorMove(deltaSteps: Int) {
        if (inlineSearchMode != InlineSearchMode.NONE) return
        currentWordTaps.clear()
        val ic = currentInputConnection ?: return
        val keyCode = if (deltaSteps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        val count = kotlin.math.abs(deltaSteps).coerceAtMost(6)
        repeat(count) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }

    override fun onSwipeDeleteWord() {
        if (inlineSearchMode != InlineSearchMode.NONE) {
            inlineSearchQuery.setLength(0)
            inlineSearchHolder?.updateQuery("")
            return
        }
        currentWordTaps.clear()
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            lastDeletedUndo = selected.toString() + lastDeletedUndo
            ic.commitText("", 1)
            refreshSuggestions()
            return
        }
        val before = ic.getTextBeforeCursor(64, 0)?.toString() ?: return
        if (before.isEmpty()) return

        var i = before.length - 1
        while (i >= 0 && before[i].isWhitespace()) i--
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
        if (inlineSearchMode != InlineSearchMode.NONE) {
            if (inlineSearchQuery.isNotEmpty()) {
                inlineSearchQuery.deleteCharAt(inlineSearchQuery.length - 1)
                inlineSearchHolder?.updateQuery(inlineSearchQuery.toString())
            }
            return
        }
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            currentWordTaps.clear()
            ic.commitText("", 1)
        } else {
            if (currentWordTaps.isNotEmpty()) currentWordTaps.removeAt(currentWordTaps.size - 1)
            ic.deleteSurroundingText(1, 0)
        }
        refreshSuggestions()
    }

    // ---------- 3–6 SUGGESTION BAR + HIGHLIGHT REPAIR ----------

    private fun cleanToken(tok: String?): String? =
        tok?.trim(',', '.', '!', '?', ';', ':', '"', '\'', '(', ')')?.takeIf { it.isNotEmpty() }

    private fun readWordContext(): Triple<String, String?, String?> {
        val ic = currentInputConnection ?: return Triple("", null, null)
        val before = ic.getTextBeforeCursor(100, 0)?.toString() ?: return Triple("", null, null)
        if (before.isEmpty()) return Triple("", null, null)

        if (before.last().isWhitespace()) {
            val tokens = before.trimEnd().split(Regex("\\s+"))
            val prev = cleanToken(tokens.lastOrNull())
            val prev2 = if (tokens.size >= 2) cleanToken(tokens[tokens.size - 2]) else null
            return Triple("", prev, prev2)
        } else {
            val tokens = before.split(Regex("\\s+"))
            val curr = tokens.lastOrNull().orEmpty()
            val prev = if (tokens.size >= 2) cleanToken(tokens[tokens.size - 2]) else null
            val prev2 = if (tokens.size >= 3) cleanToken(tokens[tokens.size - 3]) else null
            return Triple(curr, prev, prev2)
        }
    }

    private fun refreshSuggestions() {
        val wrap = suggestionContainer ?: return
        val theme = prefs.currentTheme()
        val mode = prefs.suggestionMode
        val ic = currentInputConnection

        // 1. Check for Highlighted / Selected Text Repair first!
        val selectedText = if (prefs.enableSelectionRepair) ic?.getSelectedText(0)?.toString() else null
        if (!selectedText.isNullOrBlank()) {
            keyboardView?.setLikelyNextCharMask(0)
            val (_, prev, prev2) = readWordContext()
            val repairs = predictor.repairHighlightedText(selectedText, prev, prev2, limit = mode.count)
            renderSuggestionChips(wrap, repairs, mode, theme, curr = "", prev = prev, prev2 = prev2)
            return
        }

        // 2. Normal typing prediction / completion / spatial typo
        val (curr, prev, prev2) = readWordContext()
        if (curr.length != currentWordTaps.size) {
            currentWordTaps.clear()
        }

        keyboardView?.setLikelyNextCharMask(
            if (prefs.enableDynamicHitbox) predictor.likelyNextCharMask(curr) else 0
        )

        val items = predictor.suggest(
            currentWord = curr,
            prevWord = prev,
            prev2Word = prev2,
            undoText = lastDeletedUndo.ifEmpty { null },
            tapPoints = if (currentWordTaps.size == curr.length && curr.isNotEmpty()) currentWordTaps else null,
            useSpatial = prefs.enableSpatialDecoder,
            useContext = prefs.enableContextPrediction,
            limit = mode.count
        )
        renderSuggestionChips(wrap, items, mode, theme, curr, prev, prev2)
    }

    private fun renderSuggestionChips(
        wrap: FrameLayout,
        items: List<SuggestionItem>,
        mode: SuggestionMode,
        theme: com.fastios.keyboard.theme.KeyboardTheme,
        curr: String,
        prev: String?,
        prev2: String?
    ) {
        wrap.removeAllViews()

        // Ensure bar stays a clean consistent height even when empty
        val minBarH = if (mode == SuggestionMode.COUNT_6_TWO_ROWS && items.size > 3) dp(72) else dp(40)
        if (items.isEmpty()) {
            wrap.addView(View(this).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
            })
            return
        }

        // Full-width single-item sentence repair banner
        if (items.size == 1 && items[0].isSelectionRepair && items[0].display.startsWith("✨ ")) {
            val chip = makeSuggestionChip(items[0], isPrimary = true, textSp = 14.5f, padH = dp(10), theme = theme, curr = curr, prev = prev, prev2 = prev2)
            chip.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
            wrap.addView(chip)
            return
        }

        when (mode) {
            SuggestionMode.COUNT_3, SuggestionMode.COUNT_4 -> {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
                }
                val ordered = if (mode == SuggestionMode.COUNT_3 && items.size == 3) {
                    listOf(items[1], items[0], items[2])
                } else items
                val primaryIdx = if (mode == SuggestionMode.COUNT_3 && items.size == 3) 1 else 0
                val sp = if (mode == SuggestionMode.COUNT_4) 14.5f else 15.5f

                for ((idx, item) in ordered.withIndex()) {
                    val isPrimary = idx == primaryIdx
                    val chip = makeSuggestionChip(item, isPrimary, if (isPrimary) sp + 0.5f else sp, dp(6), theme, curr, prev, prev2)
                    chip.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                        marginStart = dp(2)
                        marginEnd = dp(2)
                    }
                    row.addView(chip)
                }
                wrap.addView(row)
            }

            SuggestionMode.COUNT_6_COMPACT -> {
                // 6 compact words on 1 single row with auto-shrinking font (no scrolling needed!)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
                }
                for ((idx, item) in items.withIndex()) {
                    val sp = when {
                        item.display.length >= 9 -> 10.5f
                        item.display.length >= 7 -> 11.2f
                        else -> 12.2f
                    }
                    val chip = makeSuggestionChip(item, idx == 0, sp, dp(2), theme, curr, prev, prev2)
                    chip.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                        marginStart = dp(1)
                        marginEnd = dp(1)
                    }
                    row.addView(chip)
                }
                wrap.addView(row)
            }

            SuggestionMode.COUNT_5_SCROLL, SuggestionMode.COUNT_6_SCROLL -> {
                val scroll = HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
                }
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
                for ((idx, item) in items.withIndex()) {
                    val chip = makeSuggestionChip(item, idx == 0, 14.5f, dp(12), theme, curr, prev, prev2)
                    chip.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                        marginStart = dp(2)
                        marginEnd = dp(2)
                    }
                    row.addView(chip)
                }
                scroll.addView(row)
                wrap.addView(scroll)
            }

            SuggestionMode.COUNT_6_TWO_ROWS -> {
                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, minBarH)
                }
                val firstRowItems = items.take(3)
                val secondRowItems = items.drop(3).take(3)

                fun buildSubRow(sub: List<SuggestionItem>, highlightFirst: Boolean): LinearLayout {
                    return LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                            bottomMargin = dp(2)
                        }
                        for ((i, item) in sub.withIndex()) {
                            val chip = makeSuggestionChip(item, highlightFirst && i == 0, 13.5f, dp(5), theme, curr, prev, prev2)
                            chip.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                                marginStart = dp(2)
                                marginEnd = dp(2)
                            }
                            addView(chip)
                        }
                    }
                }
                col.addView(buildSubRow(firstRowItems, highlightFirst = true))
                if (secondRowItems.isNotEmpty()) {
                    col.addView(buildSubRow(secondRowItems, highlightFirst = false))
                }
                wrap.addView(col)
            }
        }
    }

    private fun makeSuggestionChip(
        item: SuggestionItem,
        isPrimary: Boolean,
        textSp: Float,
        padH: Int,
        theme: com.fastios.keyboard.theme.KeyboardTheme,
        curr: String,
        prev: String?,
        prev2: String?
    ): TextView {
        return TextView(this).apply {
            text = item.display
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(theme.chipFg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
            paint.isFakeBoldText = isPrimary
            setPadding(padH, dp(4), padH, dp(4))
            background = GradientDrawable().apply {
                setColor(if (isPrimary) theme.keyBg else theme.chipBg)
                cornerRadius = dp(8).toFloat()
            }
            setOnClickListener { applySuggestion(item, curr, prev, prev2) }
            if (!item.isUndo && !item.isShortcut && !item.isSelectionRepair) {
                setOnLongClickListener {
                    predictor.forgetWordAsync(item.display)
                    Toast.makeText(
                        this@FastImeService,
                        "Dihapus dari kamus belajar: ${item.display}",
                        Toast.LENGTH_SHORT
                    ).show()
                    refreshSuggestions()
                    true
                }
            }
        }
    }

    private fun applySuggestion(item: SuggestionItem, currentWord: String, prevWord: String?, prev2Word: String?) {
        val ic = currentInputConnection ?: return
        currentWordTaps.clear()

        if (item.isUndo) {
            ic.commitText(item.insertText, 1)
            lastDeletedUndo = ""
            refreshSuggestions()
            return
        }
        if (item.isSelectionRepair) {
            // commitText automatically replaces the currently highlighted selection!
            ic.commitText(item.insertText, 1)
            refreshSuggestions()
            return
        }
        if (item.replaceCurrentWord && currentWord.isNotEmpty()) {
            ic.deleteSurroundingText(currentWord.length, 0)
        }
        val textToInsert = if (shiftState == ShiftState.CAPS_LOCK && !item.isShortcut) {
            item.insertText.uppercase()
        } else {
            item.insertText
        }
        ic.commitText(textToInsert, 1)
        if (!item.isShortcut) {
            predictor.learnWordAsync(item.insertText.trim(), prevWord, prev2Word, prefs.enableSelfLearning)
        }
        refreshSuggestions()
    }

    // ---------- GOOGLE INLINE AUTOFILL (ANDROID 11+ / API 30+) ----------

    private fun clearAutofillStrip() {
        hasActiveAutofill = false
        autofillRow?.removeAllViews()
        autofillScroll?.visibility = View.GONE
        suggestionContainer?.visibility = View.VISIBLE
    }

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest {
        val stylesBuilder = UiVersions.newStylesBuilder()
        val style = InlineSuggestionUi.newStyleBuilder().build()
        stylesBuilder.addStyle(style)
        val stylesBundle = stylesBuilder.build()

        val spec = InlinePresentationSpec.Builder(
            Size(dp(80), dp(36)),
            Size(dp(260), dp(42))
        ).setStyle(stylesBundle).build()

        return InlineSuggestionsRequest.Builder(listOf(spec))
            .setMaxSuggestionCount(5)
            .build()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        val suggestions = response.inlineSuggestions
        if (suggestions.isEmpty()) {
            clearAutofillStrip()
            return true
        }

        val afRow = autofillRow ?: return false
        val afScroll = autofillScroll ?: return false
        afRow.removeAllViews()
        hasActiveAutofill = true
        suggestionContainer?.visibility = View.GONE
        afScroll.visibility = View.VISIBLE

        val chipSize = Size(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40))
        for (inlineSug in suggestions) {
            try {
                inlineSug.inflate(this, chipSize, mainExecutor) { contentView ->
                    if (contentView != null && hasActiveAutofill) {
                        val lp = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply {
                            marginStart = dp(4)
                            marginEnd = dp(4)
                        }
                        afRow.addView(contentView, lp)
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return true
    }
}
