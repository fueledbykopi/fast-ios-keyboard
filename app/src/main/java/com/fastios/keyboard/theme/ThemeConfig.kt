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

    const val ID_IOS26_DARK = "ios26_dark"
    const val ID_IOS26_LIGHT = "ios26_light"
    const val ID_IOS_LIGHT = "ios_light"
    const val ID_IOS_DARK = "ios_dark"
    const val ID_FAST_DARK = "fast_dark"
    const val ID_FAST_LIGHT = "fast_light"
    const val ID_CARBON_STEALTH = "carbon_stealth"
    const val ID_NORDIC_PAPER = "nordic_paper"
    const val ID_TOKYO_MIDNIGHT = "tokyo_midnight"
    const val ID_MATCHA_ZEN = "matcha_zen"
    const val ID_MOCHA_ESPRESSO = "mocha_espresso"
    const val ID_SAKURA_MIST = "sakura_mist"
    const val ID_CYBER_EMERALD = "cyber_emerald"
    const val ID_NAVY = "midnight_navy"
    const val ID_GRAD_OCEAN = "grad_ocean"
    const val ID_GRAD_SUNSET = "grad_sunset"

    val presets: List<KeyboardTheme> = listOf(
        // --- NEW FLAGSHIP THEMES (9 new themes, no Minimalist Borderless) ---
        KeyboardTheme(
            id = ID_IOS26_DARK,
            name = "iOS 26 Frosted Dark",
            isFastMode = false,
            bgColor = Color.parseColor("#1E1F24"),
            bgGradientEnd = Color.parseColor("#141519"),
            topBarBg = Color.parseColor("#22232A"),
            topBarDivider = Color.parseColor("#18FFFFFF"),
            keyBg = Color.parseColor("#3A3C45"),
            keyFg = Color.parseColor("#FFFFFF"),
            keyPressedBg = Color.parseColor("#525563"),
            actionKeyBg = Color.parseColor("#272930"),
            actionKeyFg = Color.parseColor("#FFFFFF"),
            enterKeyBg = Color.parseColor("#0A84FF"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#A6000000"),
            popupBg = Color.parseColor("#4C4F5C"),
            popupFg = Color.parseColor("#FFFFFF"),
            chipBg = Color.parseColor("#18FFFFFF"),
            chipFg = Color.parseColor("#FFFFFF"),
            cornerRadiusDp = 8f,
            keyStrokeColor = Color.parseColor("#28FFFFFF"),
            enterCornerRadiusDp = 18f
        ),
        KeyboardTheme(
            id = ID_IOS26_LIGHT,
            name = "iOS 26 Frosted Light",
            isFastMode = false,
            bgColor = Color.parseColor("#DDE1E8"),
            bgGradientEnd = Color.parseColor("#CFD4DC"),
            topBarBg = Color.parseColor("#E4E7EE"),
            topBarDivider = Color.parseColor("#14000000"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyFg = Color.parseColor("#111318"),
            keyPressedBg = Color.parseColor("#E5E7EB"),
            actionKeyBg = Color.parseColor("#B7BDC8"),
            actionKeyFg = Color.parseColor("#111318"),
            enterKeyBg = Color.parseColor("#007AFF"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#48000000"),
            popupBg = Color.parseColor("#FFFFFF"),
            popupFg = Color.parseColor("#111318"),
            chipBg = Color.parseColor("#10000000"),
            chipFg = Color.parseColor("#111318"),
            cornerRadiusDp = 8f,
            keyStrokeColor = Color.parseColor("#CCFFFFFF"),
            enterCornerRadiusDp = 18f
        ),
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
            id = ID_NORDIC_PAPER,
            name = "Nordic Paper (Eye-Care)",
            isFastMode = false,
            bgColor = Color.parseColor("#EAE6DF"),
            topBarBg = Color.parseColor("#E3DED6"),
            topBarDivider = Color.parseColor("#12000000"),
            keyBg = Color.parseColor("#FAF8F4"),
            keyFg = Color.parseColor("#1F2328"),
            keyPressedBg = Color.parseColor("#E5E0D7"),
            actionKeyBg = Color.parseColor("#D8D2C8"),
            actionKeyFg = Color.parseColor("#1F2328"),
            enterKeyBg = Color.parseColor("#2F6FED"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#34000000"),
            popupBg = Color.parseColor("#FFFFFF"),
            popupFg = Color.parseColor("#1F2328"),
            chipBg = Color.parseColor("#10000000"),
            chipFg = Color.parseColor("#1F2328"),
            cornerRadiusDp = 8f
        ),
        KeyboardTheme(
            id = ID_TOKYO_MIDNIGHT,
            name = "Tokyo Midnight",
            isFastMode = false,
            bgColor = Color.parseColor("#161829"),
            bgGradientEnd = Color.parseColor("#101220"),
            topBarBg = Color.parseColor("#181B2E"),
            topBarDivider = Color.parseColor("#14FFFFFF"),
            keyBg = Color.parseColor("#232740"),
            keyFg = Color.parseColor("#EEF2FF"),
            keyPressedBg = Color.parseColor("#353B5E"),
            actionKeyBg = Color.parseColor("#1A1D32"),
            actionKeyFg = Color.parseColor("#C7D2FE"),
            enterKeyBg = Color.parseColor("#7C5CFF"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#88000000"),
            popupBg = Color.parseColor("#313659"),
            popupFg = Color.parseColor("#FFFFFF"),
            chipBg = Color.parseColor("#227C5CFF"),
            chipFg = Color.parseColor("#EEF2FF"),
            cornerRadiusDp = 9f,
            keyStrokeColor = Color.parseColor("#248B5CF6"),
            enterCornerRadiusDp = 10f
        ),
        KeyboardTheme(
            id = ID_MATCHA_ZEN,
            name = "Matcha Zen",
            isFastMode = false,
            bgColor = Color.parseColor("#DFE8DF"),
            topBarBg = Color.parseColor("#D7E2D7"),
            topBarDivider = Color.parseColor("#10000000"),
            keyBg = Color.parseColor("#F6FAF6"),
            keyFg = Color.parseColor("#18291E"),
            keyPressedBg = Color.parseColor("#D4E3D4"),
            actionKeyBg = Color.parseColor("#C5D6C5"),
            actionKeyFg = Color.parseColor("#18291E"),
            enterKeyBg = Color.parseColor("#2B6E47"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#2E18291E"),
            popupBg = Color.parseColor("#FFFFFF"),
            popupFg = Color.parseColor("#18291E"),
            chipBg = Color.parseColor("#142B6E47"),
            chipFg = Color.parseColor("#18291E"),
            cornerRadiusDp = 9f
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
            id = ID_SAKURA_MIST,
            name = "Sakura Mist",
            isFastMode = false,
            bgColor = Color.parseColor("#F2E4E9"),
            topBarBg = Color.parseColor("#EFE0E5"),
            topBarDivider = Color.parseColor("#14821E41"),
            keyBg = Color.parseColor("#FFFBFD"),
            keyFg = Color.parseColor("#381523"),
            keyPressedBg = Color.parseColor("#EDD2DC"),
            actionKeyBg = Color.parseColor("#E1C5CF"),
            actionKeyFg = Color.parseColor("#381523"),
            enterKeyBg = Color.parseColor("#C93B6B"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#32381523"),
            popupBg = Color.parseColor("#FFFFFF"),
            popupFg = Color.parseColor("#381523"),
            chipBg = Color.parseColor("#14C93B6B"),
            chipFg = Color.parseColor("#381523"),
            cornerRadiusDp = 9f
        ),
        KeyboardTheme(
            id = ID_CYBER_EMERALD,
            name = "Cyber Emerald",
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
        ),
        // --- CLASSIC iOS & FAST THEMES ---
        KeyboardTheme(
            id = ID_IOS_LIGHT,
            name = "iOS Light",
            isFastMode = false,
            bgColor = Color.parseColor("#D1D4D9"),
            topBarBg = Color.parseColor("#D8DBE0"),
            topBarDivider = Color.parseColor("#18000000"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyFg = Color.parseColor("#111111"),
            keyPressedBg = Color.parseColor("#E5E7EB"),
            actionKeyBg = Color.parseColor("#AEB4BE"),
            actionKeyFg = Color.parseColor("#111111"),
            enterKeyBg = Color.parseColor("#007AFF"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#58000000"),
            popupBg = Color.parseColor("#FFFFFF"),
            popupFg = Color.parseColor("#111111"),
            chipBg = Color.parseColor("#14000000"),
            chipFg = Color.parseColor("#111111")
        ),
        KeyboardTheme(
            id = ID_IOS_DARK,
            name = "iOS Dark",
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
        KeyboardTheme(
            id = ID_FAST_LIGHT,
            name = "⚡ Fast Light (Ultra RAM)",
            isFastMode = true,
            bgColor = Color.parseColor("#ECEEF2"),
            topBarBg = Color.parseColor("#ECEEF2"),
            topBarDivider = Color.parseColor("#12000000"),
            keyBg = Color.parseColor("#FFFFFF"),
            keyFg = Color.parseColor("#14171F"),
            keyPressedBg = Color.parseColor("#D5DAE3"),
            actionKeyBg = Color.parseColor("#DDE1E9"),
            actionKeyFg = Color.parseColor("#2D3443"),
            enterKeyBg = Color.parseColor("#007AFF"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.TRANSPARENT,
            popupBg = Color.TRANSPARENT,
            popupFg = Color.TRANSPARENT,
            chipBg = Color.parseColor("#FFFFFF"),
            chipFg = Color.parseColor("#14171F"),
            cornerRadiusDp = 5f
        ),
        KeyboardTheme(
            id = ID_NAVY,
            name = "Midnight Navy",
            isFastMode = false,
            bgColor = Color.parseColor("#162032"),
            topBarBg = Color.parseColor("#1B273D"),
            topBarDivider = Color.parseColor("#18FFFFFF"),
            keyBg = Color.parseColor("#26354E"),
            keyFg = Color.parseColor("#F8FAFC"),
            keyPressedBg = Color.parseColor("#364A6B"),
            actionKeyBg = Color.parseColor("#1E2A40"),
            actionKeyFg = Color.parseColor("#CBD5E1"),
            enterKeyBg = Color.parseColor("#3B82F6"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#70000000"),
            popupBg = Color.parseColor("#334155"),
            popupFg = Color.parseColor("#FFFFFF"),
            chipBg = Color.parseColor("#22FFFFFF"),
            chipFg = Color.parseColor("#F8FAFC")
        ),
        KeyboardTheme(
            id = ID_GRAD_OCEAN,
            name = "Gradient Ocean",
            isFastMode = false,
            bgColor = Color.parseColor("#0F2027"),
            bgGradientEnd = Color.parseColor("#2C5364"),
            topBarBg = Color.parseColor("#38000000"),
            topBarDivider = Color.parseColor("#1CFFFFFF"),
            keyBg = Color.parseColor("#2CFFFFFF"),
            keyFg = Color.parseColor("#FFFFFF"),
            keyPressedBg = Color.parseColor("#4CFFFFFF"),
            actionKeyBg = Color.parseColor("#44000000"),
            actionKeyFg = Color.parseColor("#E2E8F0"),
            enterKeyBg = Color.parseColor("#0EA5E9"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#55000000"),
            popupBg = Color.parseColor("#1E293B"),
            popupFg = Color.parseColor("#FFFFFF"),
            chipBg = Color.parseColor("#28FFFFFF"),
            chipFg = Color.parseColor("#FFFFFF")
        ),
        KeyboardTheme(
            id = ID_GRAD_SUNSET,
            name = "Gradient Sunset",
            isFastMode = false,
            bgColor = Color.parseColor("#2B1055"),
            bgGradientEnd = Color.parseColor("#C06C84"),
            topBarBg = Color.parseColor("#38000000"),
            topBarDivider = Color.parseColor("#1CFFFFFF"),
            keyBg = Color.parseColor("#30FFFFFF"),
            keyFg = Color.parseColor("#FFFFFF"),
            keyPressedBg = Color.parseColor("#50FFFFFF"),
            actionKeyBg = Color.parseColor("#44000000"),
            actionKeyFg = Color.parseColor("#FDE8F0"),
            enterKeyBg = Color.parseColor("#EC4899"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#55000000"),
            popupBg = Color.parseColor("#4A1D66"),
            popupFg = Color.parseColor("#FFFFFF"),
            chipBg = Color.parseColor("#28FFFFFF"),
            chipFg = Color.parseColor("#FFFFFF")
        )
    )

    fun byId(id: String): KeyboardTheme = presets.firstOrNull { it.id == id } ?: presets.first()
}

class ThemePrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("fast_ios_kb_prefs", Context.MODE_PRIVATE)

    var themeId: String
        get() = prefs.getString("theme_id", ThemePresets.ID_IOS26_DARK) ?: ThemePresets.ID_IOS26_DARK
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

    // --- INDIVIDUAL FEATURE ENABLE / DISABLE TOGGLES ---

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
    }
}
