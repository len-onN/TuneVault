package com.personal.tunevault

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.data.media.NativeBinaryInitializer
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class TuneVaultApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var nativeBinaryInitializer: NativeBinaryInitializer

    @Inject
    lateinit var dispatchers: DispatcherProvider

    private val warmupScope by lazy {
        CoroutineScope(SupervisorJob() + dispatchers.io)
    }

    override fun onCreate() {
        super.onCreate()
        // ADR-06 Part B.1: pre-warm yt-dlp/FFmpeg extraction asynchronously on app boot.
        // Concurrent callers (e.g. ShareReceiverActivity) safely join initMutex without races.
        warmupScope.launch {
            runCatching { nativeBinaryInitializer.ensureInitialized() }
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
}
