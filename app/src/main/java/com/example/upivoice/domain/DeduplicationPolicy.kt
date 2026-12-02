package com.example.upivoice.domain

// DeduplicationPolicy — Duplicate detector. Same notification key within 60s = duplicate. Same package+amount within 15s = likely duplicate. Never dedup by amount alone.

import com.example.upivoice.data.DeduplicationDao
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed class DeduplicationDecision {
    data object Unique : DeduplicationDecision()
    data class Duplicate(val reason: String) : DeduplicationDecision()
}

class DeduplicationPolicy(
    private val deduplicationDao: DeduplicationDao,
) {
    private val mutex = Mutex()

    suspend fun checkAndRecord(
        event: PaymentEvent,
        nowMillis: Long = System.currentTimeMillis(),
    ): DeduplicationDecision = mutex.withLock {
        deduplicationDao.purgeOlderThan(nowMillis - RETENTION_WINDOW_MS)

        val primaryCutoff = nowMillis - PRIMARY_WINDOW_MS
        if (deduplicationDao.existsByKeyHashSince(event.notificationKeyHash, primaryCutoff)) {
            return@withLock DeduplicationDecision.Duplicate("Same keyHash within 60s")
        }

        val fallbackCutoff = nowMillis - FALLBACK_WINDOW_MS
        if (
            deduplicationDao.existsByPackageAndAmountSince(
                sourcePackage = event.sourcePackage,
                amountPaise = event.amountPaise,
                minTimestamp = fallbackCutoff,
            )
        ) {
            return@withLock DeduplicationDecision.Duplicate("Same package and amount within 15s")
        }

        deduplicationDao.upsert(
            DeduplicationRecord(
                keyHash = event.notificationKeyHash,
                sourcePackage = event.sourcePackage,
                amountPaise = event.amountPaise,
                timestamp = nowMillis,
            ),
        )
        DeduplicationDecision.Unique
    }

    suspend fun purgeExpired(nowMillis: Long = System.currentTimeMillis()): Int = mutex.withLock {
        deduplicationDao.purgeOlderThan(nowMillis - RETENTION_WINDOW_MS)
    }

    companion object {
        const val PRIMARY_WINDOW_MS = 60_000L
        const val FALLBACK_WINDOW_MS = 15_000L
        const val RETENTION_WINDOW_MS = 5 * 60_000L
    }
}
