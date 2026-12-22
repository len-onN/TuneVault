package com.personal.tunevault.domain.usecase.download

import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DomainError
import com.personal.tunevault.domain.model.AudioFormat
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.VideoQuality
import com.personal.tunevault.domain.repository.DownloadTaskRepository
import com.personal.tunevault.domain.service.DownloadScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnqueueDownloadUseCaseTest {

    @Test
    fun `sanitizes firefox payload normalizes folder and schedules task`() = runTest {
        val repo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val useCase = EnqueueDownloadUseCase(
            downloadTaskRepository = repo,
            downloadScheduler = scheduler,
            idGenerator = { "task-1" },
            clock = { 123456L }
        )

        val result = useCase(
            EnqueueDownloadParams(
                rawUrlOrText = "Pink Floyd Full Album\nhttps://m.youtube.com/watch?v=dQw4w9WgXcQ&list=RDdQw4w9WgXcQ&pp=ygU",
                title = "Dark Side of the Moon",
                mode = DownloadMode.SINGLE_AUDIO,
                targetRelativePath = "Rock\\../Anos 70/",
                targetPlaylistId = 42L,
                audioFormat = AudioFormat.OPUS,
                trimStartMs = 15_000L,
                trimEndMs = 90_000L,
                knownDurationMs = 180_000L
            )
        )

        assertTrue(result is AppResult.Success)
        val task = (result as AppResult.Success).data
        assertEquals("task-1", task.id)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", task.youtubeUrl)
        assertEquals("Rock/Anos 70", task.targetRelativePath)
        assertEquals(42L, task.targetPlaylistId)
        assertEquals("OPUS", task.requestedQuality)
        assertEquals(15_000L, task.trimStartMs)
        assertEquals(90_000L, task.trimEndMs)
        assertEquals(123456L, task.createdAtEpochMs)
        assertEquals(listOf("task-1" to false), scheduler.enqueued)
        assertEquals(task, repo.getTaskById("task-1"))
    }

    @Test
    fun `album mode ignores trim and playlist link`() = runTest {
        val repo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val useCase = EnqueueDownloadUseCase(
            downloadTaskRepository = repo,
            downloadScheduler = scheduler,
            idGenerator = { "album-1" },
            clock = { 10L }
        )

        val result = useCase(
            EnqueueDownloadParams(
                rawUrlOrText = "https://youtu.be/abc123def45?si=tracking",
                title = "   ",
                mode = DownloadMode.ALBUM_TO_SLICE,
                targetPlaylistId = 99L,
                audioFormat = AudioFormat.M4A,
                trimStartMs = 5_000L,
                trimEndMs = 50_000L
            )
        )

        assertTrue(result is AppResult.Success)
        val task = (result as AppResult.Success).data
        assertEquals("YouTube abc123def45", task.title)
        assertNull(task.targetPlaylistId)
        assertNull(task.trimStartMs)
        assertNull(task.trimEndMs)
        assertEquals("M4A", task.requestedQuality)
    }

    @Test
    fun `video mode records requested resolution`() = runTest {
        val repo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val useCase = EnqueueDownloadUseCase(
            downloadTaskRepository = repo,
            downloadScheduler = scheduler,
            idGenerator = { "vid-1" }
        )

        val result = useCase(
            EnqueueDownloadParams(
                rawUrlOrText = "https://www.youtube.com/shorts/abc123def45",
                title = "Show ao Vivo",
                mode = DownloadMode.VIDEO,
                videoQuality = VideoQuality.P1080
            )
        )

        assertTrue(result is AppResult.Success)
        assertEquals("P1080", (result as AppResult.Success).data.requestedQuality)
    }

    @Test
    fun `rejects invalid url and invalid trim bounds`() = runTest {
        val repo = InMemoryDownloadTaskRepository()
        val scheduler = RecordingDownloadScheduler()
        val useCase = EnqueueDownloadUseCase(repo, scheduler)

        val badUrl = useCase(
            EnqueueDownloadParams(
                rawUrlOrText = "texto qualquer sem link",
                title = "Nada",
                mode = DownloadMode.VIDEO
            )
        )
        assertTrue(badUrl is AppResult.Failure && badUrl.error is DomainError.InvalidInput)

        val badOrder = useCase(
            EnqueueDownloadParams(
                rawUrlOrText = "https://youtu.be/abc123def45",
                title = "Música",
                mode = DownloadMode.SINGLE_AUDIO,
                trimStartMs = 60_000L,
                trimEndMs = 30_000L
            )
        )
        assertTrue(badOrder is AppResult.Failure && badOrder.error is DomainError.InvalidInput)

        val exceedsDuration = useCase(
            EnqueueDownloadParams(
                rawUrlOrText = "https://youtu.be/abc123def45",
                title = "Música",
                mode = DownloadMode.SINGLE_AUDIO,
                trimStartMs = 10_000L,
                trimEndMs = 121_000L,
                knownDurationMs = 120_000L
            )
        )
        assertTrue(exceedsDuration is AppResult.Failure && exceedsDuration.error is DomainError.InvalidInput)
        assertTrue(scheduler.enqueued.isEmpty())
    }
}

internal class InMemoryDownloadTaskRepository : DownloadTaskRepository {
    private val tasks = MutableStateFlow<List<DownloadTask>>(emptyList())

    override fun observeTasks(): Flow<List<DownloadTask>> = tasks

    override fun observeTaskById(taskId: String): Flow<DownloadTask?> =
        tasks.map { list -> list.firstOrNull { it.id == taskId } }

    override suspend fun getTaskById(taskId: String): DownloadTask? =
        tasks.value.firstOrNull { it.id == taskId }

    override suspend fun getAllTasksSnapshot(): List<DownloadTask> = tasks.value

    override suspend fun updateTargetPathPrefix(oldPrefix: String, newPrefix: String): Int = 0

    override suspend fun resetTargetPathForPrefix(oldPrefix: String, fallbackPath: String): Int = 0

    override suspend fun upsertTask(task: DownloadTask) {
        tasks.value = listOf(task) + tasks.value.filterNot { it.id == task.id }
    }

    override suspend fun updateProgress(
        taskId: String,
        status: DownloadStatus,
        progressPercent: Int,
        errorMessage: String?
    ) {
        tasks.value = tasks.value.map { current ->
            if (current.id == taskId) {
                current.copy(
                    status = status,
                    progressPercent = progressPercent.coerceIn(0, 100),
                    errorMessage = errorMessage
                )
            } else {
                current
            }
        }
    }

    override suspend fun updateCompleted(taskId: String, rawTempFilePath: String?) {
        tasks.value = tasks.value.map { current ->
            if (current.id == taskId) {
                current.copy(
                    status = DownloadStatus.COMPLETED,
                    progressPercent = 100,
                    rawTempFilePath = rawTempFilePath,
                    errorMessage = null
                )
            } else {
                current
            }
        }
    }

    override suspend fun deleteTask(taskId: String) {
        tasks.value = tasks.value.filterNot { it.id == taskId }
    }

    override suspend fun clearCompletedTasks() {
        tasks.value = tasks.value.filterNot { it.status == DownloadStatus.COMPLETED }
    }
}

internal class RecordingDownloadScheduler : DownloadScheduler {
    val enqueued = mutableListOf<Pair<String, Boolean>>()
    val cancelled = mutableListOf<String>()

    override fun enqueue(taskId: String, replaceExisting: Boolean) {
        enqueued += taskId to replaceExisting
    }

    override fun cancel(taskId: String) {
        cancelled += taskId
    }
}
