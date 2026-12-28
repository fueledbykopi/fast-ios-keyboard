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

    const val ID_IOS26_LIQUID_DARK = "ios26_dark"
    const val ID_IOS26_OBSIDIAN = "ios26_obsidian"
    const val ID_IOS26_TITANIUM = "ios26_titanium"
    const val ID_IOS26_MIDNIGHT = "ios26_midnight"
    const val ID_IOS26_VELVET = "ios26_velvet"
    const val ID_IOS_DARK = "ios_dark"
    const val ID_FAST_BLACK = "fast_black"
    const val ID_FAST_DARK = "fast_dark"
    const val ID_CARBON_STEALTH = "carbon_stealth"
    const val ID_MOCHA_ESPRESSO = "mocha_espresso"
    const val ID_CYBER_EMERALD = "cyber_emerald"

    val presets: List<KeyboardTheme> = listOf(
        // --- LATEST iOS 26 INSPIRED DARK / BLACK THEMES ---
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
        KeyboardTheme(
            id = ID_IOS26_TITANIUM,
            name = "iOS 26 Titanium Graphite",
            isFastMode = false,
            bgColor = Color.parseColor("#161618"),
            bgGradientEnd = Color.parseColor("#0E0E10"),
            topBarBg = Color.parseColor("#1A1A1D"),
            topBarDivider = Color.parseColor("#1AFFFFFF"),
            keyBg = Color.parseColor("#2D2D31"),
            keyFg = Color.parseColor("#F5F5F7"),
            keyPressedBg = Color.parseColor("#44444A"),
            actionKeyBg = Color.parseColor("#1F1F22"),
            actionKeyFg = Color.parseColor("#C7C7CC"),
            enterKeyBg = Color.parseColor("#0A84FF"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#A0000000"),
            popupBg = Color.parseColor("#3E3E44"),
            popupFg = Color.parseColor("#FFFFFF"),
            chipBg = Color.parseColor("#16FFFFFF"),
            chipFg = Color.parseColor("#F5F5F7"),
            cornerRadiusDp = 8.5f,
            keyStrokeColor = Color.parseColor("#22FFFFFF"),
            enterCornerRadiusDp = 18f
        ),
        KeyboardTheme(
            id = ID_IOS26_MIDNIGHT,
            name = "iOS 26 Midnight Indigo",
            isFastMode = false,
            bgColor = Color.parseColor("#10141F"),
            bgGradientEnd = Color.parseColor("#0A0D15"),
            topBarBg = Color.parseColor("#131826"),
            topBarDivider = Color.parseColor("#18A5C8FF"),
            keyBg = Color.parseColor("#22283A"),
            keyFg = Color.parseColor("#F4F7FF"),
            keyPressedBg = Color.parseColor("#353F5A"),
            actionKeyBg = Color.parseColor("#171C2B"),
            actionKeyFg = Color.parseColor("#B8C7E8"),
            enterKeyBg = Color.parseColor("#0A84FF"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#A8000000"),
            popupBg = Color.parseColor("#2E374F"),
            popupFg = Color.parseColor("#FFFFFF"),
            chipBg = Color.parseColor("#1A5EA0FF"),
            chipFg = Color.parseColor("#F4F7FF"),
            cornerRadiusDp = 8.5f,
            keyStrokeColor = Color.parseColor("#24A5C8FF"),
            enterCornerRadiusDp = 18f
        ),
        KeyboardTheme(
            id = ID_IOS26_VELVET,
            name = "iOS 26 Deep Plum Dark",
            isFastMode = false,
            bgColor = Color.parseColor("#15111B"),
            bgGradientEnd = Color.parseColor("#0D0A12"),
            topBarBg = Color.parseColor("#191421"),
            topBarDivider = Color.parseColor("#1AC4B5FD"),
            keyBg = Color.parseColor("#292233"),
            keyFg = Color.parseColor("#F6F3FF"),
            keyPressedBg = Color.parseColor("#3E344E"),
            actionKeyBg = Color.parseColor("#1C1724"),
            actionKeyFg = Color.parseColor("#D5C8F5"),
            enterKeyBg = Color.parseColor("#7C5CFF"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#A4000000"),
            popupBg = Color.parseColor("#382E47"),
            popupFg = Color.parseColor("#FFFFFF"),
            chipBg = Color.parseColor("#1E7C5CFF"),
            chipFg = Color.parseColor("#F6F3FF"),
            cornerRadiusDp = 8.5f,
            keyStrokeColor = Color.parseColor("#24C4B5FD"),
            enterCornerRadiusDp = 18f
        ),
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
        // --- ULTRA-FAST DARK / BLACK THEMES (RGB_565, ZERO SHADOW/POPUP) ---
        KeyboardTheme(
            id = ID_FAST_BLACK,
            name = "⚡ Fast Pitch Black (OLED Ultra RAM)",
            isFastMode = true,
            bgColor = Color.parseColor("#000000"),
            topBarBg = Color.parseColor("#000000"),
            topBarDivider = Color.parseColor("#16FFFFFF"),
            keyBg = Color.parseColor("#16181D"),
            keyFg = Color.parseColor("#F2F2F7"),
            keyPressedBg = Color.parseColor("#2C303A"),
            actionKeyBg = Color.parseColor("#0E1014"),
            actionKeyFg = Color.parseColor("#A1A8B8"),
            enterKeyBg = Color.parseColor("#0A84FF"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.TRANSPARENT,
            popupBg = Color.TRANSPARENT,
            popupFg = Color.TRANSPARENT,
            chipBg = Color.parseColor("#16181D"),
            chipFg = Color.parseColor("#F2F2F7"),
            cornerRadiusDp = 6f,
            enterCornerRadiusDp = 16f
        ),
        KeyboardTheme(
            id = ID_FAST_DARK,
            name = "⚡ Fast Dark (Ultra RAM)",
            isFastMode = true,
            bgColor = Color.parseColor("#0F1115"),
            topBarBg = Color.parseColor("#0F1115"),
            topBarDivider = Color.parseColor("#14FFFFFF"),
            keyBg = Color.parseColor("#1D2129"),
            keyFg = Color.parseColor("#ECEFF4"),
            keyPressedBg = Color.parseColor("#323946"),
            actionKeyBg = Color.parseColor("#161920"),
            actionKeyFg = Color.parseColor("#A3B0C2"),
            enterKeyBg = Color.parseColor("#2563EB"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.TRANSPARENT,
            popupBg = Color.TRANSPARENT,
            popupFg = Color.TRANSPARENT,
            chipBg = Color.parseColor("#1D2129"),
            chipFg = Color.parseColor("#ECEFF4"),
            cornerRadiusDp = 5f
        ),
        // --- SIGNATURE DARK ACCENT THEMES ---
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
        ),
        KeyboardTheme(
            id = ID_MOCHA_ESPRESSO,
            name = "Mocha Espresso (Warm Dark)",
            isFastMode = false,
            bgColor = Color.parseColor("#1F1917"),
            bgGradientEnd = Color.parseColor("#161210"),
            topBarBg = Color.parseColor("#241D1A"),
            topBarDivider = Color.parseColor("#16FFEBD7"),
            keyBg = Color.parseColor("#322925"),
            keyFg = Color.parseColor("#F5ECE4"),
            keyPressedBg = Color.parseColor("#473B35"),
            actionKeyBg = Color.parseColor("#261F1C"),
            actionKeyFg = Color.parseColor("#DECBB9"),
            enterKeyBg = Color.parseColor("#D9822B"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#A4000000"),
            popupBg = Color.parseColor("#453933"),
            popupFg = Color.parseColor("#F5ECE4"),
            chipBg = Color.parseColor("#16FFEBD7"),
            chipFg = Color.parseColor("#F5ECE4"),
            cornerRadiusDp = 8f,
            keyStrokeColor = Color.parseColor("#18FFDCBE"),
            enterCornerRadiusDp = 9f
        ),
        KeyboardTheme(
            id = ID_CYBER_EMERALD,
            name = "Cyber Emerald (Dark)",
            isFastMode = false,
            bgColor = Color.parseColor("#0B1110"),
            topBarBg = Color.parseColor("#0E1615"),
            topBarDivider = Color.parseColor("#2210B981"),
            keyBg = Color.parseColor("#14201E"),
            keyFg = Color.parseColor("#ECFDF5"),
            keyPressedBg = Color.parseColor("#1F3330"),
            actionKeyBg = Color.parseColor("#0F1917"),
            actionKeyFg = Color.parseColor("#A7F3D0"),
            enterKeyBg = Color.parseColor("#10B981"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.TRANSPARENT,
            popupBg = Color.parseColor("#1A2D2A"),
            popupFg = Color.parseColor("#ECFDF5"),
            chipBg = Color.parseColor("#2010B981"),
            chipFg = Color.parseColor("#ECFDF5"),
            cornerRadiusDp = 7f,
            keyStrokeColor = Color.parseColor("#3810B981")
        )
    )

    fun byId(id: String): KeyboardTheme = presets.firstOrNull { it.id == id } ?: presets.first()
}

class ThemePrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("fast_ios_kb_prefs", Context.MODE_PRIVATE)

    var themeId: String
        get() = prefs.getString("theme_id", ThemePresets.ID_IOS26_LIQUID_DARK) ?: ThemePresets.ID_IOS26_LIQUID_DARK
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

    var enableSpatialDecoder: Boolean
        get() = prefs.getBoolean("enable_spatial_decoder", true)
        set(value) = prefs.edit().putBoolean("enable_spatial_decoder", value).apply()

    var enableDynamicHitbox: Boolean
        get() = prefs.getBoolean("enable_dynamic_hitbox", true)
        set(value) = prefs.edit().putBoolean("enable_dynamic_hitbox", value).apply()

    var enableContextPrediction: Boolean
        get() = prefs.getBoolean("enable_context_prediction", true)
        set(value) = prefs.edit().putBoolean("enable_context_prediction", value).apply()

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
        .put("enable_spatial_decoder", enableSpatialDecoder)
        .put("enable_dynamic_hitbox", enableDynamicHitbox)
        .put("enable_context_prediction", enableContextPrediction)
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
        if (obj.has("enable_spatial_decoder")) enableSpatialDecoder = obj.getBoolean("enable_spatial_decoder")
        if (obj.has("enable_dynamic_hitbox")) enableDynamicHitbox = obj.getBoolean("enable_dynamic_hitbox")
        if (obj.has("enable_context_prediction")) enableContextPrediction = obj.getBoolean("enable_context_prediction")
        if (obj.has("enable_selection_repair")) enableSelectionRepair = obj.getBoolean("enable_selection_repair")
        if (obj.has("enable_self_learning")) enableSelfLearning = obj.getBoolean("enable_self_learning")
        if (obj.has("enable_caps_lock_hold")) enableCapsLockHold = obj.getBoolean("enable_caps_lock_hold")
        if (obj.has("enable_clipboard_capture")) enableClipboardCapture = obj.getBoolean("enable_clipboard_capture")
        if (obj.has("enable_inline_autofill")) enableInlineAutofill = obj.getBoolean("enable_inline_autofill")
    }
}
