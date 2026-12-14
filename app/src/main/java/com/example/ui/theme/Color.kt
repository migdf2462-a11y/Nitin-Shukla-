package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class MayaPalette(
    val key: String,
    val label: String,
    val blurb: String,
    val background: Color,
    val backgroundAlt: Color,
    val surface: Color,
    val elevated: Color,
    val border: Color,
    val primary: Color,
    val secondary: Color,
    val warning: Color,
    val success: Color,
    val error: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val disabled: Color,
    val backgroundEnd: Color,
    val isLight: Boolean,
)

enum class MayaSurfaceStyle(val key: String, val label: String, val blurb: String) {
    CLAY("clay", "Clay", "Thick and rounded, with a deep soft shadow. The loudest."),
    SOFT("soft", "Soft", "Extruded from the background. Subtle and tactile."),
    GLASS("glass", "Glass", "Translucent cards, lit from above, with crisp highlights."),
    FLAT("flat", "Flat", "Opaque cards and a hairline border. The original."),
    ;

    companion object {
        fun fromKey(key: String?): MayaSurfaceStyle =
            entries.firstOrNull { it.key == key } ?: CLAY
    }
}

enum class MayaCornerStyle(val key: String, val label: String, val baseRadiusDp: Float) {
    SHARP("sharp", "Sharp", 8f),
    SOFT("soft", "Soft", 14f),
    ROUNDED("rounded", "Rounded", 22f),
    PILLOW("pillow", "Pillow", 30f),
    ;

    companion object {
        fun fromKey(key: String?): MayaCornerStyle =
            entries.firstOrNull { it.key == key } ?: ROUNDED
    }
}

enum class MayaFontStyle(val key: String, val label: String, val blurb: String) {
    NUNITO("nunito", "Nunito", "Bundled. Round and bold, the clay look's type."),
    INTER("inter", "Inter", "Bundled. The type the app was designed in."),
    SYSTEM("system", "System", "Whatever your phone uses everywhere else."),
    SERIF("serif", "Serif", "Bookish. Easier on long reading, heavier in chrome."),
    MONO("mono", "Monospace", "Fixed width. Technical, and wide."),
    CURSIVE("cursive", "Handwritten", "Playful expressive look."),
    ;

    companion object {
        fun fromKey(key: String?): MayaFontStyle =
            entries.firstOrNull { it.key == key } ?: NUNITO
    }
}

enum class MayaTextScale(val key: String, val label: String, val scale: Float) {
    COMPACT("compact", "Compact", 0.92f),
    NORMAL("normal", "Default", 1.0f),
    LARGE("large", "Large", 1.1f),
    LARGER("larger", "Larger", 1.22f),
    ;

    companion object {
        fun fromKey(key: String?): MayaTextScale =
            entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

object MayaPalettes {
    val ClayNavy = MayaPalette(
        key = "clay_navy",
        label = "Clay Navy",
        blurb = "Deep navy, neon blue, puffy 3D clay tiles.",
        background = Color(0xFF161E41),
        backgroundAlt = Color(0xFF18204A),
        surface = Color(0xFF27335F),
        elevated = Color(0xFF313E73),
        border = Color(0xFF2B376B),
        primary = Color(0xFF3BA3FF),
        secondary = Color(0xFF8FCBFF),
        warning = Color(0xFFFFB45E),
        success = Color(0xFF5BE3A3),
        error = Color(0xFFFF6B8A),
        textPrimary = Color(0xFFEAF0FF),
        textSecondary = Color(0xFFA9B7E0),
        disabled = Color(0xFF6876A8),
        backgroundEnd = Color(0xFF161E41),
        isLight = false,
    )

    val ClayDay = MayaPalette(
        key = "clay_day",
        label = "Clay Day",
        blurb = "Soft blue-white, blue items, puffy 3D clay tiles.",
        background = Color(0xFFD9E3F6),
        backgroundAlt = Color(0xFFD3DDF2),
        surface = Color(0xFFF8FAFF),
        elevated = Color(0xFFFFFFFF),
        border = Color(0xFFC3CEE8),
        primary = Color(0xFF3C95F2),
        secondary = Color(0xFF1A5FB8),
        warning = Color(0xFFE07B00),
        success = Color(0xFF178A52),
        error = Color(0xFFD9365E),
        textPrimary = Color(0xFF1A2448),
        textSecondary = Color(0xFF465380),
        disabled = Color(0xFF8493B4),
        backgroundEnd = Color(0xFFD9E3F6),
        isLight = true,
    )

    val Midnight = MayaPalette(
        key = "midnight",
        label = "Midnight",
        blurb = "The original. Calm near-black blue, one clear accent.",
        background = Color(0xFF0B1020),
        backgroundAlt = Color(0xFF111827),
        surface = Color(0xFF151C2F),
        elevated = Color(0xFF1A2337),
        border = Color(0xFF26334D),
        primary = Color(0xFF4F7CFF),
        secondary = Color(0xFF6EA8FF),
        warning = Color(0xFFFF8A00),
        success = Color(0xFF22C55E),
        error = Color(0xFFEF4444),
        textPrimary = Color(0xFFF8FAFC),
        textSecondary = Color(0xFF94A3B8),
        disabled = Color(0xFF64748B),
        backgroundEnd = Color(0xFF0D1324),
        isLight = false,
    )

    val Obsidian = MayaPalette(
        key = "obsidian",
        label = "Obsidian",
        blurb = "Neutral greys, one cold accent. The most restrained option.",
        background = Color(0xFF0A0A0C),
        backgroundAlt = Color(0xFF101013),
        surface = Color(0xFF141418),
        elevated = Color(0xFF1C1C21),
        border = Color(0xFF2B2B33),
        primary = Color(0xFF6E7BFF),
        secondary = Color(0xFF9AA3FF),
        warning = Color(0xFFE0A030),
        success = Color(0xFF3FB27F),
        error = Color(0xFFE05260),
        textPrimary = Color(0xFFF4F4F6),
        textSecondary = Color(0xFF9C9CA8),
        disabled = Color(0xFF6A6A76),
        backgroundEnd = Color(0xFF0C0C0F),
        isLight = false,
    )

    val Nocturne = MayaPalette(
        key = "nocturne",
        label = "Nocturne",
        blurb = "Deep indigo with a violet accent. Warmer, still quiet.",
        background = Color(0xFF0C0A18),
        backgroundAlt = Color(0xFF120F22),
        surface = Color(0xFF17122A),
        elevated = Color(0xFF1F1836),
        border = Color(0xFF322A4E),
        primary = Color(0xFF8B5CF6),
        secondary = Color(0xFFA78BFA),
        warning = Color(0xFFF59E0B),
        success = Color(0xFF34D399),
        error = Color(0xFFF87171),
        textPrimary = Color(0xFFF6F3FF),
        textSecondary = Color(0xFF9F94C0),
        disabled = Color(0xFF6E6390),
        backgroundEnd = Color(0xFF0E0B1C),
        isLight = false,
    )

    val Ember = MayaPalette(
        key = "ember",
        label = "Ember",
        blurb = "Warm carbon and amber. High contrast, reads well at night.",
        background = Color(0xFF0F0D0B),
        backgroundAlt = Color(0xFF161310),
        surface = Color(0xFF1B1714),
        elevated = Color(0xFF241E19),
        border = Color(0xFF3A302A),
        primary = Color(0xFFFF9F45),
        secondary = Color(0xFFFFC06B),
        warning = Color(0xFFFFB020),
        success = Color(0xFF4ADE80),
        error = Color(0xFFF2554F),
        textPrimary = Color(0xFFFAF6F2),
        textSecondary = Color(0xFFB0A296),
        disabled = Color(0xFF7C6F65),
        backgroundEnd = Color(0xFF120F0D),
        isLight = false,
    )

    val Abyss = MayaPalette(
        key = "abyss",
        label = "Abyss",
        blurb = "Deep teal and cyan. Cool, clinical, very dark.",
        background = Color(0xFF061214),
        backgroundAlt = Color(0xFF0A1A1E),
        surface = Color(0xFF0E2126),
        elevated = Color(0xFF142B31),
        border = Color(0xFF204048),
        primary = Color(0xFF2DD4BF),
        secondary = Color(0xFF5EEAD4),
        warning = Color(0xFFFBBF24),
        success = Color(0xFF34D399),
        error = Color(0xFFFB7185),
        textPrimary = Color(0xFFEFFAF9),
        textSecondary = Color(0xFF8CA9AC),
        disabled = Color(0xFF5E7B7F),
        backgroundEnd = Color(0xFF08161A),
        isLight = false,
    )

    val Rosewood = MayaPalette(
        key = "rosewood",
        label = "Rosewood",
        blurb = "Warm plum and rose. The softest of the dark themes.",
        background = Color(0xFF140A10),
        backgroundAlt = Color(0xFF1C0F17),
        surface = Color(0xFF22131C),
        elevated = Color(0xFF2C1924),
        border = Color(0xFF452838),
        primary = Color(0xFFFB7185),
        secondary = Color(0xFFFDA4AF),
        warning = Color(0xFFF59E0B),
        success = Color(0xFF34D399),
        error = Color(0xFFEF4444),
        textPrimary = Color(0xFFFDF4F7),
        textSecondary = Color(0xFFB79AA6),
        disabled = Color(0xFF876976),
        backgroundEnd = Color(0xFF170C12),
        isLight = false,
    )

    val Daylight = MayaPalette(
        key = "daylight",
        label = "Daylight",
        blurb = "Light background. Crisp minimal clarity.",
        background = Color(0xFFF6F7FA),
        backgroundAlt = Color(0xFFFFFFFF),
        surface = Color(0xFFFFFFFF),
        elevated = Color(0xFFF0F2F7),
        border = Color(0xFFDCE1EA),
        primary = Color(0xFF2563EB),
        secondary = Color(0xFF3B82F6),
        warning = Color(0xFFC2670A),
        success = Color(0xFF15803D),
        error = Color(0xFFDC2626),
        textPrimary = Color(0xFF0F172A),
        textSecondary = Color(0xFF5B6676),
        disabled = Color(0xFF9AA5B4),
        backgroundEnd = Color(0xFFEFF1F6),
        isLight = true,
    )

    val All: List<MayaPalette> = listOf(
        ClayNavy,
        ClayDay,
        Midnight,
        Obsidian,
        Nocturne,
        Ember,
        Abyss,
        Rosewood,
        Daylight,
    )

    val Default: MayaPalette = ClayNavy

    fun byKey(key: String?): MayaPalette =
        All.firstOrNull { it.key == key } ?: Default
}
