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
    fun passwordFieldsDisableT9GlideAndLearningWithoutFlashingIncognitoTheme() {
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
            assertFalse("Password field must not flash incognito theme", resolved.policy.useIncognitoTheme)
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
    fun emailAndUriNormalFieldsKeepPersonalClipboardReadableAndManualIncognitoStaysDarkOnPassword() {
        val email = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            imeOptions = ImeOptionFlags.IME_ACTION_NEXT,
            manualIncognito = false,
        )
        assertTrue("Email field must allow reading clipboard/recent emojis", email.policy.allowPersonalRead)
        assertFalse("Email field must disable T9 suggestions", email.policy.allowSuggestions)
        assertFalse(email.policy.useIncognitoTheme)

        val uri = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_VARIATION_URI,
            imeOptions = ImeOptionFlags.IME_ACTION_GO,
            manualIncognito = false,
        )
        assertTrue("URI field must allow reading clipboard/recent emojis", uri.policy.allowPersonalRead)

        val passwordWithManualIncognito = InputPolicyResolver.resolve(
            inputType = InputTypeFlags.TYPE_CLASS_TEXT or InputTypeFlags.TYPE_TEXT_VARIATION_PASSWORD,
            imeOptions = ImeOptionFlags.IME_ACTION_DONE,
            manualIncognito = true,
        )
        assertEquals(PrivacyMode.PASSWORD_FIELD, passwordWithManualIncognito.policy.mode)
        assertTrue("Manual incognito should stay dark on password fields", passwordWithManualIncognito.policy.useIncognitoTheme)
    }
}
