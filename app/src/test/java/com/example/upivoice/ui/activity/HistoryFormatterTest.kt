package com.example.upivoice.ui.activity

import com.example.upivoice.data.PaymentEventRepository
import com.example.upivoice.domain.PaymentEvent
import com.example.upivoice.domain.PaymentEventType
import com.example.upivoice.notification.PaymentAppRegistry
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryFormatterTest {

    private val zoneId: ZoneId = ZoneId.of("Asia/Kolkata")

    @Test
    fun `formats Indian rupees and lakh-crore commas accurately`() {
        assertEquals("₹0", HistoryFormatter.formatIndianRupees(0L))
        assertEquals("₹1", HistoryFormatter.formatIndianRupees(100L))
        assertEquals("₹250.50", HistoryFormatter.formatIndianRupees(25050L))
        assertEquals("₹1,000", HistoryFormatter.formatIndianRupees(100_000L))
        assertEquals("₹1,00,000", HistoryFormatter.formatIndianRupees(10_000_000L))
        assertEquals("₹12,34,567.89", HistoryFormatter.formatIndianRupees(123_456_789L))
    }

    @Test
    fun `groups incoming payments by day newest-first with daily totals on top`() {
        val dec1 = LocalDate.of(2026, 12, 1)
        val nowMillis = dec1.atTime(15, 0).atZone(zoneId).toInstant().toEpochMilli()

        val firstToday = event(
            id = 1L,
            pkg = PaymentAppRegistry.PHONEPE_PACKAGE,
            receivedAt = dec1.atTime(9, 15).atZone(zoneId).toInstant().toEpochMilli(),
            amountPaise = 25_000L,
            senderName = "Rahul Sharma",
        )
        val newestToday = event(
            id = 2L,
            pkg = PaymentAppRegistry.GPAY_PACKAGE,
            receivedAt = dec1.atTime(14, 30).atZone(zoneId).toInstant().toEpochMilli(),
            amountPaise = 100_000L,
            senderName = "GOURAB SAHA",
        )
        val yesterday = event(
            id = 3L,
            pkg = PaymentAppRegistry.GPAY_PACKAGE,
            receivedAt = dec1.minusDays(1L).atTime(20, 45).atZone(zoneId).toInstant().toEpochMilli(),
            amountPaise = 50_050L,
            senderName = null,
        )

        val sections = HistoryFormatter.buildSections(
            events = listOf(firstToday, yesterday, newestToday),
            nowMillis = nowMillis,
            zoneId = zoneId,
        )

        assertEquals(2, sections.size)

        val todaySection = sections[0]
        assertEquals("Today · 1 Dec", todaySection.dayLabel)
        assertEquals(2, todaySection.count)
        assertEquals("₹1,250", todaySection.totalAmountLabel)
        assertEquals(listOf(2L, 1L), todaySection.items.map(HistoryPaymentItem::id))
        assertEquals("GOURAB SAHA", todaySection.items[0].name)
        assertEquals("+ ₹1,000", todaySection.items[0].amountLabel)
        assertEquals("Rahul Sharma", todaySection.items[1].name)
        assertEquals("+ ₹250", todaySection.items[1].amountLabel)

        val yesterdaySection = sections[1]
        assertEquals("Yesterday · 30 Nov", yesterdaySection.dayLabel)
        assertEquals(1, yesterdaySection.count)
        assertEquals("₹500.50", yesterdaySection.totalAmountLabel)
        assertEquals(listOf(3L), yesterdaySection.items.map(HistoryPaymentItem::id))
        assertEquals("GPay", yesterdaySection.items[0].name)
    }

    @Test
    fun `excludes non-incoming events and events older than 48 hours`() {
        val dec1 = LocalDate.of(2026, 12, 1)
        val nowMillis = dec1.atTime(15, 0).atZone(zoneId).toInstant().toEpochMilli()

        val valid = event(
            id = 10L,
            pkg = PaymentAppRegistry.GPAY_PACKAGE,
            receivedAt = nowMillis - 60_000L,
            amountPaise = 100L,
            senderName = "Priya Das",
        )
        val outgoing = event(
            id = 11L,
            pkg = PaymentAppRegistry.PHONEPE_PACKAGE,
            receivedAt = nowMillis - 30_000L,
            amountPaise = 50_000L,
            eventType = PaymentEventType.OUTGOING,
        )
        val expired = event(
            id = 12L,
            pkg = PaymentAppRegistry.GPAY_PACKAGE,
            receivedAt = nowMillis - PaymentEventRepository.FORTY_EIGHT_HOURS_MS - 1L,
            amountPaise = 50_000L,
        )

        val sections = HistoryFormatter.buildSections(
            events = listOf(valid, outgoing, expired),
            nowMillis = nowMillis,
            zoneId = zoneId,
        )

        assertEquals(1, sections.size)
        assertEquals(1, sections[0].count)
        assertEquals("₹1", sections[0].totalAmountLabel)
        assertEquals("Priya Das", sections[0].items[0].name)
        assertTrue(sections[0].items.none { it.id == 11L || it.id == 12L })
    }

    private fun event(
        id: Long,
        pkg: String,
        receivedAt: Long,
        amountPaise: Long,
        eventType: PaymentEventType = PaymentEventType.INCOMING,
        senderName: String? = null,
    ): PaymentEvent = PaymentEvent(
        id = id,
        sourcePackage = pkg,
        receivedAt = receivedAt,
        amountPaise = amountPaise,
        eventType = eventType.name,
        notificationKeyHash = "hash_$id",
        parserVersion = 2,
        senderName = senderName,
    )
}
