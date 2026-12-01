package ca.thedavisons.screensaver

import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile

/** Filenames are the index. Only successfully published files are eligible for reads. */
internal class PhotoCache(
    private val directory: File,
    private val maxPhotos: Int = MAX_PHOTOS,
    private val maxBytes: Long = MAX_BYTES
) {
    data class Stats(val count: Int, val eligible: Int, val bytes: Long)
    data class Lease(val file: File, val generation: Long, val release: () -> Unit)

    private val entries = linkedMapOf<String, File>()
    private val pinned = mutableMapOf<File, Int>()
    private var initialized = false
    private var bytes = 0L
    private var generation = 0L

    @Synchronized
    fun generation(): Long = generation

    @Synchronized
    fun acquire(scope: String, asset: String): Lease? {
        initialize()
        val key = key(scope, asset) ?: return null
        val file = entries.remove(key) ?: return null
        if (!hasJpegEnvelope(file)) {
            removeFile(file)
            recount()
            return null
        }
        entries[key] = file
        file.setLastModified(System.currentTimeMillis())
        pinned[file] = (pinned[file] ?: 0) + 1
        return Lease(file, generation) { release(file) }
    }

    @Synchronized
    private fun release(file: File) {
        val count = pinned.getValue(file)
        if (count == 1) pinned.remove(file) else pinned[file] = count - 1
    }

    @Synchronized
    fun invalidate(lease: Lease) {
        val file = lease.file
        if (lease.generation == generation && entries[file.name] == file && removeFile(file)) {
            entries.remove(file.name)
            recount()
        }
    }

    @Synchronized
    fun assets(scope: String): Set<String> {
        initialize()
        val prefix = "$scope-"
        return entries.keys.filter { it.startsWith(prefix) }
            .mapTo(linkedSetOf()) { it.removePrefix(prefix).removeSuffix(".jpg") }
    }

    @Synchronized
    fun stats(scope: String, eligible: Set<String>): Stats =
        Stats(entriesAfterInitialization(), assets(scope).count { it in eligible }, bytes)

    private fun entriesAfterInitialization(): Int {
        initialize()
        return entries.size
    }

    @Synchronized
    fun put(scope: String, asset: String, expectedGeneration: Long,
        protect: Set<String> = emptySet(), onIoFailure: () -> Unit = {},
        encode: (OutputStream) -> Boolean): Boolean {
        initialize()
        val key = key(scope, asset) ?: return false
        if (generation != expectedGeneration || key in entries || maxPhotos < 1 || maxBytes < 1) return false
        val temporary = File(directory, "pending.tmp")
        if (!removeFile(temporary) || !directory.isDirectory && !directory.mkdirs()) {
            onIoFailure()
            return false
        }
        val protectedKeys = protect.mapNotNullTo(mutableSetOf()) { key(scope, it) }
        val destination = File(directory, key)
        return try {
            var written = 0L
            temporary.outputStream().use { stream ->
                val bounded = object : FilterOutputStream(stream) {
                    override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)
                    override fun write(buffer: ByteArray, offset: Int, length: Int) {
                        if (written + length > maxBytes) throw CacheCapacityExceeded()
                        while (bytes + written + length > maxBytes) {
                            if (!evict(protectedKeys)) throw CacheCapacityExceeded()
                        }
                        out.write(buffer, offset, length)
                        written += length
                    }
                }
                if (!encode(bounded) || written == 0L) return false
                stream.fd.sync()
            }
            if (!hasJpegEnvelope(temporary)) return false
            while (entries.size >= maxPhotos) if (!evict(protectedKeys)) return false
            if (!temporary.renameTo(destination)) {
                onIoFailure()
                return false
            }
            entries[key] = destination
            bytes += destination.length()
            true
        } catch (_: CacheCapacityExceeded) {
            false
        } catch (_: IOException) {
            onIoFailure()
            false
        } finally {
            removeFile(temporary)
        }
    }

    @Synchronized
    fun clear(): Boolean {
        initialize()
        generation++
        val cleared = directory.listFiles().orEmpty().map(::removeFile).all { it }
        entries.values.removeAll { !it.exists() }
        recount()
        return cleared
    }

    private fun initialize() {
        if (initialized) return
        initialized = true
        for (file in directory.listFiles().orEmpty().sortedBy { it.lastModified() }) {
            if (ENTRY.matches(file.name) && hasJpegEnvelope(file)) entries[file.name] = file
            else removeFile(file)
        }
        recount()
        while (entries.size > maxPhotos || bytes > maxBytes) if (!evict()) break
    }

    private class CacheCapacityExceeded : IOException()

    private fun evict(protectedKeys: Set<String> = emptySet()): Boolean {
        val victim = entries.values.firstOrNull { it !in pinned && it.name !in protectedKeys } ?: return false
        if (!removeFile(victim)) return false
        entries.remove(victim.name)
        recount()
        return true
    }

    private fun hasJpegEnvelope(file: File): Boolean = try {
        RandomAccessFile(file, "r").use {
            if (it.length() < 4 || it.readUnsignedShort() != 0xffd8) false
            else {
                it.seek(it.length() - 2)
                it.readUnsignedShort() == 0xffd9
            }
        }
    } catch (_: IOException) {
        false
    }

    private fun recount() {
        bytes = entries.values.sumOf { it.length() }
    }

    private fun removeFile(file: File): Boolean = !file.exists() || file.delete()

    private fun key(scope: String, asset: String): String? =
        "$scope-$asset.jpg".takeIf { ENTRY.matches(it) }

    companion object {
        const val MAX_PHOTOS = 100
        const val MAX_BYTES = 250_000_000L
        private val ENTRY = Regex("[a-f0-9]{64}-[A-Za-z0-9_-]{1,160}\\.jpg")
    }
}
