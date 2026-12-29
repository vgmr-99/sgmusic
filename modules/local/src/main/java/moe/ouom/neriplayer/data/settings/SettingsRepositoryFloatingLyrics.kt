package moe.ouom.neriplayer.data.settings

import androidx.datastore.preferences.core.Preferences
import java.util.Locale
import moe.ouom.neriplayer.data.model.settings.lyrics.FLOATING_LYRICS_ALIGNMENT_CENTER
import moe.ouom.neriplayer.data.model.settings.lyrics.FLOATING_LYRICS_RENDER_STYLE_SHADOW
import moe.ouom.neriplayer.data.model.settings.lyrics.FloatingLyricsPreferences
import moe.ouom.neriplayer.data.model.settings.lyrics.normalizeFloatingLyricsMaxWidthDp
import moe.ouom.neriplayer.data.model.settings.lyrics.resolveFloatingLyricsLyricAlpha
import moe.ouom.neriplayer.data.model.settings.lyrics.resolveFloatingLyricsTranslationAlpha
import moe.ouom.neriplayer.data.model.settings.lyrics.resolveFloatingLyricsTranslationOutlineWidthDp
import moe.ouom.neriplayer.data.settings.appearance.ThemeDefaults

private val HEX_COLOR_REGEX = Regex("^[0-9A-F]{6}$")

internal fun normalizeHex(candidate: String): String? {
    val normalized = candidate.trim().removePrefix("#").uppercase(Locale.ROOT)
    return normalized.takeIf { HEX_COLOR_REGEX.matches(it) }
}

internal fun parseColorPalette(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return ThemeDefaults.PRESET_COLORS
    val parsed = raw.split(',')
        .mapNotNull(::normalizeHex)
        .distinct()
    return parsed.ifEmpty { ThemeDefaults.PRESET_COLORS }
}

internal fun Preferences.toFloatingLyricsPreferences(): FloatingLyricsPreferences {
    val outlineWidthDp = valueOr(SettingsKeys.FLOATING_LYRICS_OUTLINE_WIDTH_DP, 1.6f)
    val positionX = valueOr(SettingsKeys.FLOATING_LYRICS_POSITION_X, 0.1f)
    val positionY = valueOr(SettingsKeys.FLOATING_LYRICS_POSITION_Y, 0.7f)
    val maxWidthDp = normalizeFloatingLyricsMaxWidthDp(valueOr(SettingsKeys.FLOATING_LYRICS_MAX_WIDTH_DP, 280f))
    return FloatingLyricsPreferences(
        enabled = valueOr(SettingsKeys.FLOATING_LYRICS_ENABLED, false),
        hideInApp = valueOr(SettingsKeys.FLOATING_LYRICS_HIDE_IN_APP, false),
        longPressDragEnabled = valueOr(SettingsKeys.FLOATING_LYRICS_LONG_PRESS_DRAG_ENABLED, true),
        textColorHex = valueOr(SettingsKeys.FLOATING_LYRICS_TEXT_COLOR, "FFFFFF"),
        renderStyle = valueOr(SettingsKeys.FLOATING_LYRICS_RENDER_STYLE, FLOATING_LYRICS_RENDER_STYLE_SHADOW),
        outlineColorHex = valueOr(SettingsKeys.FLOATING_LYRICS_OUTLINE_COLOR, "121212"),
        fontSizeSp = valueOr(SettingsKeys.FLOATING_LYRICS_FONT_SIZE_SP, 22f),
        outlineWidthDp = outlineWidthDp,
        lyricAlpha = resolveFloatingLyricsLyricAlpha(this[SettingsKeys.FLOATING_LYRICS_LYRIC_ALPHA]),
        translationOutlineWidthDp = resolveFloatingLyricsTranslationOutlineWidthDp(
            this[SettingsKeys.FLOATING_LYRICS_TRANSLATION_OUTLINE_WIDTH_DP],
            outlineWidthDp
        ),
        translationAlpha = resolveFloatingLyricsTranslationAlpha(
            this[SettingsKeys.FLOATING_LYRICS_TRANSLATION_ALPHA]
        ),
        maxWidthDp = maxWidthDp,
        landscapeMaxWidthDp = valueOr(
            SettingsKeys.FLOATING_LYRICS_LANDSCAPE_MAX_WIDTH_DP,
            maxWidthDp
        ),
        sentenceCount = valueOr(SettingsKeys.FLOATING_LYRICS_SENTENCE_COUNT, 1),
        longLineMode = valueOr(SettingsKeys.FLOATING_LYRICS_LONG_LINE_MODE, "scroll"),
        positionX = positionX,
        positionY = positionY,
        landscapePositionX = valueOr(SettingsKeys.FLOATING_LYRICS_LANDSCAPE_POSITION_X, positionX),
        landscapePositionY = valueOr(SettingsKeys.FLOATING_LYRICS_LANDSCAPE_POSITION_Y, positionY),
        alignment = valueOr(SettingsKeys.FLOATING_LYRICS_ALIGNMENT, FLOATING_LYRICS_ALIGNMENT_CENTER),
        showTranslation = valueOr(SettingsKeys.FLOATING_LYRICS_SHOW_TRANSLATION, true),
        revealAnimationEnabled = valueOr(SettingsKeys.FLOATING_LYRICS_REVEAL_ANIMATION_ENABLED, true)
    ).normalized()
}

private fun <T : Any> Preferences.valueOr(key: Preferences.Key<T>, fallback: T): T = this[key] ?: fallback
