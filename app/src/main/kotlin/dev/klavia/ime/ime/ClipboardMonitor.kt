package dev.klavia.ime.ime

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import dev.klavia.core.model.InputPolicy
import dev.klavia.core.model.KlaviaSettings
import dev.klavia.ime.data.DirectBootStorageGateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Listens to Android's ClipboardManager while Klavia IME is active.
 * Respects Direct Boot, Incognito / Password InputPolicy, and Android 13+ EXTRA_IS_SENSITIVE.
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
        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

    private var registered = false

    private val listener = ClipboardManager.OnPrimaryClipChangedListener {
        captureCurrentClip()
    }

    fun start() {
        if (registered) return
        clipboardManager?.addPrimaryClipChangedListener(listener)
        registered = true
    }

    fun stop() {
        if (!registered) return
        clipboardManager?.removePrimaryClipChangedListener(listener)
        registered = false
    }

    private fun captureCurrentClip() {
        val settings = settingsProvider()
        if (!settings.clipboardHistoryEnabled) return
        val policy = policyProvider()
        if (!policy.allowClipboardCapture) return

        val clip = runCatching { clipboardManager?.primaryClip }.getOrNull() ?: return
        val desc = clip.description
        val isSensitive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            desc?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true
        } else {
            false
        }
        if (isSensitive) return

        val text = if (clip.itemCount > 0) {
            runCatching { clip.getItemAt(0).coerceToText(context)?.toString() }.getOrNull()
        } else {
            null
        }
        if (text.isNullOrBlank()) return

        scope.launch {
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
