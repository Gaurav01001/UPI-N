package com.example.upivoice.domain

// DeduplicationRecord — Room entity storing recent notification key hashes and amounts for multi-layer deduplication.

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "dedup_records",
    indices = [
        Index(value = ["timestamp"]),
        Index(value = ["sourcePackage", "amountPaise", "timestamp"]),
    ],
)
data class DeduplicationRecord(
    @PrimaryKey
    val keyHash: String,
    val sourcePackage: String,
    val amountPaise: Long,
    val timestamp: Long,
)
