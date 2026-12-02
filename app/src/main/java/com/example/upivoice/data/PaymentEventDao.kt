package com.example.upivoice.data

// PaymentEventDao — Database operations for payment events: insert, query last 24 hours, update status, delete old records.

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.upivoice.domain.PaymentEvent
import kotlinx.coroutines.flow.Flow

@Dao
interface PaymentEventDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(event: PaymentEvent): Long

    @Query("UPDATE payment_events SET announcementStatus = :status WHERE id = :id")
    suspend fun updateAnnouncementStatus(id: Long, status: String)

    @Query(
        "SELECT * FROM payment_events " +
            "WHERE receivedAt >= :cutoffMillis AND eventType = 'INCOMING' " +
            "ORDER BY receivedAt DESC",
    )
    fun observeIncomingSince(cutoffMillis: Long): Flow<List<PaymentEvent>>

    @Query("DELETE FROM payment_events WHERE receivedAt < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long): Int
}
