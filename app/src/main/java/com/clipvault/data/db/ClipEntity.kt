package com.clipvault.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.clipvault.domain.ClipType

@Entity(
    tableName = "clips",
    indices = [
        Index(value = ["contentHash"], unique = true),
        Index(value = ["pinned", "lastCopiedAt"]),
    ],
)
data class ClipEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val content: String,
    val contentHash: String,
    val type: ClipType,
    val sourcePackage: String?,
    val createdAt: Long,
    val lastCopiedAt: Long,
    val pinned: Boolean = false,
)
