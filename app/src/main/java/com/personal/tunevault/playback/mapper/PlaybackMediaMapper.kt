package com.personal.tunevault.playback.mapper

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.personal.tunevault.domain.model.MediaItem
import com.personal.tunevault.domain.model.MediaType
import com.personal.tunevault.domain.model.RepeatMode
import java.io.File

/**
 * Maps pure domain models (`MediaItem`, `RepeatMode`) to/from Media3 primitives.
 */
object PlaybackMediaMapper {

    const val EXTRA_MEDIA_ID = "tunevault.media_id"
    const val EXTRA_MEDIA_TYPE = "tunevault.media_type"
    const val EXTRA_RELATIVE_PATH = "tunevault.relative_path"

    fun toMedia3Item(item: MediaItem): Media3Item {
        val extras = Bundle().apply {
            putLong(EXTRA_MEDIA_ID, item.id)
            putString(EXTRA_MEDIA_TYPE, item.mediaType.name)
            putString(EXTRA_RELATIVE_PATH, item.relativePath)
        }

        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(item.title)
            .setArtist(item.artist)
            .setAlbumTitle(item.album)
            .setTrackNumber(item.trackNumber)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(
                when (item.mediaType) {
                    MediaType.AUDIO -> MediaMetadata.MEDIA_TYPE_MUSIC
                    MediaType.VIDEO -> MediaMetadata.MEDIA_TYPE_VIDEO
                }
            )
            .setExtras(extras)

        resolveUriOrNull(item.thumbnailPath)?.let(metadataBuilder::setArtworkUri)

        return Media3Item.Builder()
            .setMediaId(item.id.toString())
            .setUri(resolvePlayableUri(item.documentUri))
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }

    fun extractDomainMediaId(media3Item: Media3Item?): Long? {
        if (media3Item == null) return null
        val fromMediaId = media3Item.mediaId.toLongOrNull()
        if (fromMediaId != null && fromMediaId > 0L) return fromMediaId
        val fromExtras = media3Item.mediaMetadata.extras?.getLong(EXTRA_MEDIA_ID, -1L) ?: -1L
        return fromExtras.takeIf { it > 0L }
    }

    fun toMedia3RepeatMode(repeatMode: RepeatMode): Int = when (repeatMode) {
        RepeatMode.OFF -> Player.REPEAT_MODE_OFF
        RepeatMode.ALL -> Player.REPEAT_MODE_ALL
        RepeatMode.ONE -> Player.REPEAT_MODE_ONE
    }

    fun toDomainRepeatMode(media3RepeatMode: Int): RepeatMode = when (media3RepeatMode) {
        Player.REPEAT_MODE_ALL -> RepeatMode.ALL
        Player.REPEAT_MODE_ONE -> RepeatMode.ONE
        else -> RepeatMode.OFF
    }

    fun resolvePlayableUri(pathOrUri: String): Uri {
        val trimmed = pathOrUri.trim()
        return if (hasUriScheme(trimmed)) {
            Uri.parse(trimmed)
        } else {
            Uri.fromFile(File(trimmed))
        }
    }

    fun resolveUriOrNull(pathOrUri: String?): Uri? {
        val trimmed = pathOrUri?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return resolvePlayableUri(trimmed)
    }

    private fun hasUriScheme(value: String): Boolean {
        val schemeEnd = value.indexOf("://")
        if (schemeEnd <= 0) return false
        val scheme = value.substring(0, schemeEnd)
        return scheme.all { it.isLetterOrDigit() || it == '+' || it == '-' || it == '.' }
    }
}
