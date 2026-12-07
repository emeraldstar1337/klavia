package dev.klavia.core.model

/**
 * Pure-JVM mirror of android.text.InputType constants.
 */
object InputTypeFlags {
    const val TYPE_MASK_CLASS = 0x0000000f
    const val TYPE_MASK_VARIATION = 0x00000ff0
    const val TYPE_MASK_FLAGS = 0x00fff000

    const val TYPE_CLASS_TEXT = 0x00000001
    const val TYPE_CLASS_NUMBER = 0x00000002
    const val TYPE_CLASS_PHONE = 0x00000003
    const val TYPE_CLASS_DATETIME = 0x00000004

    const val TYPE_TEXT_VARIATION_URI = 0x00000010
    const val TYPE_TEXT_VARIATION_EMAIL_ADDRESS = 0x00000020
    const val TYPE_TEXT_VARIATION_PASSWORD = 0x00000080
    const val TYPE_TEXT_VARIATION_VISIBLE_PASSWORD = 0x00000090
    const val TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS = 0x000000d0
    const val TYPE_TEXT_VARIATION_WEB_PASSWORD = 0x000000e0

    const val TYPE_NUMBER_VARIATION_PASSWORD = 0x00000010

    const val TYPE_TEXT_FLAG_CAP_CHARACTERS = 0x00001000
    const val TYPE_TEXT_FLAG_CAP_WORDS = 0x00002000
    const val TYPE_TEXT_FLAG_CAP_SENTENCES = 0x00004000
    const val TYPE_TEXT_FLAG_NO_SUGGESTIONS = 0x00080000
}

/**
 * Pure-JVM mirror of android.view.inputmethod.EditorInfo IME options constants.
 */
object ImeOptionFlags {
    const val IME_MASK_ACTION = 0x000000ff
    const val IME_ACTION_NONE = 0x00000001
    const val IME_ACTION_GO = 0x00000002
    const val IME_ACTION_SEARCH = 0x00000003
    const val IME_ACTION_SEND = 0x00000004
    const val IME_ACTION_NEXT = 0x00000005
    const val IME_ACTION_DONE = 0x00000006

    const val IME_FLAG_NO_ENTER_ACTION = 0x40000000
    const val IME_FLAG_NO_PERSONALIZED_LEARNING = 0x01000000
}

enum class PrivacyMode {
    NORMAL,
    INCOGNITO,
    PASSWORD_FIELD,
}

data class InputPolicy(
    val mode: PrivacyMode,
    val allowLearning: Boolean,
    val allowPersonalRead: Boolean,
    val allowSuggestions: Boolean,
    val allowGlide: Boolean,
    val allowClipboardCapture: Boolean,
    val useIncognitoTheme: Boolean,
)

data class ResolvedInputContext(
    val policy: InputPolicy,
    val initialLayer: KeyboardLayer,
    val imeAction: ImeActionType,
    val fieldContext: FieldContext,
    val autoCapMode: AutoCapMode,
    val preferLatin: Boolean,
)

object InputPolicyResolver {

    private val loginHintKeywords = listOf(
        "логин", "login", "username", "user name", "пароль", "password",
        "e-mail", "email", "почта", "учётн", "учетн",
    )

    private val loginAutofillHints = setOf(
        "username", "password", "newusername", "newpassword", "emailaddress",
    )

    fun resolve(
        inputType: Int,
        imeOptions: Int,
        manualIncognito: Boolean,
        hintText: String? = null,
        autofillHints: List<String> = emptyList(),
    ): ResolvedInputContext {
        val inputClass = inputType and InputTypeFlags.TYPE_MASK_CLASS
        val variation = inputType and InputTypeFlags.TYPE_MASK_VARIATION
        val flags = inputType and InputTypeFlags.TYPE_MASK_FLAGS

        val isPassword = when (inputClass) {
            InputTypeFlags.TYPE_CLASS_TEXT -> variation == InputTypeFlags.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputTypeFlags.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputTypeFlags.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            InputTypeFlags.TYPE_CLASS_NUMBER -> variation == InputTypeFlags.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }

        val noPersonalizedLearning =
            (imeOptions and ImeOptionFlags.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        val imeActionFlag = imeOptions and ImeOptionFlags.IME_MASK_ACTION
        val isSearchOrGoAction =
            imeActionFlag == ImeOptionFlags.IME_ACTION_SEARCH || imeActionFlag == ImeOptionFlags.IME_ACTION_GO

        val fieldContext = when {
            inputClass == InputTypeFlags.TYPE_CLASS_TEXT &&
                (variation == InputTypeFlags.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                    variation == InputTypeFlags.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS) -> FieldContext.EMAIL
            inputClass == InputTypeFlags.TYPE_CLASS_TEXT &&
                variation == InputTypeFlags.TYPE_TEXT_VARIATION_URI -> FieldContext.URI
            else -> FieldContext.NORMAL
        }

        val lowerHint = hintText?.lowercase().orEmpty()
        val isSearchHint = "поиск" in lowerHint || "search" in lowerHint
        val isLoginField = !isSearchOrGoAction && !isSearchHint && (
            fieldContext == FieldContext.EMAIL ||
                (lowerHint.isNotEmpty() && loginHintKeywords.any { it in lowerHint }) ||
                autofillHints.any { it.lowercase() in loginAutofillHints }
            )

        val initialLayer = when (inputClass) {
            InputTypeFlags.TYPE_CLASS_NUMBER,
            InputTypeFlags.TYPE_CLASS_DATETIME,
            -> KeyboardLayer.NUMPAD
            InputTypeFlags.TYPE_CLASS_PHONE -> KeyboardLayer.PHONE
            else -> KeyboardLayer.LETTERS
        }

        // Google Search, Gemini, Chrome Omnibox, and Compose search bars commonly set
        // TYPE_TEXT_FLAG_NO_SUGGESTIONS or TYPE_TEXT_VARIATION_URI. Keep T9 suggestions
        // active for all letter fields except passwords and email/login fields.
        val allowTextSuggestions = initialLayer == KeyboardLayer.LETTERS && !isPassword && !isLoginField

        val policy = when {
            isPassword -> InputPolicy(
                mode = PrivacyMode.PASSWORD_FIELD,
                allowLearning = false,
                allowPersonalRead = false,
                allowSuggestions = false,
                allowGlide = false,
                allowClipboardCapture = false,
                // Automatically show Incognito theme & hat-and-glasses badge on password fields
                useIncognitoTheme = true,
            )
            manualIncognito || noPersonalizedLearning || isLoginField -> InputPolicy(
                mode = PrivacyMode.INCOGNITO,
                allowLearning = false,
                allowPersonalRead = false,
                allowSuggestions = allowTextSuggestions,
                allowGlide = allowTextSuggestions,
                allowClipboardCapture = false,
                useIncognitoTheme = true,
            )
            else -> InputPolicy(
                mode = PrivacyMode.NORMAL,
                allowLearning = true,
                allowPersonalRead = true,
                allowSuggestions = allowTextSuggestions,
                allowGlide = allowTextSuggestions,
                allowClipboardCapture = true,
                useIncognitoTheme = false,
            )
        }

        val imeAction = if ((imeOptions and ImeOptionFlags.IME_FLAG_NO_ENTER_ACTION) != 0) {
            ImeActionType.ENTER
        } else {
            when (imeOptions and ImeOptionFlags.IME_MASK_ACTION) {
                ImeOptionFlags.IME_ACTION_SEND -> ImeActionType.SEND
                ImeOptionFlags.IME_ACTION_SEARCH -> ImeActionType.SEARCH
                ImeOptionFlags.IME_ACTION_DONE -> ImeActionType.DONE
                ImeOptionFlags.IME_ACTION_NEXT -> ImeActionType.NEXT
                ImeOptionFlags.IME_ACTION_GO -> ImeActionType.GO
                else -> ImeActionType.ENTER
            }
        }

        val autoCapMode = if (isPassword || fieldContext != FieldContext.NORMAL || inputClass != InputTypeFlags.TYPE_CLASS_TEXT) {
            AutoCapMode.NONE
        } else {
            when {
                (flags and InputTypeFlags.TYPE_TEXT_FLAG_CAP_CHARACTERS) != 0 -> AutoCapMode.CHARACTERS
                (flags and InputTypeFlags.TYPE_TEXT_FLAG_CAP_WORDS) != 0 -> AutoCapMode.WORDS
                (flags and InputTypeFlags.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0 -> AutoCapMode.SENTENCES
                else -> AutoCapMode.NONE
            }
        }

        return ResolvedInputContext(
            policy = policy,
            initialLayer = initialLayer,
            imeAction = imeAction,
            fieldContext = fieldContext,
            autoCapMode = autoCapMode,
            preferLatin = fieldContext == FieldContext.EMAIL || fieldContext == FieldContext.URI,
        )
    }
}
