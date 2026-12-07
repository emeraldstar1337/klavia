package dev.klavia.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputPolicyResolverTest {

    @Test
    fun normalTextFieldAllowsLearningSuggestionsGlideAndClipboard() {
        val resolved = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_FLAG_CAP_SENTENCES,
            imeOptions = ImeOptionFlags.IME_ACTION_SEND,
            manualIncognito = false,
        )

        assertEquals(PrivacyMode.NORMAL, resolved.policy.mode)
        assertTrue(resolved.policy.allowLearning)
        assertTrue(resolved.policy.allowPersonalRead)
        assertTrue(resolved.policy.allowSuggestions)
        assertTrue(resolved.policy.allowGlide)
        assertTrue(resolved.policy.allowClipboardCapture)
        assertFalse(resolved.policy.useIncognitoTheme)
        assertEquals(KeyboardLayer.LETTERS, resolved.initialLayer)
        assertEquals(ImeActionType.SEND, resolved.imeAction)
        assertEquals(AutoCapMode.SENTENCES, resolved.autoCapMode)
    }

    @Test
    fun manualIncognitoBlocksBothReadAndWriteWhileKeepingStaticT9AndGlide() {
        val resolved = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_TEXT,
            imeOptions = ImeOptionFlags.IME_ACTION_NONE,
            manualIncognito = true,
        )

        assertEquals(PrivacyMode.INCOGNITO, resolved.policy.mode)
        assertFalse(resolved.policy.allowLearning)
        assertFalse(resolved.policy.allowPersonalRead)
        assertFalse(resolved.policy.allowClipboardCapture)
        assertTrue(resolved.policy.allowSuggestions)
        assertTrue(resolved.policy.allowGlide)
        assertTrue(resolved.policy.useIncognitoTheme)
    }

    @Test
    fun appNoPersonalizedLearningFlagEnablesIncognitoModeAndTheme() {
        val resolved = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_TEXT,
            imeOptions = ImeOptionFlags.IME_FLAG_NO_PERSONALIZED_LEARNING or ImeOptionFlags.IME_ACTION_SEARCH,
            manualIncognito = false,
        )

        assertEquals(PrivacyMode.INCOGNITO, resolved.policy.mode)
        assertFalse(resolved.policy.allowLearning)
        assertFalse(resolved.policy.allowPersonalRead)
        assertTrue(resolved.policy.allowSuggestions)
        assertTrue(resolved.policy.allowGlide)
        assertTrue(resolved.policy.useIncognitoTheme)
        assertEquals(ImeActionType.SEARCH, resolved.imeAction)
    }

    @Test
    fun passwordFieldsAutomaticallyEnableIncognitoThemeAndDisableT9AndGlide() {
        val passwordTypes = listOf(
            InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_VARIATION_PASSWORD,
            InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputTypeFlags.TYPE_CLASS_NUMBER or InputTypeFlags.TYPE_NUMBER_VARIATION_PASSWORD,
        )

        for (type in passwordTypes) {
            val resolved = InputPolicyResolver.resolve(
                inputType = type,
                imeOptions = ImeOptionFlags.IME_ACTION_DONE,
                manualIncognito = false,
            )
            assertEquals(PrivacyMode.PASSWORD_FIELD, resolved.policy.mode)
            assertTrue("Password field must automatically activate incognito mode & badge", resolved.policy.useIncognitoTheme)
            assertFalse(resolved.policy.allowLearning)
            assertFalse(resolved.policy.allowPersonalRead)
            assertFalse(resolved.policy.allowSuggestions)
            assertFalse(resolved.policy.allowGlide)
            assertFalse(resolved.policy.allowClipboardCapture)
        }
    }

    @Test
    fun specializedInputTypesRouteToNumpadPhoneEmailAndUri() {
        val numberPin = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_NUMBER or InputTypeFlags.TYPE_NUMBER_VARIATION_PASSWORD,
            imeOptions = ImeOptionFlags.IME_ACTION_DONE,
            manualIncognito = false,
        )
        assertEquals(KeyboardLayer.NUMPAD, numberPin.initialLayer)

        val phone = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_PHONE,
            imeOptions = ImeOptionFlags.IME_ACTION_NEXT,
            manualIncognito = false,
        )
        assertEquals(KeyboardLayer.PHONE, phone.initialLayer)
        assertEquals(ImeActionType.NEXT, phone.imeAction)

        val email = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            imeOptions = ImeOptionFlags.IME_ACTION_NEXT,
            manualIncognito = false,
        )
        assertEquals(FieldContext.EMAIL, email.fieldContext)
        assertTrue(email.preferLatin)

        val uri = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_VARIATION_URI,
            imeOptions = ImeOptionFlags.IME_ACTION_GO,
            manualIncognito = false,
        )
        assertEquals(FieldContext.URI, uri.fieldContext)
        assertTrue(uri.preferLatin)
        assertEquals(ImeActionType.GO, uri.imeAction)
    }

    @Test
    fun loginAndEmailFieldsAutoActivateIncognitoWhileNormalUriStaysNormal() {
        val email = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            imeOptions = ImeOptionFlags.IME_ACTION_NEXT,
            manualIncognito = false,
        )
        assertEquals(PrivacyMode.INCOGNITO, email.policy.mode)
        assertTrue("Email/login field must auto-enable incognito theme", email.policy.useIncognitoTheme)
        assertFalse(email.policy.allowClipboardCapture)

        val loginByHint = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_TEXT,
            imeOptions = ImeOptionFlags.IME_ACTION_NEXT,
            manualIncognito = false,
            hintText = "Введите логин",
        )
        assertEquals(PrivacyMode.INCOGNITO, loginByHint.policy.mode)
        assertTrue("Login hint must auto-enable incognito", loginByHint.policy.useIncognitoTheme)

        val loginByAutofill = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_TEXT,
            imeOptions = ImeOptionFlags.IME_ACTION_NEXT,
            manualIncognito = false,
            autofillHints = listOf("username"),
        )
        assertEquals(PrivacyMode.INCOGNITO, loginByAutofill.policy.mode)
        assertTrue(loginByAutofill.policy.useIncognitoTheme)

        val uri = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_VARIATION_URI,
            imeOptions = ImeOptionFlags.IME_ACTION_GO,
            manualIncognito = false,
        )
        assertEquals(PrivacyMode.NORMAL, uri.policy.mode)
        assertTrue("Normal URI field stays readable for clipboard", uri.policy.allowPersonalRead)
        assertTrue("Chrome/address bar URI field keeps T9 suggestions active", uri.policy.allowSuggestions)
        assertFalse(uri.policy.useIncognitoTheme)
    }

    @Test
    fun googleSearchAndGeminiFieldsKeepSuggestionsActiveEvenWithNoSuggestionsFlag() {
        val googleSearch = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            imeOptions = ImeOptionFlags.IME_ACTION_SEARCH,
            manualIncognito = false,
            hintText = "Поиск в Google",
        )
        assertEquals(PrivacyMode.NORMAL, googleSearch.policy.mode)
        assertTrue("Google Search bar must keep suggestions enabled", googleSearch.policy.allowSuggestions)
        assertTrue("Google Search bar must keep glide enabled", googleSearch.policy.allowGlide)

        val geminiPrompt = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            imeOptions = ImeOptionFlags.IME_ACTION_SEND,
            manualIncognito = false,
            hintText = "Спросите Gemini",
        )
        assertTrue("Gemini prompt must keep suggestions enabled", geminiPrompt.policy.allowSuggestions)

        val mailSearch = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_TEXT,
            imeOptions = ImeOptionFlags.IME_ACTION_SEARCH,
            manualIncognito = false,
            hintText = "Поиск email",
        )
        assertEquals(PrivacyMode.NORMAL, mailSearch.policy.mode)
        assertTrue("Search bar mentioning email must NOT be misclassified as a login field", mailSearch.policy.allowSuggestions)

        val browserGoSearch = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_TEXT,
            imeOptions = ImeOptionFlags.IME_ACTION_GO,
            manualIncognito = false,
            hintText = "Поиск в почте",
        )
        assertEquals(PrivacyMode.NORMAL, browserGoSearch.policy.mode)
        assertEquals(ImeActionType.GO, browserGoSearch.imeAction)
        assertTrue(browserGoSearch.policy.allowSuggestions)
    }
}
