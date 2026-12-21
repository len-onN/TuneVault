package com.personal.tunevault.data.local.datastore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.model.VideoQuality
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class UserPreferencesDataStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `returns defaults when preferences file is empty`() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempFolder.newFile("defaults.preferences_pb") }
        )
        val prefs = UserPreferencesDataStore(dataStore)

        assertEquals(UserPreferences(), prefs.getPreferences())
    }

    @Test
    fun `persists and clears all user preference fields`() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempFolder.newFile("persist.preferences_pb") }
        )
        val prefs = UserPreferencesDataStore(dataStore)

        prefs.setDefaultVideoQuality(VideoQuality.P1080)
        prefs.setDefaultAudioFormat(AudioFormat.OPUS)
        prefs.setOnboardingCompleted(true)
        prefs.setPrimaryRootUri("content://tree/primary%3ATuneVault")
        prefs.setYtDlpVersion("2026.11.01")

        assertEquals(
            UserPreferences(
                defaultVideoQuality = VideoQuality.P1080,
                defaultAudioFormat = AudioFormat.OPUS,
                onboardingCompleted = true,
                primaryRootUri = "content://tree/primary%3ATuneVault",
                ytDlpVersion = "2026.11.01"
            ),
            prefs.getPreferences()
        )

        prefs.setPrimaryRootUri("   ")
        prefs.setYtDlpVersion(null)

        val cleared = prefs.getPreferences()
        assertNull(cleared.primaryRootUri)
        assertNull(cleared.ytDlpVersion)
    }

    @Test
    fun `unknown persisted enum strings fall back safely to defaults`() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempFolder.newFile("fallback.preferences_pb") }
        )
        dataStore.edit { mutable ->
            mutable[stringPreferencesKey("default_video_quality")] = "P4K_FUTURE"
            mutable[stringPreferencesKey("default_audio_format")] = "FLAC_FUTURE"
        }

        val prefs = UserPreferencesDataStore(dataStore).getPreferences()

        assertEquals(VideoQuality.P720, prefs.defaultVideoQuality)
        assertEquals(AudioFormat.M4A, prefs.defaultAudioFormat)
    }
}
