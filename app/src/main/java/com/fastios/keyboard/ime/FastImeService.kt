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
import com.fastios.keyboard.theme.SuggestionMode
import com.fastios.keyboard.theme.ThemePrefs
import com.fastios.keyboard.ui.SettingsActivity

/**
 * FastIOS Keyboard InputMethodService (v1.5.0):
 * - 100% clean full-width pooled suggestion bar (0 View allocations per tap)
 * - Context Prediction v2 (Interpolated Trigram + Bigram + Skip-Bigram + 2-Word Language Lock)
 * - Typo & Highlight/Selection Repair v2 (Real-Word Typo Repair + Accidental-Space Merge)
 * - Clipboard & Settings inside ☺ Unified Drawer (+ long-press ☺ -> Clipboard)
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
    private var hasActiveSelection: Boolean = false

    // Cached pref flags (refreshed on onStartInputView so keystrokes do 0 SharedPreferences lookups)
    private var optContext: Boolean = true
    private var optNeuralLm: Boolean = true
    private var optSelectionRepair: Boolean = true
    private var optLearning: Boolean = true
    private var optCapsLockHold: Boolean = true
    private var optClipboardCapture: Boolean = true
    private var optInlineAutofill: Boolean = true
    private var optSuggestionMode: SuggestionMode = SuggestionMode.COUNT_4

    // Reusable Suggestion Bar Pool (0 View / GradientDrawable allocations per keystroke!)
    private var pooledMode: SuggestionMode? = null
    private var pooledThemeId: String? = null
    private var pooledNormalContainer: View? = null
    private var pooledSecondRow: View? = null
    private var pooledBanner: TextView? = null
    private val pooledChips = ArrayList<TextView>(6)
    private val pooledBgs = ArrayList<GradientDrawable>(6)
    private val pooledItems = arrayOfNulls<SuggestionItem>(6)
    private var pooledBannerItem: SuggestionItem? = null
    private var pooledCurr: String = ""
    private var pooledPrev: String? = null
    private var pooledPrev2: String? = null

    private var clipboardManager: ClipboardManager? = null
    private var clipListenerRegistered: Boolean = false
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        if (optClipboardCapture) captureCurrentClipboard()
    }

    private enum class PanelType { KEYS, CLIPBOARD, EMOJI }
    private enum class InlineSearchMode { NONE, EMOJI, CLIPBOARD }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun syncPrefsCache() {
        optContext = prefs.enableContextPrediction
        optNeuralLm = prefs.enableNeuralLm
        optSelectionRepair = prefs.enableSelectionRepair
        optLearning = prefs.enableSelfLearning
        optCapsLockHold = prefs.enableCapsLockHold
        optClipboardCapture = prefs.enableClipboardCapture
        optInlineAutofill = prefs.enableInlineAutofill
        optSuggestionMode = prefs.suggestionMode
        syncClipboardListener()
    }

    private fun syncClipboardListener() {
        val cm = clipboardManager ?: return
        if (optClipboardCapture && !clipListenerRegistered) {
            cm.addPrimaryClipChangedListener(clipListener)
            clipListenerRegistered = true
        } else if (!optClipboardCapture && clipListenerRegistered) {
            cm.removePrimaryClipChangedListener(clipListener)
            clipListenerRegistered = false
        }
    }

    override fun onCreate() {
        super.onCreate()
        db = FastKeyboardDb(this)
        prefs = ThemePrefs(this)
        emojiRepo = EmojiRepository(this)
        predictor = PredictionEngine(this, db)
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        syncPrefsCache()
        predictor.reloadCachesAsync(optLearning, optNeuralLm)
        panels = PanelsController(
            context = this,
            db = db,
            emojiRepo = emojiRepo,
            onCommitText = { text ->
                currentInputConnection?.commitText(text, 1)
                if (inlineSearchMode == InlineSearchMode.NONE) refreshSuggestions()
            },
            onEmojiPicked = { emoji ->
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
                capsLockHold = optCapsLockHold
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
        pooledMode = null
        pooledThemeId = null

        refreshSuggestions()
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        syncPrefsCache()
        shiftState = ShiftState.OFF
        layoutMode = LayoutMode.ALPHA
        lastDeletedUndo = ""
        hasActiveSelection = false
        clearAutofillStrip()
        exitInlineSearch()
        showPanel(PanelType.KEYS)
        applyCurrentTheme()
        predictor.reloadCachesAsync(optLearning, optNeuralLm)
        if (optClipboardCapture) captureCurrentClipboard()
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
        val nowSelected = newSelStart != newSelEnd
        val wasSelected = oldSelStart != oldSelEnd
        hasActiveSelection = nowSelected

        // True zero-overhead when Selection Repair is disabled!
        if (!optSelectionRepair) return

        if (nowSelected || wasSelected) {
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
        hasActiveSelection = false
        clearAutofillStrip()
        exitInlineSearch()
        showPanel(PanelType.KEYS)
        emojiRepo.release()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (clipListenerRegistered) {
            clipboardManager?.removePrimaryClipChangedListener(clipListener)
            clipListenerRegistered = false
        }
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
            capsLockHold = optCapsLockHold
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
            ShiftState.SHIFTED -> if (optCapsLockHold && now - lastShiftTapMs <= 340L) {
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
        if (!optCapsLockHold) return
        shiftState = if (shiftState == ShiftState.CAPS_LOCK) ShiftState.OFF else ShiftState.CAPS_LOCK
        keyboardView?.setKeyboardState(layoutMode, shiftState)
    }

    override fun onEmojiLongPress() {
        exitInlineSearch()
        showPanel(PanelType.CLIPBOARD)
    }

    // ---------- KEYBOARD CALLBACKS ----------

    override fun onKeyPress(key: KeySpec) {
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
                val selected = if (hasActiveSelection) ic.getSelectedText(0) else null
                if (!selected.isNullOrEmpty()) {
                    hasActiveSelection = false
                    ic.commitText("", 1)
                } else {
                    ic.deleteSurroundingText(1, 0)
                }
                refreshSuggestions()
            }

            KeyType.SPACE -> {
                val ctx = if (optLearning || optContext) readWordContext(needContext = true) else WordContext("", null, null, emptyList(), false)
                if (optLearning && ctx.curr.isNotEmpty()) {
                    predictor.learnWordAsync(ctx.curr, ctx.prev, ctx.prev2, true, fromSuggestionTap = false)
                }
                lastDeletedUndo = ""
                ic.commitText(" ", 1)
                val endedSentence = ctx.curr.lastOrNull()?.let { it == '.' || it == '?' || it == '!' } == true || ctx.afterSentenceEnd
                val nextPrev = if (ctx.curr.isNotEmpty()) cleanToken(ctx.curr) else ctx.prev
                val nextPrev2 = if (ctx.curr.isNotEmpty()) ctx.prev else ctx.prev2
                val nextWin = if (ctx.curr.isNotEmpty()) {
                    val c = cleanToken(ctx.curr)?.lowercase()
                    if (c != null) (listOf(c) + ctx.window).take(6) else ctx.window
                } else ctx.window
                refreshSuggestionsWithContext("", nextPrev, nextPrev2, nextWin, endedSentence)
            }

            KeyType.ENTER -> {
                if (optLearning) {
                    val ctx = readWordContext(needContext = true)
                    if (ctx.curr.isNotEmpty()) {
                        predictor.learnWordAsync(ctx.curr, ctx.prev, ctx.prev2, true, fromSuggestionTap = false)
                    }
                }
                lastDeletedUndo = ""
                handleEnterKey(ic)
                refreshSuggestionsWithContext("", null, null, emptyList(), true)
            }

            KeyType.CHAR -> {
                lastDeletedUndo = ""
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
        val ic = currentInputConnection ?: return
        val selected = if (hasActiveSelection) ic.getSelectedText(0) else null
        if (!selected.isNullOrEmpty()) {
            lastDeletedUndo = selected.toString() + lastDeletedUndo
            hasActiveSelection = false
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
        val selected = if (hasActiveSelection) ic.getSelectedText(0) else null
        if (!selected.isNullOrEmpty()) {
            hasActiveSelection = false
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingText(1, 0)
        }
        refreshSuggestions()
    }

    // ---------- ZERO-ALLOCATION 6-WORD CONTEXT PARSER & POOLED SUGGESTION BAR ----------

    private data class WordContext(
        val curr: String,
        val prev: String?,
        val prev2: String?,
        val window: List<String>,
        val afterSentenceEnd: Boolean
    )

    private fun cleanToken(tok: String?): String? =
        tok?.trim(',', '.', '!', '?', ';', ':', '"', '\'', '(', ')')?.takeIf { it.isNotEmpty() }

    /**
     * Reverse char-scan parser (zero Regex / split allocations).
     * Extracts current word + up to 6 preceding lowercase words for FNLM1 Neural LM + sentence-boundary detection.
     */
    private fun readWordContext(needContext: Boolean = optContext || optLearning): WordContext {
        val ic = currentInputConnection ?: return WordContext("", null, null, emptyList(), false)
        val charLimit = if (needContext) 140 else 40
        val before = ic.getTextBeforeCursor(charLimit, 0) ?: return WordContext("", null, null, emptyList(), false)
        val len = before.length
        if (len == 0) return WordContext("", null, null, emptyList(), true)

        var idx = len - 1
        val endsWithWs = before[idx].isWhitespace()
        val endsWithNewline = before[idx] == '\n'

        var curr = ""
        if (!endsWithWs) {
            val end = idx + 1
            while (idx >= 0 && !before[idx].isWhitespace()) idx--
            curr = before.subSequence(idx + 1, end).toString()
        }

        if (!needContext) return WordContext(curr, null, null, emptyList(), false)

        val window = ArrayList<String>(6)
        var afterSentenceEnd = endsWithNewline
        var firstPrevChecked = false
        val maxWords = if (optNeuralLm) 6 else 2

        while (idx >= 0 && window.size < maxWords) {
            while (idx >= 0 && before[idx].isWhitespace()) idx--
            if (idx < 0) break
            val tokEnd = idx + 1
            if (!firstPrevChecked && endsWithWs) {
                val lastChar = before[idx]
                if (lastChar == '.' || lastChar == '?' || lastChar == '!') {
                    afterSentenceEnd = true
                }
            }
            firstPrevChecked = true
            while (idx >= 0 && !before[idx].isWhitespace()) idx--
            val cleaned = cleanToken(before.subSequence(idx + 1, tokEnd).toString())
            if (cleaned != null) {
                window.add(cleaned.lowercase())
            }
        }

        return WordContext(
            curr = curr,
            prev = window.getOrNull(0),
            prev2 = window.getOrNull(1),
            window = window,
            afterSentenceEnd = afterSentenceEnd && curr.isEmpty()
        )
    }

    private fun refreshSuggestions() {
        val wrap = suggestionContainer ?: return
        val theme = prefs.currentTheme()
        val mode = optSuggestionMode
        val ic = currentInputConnection

        // 1. Check for Highlighted / Selected Text Repair ONLY when enabled AND selection is active (0 wasted IPC!)
        if (optSelectionRepair && hasActiveSelection) {
            val selectedText = ic?.getSelectedText(0)?.toString()
            if (!selectedText.isNullOrBlank()) {
                val ctx = readWordContext(needContext = true)
                val repairs = predictor.repairHighlightedText(selectedText, ctx.prev, ctx.prev2, useNeural = optNeuralLm, limit = mode.count)
                renderSuggestionChips(wrap, repairs, mode, theme, curr = "", prev = ctx.prev, prev2 = ctx.prev2)
                return
            }
        }

        // 2. Normal typing prediction / completion / typo repair
        val ctx = readWordContext(needContext = optContext)
        refreshSuggestionsWithContext(ctx.curr, ctx.prev, ctx.prev2, ctx.window, ctx.afterSentenceEnd)
    }

    private fun refreshSuggestionsWithContext(
        curr: String,
        prev: String?,
        prev2: String?,
        contextWindow: List<String> = listOfNotNull(prev?.lowercase(), prev2?.lowercase()),
        afterSentenceEnd: Boolean = false
    ) {
        val wrap = suggestionContainer ?: return
        val theme = prefs.currentTheme()
        val mode = optSuggestionMode

        val items = predictor.suggest(
            currentWord = curr,
            prevWord = prev,
            prev2Word = prev2,
            contextWindow = contextWindow,
            afterSentenceEnd = afterSentenceEnd,
            undoText = lastDeletedUndo.ifEmpty { null },
            useContext = optContext,
            useNeural = optNeuralLm,
            useLearning = optLearning,
            limit = mode.count
        )
        renderSuggestionChips(wrap, items, mode, theme, curr, prev, prev2)
    }

    private fun ensureSuggestionPool(
        wrap: FrameLayout,
        mode: SuggestionMode,
        theme: com.fastios.keyboard.theme.KeyboardTheme
    ) {
        if (pooledMode == mode && pooledThemeId == theme.id && pooledChips.size == mode.count) {
            return
        }

        wrap.removeAllViews()
        pooledChips.clear()
        pooledBgs.clear()
        pooledItems.fill(null)
        pooledBannerItem = null
        pooledSecondRow = null
        pooledMode = mode
        pooledThemeId = theme.id

        fun createPooledChip(slotIndex: Int, padH: Int, baseSp: Float): TextView {
            val bg = GradientDrawable().apply {
                setColor(theme.chipBg)
                cornerRadius = dp(8).toFloat()
            }
            pooledBgs.add(bg)
            val tv = TextView(this).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(theme.chipFg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp)
                setPadding(padH, dp(4), padH, dp(4))
                background = bg
                visibility = View.INVISIBLE
                setOnClickListener {
                    val item = pooledItems[slotIndex] ?: return@setOnClickListener
                    applySuggestion(item, pooledCurr, pooledPrev, pooledPrev2)
                }
                setOnLongClickListener {
                    val item = pooledItems[slotIndex] ?: return@setOnLongClickListener false
                    if (!item.isUndo && !item.isShortcut && !item.isSelectionRepair) {
                        predictor.forgetWordAsync(item.display)
                        Toast.makeText(
                            this@FastImeService,
                            "Dihapus dari kamus belajar: ${item.display}",
                            Toast.LENGTH_SHORT
                        ).show()
                        refreshSuggestions()
                        true
                    } else false
                }
            }
            pooledChips.add(tv)
            return tv
        }

        val normalView: View = when (mode) {
            SuggestionMode.COUNT_3, SuggestionMode.COUNT_4 -> {
                val sp = if (mode == SuggestionMode.COUNT_4) 14.5f else 15.5f
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
                    for (i in 0 until mode.count) {
                        val chip = createPooledChip(i, dp(6), sp)
                        chip.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                            marginStart = dp(2)
                            marginEnd = dp(2)
                        }
                        addView(chip)
                    }
                }
            }

            SuggestionMode.COUNT_6_COMPACT -> {
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
                    for (i in 0 until 6) {
                        val chip = createPooledChip(i, dp(2), 12f)
                        chip.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                            marginStart = dp(1)
                            marginEnd = dp(1)
                        }
                        addView(chip)
                    }
                }
            }

            SuggestionMode.COUNT_5_SCROLL, SuggestionMode.COUNT_6_SCROLL -> {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    for (i in 0 until mode.count) {
                        val chip = createPooledChip(i, dp(12), 14.5f)
                        chip.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                            marginStart = dp(2)
                            marginEnd = dp(2)
                        }
                        addView(chip)
                    }
                }
                HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
                    addView(row)
                }
            }

            SuggestionMode.COUNT_6_TWO_ROWS -> {
                LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    val r1 = LinearLayout(this@FastImeService).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)).apply {
                            bottomMargin = dp(2)
                        }
                        for (i in 0 until 3) {
                            val chip = createPooledChip(i, dp(5), 13.5f)
                            chip.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                                marginStart = dp(2)
                                marginEnd = dp(2)
                            }
                            addView(chip)
                        }
                    }
                    val r2 = LinearLayout(this@FastImeService).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36))
                        for (i in 3 until 6) {
                            val chip = createPooledChip(i, dp(5), 13.5f)
                            chip.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                                marginStart = dp(2)
                                marginEnd = dp(2)
                            }
                            addView(chip)
                        }
                    }
                    pooledSecondRow = r2
                    addView(r1)
                    addView(r2)
                }
            }
        }

        val banner = TextView(this).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(theme.chipFg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            paint.isFakeBoldText = true
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                setColor(theme.keyBg)
                cornerRadius = dp(8).toFloat()
            }
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
            setOnClickListener {
                val item = pooledBannerItem ?: return@setOnClickListener
                applySuggestion(item, pooledCurr, pooledPrev, pooledPrev2)
            }
        }

        pooledNormalContainer = normalView
        pooledBanner = banner
        wrap.addView(normalView)
        wrap.addView(banner)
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
        ensureSuggestionPool(wrap, mode, theme)
        pooledCurr = curr
        pooledPrev = prev
        pooledPrev2 = prev2

        val banner = pooledBanner
        val normalView = pooledNormalContainer

        // Full-width single-item sentence repair banner
        if (items.size == 1 && items[0].isSelectionRepair && items[0].display.startsWith("✨ ")) {
            pooledBannerItem = items[0]
            banner?.text = items[0].display
            banner?.visibility = View.VISIBLE
            normalView?.visibility = View.GONE
            return
        }

        pooledBannerItem = null
        banner?.visibility = View.GONE
        normalView?.visibility = View.VISIBLE

        if (mode == SuggestionMode.COUNT_6_TWO_ROWS) {
            pooledSecondRow?.visibility = if (items.size > 3) View.VISIBLE else View.GONE
        }

        val primaryIdx = if (mode == SuggestionMode.COUNT_3 && items.size == 3) 1 else 0
        val count = pooledChips.size
        for (i in 0 until count) {
            val item = when {
                mode == SuggestionMode.COUNT_3 && items.size == 3 -> when (i) {
                    0 -> items[1]
                    1 -> items[0]
                    else -> items[2]
                }
                i < items.size -> items[i]
                else -> null
            }
            pooledItems[i] = item
            val tv = pooledChips[i]
            if (item == null) {
                tv.visibility = if (mode == SuggestionMode.COUNT_5_SCROLL || mode == SuggestionMode.COUNT_6_SCROLL) View.GONE else View.INVISIBLE
                continue
            }
            val isPrimary = i == primaryIdx
            tv.text = item.display
            tv.paint.isFakeBoldText = isPrimary
            if (mode == SuggestionMode.COUNT_6_COMPACT) {
                val sp = when {
                    item.display.length >= 9 -> 10.5f
                    item.display.length >= 7 -> 11.2f
                    else -> 12.2f
                }
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            }
            pooledBgs[i].setColor(if (isPrimary) theme.keyBg else theme.chipBg)
            tv.visibility = View.VISIBLE
        }
    }

    private fun applySuggestion(item: SuggestionItem, currentWord: String, prevWord: String?, prev2Word: String?) {
        val ic = currentInputConnection ?: return

        if (item.isUndo) {
            ic.commitText(item.insertText, 1)
            lastDeletedUndo = ""
            refreshSuggestions()
            return
        }
        if (item.isSelectionRepair) {
            hasActiveSelection = false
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
        val committed = item.insertText.trim()
        if (optLearning && !item.isShortcut) {
            predictor.learnWordAsync(committed, prevWord, prev2Word, true, fromSuggestionTap = true)
        }
        refreshSuggestionsWithContext("", cleanToken(committed) ?: prevWord, if (committed.isNotEmpty()) prevWord else prev2Word)
    }

    // ---------- GOOGLE INLINE AUTOFILL (ANDROID 11+ / API 30+) ----------

    private fun clearAutofillStrip() {
        hasActiveAutofill = false
        autofillRow?.removeAllViews()
        autofillScroll?.visibility = View.GONE
        suggestionContainer?.visibility = View.VISIBLE
    }

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? {
        // True zero-overhead when Google Inline Autofill is disabled!
        if (!prefs.enableInlineAutofill) return null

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
        if (!prefs.enableInlineAutofill) return false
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
