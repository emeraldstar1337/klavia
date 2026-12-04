package dev.klavia.ime.ime

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.runtime.Immutable
import dev.klavia.core.model.InputPolicy
import dev.klavia.core.model.KlaviaSettings
import dev.klavia.ime.data.DirectBootStorageGateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@Immutable
data class ClipboardSuggestion(
    val text: String,
    val isSensitive: Boolean,
    val timestampMs: Long,
) {
    val displayPreview: String
        get() = if (isSensitive) {
            "••••••••"
        } else {
            text.replace(Regex("\\s+"), " ").trim()
        }
}

/**
 * Listens to Android's ClipboardManager while Klavia IME is active.
 * - Surfaces freshly copied plain text as a 1-tap paste pill in the suggestion strip (in-memory only).
 * - Never calls coerceToText() (which triggers slow ContentResolver IPC on screenshots/URIs).
 * - Always interacts with ClipboardManager on the Main Looper to avoid OEM background-thread crashes.
 * - Respects Direct Boot, Incognito / Password InputPolicy, and Android 13+ EXTRA_IS_SENSITIVE.
 */
class ClipboardMonitor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val storageGateway: DirectBootStorageGateway,
    private val policyProvider: () -> InputPolicy,
    private val settingsProvider: () -> KlaviaSettings,
    private val onHistoryUpdated: () -> Unit,
) {
    private val clipboardManager: ClipboardManager? =
        runCatching { context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager }.getOrNull()

    private val _freshSuggestion = MutableStateFlow<ClipboardSuggestion?>(null)
    val freshSuggestion: StateFlow<ClipboardSuggestion?> = _freshSuggestion.asStateFlow()

    private var registered = false
    private var dismissedSignature: String? = null
    private var lastRecordedSignature: String? = null

    private val listener = ClipboardManager.OnPrimaryClipChangedListener {
        captureCurrentClip(fromFocusCheck = false)
    }

    fun start() {
        if (registered) return
        runCatching {
            clipboardManager?.addPrimaryClipChangedListener(listener)
            registered = true
        }
    }

    fun stop() {
        if (!registered) return
        runCatching { clipboardManager?.removePrimaryClipChangedListener(listener) }
        registered = false
    }

    /**
     * Posts a post-frame check on the Main Looper when the IME gains input focus so
     * clips copied before the keyboard opened surface immediately without blocking frame 1.
     */
    fun checkOnInputFocus() {
        val current = _freshSuggestion.value
        if (current != null) {
            val maxAge = if (current.isSensitive) SENSITIVE_SUGGESTION_TTL_MS else NORMAL_SUGGESTION_TTL_MS
            if (System.currentTimeMillis() - current.timestampMs > maxAge) {
                _freshSuggestion.value = null
            }
        }
        scope.launch(Dispatchers.Main) {
            captureCurrentClip(fromFocusCheck = true)
        }
    }

    fun dismissSuggestion() {
        val current = _freshSuggestion.value
        if (current != null) {
            dismissedSignature = clipSignature(current.text, current.timestampMs)
        }
        _freshSuggestion.value = null
    }

    fun dismissIfMatches(pastedText: String) {
        if (_freshSuggestion.value?.text == pastedText) {
            dismissSuggestion()
        }
    }

    private fun captureCurrentClip(fromFocusCheck: Boolean) {
        val manager = clipboardManager ?: return
        val hasClip = runCatching { manager.hasPrimaryClip() }.getOrDefault(false)
        if (!hasClip) return

        val desc = runCatching { manager.primaryClipDescription }.getOrNull()
        val hasTextMime = desc != null && (
            desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
                desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
            )
        if (!hasTextMime) return

        val clip = runCatching { manager.primaryClip }.getOrNull() ?: return
        val isSensitive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            desc.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true
        } else {
            false
        }

        // Read direct plain text ONLY (never coerceToText which opens ContentResolver URIs for screenshots/files)
        val rawText = if (clip.itemCount > 0) {
            runCatching { clip.getItemAt(0)?.text?.toString() }.getOrNull()
        } else {
            null
        }
        if (rawText.isNullOrBlank()) return
        val text = rawText.take(4000)

        val now = System.currentTimeMillis()
        val clipTs = desc.timestamp.takeIf { it > 0L } ?: now
        val sig = clipSignature(text, clipTs)
        val maxAge = if (isSensitive) SENSITIVE_SUGGESTION_TTL_MS else NORMAL_SUGGESTION_TTL_MS
        val isFresh = !fromFocusCheck || (now - clipTs) in 0L..maxAge

        if (isFresh && sig != dismissedSignature) {
            _freshSuggestion.value = ClipboardSuggestion(
                text = text,
                isSensitive = isSensitive,
                timestampMs = clipTs,
            )
        }

        val settings = settingsProvider()
        val policy = policyProvider()
        if (!isSensitive && settings.clipboardHistoryEnabled && policy.allowClipboardCapture && sig != lastRecordedSignature) {
            lastRecordedSignature = sig
            scope.launch(Dispatchers.IO) {
                runCatching {
                    storageGateway.recordClipboardItem(
                        text = text,
                        isSensitive = false,
                        policy = policy,
                        retentionHours = settings.clipboardRetentionHours,
                    )
                    onHistoryUpdated()
                }
            }
        }
    }

    private fun clipSignature(text: String, timestampMs: Long): String =
        "$timestampMs:${text.hashCode()}:${text.length}"

    companion object {
        private const val NORMAL_SUGGESTION_TTL_MS = 3 * 60 * 1000L
        private const val SENSITIVE_SUGGESTION_TTL_MS = 60 * 1000L
    }
}
