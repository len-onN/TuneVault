package com.personal.tunevault.data.local.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.model.VideoQuality
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UserPreferencesDataStoreTest {

    @Test
    fun `returns defaults when preferences file is empty`() = runTest {
        val prefs = UserPreferencesDataStore(InMemoryPreferencesDataStore())

        val result = prefs.getPreferences()
        assertEquals(UserPreferences(), result)
        assertEquals(AudioFormat.AUTO, result.defaultAudioFormat)
    }

    @Test
    fun `preserves explicitly persisted legacy M4A preference`() = runTest {
        val dataStore = InMemoryPreferencesDataStore()
        dataStore.edit { mutable ->
            mutable[stringPreferencesKey("default_audio_format")] = "M4A"
        }

        val prefs = UserPreferencesDataStore(dataStore).getPreferences()
        assertEquals(AudioFormat.M4A, prefs.defaultAudioFormat)
    }

    @Test
    fun `persists and clears all user preference fields`() = runTest {
        val prefs = UserPreferencesDataStore(InMemoryPreferencesDataStore())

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
        val dataStore = InMemoryPreferencesDataStore()
        dataStore.edit { mutable ->
            mutable[stringPreferencesKey("default_video_quality")] = "P4K_FUTURE"
            mutable[stringPreferencesKey("default_audio_format")] = "FLAC_FUTURE"
        }

        val prefs = UserPreferencesDataStore(dataStore).getPreferences()

        assertEquals(VideoQuality.P720, prefs.defaultVideoQuality)
        assertEquals(AudioFormat.AUTO, prefs.defaultAudioFormat)
    }

    private class InMemoryPreferencesDataStore(
        initial: Preferences = emptyPreferences()
    ) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)
        override val data: Flow<Preferences> = state

        override suspend fun updateData(
            transform: suspend (t: Preferences) -> Preferences
        ): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }
    }
}
