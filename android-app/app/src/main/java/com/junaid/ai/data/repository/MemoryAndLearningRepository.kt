package com.junaid.ai.data.repository

import com.junaid.ai.data.local.JunaidDatabase
import com.junaid.ai.data.local.LearnedPreferenceEntity
import com.junaid.ai.data.local.MemoryEntity
import com.junaid.ai.security.SecureVault
import kotlinx.coroutines.flow.Flow

/**
 * Modules 05 & 06: Long-Term Persistent Memory & Adaptive Preference Learning Engine.
 */
class MemoryAndLearningRepository(private val db: JunaidDatabase) {

    fun observeMemories(): Flow<List<MemoryEntity>> = db.memoryDao().observeAll()
    fun observePreferences(): Flow<List<LearnedPreferenceEntity>> = db.preferenceDao().observeAll()

    suspend fun saveApprovedMemory(category: String, title: String, content: String): Result<Long> {
        if (SecureVault.containsSensitiveCredential(title) || SecureVault.containsSensitiveCredential(content)) {
            return Result.failure(IllegalArgumentException("Blocked: Passwords, OTPs, and PINs cannot be stored in memory."))
        }
        val id = db.memoryDao().insert(
            MemoryEntity(
                category = category.trim().ifEmpty { "general" },
                title = title.trim(),
                content = content.trim()
            )
        )
        return Result.success(id)
    }

    suspend fun updateMemory(memory: MemoryEntity) {
        if (SecureVault.containsSensitiveCredential(memory.title) || SecureVault.containsSensitiveCredential(memory.content)) {
            return
        }
        db.memoryDao().update(memory.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteMemory(memory: MemoryEntity) {
        db.memoryDao().delete(memory)
    }

    suspend fun searchMemories(query: String): List<MemoryEntity> {
        return db.memoryDao().search(query)
    }

    suspend fun upsertPreference(key: String, value: String, source: String = "adaptive") {
        if (SecureVault.containsSensitiveCredential(value)) return
        db.preferenceDao().upsert(
            LearnedPreferenceEntity(key = key, value = value, source = source)
        )
    }

    suspend fun deletePreference(key: String) {
        db.preferenceDao().deleteByKey(key)
    }

    suspend fun resetAllPreferences() {
        db.preferenceDao().clearAll()
    }

    suspend fun buildContextSummary(): String {
        val memories = db.memoryDao().getRecent(20)
        val prefs = db.preferenceDao().getAllOnce()
        val reminders = db.reminderDao().getActive().take(8)
        val tasks = db.productivityDao().getPending().take(8)

        return buildString {
            if (memories.isNotEmpty()) {
                appendLine("Approved Long-Term Memories:")
                memories.forEach { appendLine("- [${it.category}] ${it.title}: ${it.content}") }
            } else {
                appendLine("Approved Long-Term Memories: None stored.")
            }
            if (prefs.isNotEmpty()) {
                appendLine("\nLearned Preferences:")
                prefs.forEach { appendLine("- ${it.key} = ${it.value} (${it.source})") }
            }
            if (reminders.isNotEmpty()) {
                appendLine("\nActive Reminders:")
                reminders.forEach { appendLine("- ${it.title}") }
            }
            if (tasks.isNotEmpty()) {
                appendLine("\nPending Tasks & Notes:")
                tasks.forEach { appendLine("- [${it.kind}] ${it.title}") }
            }
        }
    }
}
