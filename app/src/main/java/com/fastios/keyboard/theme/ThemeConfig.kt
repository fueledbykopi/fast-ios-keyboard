package com.fastios.keyboard.theme

import android.content.Context
import android.graphics.Color
import org.json.JSONObject

enum class KeyLayoutStyle(val id: String, val label: String) {
    CLASSIC("classic", "Gboard US Classic (4 Baris)"),
    NUMBER_ROW("number_row", "Gboard US + Baris Angka (5 Baris)"),
    WIDE_SPACE("wide_space", "Anti-Typo Wide Space (Spasi 4.6)"),
    SOFT_PILL("soft_pill", "Soft Pill Wide-Surface (Radius 11dp)");

    companion object {
        fun fromId(id: String?): KeyLayoutStyle = entries.firstOrNull { it.id == id } ?: CLASSIC
    }
}

enum class SuggestionMode(val id: String, val label: String, val count: Int) {
    COUNT_3("3", "3 Kata (Fixed)", 3),
    COUNT_4("4", "4 Kata (Fixed)", 4),
    COUNT_5_SCROLL("5_scroll", "5 Kata (Scroll 1 Baris)", 5),
    COUNT_6_COMPACT("6_compact", "6 Kata (1 Baris Kecil, Tanpa Scroll)", 6),
    COUNT_6_SCROLL("6_scroll", "6 Kata (Scroll 1 Baris)", 6),
    COUNT_6_TWO_ROWS("6_two_rows", "6 Kata (2 Baris × 3)", 6);

    companion object {
        fun fromId(id: String?): SuggestionMode = entries.firstOrNull { it.id == id } ?: COUNT_4
    }
}

data class KeyboardTheme(
    val id: String,
    val name: String,
    val isFastMode: Boolean,
    val bgColor: Int,
    val bgGradientEnd: Int? = null,
    val topBarBg: Int,
    val topBarDivider: Int,
    val keyBg: Int,
    val keyFg: Int,
    val keyPressedBg: Int,
    val actionKeyBg: Int,
    val actionKeyFg: Int,
    val enterKeyBg: Int,
    val enterKeyFg: Int,
    val keyShadowColor: Int,
    val popupBg: Int,
    val popupFg: Int,
    val chipBg: Int,
    val chipFg: Int,
    val cornerRadiusDp: Float = 6f,
    val keyStrokeColor: Int = Color.TRANSPARENT,
    val enterCornerRadiusDp: Float = cornerRadiusDp
)

object ThemePresets {

    const val ID_IOS26_OBSIDIAN = "ios26_obsidian"
    const val ID_IOS26_LIQUID_DARK = "ios26_dark"
    const val ID_IOS_DARK = "ios_dark"
    const val ID_CARBON_STEALTH = "carbon_stealth"

    val presets: List<KeyboardTheme> = listOf(
        // 1. DEFAULT: iOS 26 Obsidian Black (OLED)
        KeyboardTheme(
            id = ID_IOS26_OBSIDIAN,
            name = "iOS 26 Obsidian Black (OLED)",
            isFastMode = false,
            bgColor = Color.parseColor("#000000"),
            topBarBg = Color.parseColor("#08080A"),
            topBarDivider = Color.parseColor("#18FFFFFF"),
            keyBg = Color.parseColor("#1C1C1E"),
            keyFg = Color.parseColor("#FFFFFF"),
            keyPressedBg = Color.parseColor("#323236"),
            actionKeyBg = Color.parseColor("#121214"),
            actionKeyFg = Color.parseColor("#D1D1D6"),
            enterKeyBg = Color.parseColor("#0A84FF"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.TRANSPARENT,
            popupBg = Color.parseColor("#2C2C2E"),
            popupFg = Color.parseColor("#FFFFFF"),
            chipBg = Color.parseColor("#161618"),
            chipFg = Color.parseColor("#F2F2F7"),
            cornerRadiusDp = 8.5f,
            keyStrokeColor = Color.parseColor("#24FFFFFF"),
            enterCornerRadiusDp = 18f
        ),
        // 2. iOS 26 Liquid Glass Dark
        KeyboardTheme(
            id = ID_IOS26_LIQUID_DARK,
            name = "iOS 26 Liquid Glass Dark",
            isFastMode = false,
            bgColor = Color.parseColor("#1B1C21"),
            bgGradientEnd = Color.parseColor("#111216"),
            topBarBg = Color.parseColor("#1E2026"),
            topBarDivider = Color.parseColor("#1AFFFFFF"),
            keyBg = Color.parseColor("#353740"),
            keyFg = Color.parseColor("#FFFFFF"),
            keyPressedBg = Color.parseColor("#4F5260"),
            actionKeyBg = Color.parseColor("#25272E"),
            actionKeyFg = Color.parseColor("#EBEBF5"),
            enterKeyBg = Color.parseColor("#0A84FF"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#B0000000"),
            popupBg = Color.parseColor("#4A4D5A"),
            popupFg = Color.parseColor("#FFFFFF"),
            chipBg = Color.parseColor("#1AFFFFFF"),
            chipFg = Color.parseColor("#FFFFFF"),
            cornerRadiusDp = 8.5f,
            keyStrokeColor = Color.parseColor("#2AFFFFFF"),
            enterCornerRadiusDp = 18f
        ),
        // 3. iOS Classic Dark
        KeyboardTheme(
            id = ID_IOS_DARK,
            name = "iOS Classic Dark",
            isFastMode = false,
            bgColor = Color.parseColor("#1C1C1E"),
            topBarBg = Color.parseColor("#242426"),
            topBarDivider = Color.parseColor("#18FFFFFF"),
            keyBg = Color.parseColor("#525255"),
            keyFg = Color.parseColor("#FFFFFF"),
            keyPressedBg = Color.parseColor("#6C6C70"),
            actionKeyBg = Color.parseColor("#363638"),
            actionKeyFg = Color.parseColor("#FFFFFF"),
            enterKeyBg = Color.parseColor("#0A84FF"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#B8000000"),
            popupBg = Color.parseColor("#636366"),
            popupFg = Color.parseColor("#FFFFFF"),
            chipBg = Color.parseColor("#1EFFFFFF"),
            chipFg = Color.parseColor("#F2F2F7")
        ),
        // 4. Carbon Stealth (AMOLED)
        KeyboardTheme(
            id = ID_CARBON_STEALTH,
            name = "Carbon Stealth (AMOLED)",
            isFastMode = false,
            bgColor = Color.parseColor("#000000"),
            topBarBg = Color.parseColor("#050608"),
            topBarDivider = Color.parseColor("#16FFFFFF"),
            keyBg = Color.parseColor("#101216"),
            keyFg = Color.parseColor("#F1F5F9"),
            keyPressedBg = Color.parseColor("#242933"),
            actionKeyBg = Color.parseColor("#0A0B0E"),
            actionKeyFg = Color.parseColor("#CBD5E1"),
            enterKeyBg = Color.parseColor("#0A84FF"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.TRANSPARENT,
            popupBg = Color.parseColor("#1E222B"),
            popupFg = Color.parseColor("#FFFFFF"),
            chipBg = Color.parseColor("#101216"),
            chipFg = Color.parseColor("#F1F5F9"),
            cornerRadiusDp = 7f,
            keyStrokeColor = Color.parseColor("#FF262A33")
        )
    )

    fun byId(id: String): KeyboardTheme = presets.firstOrNull { it.id == id } ?: presets.first()
}

class ThemePrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("fast_ios_kb_prefs", Context.MODE_PRIVATE)

    var themeId: String
        get() = prefs.getString("theme_id", ThemePresets.ID_IOS26_OBSIDIAN) ?: ThemePresets.ID_IOS26_OBSIDIAN
        set(value) = prefs.edit().putString("theme_id", value).apply()

    var keyLayoutStyle: KeyLayoutStyle
        get() = KeyLayoutStyle.fromId(prefs.getString("key_layout_style", KeyLayoutStyle.CLASSIC.id))
        set(value) = prefs.edit().putString("key_layout_style", value.id).apply()

    var suggestionMode: SuggestionMode
        get() = SuggestionMode.fromId(prefs.getString("suggestion_mode", SuggestionMode.COUNT_4.id))
        set(value) = prefs.edit().putString("suggestion_mode", value.id).apply()

    var keyBorders: Boolean
        get() = prefs.getBoolean("key_borders", true)
        set(value) = prefs.edit().putBoolean("key_borders", value).apply()

    var heightLevel: Int
        get() = prefs.getInt("height_level", 3).coerceIn(1, 5)
        set(value) = prefs.edit().putInt("height_level", value.coerceIn(1, 5)).apply()

    var bottomPaddingDp: Int
        get() = prefs.getInt("bottom_padding_dp", 14).coerceIn(0, 40)
        set(value) = prefs.edit().putInt("bottom_padding_dp", value.coerceIn(0, 40)).apply()

    // --- INDIVIDUAL FEATURE ENABLE / DISABLE TOGGLES (ZERO-OVERHEAD WHEN OFF) ---

    var enableContextPrediction: Boolean
        get() = prefs.getBoolean("enable_context_prediction", true)
        set(value) = prefs.edit().putBoolean("enable_context_prediction", value).apply()

    var enableNeuralLm: Boolean
        get() = prefs.getBoolean("enable_neural_lm", true)
        set(value) = prefs.edit().putBoolean("enable_neural_lm", value).apply()

    var enableSelectionRepair: Boolean
        get() = prefs.getBoolean("enable_selection_repair", true)
        set(value) = prefs.edit().putBoolean("enable_selection_repair", value).apply()

    var enableSelfLearning: Boolean
        get() = prefs.getBoolean("enable_self_learning", true)
        set(value) = prefs.edit().putBoolean("enable_self_learning", value).apply()

    var enableCapsLockHold: Boolean
        get() = prefs.getBoolean("enable_caps_lock_hold", true)
        set(value) = prefs.edit().putBoolean("enable_caps_lock_hold", value).apply()

    var enableClipboardCapture: Boolean
        get() = prefs.getBoolean("enable_clipboard_capture", true)
        set(value) = prefs.edit().putBoolean("enable_clipboard_capture", value).apply()

    var enableInlineAutofill: Boolean
        get() = prefs.getBoolean("enable_inline_autofill", true)
        set(value) = prefs.edit().putBoolean("enable_inline_autofill", value).apply()

    fun currentTheme(): KeyboardTheme = ThemePresets.byId(themeId)

    fun keyHeightDp(): Float = when (heightLevel) {
        1 -> 40f
        2 -> 44f
        3 -> 48f
        4 -> 53f
        else -> 58f
    }

    fun toJson(): JSONObject = JSONObject()
        .put("theme_id", themeId)
        .put("key_layout_style", keyLayoutStyle.id)
        .put("suggestion_mode", suggestionMode.id)
        .put("key_borders", keyBorders)
        .put("height_level", heightLevel)
        .put("bottom_padding_dp", bottomPaddingDp)
        .put("enable_context_prediction", enableContextPrediction)
        .put("enable_neural_lm", enableNeuralLm)
        .put("enable_selection_repair", enableSelectionRepair)
        .put("enable_self_learning", enableSelfLearning)
        .put("enable_caps_lock_hold", enableCapsLockHold)
        .put("enable_clipboard_capture", enableClipboardCapture)
        .put("enable_inline_autofill", enableInlineAutofill)

    fun applyJson(obj: JSONObject?) {
        if (obj == null) return
        if (obj.has("theme_id")) themeId = obj.getString("theme_id")
        if (obj.has("key_layout_style")) keyLayoutStyle = KeyLayoutStyle.fromId(obj.getString("key_layout_style"))
        if (obj.has("suggestion_mode")) suggestionMode = SuggestionMode.fromId(obj.getString("suggestion_mode"))
        if (obj.has("key_borders")) keyBorders = obj.getBoolean("key_borders")
        if (obj.has("height_level")) heightLevel = obj.getInt("height_level")
        if (obj.has("bottom_padding_dp")) bottomPaddingDp = obj.getInt("bottom_padding_dp")
        if (obj.has("enable_context_prediction")) enableContextPrediction = obj.getBoolean("enable_context_prediction")
        if (obj.has("enable_neural_lm")) enableNeuralLm = obj.getBoolean("enable_neural_lm")
        if (obj.has("enable_selection_repair")) enableSelectionRepair = obj.getBoolean("enable_selection_repair")
        if (obj.has("enable_self_learning")) enableSelfLearning = obj.getBoolean("enable_self_learning")
        if (obj.has("enable_caps_lock_hold")) enableCapsLockHold = obj.getBoolean("enable_caps_lock_hold")
        if (obj.has("enable_clipboard_capture")) enableClipboardCapture = obj.getBoolean("enable_clipboard_capture")
        if (obj.has("enable_inline_autofill")) enableInlineAutofill = obj.getBoolean("enable_inline_autofill")
    }
}
