package com.junaid.ai.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String,
    val title: String,
    val content: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "learned_preferences")
data class LearnedPreferenceEntity(
    @PrimaryKey val key: String,
    val value: String,
    val source: String = "user",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "reminders")
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val triggerAtMillis: Long,
    val recurrence: String = "none",
    val completed: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "productivity_items")
data class ProductivityEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String, // note, todo, project, event
    val title: String,
    val details: String = "",
    val dueDateLabel: String = "",
    val done: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String, // user or assistant
    val text: String,
    val toolSummary: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val attachmentType: String = "", // "", "image", "video", "file", "generated_image"
    val attachmentName: String = "",
    val attachmentUri: String = "",
    val attachmentMime: String = ""
)
