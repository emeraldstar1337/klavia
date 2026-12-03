package dev.klavia.core.model

enum class KeyboardLanguage(
    val code: String,
    val displayName: String,
    val layoutLabelRu: String,
) {
    RU(code = "ru", displayName = "Русский", layoutLabelRu = "ЙЦУКЕН"),
    EN(code = "en", displayName = "English", layoutLabelRu = "QWERTY"),
    UK(code = "uk", displayName = "Українська", layoutLabelRu = "ЙЦУКЕН (і/ї/є)"),
    DE(code = "de", displayName = "Deutsch", layoutLabelRu = "QWERTZ (ä/ö/ü/ß)"),
    FR(code = "fr", displayName = "Français", layoutLabelRu = "AZERTY (é/è/ç)"),
    ES(code = "es", displayName = "Español", layoutLabelRu = "QWERTY (ñ/á/¡/¿)"),
}

enum class KeyboardLayer {
    LETTERS,
    SYMBOLS_PRIMARY,
    SYMBOLS_SECONDARY,
    NUMPAD,
    PHONE,
}

enum class ShiftState {
    OFF,
    ONCE,
    CAPS_LOCK,
}

enum class ImeActionType {
    ENTER,
    SEND,
    SEARCH,
    DONE,
    NEXT,
    GO,
}

enum class FieldContext {
    NORMAL,
    EMAIL,
    URI,
}

enum class AutoCapMode {
    NONE,
    SENTENCES,
    WORDS,
    CHARACTERS,
}

enum class ActivePanel {
    KEYBOARD,
    EMOJI,
    CLIPBOARD,
}

enum class KeyVisualRole {
    LETTER,
    MODIFIER,
    SHIFT_TOGGLE,
    SPACE,
    PRIMARY_ACTION,
    NUMPAD_DIGIT,
    SPACER,
}

sealed interface KeyAction {
    data class Character(val text: String) : KeyAction
    data object Shift : KeyAction
    data object Backspace : KeyAction
    data object Space : KeyAction
    data object Globe : KeyAction
    data class SwitchLayer(val target: KeyboardLayer) : KeyAction
    data class ImeAction(val actionType: ImeActionType) : KeyAction
    data object Spacer : KeyAction
}

data class KeySpec(
    val id: String,
    val label: String,
    val secondaryLabel: String? = null,
    val alternates: List<String> = emptyList(),
    val action: KeyAction,
    val weight: Float = 1f,
    val role: KeyVisualRole = KeyVisualRole.LETTER,
)

data class KeyboardLayout(
    val rows: List<List<KeySpec>>,
    val layer: KeyboardLayer,
    val language: KeyboardLanguage,
)
