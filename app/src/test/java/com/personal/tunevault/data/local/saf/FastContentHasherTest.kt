package com.personal.tunevault.data.local.saf

import com.personal.tunevault.core.common.DispatcherProvider
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SeekableByteChannel
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FastContentHasherTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val hasher = FastContentHasher(TestDispatcherProvider)

    @Test
    fun `empty file hashes to standard SHA-256 of empty bytes`() {
        val hash = hasher.computeHash(ByteArray(0))

        assertEquals(64, hash.length)
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", hash)
    }

    @Test
    fun `small file at or below 128 KB hashes all bytes with SHA-256`() {
        val payload = ByteArray(FastContentHasher.SMALL_FILE_THRESHOLD_BYTES.toInt()) { idx ->
            ((idx * 31 + 7) and 0xFF).toByte()
        }

        val actual = hasher.computeHash(payload)
        val expected = sha256Hex(payload)

        assertEquals(expected, actual)
    }

    @Test
    fun `file just above 128 KB uses 64 KB head plus 8-byte big-endian size plus 64 KB tail`() {
        val totalSize = FastContentHasher.SMALL_FILE_THRESHOLD_BYTES.toInt() + 1
        val payload = ByteArray(totalSize) { idx -> ((idx * 17 + 3) and 0xFF).toByte() }

        val actual = hasher.computeHash(payload)

        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(payload, 0, FastContentHasher.CHUNK_SIZE_BYTES)
        digest.update(
            ByteBuffer.allocate(Long.SIZE_BYTES)
                .order(ByteOrder.BIG_ENDIAN)
                .putLong(totalSize.toLong())
                .array()
        )
        digest.update(
            payload,
            totalSize - FastContentHasher.CHUNK_SIZE_BYTES,
            FastContentHasher.CHUNK_SIZE_BYTES
        )
        val expected = digest.digest().joinToString("") { "%02x".format(it) }

        assertEquals(expected, actual)
        assertNotEquals(sha256Hex(payload), actual)
    }

    @Test
    fun `2 GB virtual file reads strictly O(1) 128 KB via direct seek`() {
        val twoGigabytes = 2L * 1024L * 1024L * 1024L
        val head = ByteArray(FastContentHasher.CHUNK_SIZE_BYTES) { (it and 0xFF).toByte() }
        val tail = ByteArray(FastContentHasher.CHUNK_SIZE_BYTES) { ((it * 7) and 0xFF).toByte() }
        val channel = SparseVirtualChannel(
            virtualSize = twoGigabytes,
            headBytes = head,
            tailBytes = tail
        )

        val hash = hasher.computeHash(channel, twoGigabytes)

        assertEquals(64, hash.length)
        assertTrue(hash.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(
            FastContentHasher.SMALL_FILE_THRESHOLD_BYTES,
            channel.totalBytesRead
        )
        assertTrue(
            "Expected direct seek to tail offset",
            channel.seekOffsets.contains(twoGigabytes - FastContentHasher.CHUNK_SIZE_BYTES)
        )
    }

    @Test
    fun `large file hash ignores middle bytes but detects head tail and size changes`() {
        val base = ByteArray(300_000) { idx -> ((idx * 13) and 0xFF).toByte() }
        val middleModified = base.copyOf().apply { this[150_000] = (this[150_000].toInt() xor 0xFF).toByte() }
        val headModified = base.copyOf().apply { this[12] = (this[12].toInt() xor 0xFF).toByte() }
        val tailModified = base.copyOf().apply { this[lastIndex - 5] = (this[lastIndex - 5].toInt() xor 0xFF).toByte() }

        val baseHash = hasher.computeHash(base)
        assertEquals(baseHash, hasher.computeHash(middleModified))
        assertNotEquals(baseHash, hasher.computeHash(headModified))
        assertNotEquals(baseHash, hasher.computeHash(tailModified))

        // Same head & tail, different total fileSize -> must produce distinct hash
        val head = base.copyOfRange(0, FastContentHasher.CHUNK_SIZE_BYTES)
        val tail = base.copyOfRange(base.size - FastContentHasher.CHUNK_SIZE_BYTES, base.size)
        val largerHash = hasher.computeHash(
            SparseVirtualChannel(virtualSize = 400_000L, headBytes = head, tailBytes = tail),
            400_000L
        )
        assertNotEquals(baseHash, largerHash)
    }

    @Test
    fun `FileChannel overload matches ByteArray overload for small and large files on disk`() {
        val smallBytes = ByteArray(4_096) { (it % 251).toByte() }
        val smallFile = tempFolder.newFile("small.m4a").apply { writeBytes(smallBytes) }

        val largeBytes = ByteArray(260_000) { ((it * 29) % 251).toByte() }
        val largeFile = tempFolder.newFile("large.mp4").apply { writeBytes(largeBytes) }

        assertEquals(hasher.computeHash(smallBytes), hasher.computeHash(smallFile))
        assertEquals(hasher.computeHash(largeBytes), hasher.computeHash(largeFile))
    }

    @Test(expected = IOException::class)
    fun `throws IOException on premature EOF when declared size exceeds channel data`() {
        val channel = ByteArraySeekableByteChannel(ByteArray(1_000))
        hasher.computeHash(channel, fileSizeBytes = 2_000L)
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /**
     * Simulates multi-gigabyte files without allocating gigabytes of memory, asserting O(1) reads.
     */
    private class SparseVirtualChannel(
        private val virtualSize: Long,
        private val headBytes: ByteArray,
        private val tailBytes: ByteArray
    ) : SeekableByteChannel {

        private var pos: Long = 0L
        private var open: Boolean = true

        var totalBytesRead: Long = 0L
            private set

        val seekOffsets: MutableList<Long> = mutableListOf()

        override fun read(dst: ByteBuffer): Int {
            if (!open) throw IOException("Channel closed")
            if (pos >= virtualSize) return -1

            val tailStart = virtualSize - tailBytes.size
            val toRead = minOf(dst.remaining().toLong(), virtualSize - pos).toInt()
            var written = 0

            while (written < toRead) {
                val absolute = pos + written
                val byteValue: Byte = when {
                    absolute < headBytes.size -> headBytes[absolute.toInt()]
                    absolute >= tailStart -> tailBytes[(absolute - tailStart).toInt()]
                    else -> 0
                }
                dst.put(byteValue)
                written++
            }

            pos += written
            totalBytesRead += written
            return written
        }

        override fun write(src: ByteBuffer): Int = throw UnsupportedOperationException()

        override fun position(): Long = pos

        override fun position(newPosition: Long): SeekableByteChannel {
            pos = newPosition
            seekOffsets += newPosition
            return this
        }

        override fun size(): Long = virtualSize

        override fun truncate(size: Long): SeekableByteChannel = throw UnsupportedOperationException()

        override fun isOpen(): Boolean = open

        override fun close() {
            open = false
        }
    }

    private object TestDispatcherProvider : DispatcherProvider {
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
        override val unconfined: CoroutineDispatcher = Dispatchers.Unconfined
    }
}
