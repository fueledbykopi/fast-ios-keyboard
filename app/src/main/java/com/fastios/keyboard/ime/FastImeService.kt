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
import com.fastios.keyboard.data.FastKeyboardDb
import com.fastios.keyboard.dict.PredictionEngine
import com.fastios.keyboard.dict.SuggestionItem
import com.fastios.keyboard.theme.ThemePrefs
import com.fastios.keyboard.ui.SettingsActivity

/**
 * FastIOS Keyboard InputMethodService (v1.2.0):
 * - Zero autocorrect, zero auto-capital
 * - Context-aware prefix completion, missing-space word split, contractions, case preservation
 * - FKB2 SymSpell + Consonant Skeleton + 28.9k real ID/EN Bigrams + Language-Lock
 * - Invisible Dynamic Hit-Box (4-byte bitmask) + Long-Press Shift CAPS LOCK
 * - Google Inline Autofill (Android 11+) + Long-Press Suggestion to Forget Learned Word
 */
class FastImeService : InputMethodService(), KeyboardCanvasView.Listener {

    private lateinit var db: FastKeyboardDb
    private lateinit var prefs: ThemePrefs
    private lateinit var predictor: PredictionEngine
    private lateinit var panels: PanelsController

    private var rootContainer: LinearLayout? = null
    private var topBar: LinearLayout? = null
    private var suggestionRow: LinearLayout? = null
    private var autofillScroll: HorizontalScrollView? = null
    private var autofillRow: LinearLayout? = null
    private var hasActiveAutofill: Boolean = false
    private var inlineSearchSlot: FrameLayout? = null
    private var bodySlot: FrameLayout? = null
    private var bottomInsetSpacer: View? = null
    private var keyboardView: KeyboardCanvasView? = null
    private var activeOverlayPanel: View? = null

    private var leftClipBtn: TextView? = null
    private var rightSettingsBtn: TextView? = null

    private var activePanelType: PanelType = PanelType.KEYS
    private var inlineSearchMode: InlineSearchMode = InlineSearchMode.NONE
    private var inlineSearchHolder: PanelsController.InlineSearchHolder? = null
    private val inlineSearchQuery = StringBuilder()

    private var layoutMode: LayoutMode = LayoutMode.ALPHA
    private var shiftState: ShiftState = ShiftState.OFF
    private var lastShiftTapMs: Long = 0L
    private var lastDeletedUndo: String = ""
    private var lastNavInsetBottomPx: Int = 0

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
        predictor = PredictionEngine(this, db)
        panels = PanelsController(
            context = this,
            db = db,
            onCommitText = { text ->
                currentInputConnection?.commitText(text, 1)
                if (inlineSearchMode == InlineSearchMode.NONE) {
                    refreshSuggestions()
                }
            },
            onClosePanel = {
                exitInlineSearch()
                showPanel(PanelType.KEYS)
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

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            setBackgroundColor(theme.topBarBg)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(48)
            )
        }

        val clipBtn = makeTopIcon("📋") { togglePanel(PanelType.CLIPBOARD) }
        val sugRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        val afRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val afScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            addView(afRow)
        }
        val settingsBtn = makeTopIcon("⚙") { openSettings() }

        bar.addView(clipBtn)
        bar.addView(sugRow)
        bar.addView(afScroll)
        bar.addView(settingsBtn)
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
                borders = prefs.keyBorders,
                heightDp = prefs.keyHeightDp()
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
        suggestionRow = sugRow
        inlineSearchSlot = searchSlot
        bodySlot = slot
        bottomInsetSpacer = spacer
        keyboardView = kb
        leftClipBtn = clipBtn
        rightSettingsBtn = settingsBtn

        refreshSuggestions()
        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        shiftState = ShiftState.OFF
        layoutMode = LayoutMode.ALPHA
        lastDeletedUndo = ""
        clearAutofillStrip()
        exitInlineSearch()
        showPanel(PanelType.KEYS)
        applyCurrentTheme()
        predictor.reloadCachesAsync()
        captureCurrentClipboard()
        refreshSuggestions()
        rootContainer?.requestApplyInsets()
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
        clearAutofillStrip()
        exitInlineSearch()
        showPanel(PanelType.KEYS)
    }

    override fun onDestroy() {
        super.onDestroy()
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        keyboardView?.releaseBitmaps()
        predictor.close()
        db.close()
    }

    private fun computeBottomClearancePx(navInsetBottom: Int): Int {
        if (navInsetBottom > 0) lastNavInsetBottomPx = navInsetBottom
        if (isLandscape()) return 0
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
        topBar?.let { bar ->
            bar.setBackgroundColor(theme.topBarBg)
            val barH = dp(if (isLandscape()) 34 else 48)
            if (bar.layoutParams.height != barH) {
                bar.layoutParams.height = barH
                bar.requestLayout()
            }
        }
        bottomInsetSpacer?.let { sp ->
            sp.setBackgroundColor(theme.bgColor)
            val targetH = computeBottomClearancePx(lastNavInsetBottomPx)
            if (sp.layoutParams.height != targetH) {
                sp.layoutParams.height = targetH
                sp.requestLayout()
            }
        }
        leftClipBtn?.setTextColor(theme.keyFg)
        rightSettingsBtn?.setTextColor(theme.keyFg)
        keyboardView?.applyConfig(
            newTheme = theme,
            borders = prefs.keyBorders,
            heightDp = prefs.keyHeightDp()
        )
        keyboardView?.setKeyboardState(layoutMode, shiftState)
    }

    private fun makeTopIcon(symbol: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = symbol
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(prefs.currentTheme().keyFg)
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            setOnClickListener { onClick() }
        }
    }

    private fun togglePanel(target: PanelType) {
        exitInlineSearch()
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

    private fun startInlineSearch(mode: InlineSearchMode) {
        val searchSlot = inlineSearchSlot ?: return
        showPanel(PanelType.KEYS)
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
            ShiftState.SHIFTED -> if (now - lastShiftTapMs <= 340L) ShiftState.CAPS_LOCK else ShiftState.OFF
            ShiftState.OFF -> ShiftState.SHIFTED
        }
        lastShiftTapMs = now
        keyboardView?.setKeyboardState(layoutMode, shiftState)
    }

    override fun onShiftLongPress() {
        shiftState = if (shiftState == ShiftState.CAPS_LOCK) ShiftState.OFF else ShiftState.CAPS_LOCK
        keyboardView?.setKeyboardState(layoutMode, shiftState)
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

            KeyType.EMOJI -> togglePanel(PanelType.EMOJI)

            KeyType.BACKSPACE -> {
                performBackspace()
            }

            KeyType.SPACE -> {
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
                val info = currentInputEditorInfo
                val isMultiLine = info != null && (info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
                val noEnterAction = info != null && (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
                val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE

                if (!isMultiLine && !noEnterAction &&
                    action != EditorInfo.IME_ACTION_NONE &&
                    action != EditorInfo.IME_ACTION_UNSPECIFIED
                ) {
                    val handled = if (info != null && info.actionId != 0) {
                        ic.performEditorAction(info.actionId)
                    } else {
                        ic.performEditorAction(action)
                    }
                    if (!handled) {
                        sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                    }
                } else {
                    // Real KEYCODE_ENTER works reliably on EditText, Instagram/Facebook, WebViews & React Native
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                }
                refreshSuggestions()
            }

            KeyType.CHAR -> {
                lastDeletedUndo = ""
                ic.commitText(key.output, 1)
                // Release single-shot SHIFT; keep CAPS_LOCK active until Shift is pressed again
                if (shiftState == ShiftState.SHIFTED) {
                    shiftState = ShiftState.OFF
                    keyboardView?.setKeyboardState(layoutMode, shiftState)
                }
                refreshSuggestions()
            }
        }
    }

    private fun performBackspace() {
        val ic = currentInputConnection ?: return
        val selected = try {
            ic.getSelectedText(0)
        } catch (_: Throwable) {
            null
        }
        lastDeletedUndo = if (!selected.isNullOrEmpty()) selected.toString() else ""
        // Hardware KEYCODE_DEL reliably deletes both highlighted selections (Instagram/Facebook/WebView/EditText)
        // and single characters/emojis before the cursor
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        refreshSuggestions()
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
        val selected = try {
            ic.getSelectedText(0)
        } catch (_: Throwable) {
            null
        }
        if (!selected.isNullOrEmpty()) {
            lastDeletedUndo = selected.toString()
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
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
        performBackspace()
    }

    // ---------- CENTERED LARGE SUGGESTIONS + DYNAMIC HIT-BOX ----------

    private fun readWordContext(): Pair<String, String?> {
        val ic = currentInputConnection ?: return "" to null
        val before = ic.getTextBeforeCursor(80, 0)?.toString() ?: return "" to null
        if (before.isEmpty()) return "" to null

        if (before.last().isWhitespace()) {
            val tokens = before.trimEnd().split(Regex("\\s+"))
            val prev = tokens.lastOrNull()?.trim(',', '.', '!', '?', ';', ':', '"', '\'', '(', ')')?.takeIf { it.isNotEmpty() }
            return "" to prev
        } else {
            val tokens = before.split(Regex("\\s+"))
            val curr = tokens.lastOrNull().orEmpty()
            val prev = if (tokens.size >= 2) {
                tokens[tokens.size - 2].trim(',', '.', '!', '?', ';', ':', '"', '\'', '(', ')').takeIf { it.isNotEmpty() }
            } else null
            return curr to prev
        }
    }

    private fun refreshSuggestions() {
        val row = suggestionRow ?: return
        val theme = prefs.currentTheme()
        val (curr, prev) = readWordContext()

        // Update invisible Dynamic Hit-Box bitmask (4 bytes)
        keyboardView?.setLikelyNextCharMask(predictor.likelyNextCharMask(curr))

        val items = predictor.suggest(curr, prev, lastDeletedUndo.ifEmpty { null }, limit = 3)

        row.removeAllViews()
        if (items.isEmpty()) return

        val ordered = if (items.size == 3) listOf(items[1], items[0], items[2]) else items
        val primaryIdx = if (items.size == 3) 1 else 0

        for ((idx, item) in ordered.withIndex()) {
            val isPrimary = idx == primaryIdx
            val chip = TextView(this).apply {
                text = item.display
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(theme.chipFg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isPrimary) 16f else 15f)
                paint.isFakeBoldText = isPrimary
                setPadding(dp(8), dp(6), dp(8), dp(6))
                background = GradientDrawable().apply {
                    setColor(if (isPrimary) theme.keyBg else theme.chipBg)
                    cornerRadius = dp(8).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    1f
                ).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                }
                setOnClickListener { applySuggestion(item, curr, prev) }
                if (!item.isUndo && !item.isShortcut) {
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
        val textToInsert = if (shiftState == ShiftState.CAPS_LOCK && !item.isShortcut) {
            item.insertText.uppercase()
        } else {
            item.insertText
        }
        ic.commitText(textToInsert, 1)
        if (!item.isShortcut) {
            predictor.learnWordAsync(item.insertText.trim(), prevWord)
        }
        refreshSuggestions()
    }

    // ---------- GOOGLE INLINE AUTOFILL (ANDROID 11+ / API 30+) ----------

    private fun clearAutofillStrip() {
        hasActiveAutofill = false
        autofillRow?.removeAllViews()
        autofillScroll?.visibility = View.GONE
        suggestionRow?.visibility = View.VISIBLE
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
        suggestionRow?.visibility = View.GONE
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
