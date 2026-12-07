package dev.klavia.ime.data

import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import dev.klavia.core.model.KeyboardLanguage
import dev.klavia.core.model.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PreferencesRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun settingsPersistAcrossSimulatedRebootIncludingAmoledAndAutoCapitalize() = runBlocking {
        val deFile = File(tempFolder.newFolder("de_storage"), "klavia_device_settings.preferences_pb")

        // Session 1: User toggles AMOLED black, disables auto-capitalize, picks custom accent & dark theme
        val job1 = SupervisorJob()
        val scope1 = CoroutineScope(job1 + Dispatchers.IO)
        try {
            val store1 = PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = scope1,
                produceFile = { deFile },
            )
            val repo1 = PreferencesRepository(dataStore = store1, scope = scope1)
            repo1.update {
                it.copy(
                    amoledBlack = true,
                    autoCapitalize = false,
                    themeMode = ThemeMode.DARK,
                    customAccentArgb = 0xFF00AA88L,
                    expandPrimarySuggestion = false,
                    activeLanguage = KeyboardLanguage.EN,
                )
            }
            val saved1 = repo1.persistedSettings.first()
            assertTrue(saved1.amoledBlack)
            assertFalse(saved1.autoCapitalize)
        } finally {
            job1.cancelAndJoin()
        }

        // Session 2 (after reboot): brand-new DataStore + PreferencesRepository reads exact persisted DE file
        val job2 = SupervisorJob()
        val scope2 = CoroutineScope(job2 + Dispatchers.IO)
        try {
            val store2 = PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = scope2,
                produceFile = { deFile },
            )
            val repo2 = PreferencesRepository(dataStore = store2, scope = scope2)
            val restored = repo2.persistedSettings.first()
            assertTrue("amoledBlack must persist across reboot", restored.amoledBlack)
            assertFalse("autoCapitalize=false must persist across reboot", restored.autoCapitalize)
            assertEquals(ThemeMode.DARK, restored.themeMode)
            assertEquals(0xFF00AA88L, restored.customAccentArgb)
            assertFalse(restored.expandPrimarySuggestion)
            assertEquals(KeyboardLanguage.EN, restored.activeLanguage)
        } finally {
            job2.cancelAndJoin()
        }
    }

    @Test
    fun legacyCredentialFileMigratesToDeviceProtectedFileWithoutOverwritingExistingDe() = runBlocking {
        val ceFile = File(tempFolder.newFolder("ce_storage"), "klavia_device_settings.preferences_pb")
        val deFile = File(tempFolder.newFolder("de_storage"), "klavia_device_settings.preferences_pb")

        // Populate legacy CE file (as v1.0.2 wrote via preferencesDataStore delegate)
        val ceJob = SupervisorJob()
        val ceScope = CoroutineScope(ceJob + Dispatchers.IO)
        try {
            val ceStore = PreferenceDataStoreFactory.create(scope = ceScope, produceFile = { ceFile })
            val ceRepo = PreferencesRepository(dataStore = ceStore, scope = ceScope)
            ceRepo.update { it.copy(amoledBlack = true, autoCapitalize = false) }
        } finally {
            ceJob.cancelAndJoin()
        }

        // First migration copies CE -> DE
        assertTrue(PreferencesRepository.migrateLegacyFileIfNeeded(ceFile, deFile))
        assertTrue(deFile.isFile && deFile.length() > 0L)

        // Second migration must NOT overwrite existing DE file
        assertFalse(PreferencesRepository.migrateLegacyFileIfNeeded(ceFile, deFile))

        val deJob = SupervisorJob()
        val deScope = CoroutineScope(deJob + Dispatchers.IO)
        try {
            val deStore = PreferenceDataStoreFactory.create(scope = deScope, produceFile = { deFile })
            val deRepo = PreferencesRepository(dataStore = deStore, scope = deScope)
            val loaded = deRepo.persistedSettings.first()
            assertTrue(loaded.amoledBlack)
            assertFalse(loaded.autoCapitalize)
        } finally {
            deJob.cancelAndJoin()
        }
    }
}
