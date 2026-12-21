package com.personal.tunevault.presentation.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.personal.tunevault.domain.model.MediaType
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_ARTWORK_WIDTH_PX = 640

private object LocalArtworkMemoryCache {
    private val cache = object : LruCache<String, Bitmap>(32) {}

    fun get(key: String): Bitmap? = cache.get(key)

    fun put(key: String, bitmap: Bitmap) {
        cache.put(key, bitmap)
    }
}

/**
 * Offline-first artwork loader supporting local file paths, `file://`, `content://`,
 * and remote `http(s)://` URLs (delegated to [RemoteThumbnailImage]).
 */
@Composable
fun MediaArtworkImage(
    thumbnailPath: String?,
    mediaType: MediaType,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp
) {
    val cleanPath = thumbnailPath?.trim().orEmpty()
    if (cleanPath.startsWith("http://") || cleanPath.startsWith("https://")) {
        RemoteThumbnailImage(
            imageUrl = cleanPath,
            contentDescription = contentDescription,
            modifier = modifier,
            isVideoFallback = mediaType == MediaType.VIDEO
        )
        return
    }

    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = cleanPath) {
        if (cleanPath.isEmpty()) {
            value = null
            return@produceState
        }

        LocalArtworkMemoryCache.get(cleanPath)?.let { cached ->
            value = cached.asImageBitmap()
            return@produceState
        }

        val loaded = withContext(Dispatchers.IO) {
            decodeLocalArtwork(context, cleanPath)
        }
        if (loaded != null) {
            LocalArtworkMemoryCache.put(cleanPath, loaded)
            value = loaded.asImageBitmap()
        } else {
            value = null
        }
    }

    val currentBitmap = bitmap
    if (currentBitmap != null) {
        Image(
            bitmap = currentBitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (mediaType == MediaType.VIDEO) {
                    Icons.Rounded.Movie
                } else {
                    Icons.Rounded.MusicNote
                },
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

private fun decodeLocalArtwork(context: Context, pathOrUri: String): Bitmap? {
    return try {
        val uri = when {
            pathOrUri.startsWith("content://") || pathOrUri.startsWith("file://") -> Uri.parse(pathOrUri)
            else -> {
                val file = File(pathOrUri)
                if (!file.exists() || !file.isFile) return null
                Uri.fromFile(file)
            }
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        } ?: return null

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > MAX_ARTWORK_WIDTH_PX * 2) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, decodeOptions)
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
