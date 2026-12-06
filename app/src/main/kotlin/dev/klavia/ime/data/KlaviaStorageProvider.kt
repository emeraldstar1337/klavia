package dev.klavia.ime.data

import android.content.Context
import android.os.UserManager

/**
 * Process-wide Direct-Boot-safe holder ensuring KlaviaInputMethodService and SettingsActivity
 * share:
 * 1. A single Device-Encrypted [PreferencesRepository] (survives reboots & works in BFU Direct Boot).
 * 2. A single Credential-Encrypted Room [DirectBootStorageGateway] (never instantiated while locked).
 */
object KlaviaStorageProvider {
    @Volatile
    private var prefsRepo: PreferencesRepository? = null

    @Volatile
    private var gateway: DirectBootStorageGateway? = null

    fun preferencesRepository(context: Context): PreferencesRepository {
        return prefsRepo ?: synchronized(this) {
            prefsRepo ?: PreferencesRepository.createForProcess(context).also { prefsRepo = it }
        }
    }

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
