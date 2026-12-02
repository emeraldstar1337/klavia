package dev.klavia.core.layout

import dev.klavia.core.model.FieldContext
import dev.klavia.core.model.ImeActionType
import dev.klavia.core.model.KeyAction
import dev.klavia.core.model.KeySpec
import dev.klavia.core.model.KeyVisualRole
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.core.model.KeyboardLayer
import dev.klavia.core.model.KeyboardLayout
import dev.klavia.core.model.ShiftState

object KeyboardLayoutBuilder {

    private val numberRowChars = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")

    private val ruRow1 = listOf("й", "ц", "у", "к", "е", "н", "г", "ш", "щ", "з", "х")
    private val ruRow2 = listOf("ф", "ы", "в", "а", "п", "р", "о", "л", "д", "ж", "э")
    private val ruRow3 = listOf("я", "ч", "с", "м", "и", "т", "ь", "б", "ю")

    private val ruAlternates: Map<String, List<String>> = mapOf(
        "й" to listOf("1"),
        "ц" to listOf("2"),
        "у" to listOf("3"),
        "к" to listOf("4"),
        "е" to listOf("ё", "5"),
        "н" to listOf("6"),
        "г" to listOf("7"),
        "ш" to listOf("8"),
        "щ" to listOf("9"),
        "з" to listOf("0"),
        "х" to listOf("-", "_"),
        "ф" to listOf("@"),
        "ы" to listOf("#"),
        "в" to listOf("₽", "$"),
        "а" to listOf("%"),
        "п" to listOf("&"),
        "р" to listOf("-"),
        "о" to listOf("+"),
        "л" to listOf("("),
        "д" to listOf(")"),
        "ж" to listOf("/"),
        "э" to listOf("\""),
        "я" to listOf("*"),
        "ч" to listOf("'"),
        "с" to listOf(":"),
        "м" to listOf(";"),
        "и" to listOf("!"),
        "т" to listOf("?"),
        "ь" to listOf("ъ"),
        "б" to listOf("«", "\""),
        "ю" to listOf("»", "…"),
    )

    private val enRow1 = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
    private val enRow2 = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l")
    private val enRow3 = listOf("z", "x", "c", "v", "b", "n", "m")

    private val enAlternates: Map<String, List<String>> = mapOf(
        "q" to listOf("1"),
        "w" to listOf("2"),
        "e" to listOf("3", "é", "è", "ê"),
        "r" to listOf("4"),
        "t" to listOf("5"),
        "y" to listOf("6"),
        "u" to listOf("7", "ü", "ú"),
        "i" to listOf("8", "í", "ï"),
        "o" to listOf("9", "ó", "ö"),
        "p" to listOf("0"),
        "a" to listOf("@", "á", "ä"),
        "s" to listOf("#", "ß"),
        "d" to listOf("$"),
        "f" to listOf("_"),
        "g" to listOf("&"),
        "h" to listOf("-"),
        "j" to listOf("+"),
        "k" to listOf("("),
        "l" to listOf(")"),
        "z" to listOf("*"),
        "x" to listOf("\""),
        "c" to listOf("'", "ç"),
        "v" to listOf(":"),
        "b" to listOf(";"),
        "n" to listOf("!", "ñ"),
        "m" to listOf("?"),
    )

    fun build(
        language: KeyboardLanguage,
        layer: KeyboardLayer,
        shiftState: ShiftState,
        showNumberRow: Boolean,
        imeAction: ImeActionType,
        fieldContext: FieldContext,
    ): KeyboardLayout = when (layer) {
        KeyboardLayer.LETTERS -> buildLetters(language, shiftState, showNumberRow, imeAction, fieldContext)
        KeyboardLayer.SYMBOLS_PRIMARY -> buildSymbolsPrimary(language, imeAction, fieldContext)
        KeyboardLayer.SYMBOLS_SECONDARY -> buildSymbolsSecondary(language, imeAction, fieldContext)
        KeyboardLayer.NUMPAD -> buildNumpad(language, imeAction)
        KeyboardLayer.PHONE -> buildPhone(language, imeAction)
    }

    private fun buildLetters(
        language: KeyboardLanguage,
        shiftState: ShiftState,
        showNumberRow: Boolean,
        imeAction: ImeActionType,
        fieldContext: FieldContext,
    ): KeyboardLayout {
        val uppercase = shiftState != ShiftState.OFF
        val rows = mutableListOf<List<KeySpec>>()

        if (showNumberRow) {
            rows += numberRowChars.map { digit ->
                KeySpec(
                    id = "num_$digit",
                    label = digit,
                    action = KeyAction.Character(digit),
                    role = KeyVisualRole.LETTER,
                )
            }
        }

        val (r1, r2, r3, altMap) = when (language) {
            KeyboardLanguage.RU -> LayoutTuple(ruRow1, ruRow2, ruRow3, ruAlternates)
            KeyboardLanguage.EN -> LayoutTuple(enRow1, enRow2, enRow3, enAlternates)
        }

        rows += r1.mapIndexed { idx, ch ->
            val shown = if (uppercase) ch.uppercase() else ch
            val digitHint = if (!showNumberRow && idx < 10) numberRowChars[idx] else null
            val rawAlts = altMap[ch].orEmpty()
            val alts = rawAlts.map { if (uppercase && it.length == 1 && it[0].isLetter()) it.uppercase() else it }
            // On Russian 'е', surface 'ё'/'Ё' as the visible key hint even when number row is hidden
            val visibleHint = if (language == KeyboardLanguage.RU && ch == "е") {
                alts.firstOrNull { it[0].isLetter() }
            } else {
                digitHint ?: alts.firstOrNull { !it[0].isDigit() }
            }
            KeySpec(
                id = "letter_${language.code}_$ch",
                label = shown,
                secondaryLabel = visibleHint,
                alternates = alts,
                action = KeyAction.Character(shown),
                role = KeyVisualRole.LETTER,
            )
        }

        rows += r2.map { ch ->
            val shown = if (uppercase) ch.uppercase() else ch
            val alts = altMap[ch].orEmpty()
            KeySpec(
                id = "letter_${language.code}_$ch",
                label = shown,
                secondaryLabel = alts.firstOrNull(),
                alternates = alts,
                action = KeyAction.Character(shown),
                role = KeyVisualRole.LETTER,
            )
        }

        val row3Keys = mutableListOf<KeySpec>()
        val sideModWeight = if (language == KeyboardLanguage.RU) 1.35f else 1.5f
        row3Keys += KeySpec(
            id = "shift",
            label = "SHIFT",
            action = KeyAction.Shift,
            weight = sideModWeight,
            role = KeyVisualRole.SHIFT_TOGGLE,
        )
        r3.forEach { ch ->
            val shown = if (uppercase) ch.uppercase() else ch
            val rawAlts = altMap[ch].orEmpty()
            val alts = rawAlts.map { if (uppercase && it.length == 1 && it[0].isLetter()) it.uppercase() else it }
            row3Keys += KeySpec(
                id = "letter_${language.code}_$ch",
                label = shown,
                secondaryLabel = alts.firstOrNull(),
                alternates = alts,
                action = KeyAction.Character(shown),
                role = KeyVisualRole.LETTER,
            )
        }
        row3Keys += KeySpec(
            id = "backspace",
            label = "BACKSPACE",
            action = KeyAction.Backspace,
            weight = sideModWeight,
            role = KeyVisualRole.MODIFIER,
        )
        rows += row3Keys

        rows += buildBottomRow(
            language = language,
            switchTarget = KeyboardLayer.SYMBOLS_PRIMARY,
            switchLabel = "?123",
            imeAction = imeAction,
            fieldContext = fieldContext,
        )

        return KeyboardLayout(rows = rows, layer = KeyboardLayer.LETTERS, language = language)
    }

    private fun buildSymbolsPrimary(
        language: KeyboardLanguage,
        imeAction: ImeActionType,
        fieldContext: FieldContext,
    ): KeyboardLayout {
        val row1 = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
        val row2 = listOf("@", "#", "₽", "_", "&", "-", "+", "(", ")", "/")
        val row3 = listOf("*", "\"", "'", ":", ";", "!", "?")

        val rows = listOf(
            row1.map { symKey(it) },
            row2.map { symKey(it, if (it == "₽") listOf("$", "€", "£") else emptyList()) },
            buildList {
                add(
                    KeySpec(
                        id = "sym_more",
                        label = "=\\<",
                        action = KeyAction.SwitchLayer(KeyboardLayer.SYMBOLS_SECONDARY),
                        weight = 1.5f,
                        role = KeyVisualRole.MODIFIER,
                    ),
                )
                row3.forEach { add(symKey(it)) }
                add(
                    KeySpec(
                        id = "backspace",
                        label = "BACKSPACE",
                        action = KeyAction.Backspace,
                        weight = 1.5f,
                        role = KeyVisualRole.MODIFIER,
                    ),
                )
            },
            buildBottomRow(
                language = language,
                switchTarget = KeyboardLayer.LETTERS,
                switchLabel = if (language == KeyboardLanguage.RU) "АБВ" else "ABC",
                imeAction = imeAction,
                fieldContext = fieldContext,
            ),
        )
        return KeyboardLayout(rows = rows, layer = KeyboardLayer.SYMBOLS_PRIMARY, language = language)
    }

    private fun buildSymbolsSecondary(
        language: KeyboardLanguage,
        imeAction: ImeActionType,
        fieldContext: FieldContext,
    ): KeyboardLayout {
        val row1 = listOf("~", "`", "|", "•", "√", "π", "÷", "×", "§", "Δ")
        val row2 = listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\")
        val row3 = listOf("%", "©", "®", "™", "✓", "[", "]")

        val rows = listOf(
            row1.map { symKey(it) },
            row2.map { symKey(it) },
            buildList {
                add(
                    KeySpec(
                        id = "sym_back",
                        label = "?123",
                        action = KeyAction.SwitchLayer(KeyboardLayer.SYMBOLS_PRIMARY),
                        weight = 1.5f,
                        role = KeyVisualRole.MODIFIER,
                    ),
                )
                row3.forEach { add(symKey(it)) }
                add(
                    KeySpec(
                        id = "backspace",
                        label = "BACKSPACE",
                        action = KeyAction.Backspace,
                        weight = 1.5f,
                        role = KeyVisualRole.MODIFIER,
                    ),
                )
            },
            buildBottomRow(
                language = language,
                switchTarget = KeyboardLayer.LETTERS,
                switchLabel = if (language == KeyboardLanguage.RU) "АБВ" else "ABC",
                imeAction = imeAction,
                fieldContext = fieldContext,
            ),
        )
        return KeyboardLayout(rows = rows, layer = KeyboardLayer.SYMBOLS_SECONDARY, language = language)
    }

    private fun buildNumpad(
        language: KeyboardLanguage,
        imeAction: ImeActionType,
    ): KeyboardLayout {
        fun digit(ch: String) = KeySpec(
            id = "numpad_$ch",
            label = ch,
            action = KeyAction.Character(ch),
            weight = 1f,
            role = KeyVisualRole.NUMPAD_DIGIT,
        )

        fun modChar(ch: String, alts: List<String> = emptyList()) = KeySpec(
            id = "numpad_mod_$ch",
            label = ch,
            alternates = alts,
            action = KeyAction.Character(ch),
            weight = 0.85f,
            role = KeyVisualRole.MODIFIER,
        )

        val rows = listOf(
            listOf(digit("1"), digit("2"), digit("3"), modChar("-", listOf("+"))),
            listOf(digit("4"), digit("5"), digit("6"), modChar(" ", listOf("_"))),
            listOf(digit("7"), digit("8"), digit("9"), KeySpec(id = "backspace", label = "BACKSPACE", action = KeyAction.Backspace, weight = 0.85f, role = KeyVisualRole.MODIFIER)),
            listOf(
                modChar(",", listOf("/", ":")),
                digit("0"),
                modChar(".", listOf("-")),
                KeySpec(id = "enter", label = "ACTION", action = KeyAction.ImeAction(imeAction), weight = 0.85f, role = KeyVisualRole.PRIMARY_ACTION),
            ),
        )
        return KeyboardLayout(rows = rows, layer = KeyboardLayer.NUMPAD, language = language)
    }

    private fun buildPhone(
        language: KeyboardLanguage,
        imeAction: ImeActionType,
    ): KeyboardLayout {
        fun phoneDigit(ch: String, sub: String? = null, alts: List<String> = emptyList()) = KeySpec(
            id = "phone_$ch",
            label = ch,
            secondaryLabel = sub,
            alternates = alts,
            action = KeyAction.Character(ch),
            weight = 1f,
            role = KeyVisualRole.NUMPAD_DIGIT,
        )

        fun modChar(ch: String, alts: List<String> = emptyList()) = KeySpec(
            id = "phone_mod_$ch",
            label = ch,
            alternates = alts,
            action = KeyAction.Character(ch),
            weight = 0.85f,
            role = KeyVisualRole.MODIFIER,
        )

        val rows = listOf(
            listOf(phoneDigit("1"), phoneDigit("2", "ABC"), phoneDigit("3", "DEF"), modChar("-", listOf("("))),
            listOf(phoneDigit("4", "GHI"), phoneDigit("5", "JKL"), phoneDigit("6", "MNO"), modChar("+", listOf(")"))),
            listOf(phoneDigit("7", "PQRS"), phoneDigit("8", "TUV"), phoneDigit("9", "WXYZ"), KeySpec(id = "backspace", label = "BACKSPACE", action = KeyAction.Backspace, weight = 0.85f, role = KeyVisualRole.MODIFIER)),
            listOf(
                modChar("*", listOf(",", ";")),
                phoneDigit("0", "+", listOf("+")),
                modChar("#", listOf(" ")),
                KeySpec(id = "enter", label = "ACTION", action = KeyAction.ImeAction(imeAction), weight = 0.85f, role = KeyVisualRole.PRIMARY_ACTION),
            ),
        )
        return KeyboardLayout(rows = rows, layer = KeyboardLayer.PHONE, language = language)
    }

    /**
     * Exact 6-key bottom row approved by user:
     * `?123` · `,` (or `@`/`/`) · `🌐` · `Space` · `.` · `Enter`
     * Spacebar displays ONLY language name (never "Инкогнито").
     */
    private fun buildBottomRow(
        language: KeyboardLanguage,
        switchTarget: KeyboardLayer,
        switchLabel: String,
        imeAction: ImeActionType,
        fieldContext: FieldContext,
    ): List<KeySpec> {
        val leftPunct = when (fieldContext) {
            FieldContext.EMAIL -> KeySpec(
                id = "ctx_at",
                label = "@",
                alternates = listOf(",", "_", "-"),
                action = KeyAction.Character("@"),
                weight = 0.95f,
                role = KeyVisualRole.MODIFIER,
            )
            FieldContext.URI -> KeySpec(
                id = "ctx_slash",
                label = "/",
                alternates = listOf(",", ":", "?"),
                action = KeyAction.Character("/"),
                weight = 0.95f,
                role = KeyVisualRole.MODIFIER,
            )
            FieldContext.NORMAL -> KeySpec(
                id = "comma",
                label = ",",
                alternates = listOf(";", ":", "-", "—"),
                action = KeyAction.Character(","),
                weight = 0.95f,
                role = KeyVisualRole.MODIFIER,
            )
        }

        val dotAlternates = when (fieldContext) {
            FieldContext.EMAIL -> listOf(".com", ".ru", ".org", ".net", "@")
            FieldContext.URI -> listOf(".com", ".ru", ".org", "https://", "/")
            FieldContext.NORMAL -> listOf("?", "!", "…", ",", ":", ";", "\"", "(", ")")
        }

        return listOf(
            KeySpec(
                id = "layer_switch",
                label = switchLabel,
                action = KeyAction.SwitchLayer(switchTarget),
                weight = 1.45f,
                role = KeyVisualRole.MODIFIER,
            ),
            leftPunct,
            KeySpec(
                id = "globe",
                label = "GLOBE",
                action = KeyAction.Globe,
                weight = 1.05f,
                role = KeyVisualRole.MODIFIER,
            ),
            KeySpec(
                id = "space",
                label = language.displayName,
                action = KeyAction.Space,
                weight = 4.3f,
                role = KeyVisualRole.SPACE,
            ),
            KeySpec(
                id = "dot",
                label = ".",
                alternates = dotAlternates,
                action = KeyAction.Character("."),
                weight = 0.95f,
                role = KeyVisualRole.MODIFIER,
            ),
            KeySpec(
                id = "enter",
                label = "ACTION",
                action = KeyAction.ImeAction(imeAction),
                weight = 1.65f,
                role = KeyVisualRole.PRIMARY_ACTION,
            ),
        )
    }

    private fun symKey(ch: String, alternates: List<String> = emptyList()) = KeySpec(
        id = "sym_$ch",
        label = ch,
        alternates = alternates,
        action = KeyAction.Character(ch),
        role = KeyVisualRole.LETTER,
    )

    private data class LayoutTuple(
        val r1: List<String>,
        val r2: List<String>,
        val r3: List<String>,
        val alts: Map<String, List<String>>,
    )
}
