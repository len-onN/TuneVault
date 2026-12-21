package com.personal.tunevault.data.local.saf

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.personal.tunevault.core.common.AppResult
import com.personal.tunevault.core.common.DispatcherProvider
import com.personal.tunevault.core.common.DomainError
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/**
 * O(1) Fast Content Hasher (ADR-02).
 *
 * - Files `<= 128 KB` (`131_072` bytes): computes SHA-256 over the entire content.
 * - Files `> 128 KB`: computes SHA-256 over
 *   `first 64 KB (65_536 B) || 8-byte big-endian fileSize || last 64 KB (65_536 B)`
 *   using direct kernel seeks via [FileChannel] / [SeekableByteChannel], never reading the middle
 *   of large files or calling `InputStream.skip()`.
 */
@Singleton
class FastContentHasher @Inject constructor(
    private val dispatchers: DispatcherProvider
) {

    /**
     * Computes the lowercase 64-character SHA-256 fast content hash from any [SeekableByteChannel].
     * Pure JVM entry point used both in production (via [FileChannel]) and deterministic unit tests.
     */
    @Throws(IOException::class)
    fun computeHash(
        channel: SeekableByteChannel,
        fileSizeBytes: Long = channel.size()
    ): String {
        require(fileSizeBytes >= 0L) { "fileSizeBytes cannot be negative: $fileSizeBytes" }

        val digest = MessageDigest.getInstance(HASH_ALGORITHM)

        if (fileSizeBytes <= SMALL_FILE_THRESHOLD_BYTES) {
            if (fileSizeBytes > 0L) {
                channel.position(0L)
                updateDigestExact(channel, digest, fileSizeBytes.toInt())
            }
        } else {
            // 1. First 64 KB from offset 0
            channel.position(0L)
            updateDigestExact(channel, digest, CHUNK_SIZE_BYTES)

            // 2. 8-byte big-endian fileSize
            val sizeBytes = ByteBuffer.allocate(Long.SIZE_BYTES)
                .order(ByteOrder.BIG_ENDIAN)
                .putLong(fileSizeBytes)
                .array()
            digest.update(sizeBytes)

            // 3. Last 64 KB via direct kernel seek
            channel.position(fileSizeBytes - CHUNK_SIZE_BYTES.toLong())
            updateDigestExact(channel, digest, CHUNK_SIZE_BYTES)
        }

        return digest.digest().toLowerHexString()
    }

    /**
     * Pure JVM overload operating on a local [File] via [FileChannel].
     */
    @Throws(IOException::class)
    fun computeHash(file: File): String =
        FileChannel.open(file.toPath(), StandardOpenOption.READ).use { channel ->
            computeHash(channel, channel.size())
        }

    /**
     * Pure JVM overload operating on an in-memory [ByteArray] through a seekable byte channel.
     */
    fun computeHash(bytes: ByteArray): String =
        ByteArraySeekableByteChannel(bytes).use { channel ->
            computeHash(channel, bytes.size.toLong())
        }

    /**
     * Android overload reading directly from a [ParcelFileDescriptor]'s [FileChannel] without
     * copying or skipping through intermediate streams.
     */
    @Throws(IOException::class)
    fun computeHash(
        pfd: ParcelFileDescriptor,
        expectedFileSizeBytes: Long? = null
    ): String = FileInputStream(pfd.fileDescriptor).use { fis ->
        fis.channel.use { channel ->
            val channelSize = runCatching { channel.size() }.getOrDefault(-1L)
            val resolvedSize = when {
                channelSize >= 0L -> channelSize
                pfd.statSize >= 0L -> pfd.statSize
                expectedFileSizeBytes != null && expectedFileSizeBytes >= 0L -> expectedFileSizeBytes
                else -> throw IOException("Unable to determine file size from ParcelFileDescriptor")
            }
            computeHash(channel, resolvedSize)
        }
    }

    /**
     * Suspending SAF entry point opening a read-only [ParcelFileDescriptor] on [dispatchers.io].
     */
    suspend fun computeHash(
        contentResolver: ContentResolver,
        documentUri: Uri,
        expectedFileSizeBytes: Long? = null
    ): AppResult<String, DomainError> = withContext(dispatchers.io) {
        try {
            val pfd = contentResolver.openFileDescriptor(documentUri, "r")
                ?: return@withContext AppResult.Failure(
                    DomainError.NotFound("Unable to open file descriptor for $documentUri")
                )
            pfd.use { descriptor ->
                AppResult.Success(computeHash(descriptor, expectedFileSizeBytes))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            AppResult.Failure(
                DomainError.PermissionDenied("Permission denied reading $documentUri: ${e.message}")
            )
        } catch (e: FileNotFoundException) {
            AppResult.Failure(
                DomainError.NotFound("SAF document not found: $documentUri")
            )
        } catch (e: IllegalArgumentException) {
            AppResult.Failure(
                DomainError.InvalidInput("Invalid document URI or size for $documentUri: ${e.message}")
            )
        } catch (e: IOException) {
            AppResult.Failure(
                DomainError.Storage("Failed to compute fast content hash for $documentUri", e)
            )
        }
    }

    @Throws(IOException::class)
    private fun updateDigestExact(
        channel: SeekableByteChannel,
        digest: MessageDigest,
        bytesToRead: Int
    ) {
        val bufferSize = minOf(bytesToRead, IO_BUFFER_SIZE_BYTES)
        val buffer = ByteBuffer.allocate(bufferSize)
        var remaining = bytesToRead

        while (remaining > 0) {
            buffer.clear()
            if (remaining < buffer.capacity()) {
                buffer.limit(remaining)
            }
            val read = channel.read(buffer)
            if (read < 0) {
                throw IOException(
                    "Unexpected EOF while hashing channel: missing $remaining of $bytesToRead bytes"
                )
            }
            if (read > 0) {
                digest.update(buffer.array(), 0, read)
                remaining -= read
            }
        }
    }

    companion object {
        const val CHUNK_SIZE_BYTES: Int = 65_536
        const val SMALL_FILE_THRESHOLD_BYTES: Long = 131_072L
        private const val IO_BUFFER_SIZE_BYTES: Int = 16_384
        private const val HASH_ALGORITHM: String = "SHA-256"
        private val HEX_CHARS: CharArray = "0123456789abcdef".toCharArray()

        internal fun ByteArray.toLowerHexString(): String {
            val out = CharArray(size * 2)
            for (i in indices) {
                val value = this[i].toInt() and 0xFF
                out[i * 2] = HEX_CHARS[value ushr 4]
                out[i * 2 + 1] = HEX_CHARS[value and 0x0F]
            }
            return String(out)
        }
    }
}

/**
 * Lightweight read-only [SeekableByteChannel] backed by an in-memory [ByteArray] for JVM tests.
 */
internal class ByteArraySeekableByteChannel(
    private val data: ByteArray
) : SeekableByteChannel {

    private var currentPosition: Long = 0L
    private var open: Boolean = true

    override fun read(dst: ByteBuffer): Int {
        if (!open) throw IOException("Channel is closed")
        if (currentPosition >= data.size) return -1
        val remainingInSource = (data.size - currentPosition).toInt()
        val count = minOf(dst.remaining(), remainingInSource)
        if (count == 0) return 0
        dst.put(data, currentPosition.toInt(), count)
        currentPosition += count
        return count
    }

    override fun write(src: ByteBuffer): Int =
        throw UnsupportedOperationException("Read-only channel")

    override fun position(): Long = currentPosition

    override fun position(newPosition: Long): SeekableByteChannel {
        require(newPosition >= 0L) { "newPosition cannot be negative: $newPosition" }
        currentPosition = newPosition
        return this
    }

    override fun size(): Long = data.size.toLong()

    override fun truncate(size: Long): SeekableByteChannel =
        throw UnsupportedOperationException("Read-only channel")

    override fun isOpen(): Boolean = open

    override fun close() {
        open = false
    }
}
