package com.personal.tunevault.data.remote.youtube

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class YtDlpUpdateChannel {
    NIGHTLY,
    STABLE
}

enum class YtDlpRawUpdateStatus {
    DONE,
    ALREADY_UP_TO_DATE
}

data class YtDlpRawResponse(
    val out: String,
    val err: String,
    val exitCode: Int
)

/**
 * Abstraction over `YoutubeDL` static calls so execution, updates, and 403 recovery
 * can be deterministically unit-tested without Android runtime binaries.
 */
interface YtDlpEngine {
    fun execute(
        request: YoutubeDLRequest,
        processId: String? = null,
        onProgress: ((Float, Long, String) -> Unit)? = null
    ): YtDlpRawResponse

    fun destroyProcessById(processId: String): Boolean

    fun updateYoutubeDL(channel: YtDlpUpdateChannel): YtDlpRawUpdateStatus?

    fun hasCompletedOnlineUpdate(): Boolean

    fun readInstalledVersion(): String?
}

@Singleton
class AndroidYtDlpEngine @Inject constructor(
    @param:ApplicationContext private val context: Context
) : YtDlpEngine {

    override fun execute(
        request: YoutubeDLRequest,
        processId: String?,
        onProgress: ((Float, Long, String) -> Unit)?
    ): YtDlpRawResponse {
        val response = if (onProgress != null) {
            YoutubeDL.getInstance().execute(request, processId, onProgress)
        } else {
            YoutubeDL.getInstance().execute(request, processId)
        }
        return YtDlpRawResponse(
            out = response.out,
            err = response.err,
            exitCode = response.exitCode
        )
    }

    override fun destroyProcessById(processId: String): Boolean =
        YoutubeDL.getInstance().destroyProcessById(processId)

    override fun updateYoutubeDL(channel: YtDlpUpdateChannel): YtDlpRawUpdateStatus? {
        val mappedChannel = when (channel) {
            YtDlpUpdateChannel.NIGHTLY -> YoutubeDL.UpdateChannel.NIGHTLY
            YtDlpUpdateChannel.STABLE -> YoutubeDL.UpdateChannel.STABLE
        }
        return when (YoutubeDL.getInstance().updateYoutubeDL(context, mappedChannel)) {
            YoutubeDL.UpdateStatus.DONE -> YtDlpRawUpdateStatus.DONE
            YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> YtDlpRawUpdateStatus.ALREADY_UP_TO_DATE
            null -> null
        }
    }

    override fun hasCompletedOnlineUpdate(): Boolean =
        !runCatching { YoutubeDL.getInstance().version(context) }
            .getOrNull()
            .isNullOrBlank()

    override fun readInstalledVersion(): String? {
        val versionName = runCatching { YoutubeDL.getInstance().versionName(context) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
        if (versionName != null) return versionName

        val versionTag = runCatching { YoutubeDL.getInstance().version(context) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
        if (versionTag != null) return versionTag

        return readBundledZipappVersion()
    }

    private fun readBundledZipappVersion(): String? = runCatching {
        val zipappFile = File(context.noBackupFilesDir, YTDLP_ZIPAPP_RELATIVE_PATH)
        if (!zipappFile.isFile) return@runCatching null
        ZipFile(zipappFile).use { zip ->
            val entry = zip.getEntry(VERSION_ENTRY_PATH) ?: return@use null
            zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { reader ->
                VERSION_REGEX.find(reader.readText())?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            }
        }
    }.getOrNull()

    companion object {
        private const val YTDLP_ZIPAPP_RELATIVE_PATH = "youtubedl-android/yt-dlp/yt-dlp"
        private const val VERSION_ENTRY_PATH = "yt_dlp/version.py"
        private val VERSION_REGEX = Regex("""__version__\s*=\s*['"]([^'"]+)['"]""")
    }
}

/**
 * Writer-preferring asynchronous read/write gate preventing `YoutubeDLUpdater`
 * (`FileUtils.deleteDirectory(ytdlpDir)`) from running concurrently with `YoutubeDL.execute`.
 *
 * Never call [withWriteLock] from inside [withReadLock].
 */
class ExtractorExecutionGate {
    private val mutex = Mutex()
    private var activeReaders = 0
    private var activeWriter = false
    private var waitingWriters = 0
    private var stateChanged = CompletableDeferred<Unit>()

    suspend fun <T> withReadLock(block: suspend () -> T): T {
        acquireRead()
        return try {
            block()
        } finally {
            withContext(NonCancellable) {
                releaseRead()
            }
        }
    }

    suspend fun <T> withWriteLock(block: suspend () -> T): T {
        acquireWrite()
        return try {
            block()
        } finally {
            withContext(NonCancellable) {
                releaseWrite()
            }
        }
    }

    private suspend fun acquireRead() {
        while (true) {
            val waiter = mutex.withLock {
                if (!activeWriter && waitingWriters == 0) {
                    activeReaders++
                    return
                }
                stateChanged
            }
            waiter.await()
        }
    }

    private suspend fun releaseRead() {
        mutex.withLock {
            activeReaders--
            if (activeReaders == 0) {
                notifyAllLocked()
            }
        }
    }

    private suspend fun acquireWrite() {
        mutex.withLock { waitingWriters++ }
        try {
            while (true) {
                val waiter = mutex.withLock {
                    if (!activeWriter && activeReaders == 0) {
                        waitingWriters--
                        activeWriter = true
                        return
                    }
                    stateChanged
                }
                waiter.await()
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                mutex.withLock {
                    waitingWriters--
                    if (waitingWriters == 0 && !activeWriter) {
                        notifyAllLocked()
                    }
                }
            }
            throw e
        }
    }

    private suspend fun releaseWrite() {
        mutex.withLock {
            activeWriter = false
            notifyAllLocked()
        }
    }

    private fun notifyAllLocked() {
        val previous = stateChanged
        stateChanged = CompletableDeferred()
        previous.complete(Unit)
    }
}
