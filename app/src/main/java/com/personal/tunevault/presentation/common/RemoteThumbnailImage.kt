package com.personal.tunevault.presentation.common

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PlayCircleOutline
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
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_THUMBNAIL_BYTES = 4 * 1024 * 1024
private const val CONNECT_TIMEOUT_MS = 5_000
private const val READ_TIMEOUT_MS = 5_000
private const val TARGET_MAX_WIDTH_PX = 640
private const val MAX_REDIRECTS = 4
private const val HTTP_USER_AGENT = "TuneVaultPersonalAndroid/1.0 ( https://local.personal.app )"

private object ThumbnailMemoryCache {
    private val cache = object : LruCache<String, Bitmap>(16) {}

    fun get(url: String): Bitmap? = cache.get(url)

    fun put(url: String, bitmap: Bitmap) {
        cache.put(url, bitmap)
    }
}

/**
 * Lightweight zero-dependency remote thumbnail loader with small in-memory LRU cache.
 * Falls back gracefully to a themed placeholder icon when offline or before loading finishes.
 */
@Composable
fun RemoteThumbnailImage(
    imageUrl: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    isVideoFallback: Boolean = true
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = imageUrl) {
        val cleanUrl = imageUrl?.trim().orEmpty()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            value = null
            return@produceState
        }

        ThumbnailMemoryCache.get(cleanUrl)?.let { cached ->
            value = cached.asImageBitmap()
            return@produceState
        }

        val loaded = withContext(Dispatchers.IO) {
            fetchBitmap(cleanUrl)
        }
        if (loaded != null) {
            ThumbnailMemoryCache.put(cleanUrl, loaded)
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
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isVideoFallback) {
                    Icons.Outlined.PlayCircleOutline
                } else {
                    Icons.Outlined.MusicNote
                },
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp)
            )
        }
    }
}

private fun fetchBitmap(rawUrl: String): Bitmap? {
    var currentUrl = rawUrl
    var redirects = 0
    while (redirects <= MAX_REDIRECTS) {
        var connection: HttpURLConnection? = null
        try {
            val url = URL(currentUrl)
            connection = (url.openConnection() as? HttpURLConnection)?.apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", HTTP_USER_AGENT)
            } ?: return null

            val statusCode = connection.responseCode
            if (statusCode in setOf(301, 302, 303, 307, 308)) {
                val location = connection.getHeaderField("Location")?.trim().orEmpty()
                if (location.isEmpty()) return null
                currentUrl = URL(url, location).toString()
                redirects += 1
                continue
            }

            if (statusCode !in 200..299) return null

            val declaredLength = connection.contentLengthLong
            if (declaredLength > MAX_THUMBNAIL_BYTES) return null

            val bytes = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_THUMBNAIL_BYTES) return null
                    output.write(buffer, 0, read)
                }
                output.toByteArray()
            }

            return decodeSampledBitmap(bytes, TARGET_MAX_WIDTH_PX)
        } catch (_: IOException) {
            return null
        } catch (_: SecurityException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        } finally {
            connection?.disconnect()
        }
    }
    return null
}

private fun decodeSampledBitmap(bytes: ByteArray, maxWidthPx: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sampleSize = 1
    while (bounds.outWidth / sampleSize > maxWidthPx * 2) {
        sampleSize *= 2
    }
    val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
}
