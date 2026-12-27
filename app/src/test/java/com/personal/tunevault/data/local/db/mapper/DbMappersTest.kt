package com.personal.tunevault.data.local.db.mapper

import com.personal.tunevault.data.local.db.dao.MediaItemWithChapterCount
import com.personal.tunevault.data.local.db.dao.PlaylistWithItemCount
import com.personal.tunevault.domain.model.DiagnosticCategory
import com.personal.tunevault.domain.model.DiagnosticLogEntry
import com.personal.tunevault.domain.model.DiagnosticSeverity
import com.personal.tunevault.domain.model.DownloadMode
import com.personal.tunevault.domain.model.DownloadStatus
import com.personal.tunevault.domain.model.DownloadTask
import com.personal.tunevault.domain.model.MediaChapter
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.MonitoredRoot
import com.personal.tunevault.domain.model.Playlist
import com.personal.tunevault.domain.model.SegmentSource
import com.personal.tunevault.domain.model.SliceSegment
import com.personal.tunevault.domain.model.SlicingDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DbMappersTest {

    private val serializer = SliceSegmentsSerializer()

    @Test
    fun `monitored root round-trips cleanly`() {
        val domain = MonitoredRoot(
            id = 7L,
            treeUri = "content://com.android.externalstorage.documents/tree/primary%3ATuneVault",
            displayName = "TuneVault",
            isPrimaryRoot = true,
            addedAtEpochMs = 1_700_000_000_000L
        )

        val restored = domain.toEntity().toDomain()

        assertEquals(domain, restored)
    }

    @Test
    fun `media item round-trips with chapter count and normalized path`() {
        val domain = MediaItem(
            id = 42L,
            documentUri = "content://tree/doc/42",
            relativePath = "/Rock/Open Archive/",
            fileName = "01 - Opening Theme.m4a",
            title = "Opening Theme",
            artist = "Open Archive",
            album = "Open Session Suite",
            trackNumber = 1,
            mediaType = MediaType.AUDIO,
            durationMs = 90_500L,
            fileSizeBytes = 2_456_789L,
            partialHashHex = "0123456789abcdef",
            thumbnailPath = "/cache/covers/dsotm.jpg",
            sourceYoutubeId = "cc0TestVid1",
            rawDescription = "00:00 Intro\n01:30 Horizon",
            lastPlayedPositionMs = 12_300L,
            chapterCount = 2,
            isMissing = false,
            createdAtEpochMs = 1_700_000_001_000L,
            audioCodec = "OPUS",
            audioBitrateKbps = 156
        )

        val entity = domain.toEntity()
        val withCount = MediaItemWithChapterCount(mediaItem = entity, chapterCount = 2)
        val restored = withCount.toDomain()

        assertEquals("Rock/Open Archive", entity.relativePath)
        assertEquals("AUDIO", entity.mediaType)
        assertEquals("OPUS", entity.audioCodec)
        assertEquals(156, entity.audioBitrateKbps)
        assertEquals(domain.copy(relativePath = "Rock/Open Archive"), restored)
    }

    @Test
    fun `media chapter round-trips across all SegmentSource values`() {
        SegmentSource.entries.forEachIndexed { index, source ->
            val domain = MediaChapter(
                id = index.toLong() + 1L,
                mediaId = 10L,
                title = "Chapter ${index + 1}",
                startMs = index * 60_000L,
                endMs = if (index == SegmentSource.entries.lastIndex) null else (index + 1) * 60_000L,
                source = source,
                orderIndex = index
            )

            val restored = domain.toEntity().toDomain()
            assertEquals(domain, restored)
        }
    }

    @Test
    fun `playlist round-trips with derived item count`() {
        val domain = Playlist(
            id = 3L,
            name = "Viagem",
            description = "Para ouvir offline",
            itemCount = 14,
            createdAtEpochMs = 100L,
            updatedAtEpochMs = 200L
        )

        val row = PlaylistWithItemCount(playlist = domain.toEntity(), itemCount = 14)

        assertEquals(domain, row.toDomain())
    }

    @Test
    fun `download task round-trips all fields including optional quality, audio tracks and trim bounds`() {
        val domain = DownloadTask(
            id = "task-uuid-123",
            youtubeUrl = "https://www.youtube.com/watch?v=abc123def45",
            title = "Live Set",
            mode = DownloadMode.VIDEO,
            targetRelativePath = "/Sets/2026/",
            targetPlaylistId = 9L,
            trimStartMs = 30_000L,
            trimEndMs = 300_000L,
            status = DownloadStatus.DOWNLOADING,
            progressPercent = 67,
            rawTempFilePath = "/cache/tmp/live.m4a",
            errorMessage = null,
            requestedQuality = "1080p",
            createdAtEpochMs = 1_700_000_002_000L,
            requestedAudioTracks = listOf("orig:en-US", "dub:pt-BR")
        )

        val entity = domain.toEntity()
        val restored = entity.toDomain()

        assertEquals("Sets/2026", entity.targetRelativePath)
        assertEquals("VIDEO", entity.mode)
        assertEquals("DOWNLOADING", entity.status)
        assertEquals("orig:en-US,dub:pt-BR", entity.requestedAudioTracks)
        assertEquals(domain.copy(targetRelativePath = "Sets/2026"), restored)
        assertNull(restored.errorMessage)

        val emptyTracksEntity = domain.copy(requestedAudioTracks = emptyList()).toEntity()
        assertNull(emptyTracksEntity.requestedAudioTracks)
        assertEquals(emptyList<String>(), emptyTracksEntity.toDomain().requestedAudioTracks)
    }

    @Test
    fun `slicing draft round-trips serialized segments and normalized target path`() {
        val domain = SlicingDraft(
            id = 11L,
            sourceFilePath = "/cache/downloads/album.m4a",
            sourceYoutubeUrl = "https://www.youtube.com/watch?v=xyz",
            albumTitle = "Field Notes",
            artistName = "Open Archive",
            coverArtPath = "/cache/covers/field_notes.jpg",
            targetRelativePath = "/Rock/Field Notes/",
            createPlaylist = true,
            segments = listOf(
                SliceSegment("s1", 1, "Prelude", 0L, 85_000L),
                SliceSegment("s2", 2, "Chapter One", 85_000L, 1_109_000L)
            ),
            updatedAtEpochMs = 1_700_000_003_000L
        )

        val entity = domain.toEntity(serializer)
        val restored = entity.toDomain(serializer)

        assertEquals("Rock/Field Notes", entity.targetRelativePath)
        assertEquals(domain.copy(targetRelativePath = "Rock/Field Notes"), restored)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `invalid persisted mediaType fails loudly`() {
        val entity = MediaItem(
            id = 1L,
            documentUri = "content://doc/1",
            relativePath = "",
            fileName = "a.bin",
            title = "A",
            mediaType = MediaType.AUDIO,
            durationMs = 1_000L,
            fileSizeBytes = 100L,
            partialHashHex = "abcd"
        ).toEntity().copy(mediaType = "PODCAST_UNKNOWN")

        entity.toDomain()
    }

    @Test
    fun `normalizeRelativePath collapses slashes backslashes and whitespace`() {
        assertEquals("", normalizeRelativePath(""))
        assertEquals("", normalizeRelativePath("/"))
        assertEquals("", normalizeRelativePath("  ///  "))
        assertEquals("Rock/Open Archive/Live", normalizeRelativePath("/Rock//Open Archive\\ Live /"))
    }

    @Test
    fun `escapeSqlLike escapes backslash percent and underscore`() {
        assertEquals("plain text 123", escapeSqlLike("plain text 123"))
        assertEquals("""100\%\_hits\\mix""", escapeSqlLike("""100%_hits\mix"""))
    }

    @Test
    fun `diagnostic log entry round-trips cleanly across all categories and severities`() {
        DiagnosticCategory.entries.forEachIndexed { idx, category ->
            val severity = if (idx % 2 == 0) DiagnosticSeverity.ERROR else DiagnosticSeverity.WARNING
            val domain = DiagnosticLogEntry(
                id = idx + 1L,
                timestampEpochMs = 1_700_000_000_000L + idx,
                severity = severity,
                category = category,
                operation = "op_${category.name}",
                summaryMessage = "Resumo $idx",
                technicalDetails = "Detalhes técnicos $idx",
                targetUrlOrPath = "https://www.youtube.com/watch?v=abc123def45",
                contextTitle = "Contexto $idx",
                taskId = "task_$idx",
                batchId = "batch_$idx",
                stageOrAttempt = "Stage0(default): HTTP 403",
                extractorVersion = "2026.03.21",
                appVersion = "0.1.0"
            )

            assertEquals(domain, domain.toEntity().toDomain())
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `invalid persisted diagnostic category fails loudly`() {
        DiagnosticLogEntry(
            timestampEpochMs = 1L,
            category = DiagnosticCategory.SAF_STORAGE,
            operation = "op",
            summaryMessage = "s",
            technicalDetails = "d"
        ).toEntity().copy(category = "UNKNOWN_CAT").toDomain()
    }
}
