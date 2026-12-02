package com.example.upivoice.domain

import com.example.upivoice.data.DeduplicationDao
import com.example.upivoice.notification.PaymentAppRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeduplicationPolicyTest {

    private class FakeDeduplicationDao : DeduplicationDao {
        val records = linkedMapOf<String, DeduplicationRecord>()

        override suspend fun existsByKeyHashSince(keyHash: String, minTimestamp: Long): Boolean {
            val (_, _, _, timestamp) = records[keyHash] ?: return false
            return timestamp >= minTimestamp
        }

        override suspend fun existsByPackageAndAmountSince(
            sourcePackage: String,
            amountPaise: Long,
            minTimestamp: Long,
        ): Boolean = records.values.any { (_, pkg, amount, ts) ->
            (pkg == sourcePackage) &&
                (amount == amountPaise) &&
                (ts >= minTimestamp)
        }

        override suspend fun upsert(record: DeduplicationRecord) {
            records[record.keyHash] = record
        }

        override suspend fun purgeOlderThan(cutoffMillis: Long): Int {
            val expiredKeys = records.values
                .asSequence()
                .filter { (_, _, _, ts) -> ts < cutoffMillis }
                .map { (keyHash) -> keyHash }
                .toList()
            expiredKeys.forEach(records::remove)
            return expiredKeys.size
        }
    }

    private fun event(
        keyHash: String,
        sourcePackage: String = PaymentAppRegistry.GPAY_PACKAGE,
        amountPaise: Long = 100L,
    ): PaymentEvent = PaymentEvent(
        sourcePackage = sourcePackage,
        receivedAt = 0L,
        amountPaise = amountPaise,
        currency = PaymentEvent.CURRENCY_INR,
        eventType = PaymentEventType.INCOMING.name,
        notificationKeyHash = keyHash,
        parserVersion = 1,
    )

    @Test
    fun `drops same keyHash within 60s and allows after 60s`() = runBlocking {
        val dao = FakeDeduplicationDao()
        val policy = DeduplicationPolicy(dao)

        assertTrue(policy.checkAndRecord(event("k1"), nowMillis = 100_000L) is DeduplicationDecision.Unique)
        assertTrue(policy.checkAndRecord(event("k1"), nowMillis = 150_000L) is DeduplicationDecision.Duplicate)
        assertTrue(policy.checkAndRecord(event("k1"), nowMillis = 160_001L) is DeduplicationDecision.Unique)
    }

    @Test
    fun `drops same package and amount within 15s but allows distinct same-amount after 15s`() = runBlocking {
        val dao = FakeDeduplicationDao()
        val policy = DeduplicationPolicy(dao)

        assertTrue(policy.checkAndRecord(event("k1"), nowMillis = 100_000L) is DeduplicationDecision.Unique)
        assertTrue(policy.checkAndRecord(event("k2"), nowMillis = 110_000L) is DeduplicationDecision.Duplicate)
        assertTrue(policy.checkAndRecord(event("k3"), nowMillis = 115_001L) is DeduplicationDecision.Unique)
    }

    @Test
    fun `never deduplicates by amount alone across different apps`() = runBlocking {
        val dao = FakeDeduplicationDao()
        val policy = DeduplicationPolicy(dao)

        assertTrue(
            policy.checkAndRecord(
                event("k1", sourcePackage = PaymentAppRegistry.GPAY_PACKAGE, amountPaise = 500_00L),
                nowMillis = 100_000L,
            ) is DeduplicationDecision.Unique,
        )
        assertTrue(
            policy.checkAndRecord(
                event("k2", sourcePackage = PaymentAppRegistry.PHONEPE_PACKAGE, amountPaise = 500_00L),
                nowMillis = 101_000L,
            ) is DeduplicationDecision.Unique,
        )
    }

    @Test
    fun `purges records older than 5 minutes on check`() = runBlocking {
        val dao = FakeDeduplicationDao()
        val policy = DeduplicationPolicy(dao)

        assertTrue(policy.checkAndRecord(event("old"), nowMillis = 10_000L) is DeduplicationDecision.Unique)
        assertEquals(1, dao.records.size)

        assertTrue(policy.checkAndRecord(event("new"), nowMillis = 320_000L) is DeduplicationDecision.Unique)
        assertEquals(1, dao.records.size)
        assertTrue(dao.records.containsKey("new"))
    }
}
