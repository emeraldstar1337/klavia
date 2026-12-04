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

    /**
     * Long-press alternates for digits 0–9 (shared by Number Row, ?123 symbols, and Numpad):
     * superscripts (⁰¹²³⁴⁵⁶⁷⁸⁹), subscripts (₀₁₂₃₄₅₆₇₈₉), Unicode fractions, and key math marks.
     */
    private val digitAlternates: Map<String, List<String>> = mapOf(
        "1" to listOf("¹", "₁", "½", "⅓", "¼", "⅕", "⅙", "⅛", "⅐", "⅑", "⅒"),
        "2" to listOf("²", "₂", "⅔", "⅖", "№"),
        "3" to listOf("³", "₃", "¾", "⅜", "⅗"),
        "4" to listOf("⁴", "₄", "⅘"),
        "5" to listOf("⁵", "₅", "⅚", "⅝"),
        "6" to listOf("⁶", "₆"),
        "7" to listOf("⁷", "₇", "⅞"),
        "8" to listOf("⁸", "₈", "∞"),
        "9" to listOf("⁹", "₉"),
        "0" to listOf("⁰", "₀", "°", "∅", "‰", "‱", "№"),
    )

    private val symbolsPrimaryAlternates: Map<String, List<String>> = digitAlternates + mapOf(
        "@" to listOf("©", "®", "™", "№", "§"),
        "#" to listOf("№", "§", "¶", "†", "‡", "⌘"),
        "₽" to listOf("$", "€", "£", "₴", "₸", "¥", "₿", "₺"),
        "_" to listOf("—", "–", "¯", "‾", "‿"),
        "&" to listOf("§", "¶", "∧", "∨", "¬", "⊕"),
        "-" to listOf("—", "–", "−", "±", "∓", "⁻", "₋", "→", "←", "↔"),
        "+" to listOf("±", "∓", "⁺", "₊", "×", "÷", "∑", "∏"),
        "(" to listOf("[", "{", "⟨", "‹", "«", "⁽", "₍"),
        ")" to listOf("]", "}", "⟩", "›", "»", "⁾", "₎"),
        "/" to listOf("\\", "⁄", "÷", "∕", "∥", "⊥", "∠"),
        "*" to listOf("×", "·", "•", "★", "☆", "†", "‡", "※"),
        "\"" to listOf("«", "»", "„", "“", "”", "″", "‟"),
        "'" to listOf("’", "‘", "‚", "′", "`", "´", "ʻ"),
        ":" to listOf("∶", "∷", "÷", "⋮", "⋯"),
        ";" to listOf("…", "·", "•", "‣"),
        "!" to listOf("¡", "‼", "⁉", "‽", "¬"),
        "?" to listOf("¿", "⁈", "⁉", "‽", "⁇"),
    )

    private val symbolsSecondaryAlternates: Map<String, List<String>> = mapOf(
        "~" to listOf("≈", "≃", "≅", "∼", "∝", "¬"),
        "`" to listOf("´", "ˆ", "˜", "¨", "¯"),
        "|" to listOf("‖", "¦", "∣", "∤", "│", "┃", "─"),
        "•" to listOf("·", "◦", "▪", "▫", "■", "□", "◆", "◇", "●", "○"),
        "√" to listOf("∛", "∜", "∫", "∬", "∮", "∑", "∏", "∂", "∇"),
        "π" to listOf("α", "β", "γ", "θ", "λ", "μ", "σ", "φ", "ω", "Ω"),
        "÷" to listOf("⁄", "∕", "∶", "±", "∓", "∞"),
        "×" to listOf("·", "⋅", "⊗", "⊕", "∗", "∘"),
        "§" to listOf("¶", "№", "†", "‡", "¤", "※"),
        "Δ" to listOf("Σ", "Π", "Ω", "Φ", "Ψ", "Λ", "Γ", "Θ"),
        "£" to listOf("₽", "₴", "₸", "₿", "₺", "₩", "₹", "₪"),
        "¢" to listOf("‰", "‱", "¤", "₿"),
        "€" to listOf("$", "₽", "£", "₴", "₸", "¥", "₿"),
        "¥" to listOf("₩", "₹", "₺", "฿", "₫", "₦"),
        "^" to listOf("↑", "↓", "←", "→", "↔", "↕", "⇒", "⇔", "ⁿ", "ₙ"),
        "°" to listOf("℃", "℉", "′", "″", "∠", "⊥", "∥", "⌀"),
        "=" to listOf("≠", "≈", "≡", "≤", "≥", "≪", "≫", "≔", "⁼", "₌"),
        "{" to listOf("<", "≤", "≪", "⟨", "«", "⊂", "⊆", "∈", "∉"),
        "}" to listOf(">", "≥", "≫", "⟩", "»", "⊃", "⊇", "∋", "∀", "∃"),
        "\\" to listOf("/", "⁄", "∖", "△", "▽", "▲", "▼"),
        "%" to listOf("‰", "‱", "№", "°"),
        "©" to listOf("®", "™", "℗", "℠", "§"),
        "®" to listOf("©", "™", "℗", "℠"),
        "™" to listOf("©", "®", "℠", "℗"),
        "✓" to listOf("✔", "✗", "✘", "✕", "★", "☆", "♥", "♦", "♠", "♣"),
        "[" to listOf("⟨", "「", "『", "【", "‹", "«", "⌊", "⌈"),
        "]" to listOf("⟩", "」", "』", "】", "›", "»", "⌋", "⌉"),
    )

    private val ruRow1 = listOf("й", "ц", "у", "к", "е", "н", "г", "ш", "щ", "з", "х")
    private val ruRow2 = listOf("ф", "ы", "в", "а", "п", "р", "о", "л", "д", "ж", "э")
    private val ruRow3 = listOf("я", "ч", "с", "м", "и", "т", "ь", "б", "ю")

    private val ruAlternates: Map<String, List<String>> = mapOf(
        "й" to listOf("1", "¹", "₁", "½", "⅓", "¼", "⅛"),
        "ц" to listOf("2", "²", "₂", "⅔", "⅖"),
        "у" to listOf("3", "³", "₃", "¾", "⅜"),
        "к" to listOf("4", "⁴", "₄", "⅘"),
        "е" to listOf("ё", "5", "⁵", "₅", "⅚", "⅝"),
        "н" to listOf("6", "⁶", "₆"),
        "г" to listOf("7", "⁷", "₇", "⅞"),
        "ш" to listOf("8", "⁸", "₈", "∞"),
        "щ" to listOf("9", "⁹", "₉"),
        "з" to listOf("0", "⁰", "₀", "°", "∅", "‰"),
        "х" to listOf("-", "_", "—", "–", "№"),
        "ф" to listOf("@", "©", "®", "™"),
        "ы" to listOf("#", "№", "§", "¶"),
        "в" to listOf("₽", "$", "€", "£", "₴", "₸", "₿"),
        "а" to listOf("%", "‰", "°", "℃"),
        "п" to listOf("&", "§", "π", "±"),
        "р" to listOf("-", "—", "–", "−", "→", "←", "↔"),
        "о" to listOf("+", "±", "×", "÷", "=", "≠", "≈"),
        "л" to listOf("(", "[", "{", "⟨", "«", "≤"),
        "д" to listOf(")", "]", "}", "⟩", "»", "≥"),
        "ж" to listOf("/", "\\", "⁄", "÷", "√"),
        "э" to listOf("\"", "«", "»", "„", "“", "”"),
        "я" to listOf("*", "×", "·", "•", "★", "✓"),
        "ч" to listOf("'", "’", "′", "″", "`"),
        "с" to listOf(":", "∶", "÷", "…"),
        "м" to listOf(";", "…", "•", "·"),
        "и" to listOf("!", "¡", "‼", "⁉", "‽"),
        "т" to listOf("?", "¿", "⁈", "⁉", "‽"),
        "ь" to listOf("ъ"),
        "б" to listOf("«", "\"", "←", "⇐", "‹"),
        "ю" to listOf("»", "…", "→", "⇒", "›"),
    )

    private val enRow1 = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
    private val enRow2 = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l")
    private val enRow3 = listOf("z", "x", "c", "v", "b", "n", "m")

    private val ukRow1 = listOf("й", "ц", "у", "к", "е", "н", "г", "ш", "щ", "з", "х")
    private val ukRow2 = listOf("ф", "і", "в", "а", "п", "р", "о", "л", "д", "ж", "є")
    private val ukRow3 = listOf("я", "ч", "с", "м", "и", "т", "ь", "б", "ю")
    private val ukAlternates: Map<String, List<String>> = ruAlternates + mapOf(
        "е" to listOf("є", "5", "⁵", "₅", "⅚", "⅝"),
        "г" to listOf("ґ", "7", "⁷", "₇", "⅞"),
        "і" to listOf("ї", "#", "№", "§"),
        "є" to listOf("\"", "«", "»"),
        "ь" to listOf("'", "ъ"),
        "и" to listOf("і", "!", "‼"),
    )

    private val deRow1 = listOf("q", "w", "e", "r", "t", "z", "u", "i", "o", "p")
    private val deRow2 = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l")
    private val deRow3 = listOf("y", "x", "c", "v", "b", "n", "m")
    private val deAlternates: Map<String, List<String>> = mapOf(
        "q" to listOf("1", "¹", "₁", "½", "⅓", "¼"), "w" to listOf("2", "²", "₂", "⅔"),
        "e" to listOf("3", "é", "€", "³", "₃", "¾"), "r" to listOf("4", "⁴", "₄", "⅘"),
        "t" to listOf("5", "⁵", "₅", "⅚"), "z" to listOf("6", "⁶", "₆"),
        "u" to listOf("ü", "7", "ú", "⁷", "₇", "⅞"), "i" to listOf("8", "⁸", "₈", "∞"),
        "o" to listOf("ö", "9", "ó", "⁹", "₉"), "p" to listOf("0", "⁰", "₀", "°", "∅"),
        "a" to listOf("ä", "@", "á"), "s" to listOf("ß", "#", "§"), "d" to listOf("€", "$", "£", "₿"),
        "f" to listOf("_", "—", "–"), "g" to listOf("&", "±"), "h" to listOf("-", "—", "–", "→", "←"),
        "j" to listOf("+", "±", "=", "≠", "≈"), "k" to listOf("(", "[", "{", "«"), "l" to listOf(")", "]", "}", "»"),
        "y" to listOf("*", "×", "•", "★"), "x" to listOf("\"", "„", "“", "«", "»"), "c" to listOf("'", "’", "′"),
        "v" to listOf(":", "÷"), "b" to listOf(";", "…"), "n" to listOf("!", "¡", "‼"), "m" to listOf("?", "¿"),
    )

    private val frRow1 = listOf("a", "z", "e", "r", "t", "y", "u", "i", "o", "p")
    private val frRow2 = listOf("q", "s", "d", "f", "g", "h", "j", "k", "l", "m")
    private val frRow3 = listOf("w", "x", "c", "v", "b", "n")
    private val frAlternates: Map<String, List<String>> = mapOf(
        "a" to listOf("à", "1", "â", "æ", "¹", "₁", "½"), "z" to listOf("2", "²", "₂", "⅔"),
        "e" to listOf("é", "è", "ê", "ë", "3", "€", "³", "₃"), "r" to listOf("4", "⁴", "₄", "¼"),
        "t" to listOf("5", "⁵", "₅", "⅚"), "y" to listOf("6", "ÿ", "⁶", "₆"),
        "u" to listOf("ù", "û", "ü", "7", "⁷", "₇"), "i" to listOf("î", "ï", "8", "⁸", "₈", "∞"),
        "o" to listOf("ô", "œ", "9", "⁹", "₉"), "p" to listOf("0", "⁰", "₀", "°", "∅"),
        "q" to listOf("@", "©", "®"), "s" to listOf("#", "§", "№"), "d" to listOf("€", "$", "£", "₿"),
        "f" to listOf("_", "—", "–"), "g" to listOf("&", "±"), "h" to listOf("-", "—", "–", "→", "←"),
        "j" to listOf("+", "±", "=", "≠", "≈"), "k" to listOf("(", "[", "{", "«"), "l" to listOf(")", "]", "}", "»"),
        "m" to listOf("/", "\\", "⁄", "÷"),
        "w" to listOf("*", "×", "•", "★"), "x" to listOf("\"", "«", "»"), "c" to listOf("ç", "'", "’"),
        "v" to listOf(":", "÷"), "b" to listOf(";", "…"), "n" to listOf("!", "?"),
    )

    private val esRow1 = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
    private val esRow2 = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l", "ñ")
    private val esRow3 = listOf("z", "x", "c", "v", "b", "n", "m")
    private val esAlternates: Map<String, List<String>> = mapOf(
        "q" to listOf("1", "¹", "₁", "½", "⅓", "¼"), "w" to listOf("2", "²", "₂", "⅔"),
        "e" to listOf("é", "3", "€", "³", "₃", "¾"), "r" to listOf("4", "⁴", "₄", "⅘"),
        "t" to listOf("5", "⁵", "₅", "⅚"), "y" to listOf("6", "⁶", "₆"),
        "u" to listOf("ú", "ü", "7", "⁷", "₇", "⅞"), "i" to listOf("í", "8", "⁸", "₈", "∞"),
        "o" to listOf("ó", "9", "⁹", "₉"), "p" to listOf("0", "⁰", "₀", "°", "∅"),
        "a" to listOf("á", "@", "ª"), "s" to listOf("#", "§", "№"), "d" to listOf("$", "€", "£", "₿"),
        "f" to listOf("_", "—", "–"), "g" to listOf("&", "±"), "h" to listOf("-", "—", "–", "→", "←"),
        "j" to listOf("+", "±", "=", "≠", "≈"), "k" to listOf("(", "[", "{", "«"), "l" to listOf(")", "]", "}", "»"),
        "ñ" to listOf("/", "\\", "⁄", "÷"),
        "z" to listOf("*", "×", "•", "★"), "x" to listOf("\"", "«", "»"), "c" to listOf("'", "ç", "’"),
        "v" to listOf(":", "÷"), "b" to listOf(";", "…"), "n" to listOf("!", "¡", "‼"), "m" to listOf("?", "¿"),
    )

    private val enAlternates: Map<String, List<String>> = mapOf(
        "q" to listOf("1", "¹", "₁", "½", "⅓", "¼", "⅛"),
        "w" to listOf("2", "²", "₂", "⅔", "⅖"),
        "e" to listOf("3", "é", "è", "ê", "³", "₃", "¾"),
        "r" to listOf("4", "⁴", "₄", "⅘"),
        "t" to listOf("5", "⁵", "₅", "⅚", "⅝"),
        "y" to listOf("6", "⁶", "₆"),
        "u" to listOf("7", "ü", "ú", "⁷", "₇", "⅞"),
        "i" to listOf("8", "í", "ï", "⁸", "₈", "∞"),
        "o" to listOf("9", "ó", "ö", "⁹", "₉"),
        "p" to listOf("0", "⁰", "₀", "°", "∅", "‰"),
        "a" to listOf("@", "á", "ä", "©", "®"),
        "s" to listOf("#", "ß", "§", "№"),
        "d" to listOf("$", "€", "£", "₽", "¥", "₿"),
        "f" to listOf("_", "—", "–"),
        "g" to listOf("&", "§", "±"),
        "h" to listOf("-", "—", "–", "−", "→", "←", "↔"),
        "j" to listOf("+", "±", "×", "÷", "=", "≠", "≈"),
        "k" to listOf("(", "[", "{", "⟨", "«", "≤"),
        "l" to listOf(")", "]", "}", "⟩", "»", "≥"),
        "z" to listOf("*", "×", "·", "•", "★", "✓"),
        "x" to listOf("\"", "«", "»", "“", "”"),
        "c" to listOf("'", "ç", "’", "′", "″"),
        "v" to listOf(":", "∶", "÷"),
        "b" to listOf(";", "…", "•"),
        "n" to listOf("!", "ñ", "¡", "‼", "‽"),
        "m" to listOf("?", "¿", "‽", "…"),
    )

    fun build(
        language: KeyboardLanguage,
        layer: KeyboardLayer,
        shiftState: ShiftState,
        showNumberRow: Boolean,
        imeAction: ImeActionType,
        fieldContext: FieldContext,
        splitMode: Boolean = false,
    ): KeyboardLayout = when (layer) {
        KeyboardLayer.LETTERS -> buildLetters(language, shiftState, showNumberRow, imeAction, fieldContext, splitMode)
        KeyboardLayer.SYMBOLS_PRIMARY -> buildSymbolsPrimary(language, imeAction, fieldContext, splitMode)
        KeyboardLayer.SYMBOLS_SECONDARY -> buildSymbolsSecondary(language, imeAction, fieldContext, splitMode)
        KeyboardLayer.NUMPAD -> buildNumpad(language, imeAction)
        KeyboardLayer.PHONE -> buildPhone(language, imeAction)
    }

    private fun buildLetters(
        language: KeyboardLanguage,
        shiftState: ShiftState,
        showNumberRow: Boolean,
        imeAction: ImeActionType,
        fieldContext: FieldContext,
        splitMode: Boolean,
    ): KeyboardLayout {
        val uppercase = shiftState != ShiftState.OFF
        val rows = mutableListOf<List<KeySpec>>()

        if (showNumberRow) {
            val numRow = numberRowChars.map { digit ->
                val alts = digitAlternates[digit].orEmpty()
                KeySpec(
                    id = "num_$digit",
                    label = digit,
                    secondaryLabel = null,
                    alternates = alts,
                    action = KeyAction.Character(digit),
                    role = KeyVisualRole.LETTER,
                )
            }
            rows += if (splitMode) insertSplitSpacer(numRow, "num", splitAt = 5) else numRow
        }

        val (r1, r2, r3, altMap) = when (language) {
            KeyboardLanguage.RU -> LayoutTuple(ruRow1, ruRow2, ruRow3, ruAlternates)
            KeyboardLanguage.EN -> LayoutTuple(enRow1, enRow2, enRow3, enAlternates)
            KeyboardLanguage.UK -> LayoutTuple(ukRow1, ukRow2, ukRow3, ukAlternates)
            KeyboardLanguage.DE -> LayoutTuple(deRow1, deRow2, deRow3, deAlternates)
            KeyboardLanguage.FR -> LayoutTuple(frRow1, frRow2, frRow3, frAlternates)
            KeyboardLanguage.ES -> LayoutTuple(esRow1, esRow2, esRow3, esAlternates)
        }

        val row1Built = r1.mapIndexed { idx, ch ->
            val shown = if (uppercase) ch.uppercase() else ch
            val digitHint = if (!showNumberRow && idx < 10) numberRowChars[idx] else null
            val rawAlts = altMap[ch].orEmpty()
            val alts = rawAlts.map { if (uppercase && it.length == 1 && it[0].isLetter()) it.uppercase() else it }
            // Surface distinctive language letters (ё on RU е, ґ/є on UK, ä/ö/ü/é/à/ç/ñ on DE/FR/ES) clearly
            val visibleHint = when {
                language == KeyboardLanguage.RU && ch == "е" -> alts.firstOrNull { it[0].isLetter() }
                language == KeyboardLanguage.UK && (ch == "е" || ch == "г") -> alts.firstOrNull { it[0].isLetter() }
                else -> digitHint ?: alts.firstOrNull { it[0].isLetter() }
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
        rows += if (splitMode) insertSplitSpacer(row1Built, "r1") else row1Built

        val row2Built = r2.map { ch ->
            val shown = if (uppercase) ch.uppercase() else ch
            val rawAlts = altMap[ch].orEmpty()
            val alts = rawAlts.map { if (uppercase && it.length == 1 && it[0].isLetter()) it.uppercase() else it }
            KeySpec(
                id = "letter_${language.code}_$ch",
                label = shown,
                secondaryLabel = alts.firstOrNull(),
                alternates = alts,
                action = KeyAction.Character(shown),
                role = KeyVisualRole.LETTER,
            )
        }
        rows += if (splitMode) insertSplitSpacer(row2Built, "r2") else row2Built

        val row3Keys = mutableListOf<KeySpec>()
        val sideModWeight = if (language == KeyboardLanguage.RU || language == KeyboardLanguage.UK) 1.35f else 1.5f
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
        rows += if (splitMode) insertSplitSpacer(row3Keys, "r3") else row3Keys

        rows += buildBottomRow(
            language = language,
            switchTarget = KeyboardLayer.SYMBOLS_PRIMARY,
            switchLabel = "?123",
            imeAction = imeAction,
            fieldContext = fieldContext,
            splitMode = splitMode,
        )

        return KeyboardLayout(rows = rows, layer = KeyboardLayer.LETTERS, language = language)
    }

    private fun buildSymbolsPrimary(
        language: KeyboardLanguage,
        imeAction: ImeActionType,
        fieldContext: FieldContext,
        splitMode: Boolean,
    ): KeyboardLayout {
        val row1 = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
        val row2 = listOf("@", "#", "₽", "_", "&", "-", "+", "(", ")", "/")
        val row3 = listOf("*", "\"", "'", ":", ";", "!", "?")

        val r1 = row1.map { symKey(it, symbolsPrimaryAlternates[it].orEmpty(), showHint = false) }
        val r2 = row2.map { symKey(it, symbolsPrimaryAlternates[it].orEmpty()) }
        val r3 = buildList {
            add(
                KeySpec(
                    id = "sym_more",
                    label = "=\\<",
                    action = KeyAction.SwitchLayer(KeyboardLayer.SYMBOLS_SECONDARY),
                    weight = 1.5f,
                    role = KeyVisualRole.MODIFIER,
                ),
            )
            row3.forEach { add(symKey(it, symbolsPrimaryAlternates[it].orEmpty())) }
            add(
                KeySpec(
                    id = "backspace",
                    label = "BACKSPACE",
                    action = KeyAction.Backspace,
                    weight = 1.5f,
                    role = KeyVisualRole.MODIFIER,
                ),
            )
        }

        val rows = listOf(
            if (splitMode) insertSplitSpacer(r1, "s1") else r1,
            if (splitMode) insertSplitSpacer(r2, "s2") else r2,
            if (splitMode) insertSplitSpacer(r3, "s3") else r3,
            buildBottomRow(
                language = language,
                switchTarget = KeyboardLayer.LETTERS,
                switchLabel = if (language == KeyboardLanguage.RU || language == KeyboardLanguage.UK) "АБВ" else "ABC",
                imeAction = imeAction,
                fieldContext = fieldContext,
                splitMode = splitMode,
            ),
        )
        return KeyboardLayout(rows = rows, layer = KeyboardLayer.SYMBOLS_PRIMARY, language = language)
    }

    private fun buildSymbolsSecondary(
        language: KeyboardLanguage,
        imeAction: ImeActionType,
        fieldContext: FieldContext,
        splitMode: Boolean,
    ): KeyboardLayout {
        val row1 = listOf("~", "`", "|", "•", "√", "π", "÷", "×", "§", "Δ")
        val row2 = listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\")
        val row3 = listOf("%", "©", "®", "™", "✓", "[", "]")

        val r1 = row1.map { symKey(it, symbolsSecondaryAlternates[it].orEmpty()) }
        val r2 = row2.map { symKey(it, symbolsSecondaryAlternates[it].orEmpty()) }
        val r3 = buildList {
            add(
                KeySpec(
                    id = "sym_back",
                    label = "?123",
                    action = KeyAction.SwitchLayer(KeyboardLayer.SYMBOLS_PRIMARY),
                    weight = 1.5f,
                    role = KeyVisualRole.MODIFIER,
                ),
            )
            row3.forEach { add(symKey(it, symbolsSecondaryAlternates[it].orEmpty())) }
            add(
                KeySpec(
                    id = "backspace",
                    label = "BACKSPACE",
                    action = KeyAction.Backspace,
                    weight = 1.5f,
                    role = KeyVisualRole.MODIFIER,
                ),
            )
        }

        val rows = listOf(
            if (splitMode) insertSplitSpacer(r1, "s2_1") else r1,
            if (splitMode) insertSplitSpacer(r2, "s2_2") else r2,
            if (splitMode) insertSplitSpacer(r3, "s2_3") else r3,
            buildBottomRow(
                language = language,
                switchTarget = KeyboardLayer.LETTERS,
                switchLabel = if (language == KeyboardLanguage.RU || language == KeyboardLanguage.UK) "АБВ" else "ABC",
                imeAction = imeAction,
                fieldContext = fieldContext,
                splitMode = splitMode,
            ),
        )
        return KeyboardLayout(rows = rows, layer = KeyboardLayer.SYMBOLS_SECONDARY, language = language)
    }

    private fun buildNumpad(
        language: KeyboardLanguage,
        imeAction: ImeActionType,
    ): KeyboardLayout {
        fun digit(ch: String): KeySpec {
            val alts = digitAlternates[ch].orEmpty()
            return KeySpec(
                id = "numpad_$ch",
                label = ch,
                secondaryLabel = null,
                alternates = alts,
                action = KeyAction.Character(ch),
                weight = 1f,
                role = KeyVisualRole.NUMPAD_DIGIT,
            )
        }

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
        splitMode: Boolean,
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
                alternates = listOf("—", "–", ";", ":", "-", "«", "»", "№"),
                action = KeyAction.Character(","),
                weight = 0.95f,
                role = KeyVisualRole.MODIFIER,
            )
        }

        val dotAlternates = when (fieldContext) {
            FieldContext.EMAIL -> listOf(".com", ".ru", ".org", ".net", "@")
            FieldContext.URI -> listOf(".com", ".ru", ".org", "https://", "/")
            FieldContext.NORMAL -> listOf("…", "?", "!", ",", ":", ";", "\"", "«", "»")
        }

        if (splitMode) {
            return listOf(
                KeySpec(
                    id = "layer_switch",
                    label = switchLabel,
                    action = KeyAction.SwitchLayer(switchTarget),
                    weight = 1.35f,
                    role = KeyVisualRole.MODIFIER,
                ),
                leftPunct,
                KeySpec(
                    id = "globe",
                    label = "GLOBE",
                    action = KeyAction.Globe,
                    weight = 1.0f,
                    role = KeyVisualRole.MODIFIER,
                ),
                KeySpec(
                    id = "space_left",
                    label = language.displayName,
                    action = KeyAction.Space,
                    weight = 2.15f,
                    role = KeyVisualRole.SPACE,
                ),
                KeySpec(
                    id = "split_bottom",
                    label = "",
                    action = KeyAction.Spacer,
                    weight = 1.6f,
                    role = KeyVisualRole.SPACER,
                ),
                KeySpec(
                    id = "space_right",
                    label = language.displayName,
                    action = KeyAction.Space,
                    weight = 2.15f,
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
                    weight = 1.55f,
                    role = KeyVisualRole.PRIMARY_ACTION,
                ),
            )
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

    private fun insertSplitSpacer(row: List<KeySpec>, tag: String, splitAt: Int = row.size / 2): List<KeySpec> {
        val idx = splitAt.coerceIn(1, row.lastIndex)
        return buildList(row.size + 1) {
            addAll(row.subList(0, idx))
            add(
                KeySpec(
                    id = "split_$tag",
                    label = "",
                    action = KeyAction.Spacer,
                    weight = 1.6f,
                    role = KeyVisualRole.SPACER,
                ),
            )
            addAll(row.subList(idx, row.size))
        }
    }

    private fun symKey(
        ch: String,
        alternates: List<String> = emptyList(),
        showHint: Boolean = true,
    ) = KeySpec(
        id = "sym_$ch",
        label = ch,
        secondaryLabel = if (showHint) alternates.firstOrNull() else null,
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
