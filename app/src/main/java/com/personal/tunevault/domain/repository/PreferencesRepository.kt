package com.personal.tunevault.domain.repository

import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.UserPreferences
import com.personal.tunevault.domain.model.VideoQuality
import kotlinx.coroutines.flow.Flow

interface PreferencesRepository {
    fun observePreferences(): Flow<UserPreferences>

    suspend fun getPreferences(): UserPreferences

    suspend fun setDefaultVideoQuality(quality: VideoQuality)

    suspend fun setDefaultAudioFormat(format: AudioFormat)

    suspend fun setOnboardingCompleted(completed: Boolean)

    suspend fun setPrimaryRootUri(treeUri: String?)

    suspend fun setYtDlpVersion(version: String?)
}
