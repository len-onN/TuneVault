package com.personal.tunevault.data.repository

import com.personal.tunevault.data.local.datastore.UserPreferencesDataStore
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.repository.PreferencesRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

@Singleton
class PreferencesRepositoryImpl @Inject constructor(
    private val dataStore: UserPreferencesDataStore
) : PreferencesRepository {

    override fun observePreferences(): Flow<UserPreferences> = dataStore.preferences

    override suspend fun getPreferences(): UserPreferences = dataStore.getPreferences()

    override suspend fun setDefaultVideoQuality(quality: VideoQuality) {
        dataStore.setDefaultVideoQuality(quality)
    }

    override suspend fun setDefaultAudioFormat(format: AudioFormat) {
        dataStore.setDefaultAudioFormat(format)
    }

    override suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.setOnboardingCompleted(completed)
    }

    override suspend fun setPrimaryRootUri(treeUri: String?) {
        dataStore.setPrimaryRootUri(treeUri)
    }

    override suspend fun setYtDlpVersion(version: String?) {
        dataStore.setYtDlpVersion(version)
    }
}
