package com.example.upivoice.domain

// PaymentEvent — The normalized Room entity and enums. After any adapter translates a notification, it becomes this common shape.

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class PaymentEventType {
    INCOMING,
    OUTGOING,
    REFUND,
    FAILED,
    PROMO,
    UNKNOWN,
}

enum class AnnouncementStatus {
    ANNOUNCED,
    QUEUED,
    FAILED,
    SKIPPED,
}

@Entity(
    tableName = "payment_events",
    indices = [Index(value = ["receivedAt"])],
)
data class PaymentEvent(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val sourcePackage: String,
    val receivedAt: Long,
    val amountPaise: Long,
    val currency: String = CURRENCY_INR,
    val eventType: String,
    val notificationKeyHash: String,
    val transactionRefHash: String? = null,
    val announcementStatus: String = AnnouncementStatus.QUEUED.name,
    val parserVersion: Int,
    val senderName: String? = null,
) {
    companion object {
        const val CURRENCY_INR = "INR"
    }
}
