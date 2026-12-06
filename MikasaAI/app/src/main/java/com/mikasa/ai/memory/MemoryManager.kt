package com.mikasa.ai.memory

import android.content.Context
import com.mikasa.ai.backend.SupabaseAssistantClient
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
    private val cloud = SupabaseAssistantClient(prefs)

    fun isEnabled(): Boolean = prefs.memoryEnabled

    fun setEnabled(enabled: Boolean) {
        prefs.memoryEnabled = enabled
    }

    suspend fun save(category: String, content: String) {
        if (!prefs.memoryEnabled || content.isBlank()) return
        dao.insert(MemoryEntry(category = category, content = content))
        if (prefs.cloudMemoryEnabled && category in setOf("preference", "fact", "relationship", "task")) {
            cloud.saveCloudMemory(category, content, prefs.activeCompanion)
        }
    }

    suspend fun getRecentContext(limit: Int = 10): List<MemoryEntry> {
        if (!prefs.memoryEnabled) return emptyList()
        val local = dao.getRecent(limit)
        if (!prefs.cloudMemoryEnabled || !cloud.isConfigured() || !cloud.isSignedIn()) return local
        val remote = cloud.listCloudMemories(prefs.activeCompanion).getOrNull().orEmpty().map {
            MemoryEntry(category = it.source, content = it.content)
        }
        return (remote + local).take(limit)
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
        if (prefs.cloudMemoryEnabled) cloud.clearCloudMemories(prefs.activeCompanion)
    }
}
