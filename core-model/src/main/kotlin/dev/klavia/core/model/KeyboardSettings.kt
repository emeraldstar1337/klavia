package dev.klavia.core.model

enum class ThemePalette(val displayNameRu: String) {
    SAGE("Шалфей"),
    TERRACOTTA("Терракота"),
    VIOLET("Лаванда"),
    OCEAN("Океан"),
}

enum class ThemeMode(val displayNameRu: String) {
    SYSTEM("Система"),
    LIGHT("Светлая"),
    DARK("Тёмная"),
}

enum class KeyboardHeightPreset(val rowHeightDp: Int, val displayNameRu: String) {
    COMPACT(rowHeightDp = 42, displayNameRu = "Компактная"),
    NORMAL(rowHeightDp = 48, displayNameRu = "Обычная"),
    TALL(rowHeightDp = 54, displayNameRu = "Высокая"),
}

enum class HapticStrength(val durationMs: Long, val amplitude: Int, val displayNameRu: String) {
    OFF(durationMs = 0L, amplitude = 0, displayNameRu = "Выкл"),
    LIGHT(durationMs = 8L, amplitude = 40, displayNameRu = "Слабый"),
    MEDIUM(durationMs = 14L, amplitude = 95, displayNameRu = "Средний"),
    STRONG(durationMs = 22L, amplitude = 170, displayNameRu = "Сильный"),
}

data class KlaviaSettings(
    val useDynamicColor: Boolean = true,
    val palette: ThemePalette = ThemePalette.SAGE,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val showKeyBorders: Boolean = false,
    val heightPreset: KeyboardHeightPreset = KeyboardHeightPreset.NORMAL,
    val showNumberRow: Boolean = false,
    val enabledLanguages: List<KeyboardLanguage> = listOf(KeyboardLanguage.RU, KeyboardLanguage.EN),
    val activeLanguage: KeyboardLanguage = KeyboardLanguage.RU,
    val autoCapitalize: Boolean = true,
    val doubleSpacePeriod: Boolean = true,
    val autoReturnToLettersAfterSpace: Boolean = true,
    val hapticStrength: HapticStrength = HapticStrength.LIGHT,
    val soundOnKeypress: Boolean = false,
    val showSuggestions: Boolean = true,
    val autoCorrect: Boolean = true,
    val nextWordPrediction: Boolean = true,
    val hideOffensiveWords: Boolean = true,
    val glideTypingEnabled: Boolean = true,
    val showGlideTrail: Boolean = true,
    val spacebarCursorControl: Boolean = true,
    val backspaceSwipeDelete: Boolean = true,
    val clipboardHistoryEnabled: Boolean = true,
    val clipboardRetentionHours: Int = 24,
)
