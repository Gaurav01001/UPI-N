package com.example.upivoice.data

// PaymentEventRepository — Single point of access for all payment event data. Wraps PaymentEventDao.

import com.example.upivoice.domain.AnnouncementStatus
import com.example.upivoice.domain.PaymentEvent
import kotlinx.coroutines.flow.Flow

class PaymentEventRepository(
    private val paymentEventDao: PaymentEventDao,
) {
    suspend fun recordEvent(event: PaymentEvent): Long =
        paymentEventDao.insert(event)

    suspend fun updateAnnouncementStatus(id: Long, status: AnnouncementStatus) {
        paymentEventDao.updateAnnouncementStatus(id, status.name)
    }

    fun observeLast24Hours(nowMillis: Long = System.currentTimeMillis()): Flow<List<PaymentEvent>> =
        paymentEventDao.observeIncomingSince(nowMillis - TWENTY_FOUR_HOURS_MS)

    fun observeLast48Hours(nowMillis: Long = System.currentTimeMillis()): Flow<List<PaymentEvent>> =
        paymentEventDao.observeIncomingSince(nowMillis - FORTY_EIGHT_HOURS_MS)

    suspend fun deleteOlderThan48Hours(nowMillis: Long = System.currentTimeMillis()): Int =
        paymentEventDao.deleteOlderThan(nowMillis - FORTY_EIGHT_HOURS_MS)

    companion object {
        const val TWENTY_FOUR_HOURS_MS = 24L * 60L * 60L * 1000L
        const val FORTY_EIGHT_HOURS_MS = 48L * 60L * 60L * 1000L
    }
}
