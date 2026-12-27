package com.personal.tunevault.data.local.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.model.VideoQuality
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

@Singleton
class UserPreferencesDataStore @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    val preferences: Flow<UserPreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map(::mapToUserPreferences)

    suspend fun getPreferences(): UserPreferences = preferences.first()

    suspend fun setDefaultVideoQuality(quality: VideoQuality) {
        dataStore.edit { prefs ->
            prefs[KEY_DEFAULT_VIDEO_QUALITY] = quality.name
        }
    }

    suspend fun setDefaultAudioFormat(format: AudioFormat) {
        dataStore.edit { prefs ->
            prefs[KEY_DEFAULT_AUDIO_FORMAT] = format.name
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_ONBOARDING_COMPLETED] = completed
        }
    }

    suspend fun setPrimaryRootUri(treeUri: String?) {
        dataStore.edit { prefs ->
            if (treeUri.isNullOrBlank()) {
                prefs.remove(KEY_PRIMARY_ROOT_URI)
            } else {
                prefs[KEY_PRIMARY_ROOT_URI] = treeUri
            }
        }
    }

    suspend fun setYtDlpVersion(version: String?) {
        dataStore.edit { prefs ->
            if (version.isNullOrBlank()) {
                prefs.remove(KEY_YT_DLP_VERSION)
            } else {
                prefs[KEY_YT_DLP_VERSION] = version
            }
        }
    }

    private fun mapToUserPreferences(prefs: Preferences): UserPreferences {
        val videoQuality = prefs[KEY_DEFAULT_VIDEO_QUALITY]
            ?.let { raw -> VideoQuality.entries.firstOrNull { it.name == raw } }
            ?: VideoQuality.P720
        val audioFormat = prefs[KEY_DEFAULT_AUDIO_FORMAT]
            ?.let { raw -> AudioFormat.entries.firstOrNull { it.name == raw } }
            ?: AudioFormat.AUTO

        return UserPreferences(
            defaultVideoQuality = videoQuality,
            defaultAudioFormat = audioFormat,
            onboardingCompleted = prefs[KEY_ONBOARDING_COMPLETED] ?: false,
            primaryRootUri = prefs[KEY_PRIMARY_ROOT_URI],
            ytDlpVersion = prefs[KEY_YT_DLP_VERSION]
        )
    }

    companion object {
        const val PREFERENCES_FILE_NAME = "tunevault_preferences.preferences_pb"

        private val KEY_DEFAULT_VIDEO_QUALITY = stringPreferencesKey("default_video_quality")
        private val KEY_DEFAULT_AUDIO_FORMAT = stringPreferencesKey("default_audio_format")
        private val KEY_ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        private val KEY_PRIMARY_ROOT_URI = stringPreferencesKey("primary_root_uri")
        private val KEY_YT_DLP_VERSION = stringPreferencesKey("yt_dlp_version")
    }
}
