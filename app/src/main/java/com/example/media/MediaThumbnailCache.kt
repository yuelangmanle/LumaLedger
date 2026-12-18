package com.example.media

import android.graphics.Bitmap
import android.util.LruCache

/**
 * Bounded in-memory LRU thumbnail cache for Media Vault tiles and Transaction Memory strips.
 * Eliminates redundant ImageDecoder / MediaMetadataRetriever disk reads while scrolling at 120Hz.
 */
object MediaThumbnailCache {

    private val maxCacheKb: Int = run {
        val maxMemKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        (maxMemKb / 12).coerceIn(4 * 1024, 32 * 1024)
    }

    private val lock = Any()
    private val keyIndex = LinkedHashSet<String>()

    private val cache = object : LruCache<String, Bitmap>(maxCacheKb) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.allocationByteCount / 1024).coerceAtLeast(1)
        }

        override fun entryRemoved(evicted: Boolean, key: String, oldValue: Bitmap, newValue: Bitmap?) {
            synchronized(lock) {
                keyIndex.remove(key)
            }
        }
    }

    fun buildKey(attachmentId: String, sizeBytes: Long, maxDimPx: Int): String =
        "${attachmentId}_${sizeBytes}_${maxDimPx}"

    fun get(key: String): Bitmap? {
        val bmp = cache.get(key)
        return if (bmp != null && !bmp.isRecycled) bmp else null
    }

    fun put(key: String, bitmap: Bitmap) {
        if (bitmap.isRecycled) return
        synchronized(lock) {
            keyIndex.add(key)
        }
        cache.put(key, bitmap)
    }

    fun evictAttachment(attachmentId: String) {
        val prefix = "${attachmentId}_"
        val toRemove = synchronized(lock) {
            keyIndex.filter { it.startsWith(prefix) }
        }
        toRemove.forEach { cache.remove(it) }
    }

    fun clear() {
        synchronized(lock) {
            keyIndex.clear()
        }
        cache.evictAll()
    }
}
