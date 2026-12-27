package com.fastios.keyboard.theme

import android.content.Context
import android.graphics.Color
import org.json.JSONObject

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
    val cornerRadiusDp: Float = 6f
)

object ThemePresets {

    const val ID_IOS_LIGHT = "ios_light"
    const val ID_IOS_DARK = "ios_dark"
    const val ID_FAST_DARK = "fast_dark"
    const val ID_FAST_LIGHT = "fast_light"
    const val ID_AMOLED = "amoled_black"
    const val ID_NAVY = "midnight_navy"
    const val ID_SAGE = "material_sage"
    const val ID_BLUE = "dynamic_blue"
    const val ID_ROSE = "soft_rose"
    const val ID_GRAD_OCEAN = "grad_ocean"
    const val ID_GRAD_SUNSET = "grad_sunset"
    const val ID_CUSTOM_IMAGE = "custom_image"

    val presets: List<KeyboardTheme> = listOf(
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
            name = "Fast Dark (Ultra RAM)",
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
            name = "Fast Light (Ultra RAM)",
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
            id = ID_AMOLED,
            name = "AMOLED Black",
            isFastMode = false,
            bgColor = Color.parseColor("#000000"),
            topBarBg = Color.parseColor("#000000"),
            topBarDivider = Color.parseColor("#18FFFFFF"),
            keyBg = Color.parseColor("#1C1C1E"),
            keyFg = Color.parseColor("#FFFFFF"),
            keyPressedBg = Color.parseColor("#323236"),
            actionKeyBg = Color.parseColor("#141416"),
            actionKeyFg = Color.parseColor("#D1D1D6"),
            enterKeyBg = Color.parseColor("#0A84FF"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.TRANSPARENT,
            popupBg = Color.parseColor("#2C2C2E"),
            popupFg = Color.parseColor("#FFFFFF"),
            chipBg = Color.parseColor("#1C1C1E"),
            chipFg = Color.parseColor("#FFFFFF")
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
            id = ID_SAGE,
            name = "Material Sage",
            isFastMode = false,
            bgColor = Color.parseColor("#DCE5DC"),
            topBarBg = Color.parseColor("#E3EBE3"),
            topBarDivider = Color.parseColor("#12000000"),
            keyBg = Color.parseColor("#F6FAF6"),
            keyFg = Color.parseColor("#1B2A1E"),
            keyPressedBg = Color.parseColor("#D4E2D5"),
            actionKeyBg = Color.parseColor("#C4D4C5"),
            actionKeyFg = Color.parseColor("#1B2A1E"),
            enterKeyBg = Color.parseColor("#2E6B45"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#30000000"),
            popupBg = Color.parseColor("#FFFFFF"),
            popupFg = Color.parseColor("#1B2A1E"),
            chipBg = Color.parseColor("#12000000"),
            chipFg = Color.parseColor("#1B2A1E")
        ),
        KeyboardTheme(
            id = ID_BLUE,
            name = "Dynamic Blue",
            isFastMode = false,
            bgColor = Color.parseColor("#D9E5F7"),
            topBarBg = Color.parseColor("#E2ECFA"),
            topBarDivider = Color.parseColor("#12000000"),
            keyBg = Color.parseColor("#F8FBFF"),
            keyFg = Color.parseColor("#11223E"),
            keyPressedBg = Color.parseColor("#CCDDF6"),
            actionKeyBg = Color.parseColor("#BFD3F2"),
            actionKeyFg = Color.parseColor("#11223E"),
            enterKeyBg = Color.parseColor("#1D63ED"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#30000000"),
            popupBg = Color.parseColor("#FFFFFF"),
            popupFg = Color.parseColor("#11223E"),
            chipBg = Color.parseColor("#12000000"),
            chipFg = Color.parseColor("#11223E")
        ),
        KeyboardTheme(
            id = ID_ROSE,
            name = "Soft Rose",
            isFastMode = false,
            bgColor = Color.parseColor("#F3E0E3"),
            topBarBg = Color.parseColor("#F7E7EA"),
            topBarDivider = Color.parseColor("#12000000"),
            keyBg = Color.parseColor("#FFF8F9"),
            keyFg = Color.parseColor("#3B1820"),
            keyPressedBg = Color.parseColor("#ECCBD1"),
            actionKeyBg = Color.parseColor("#E3C3C9"),
            actionKeyFg = Color.parseColor("#3B1820"),
            enterKeyBg = Color.parseColor("#C73866"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#30000000"),
            popupBg = Color.parseColor("#FFFFFF"),
            popupFg = Color.parseColor("#3B1820"),
            chipBg = Color.parseColor("#12000000"),
            chipFg = Color.parseColor("#3B1820")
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
        ),
        KeyboardTheme(
            id = ID_CUSTOM_IMAGE,
            name = "Custom Photo (Gallery)",
            isFastMode = false,
            bgColor = Color.parseColor("#111318"),
            topBarBg = Color.parseColor("#48000000"),
            topBarDivider = Color.parseColor("#20FFFFFF"),
            keyBg = Color.parseColor("#33FFFFFF"),
            keyFg = Color.parseColor("#FFFFFF"),
            keyPressedBg = Color.parseColor("#55FFFFFF"),
            actionKeyBg = Color.parseColor("#55000000"),
            actionKeyFg = Color.parseColor("#FFFFFF"),
            enterKeyBg = Color.parseColor("#0A84FF"),
            enterKeyFg = Color.parseColor("#FFFFFF"),
            keyShadowColor = Color.parseColor("#66000000"),
            popupBg = Color.parseColor("#1E293B"),
            popupFg = Color.parseColor("#FFFFFF"),
            chipBg = Color.parseColor("#2AFFFFFF"),
            chipFg = Color.parseColor("#FFFFFF")
        )
    )

    fun byId(id: String): KeyboardTheme = presets.firstOrNull { it.id == id } ?: presets.first()
}

class ThemePrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("fast_ios_kb_prefs", Context.MODE_PRIVATE)

    var themeId: String
        get() = prefs.getString("theme_id", ThemePresets.ID_IOS_LIGHT) ?: ThemePresets.ID_IOS_LIGHT
        set(value) = prefs.edit().putString("theme_id", value).apply()

    var keyBorders: Boolean
        get() = prefs.getBoolean("key_borders", true)
        set(value) = prefs.edit().putBoolean("key_borders", value).apply()

    /** 1 = Very Short, 2 = Short, 3 = Normal, 4 = Tall, 5 = Very Tall (No one-handed mode) */
    var heightLevel: Int
        get() = prefs.getInt("height_level", 3).coerceIn(1, 5)
        set(value) = prefs.edit().putInt("height_level", value.coerceIn(1, 5)).apply()

    /** 15..90 percent brightness for custom photo wallpaper */
    var wallpaperBrightness: Int
        get() = prefs.getInt("wallpaper_brightness", 55).coerceIn(15, 90)
        set(value) = prefs.edit().putInt("wallpaper_brightness", value.coerceIn(15, 90)).apply()

    /** Internal app file path for resized custom wallpaper */
    var wallpaperPath: String?
        get() = prefs.getString("wallpaper_path", null)
        set(value) = prefs.edit().putString("wallpaper_path", value).apply()

    /** Extra bottom clearance in dp above navigation bar / minimize arrow (0..40dp) */
    var bottomPaddingDp: Int
        get() = prefs.getInt("bottom_padding_dp", 14).coerceIn(0, 40)
        set(value) = prefs.edit().putInt("bottom_padding_dp", value.coerceIn(0, 40)).apply()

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
        .put("key_borders", keyBorders)
        .put("height_level", heightLevel)
        .put("bottom_padding_dp", bottomPaddingDp)
        .put("wallpaper_brightness", wallpaperBrightness)

    fun applyJson(obj: JSONObject?) {
        if (obj == null) return
        if (obj.has("theme_id")) themeId = obj.getString("theme_id")
        if (obj.has("key_borders")) keyBorders = obj.getBoolean("key_borders")
        if (obj.has("height_level")) heightLevel = obj.getInt("height_level")
        if (obj.has("bottom_padding_dp")) bottomPaddingDp = obj.getInt("bottom_padding_dp")
        if (obj.has("wallpaper_brightness")) wallpaperBrightness = obj.getInt("wallpaper_brightness")
    }
}
