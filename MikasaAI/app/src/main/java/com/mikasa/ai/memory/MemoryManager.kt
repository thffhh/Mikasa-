package com.mikasa.ai.memory

import android.content.Context
import com.mikasa.ai.security.SecurePrefs

/**
 * Modular memory manager.
 * Can be extended to sync with a cloud database later without changing callers.
 */
class MemoryManager(
    context: Context,
    private val prefs: SecurePrefs
) {
    private val dao = MemoryDatabase.getInstance(context).memoryDao()

    fun isEnabled(): Boolean = prefs.memoryEnabled

    fun setEnabled(enabled: Boolean) {
        prefs.memoryEnabled = enabled
    }

    suspend fun save(category: String, content: String) {
        if (!prefs.memoryEnabled || content.isBlank()) return
        dao.insert(MemoryEntry(category = category, content = content))
    }

    suspend fun getRecentContext(limit: Int = 10): List<MemoryEntry> {
        if (!prefs.memoryEnabled) return emptyList()
        return dao.getRecent(limit)
    }

    suspend fun search(query: String): List<MemoryEntry> {
        if (!prefs.memoryEnabled) return emptyList()
        return dao.search(query)
    }

    suspend fun deleteMemory(id: Long) {
        dao.deleteById(id)
    }

    suspend fun clearAll() {
        dao.clearAll()
    }
}
