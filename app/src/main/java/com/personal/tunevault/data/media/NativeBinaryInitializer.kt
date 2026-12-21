package com.personal.tunevault.data.media

import android.content.Context
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.core.common.DomainError
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Resolved runtime paths and environment variables needed to invoke the extracted
 * `libffmpeg.so` executable directly on Android 10–16 without hitting `noexec` restrictions.
 */
data class NativeBinaryEnvironment(
    val ffmpegExecutablePath: String,
    val nativeLibraryDir: String,
    val ldLibraryPath: String,
    val tmpDirPath: String
)

/**
 * Thread-safe, one-shot initializer for `youtubedl-android` (`yt-dlp` Python runtime + `FFmpeg`).
 */
@Singleton
class NativeBinaryInitializer @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val dispatchers: DispatcherProvider
) {
    private val initMutex = Mutex()

    @Volatile
    private var cachedEnv: NativeBinaryEnvironment? = null

    suspend fun ensureInitialized(): AppResult<NativeBinaryEnvironment, DomainError> {
        cachedEnv?.let { return AppResult.Success(it) }

        return initMutex.withLock {
            cachedEnv?.let { return@withLock AppResult.Success(it) }

            withContext(dispatchers.io) {
                try {
                    YoutubeDL.getInstance().init(context)
                    FFmpeg.getInstance().init(context)

                    val nativeLibDir = context.applicationInfo.nativeLibraryDir
                    val ffmpegFile = File(nativeLibDir, FFMPEG_BINARY_NAME)
                    if (!ffmpegFile.exists()) {
                        return@withContext AppResult.Failure(
                            DomainError.Extraction(
                                "Binário nativo $FFMPEG_BINARY_NAME não encontrado em $nativeLibDir."
                            )
                        )
                    }

                    val packagesDir = File(context.noBackupFilesDir, PACKAGES_RELATIVE_PATH)
                    val pythonLibDir = File(packagesDir, "python/usr/lib").absolutePath
                    val ffmpegLibDir = File(packagesDir, "ffmpeg/usr/lib").absolutePath
                    val aria2cLibDir = File(packagesDir, "aria2c/usr/lib").absolutePath
                    val ldLibraryPath = listOf(
                        pythonLibDir,
                        ffmpegLibDir,
                        aria2cLibDir,
                        nativeLibDir
                    ).joinToString(separator = ":")

                    val env = NativeBinaryEnvironment(
                        ffmpegExecutablePath = ffmpegFile.absolutePath,
                        nativeLibraryDir = nativeLibDir,
                        ldLibraryPath = ldLibraryPath,
                        tmpDirPath = context.cacheDir.absolutePath
                    )
                    cachedEnv = env
                    AppResult.Success(env)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: YoutubeDLException) {
                    AppResult.Failure(
                        DomainError.Extraction(
                            message = "Falha ao inicializar binários nativos yt-dlp/FFmpeg: ${e.message}",
                            cause = e
                        )
                    )
                } catch (e: Exception) {
                    AppResult.Failure(
                        DomainError.Extraction(
                            message = "Falha ao inicializar binários nativos yt-dlp/FFmpeg: ${e.message}",
                            cause = e
                        )
                    )
                }
            }
        }
    }

    companion object {
        private const val FFMPEG_BINARY_NAME = "libffmpeg.so"
        private const val PACKAGES_RELATIVE_PATH = "youtubedl-android/packages"
    }
}
