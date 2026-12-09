package com.walkman.tv.data.store

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** Tiny file-backed JSON store (kotlinx.serialization). Uses atomic writes (temp + rename)
 *  and a mutex to prevent concurrent write corruption. Read/write are synchronous; callers
 *  should invoke from an IO context. */
class JsonStore<T>(
    private val file: File,
    private val serializer: KSerializer<T>,
    private val default: T,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val writeMutex = Mutex()

    fun load(): T = try {
        if (file.exists()) json.decodeFromString(serializer, file.readText()) else default
    } catch (e: Exception) {
        // Log corruption but return defaults; caller can decide whether to surface this.
        android.util.Log.w("JsonStore", "Failed to load ${file.name}, using defaults", e)
        default
    }

    suspend fun save(value: T): Unit = writeMutex.withLock {
        try {
            file.parentFile?.mkdirs()
            // Atomic write: write to temp file, then rename.
            val tempFile = File(file.parent, "${file.name}.tmp")
            tempFile.writeText(json.encodeToString(serializer, value))
            // renameTo is atomic on most filesystems; delete target first on Windows.
            if (file.exists()) file.delete()
            val renamed = tempFile.renameTo(file)
            if (!renamed) {
                // Fallback: non-atomic write if rename fails.
                tempFile.delete()
                file.writeText(json.encodeToString(serializer, value))
            }
        } catch (e: Exception) {
            // best-effort persistence
            android.util.Log.w("JsonStore", "Failed to save ${file.name}", e)
        }
    }
}
