package dev.klavia.ime.data

import android.content.Context
import android.os.UserManager

/**
 * Process-wide Direct-Boot-safe holder ensuring KlaviaInputMethodService and SettingsActivity
 * share a single Room KlaviaDatabase instance (never instantiated while device is locked).
 */
object KlaviaStorageProvider {
    @Volatile
    private var gateway: DirectBootStorageGateway? = null

    fun storageGateway(context: Context): DirectBootStorageGateway {
        return gateway ?: synchronized(this) {
            gateway ?: run {
                val appContext = context.applicationContext
                val userManager = appContext.getSystemService(UserManager::class.java)
                DirectBootStorageGateway(
                    isUserUnlockedProvider = { userManager?.isUserUnlocked != false },
                    storeFactory = { RoomPersonalStore(KlaviaDatabase.create(appContext)) },
                ).also { gateway = it }
            }
        }
    }
}
