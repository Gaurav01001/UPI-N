package com.example.upivoice.adapters

import android.app.Notification
import com.example.upivoice.domain.PaymentEvent
import com.example.upivoice.domain.PaymentEventType
import com.example.upivoice.domain.PaymentEventValidator
import com.example.upivoice.domain.ValidationResult
import com.example.upivoice.notification.PaymentAppRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhonePeAdapterTest {

    private val adapter = PhonePeAdapter()
    private val validator = PaymentEventValidator()

    @Test
    fun `parses PhonePe incoming money received notification`() {
        val result = adapter.parseFields(
            packageName = PaymentAppRegistry.PHONEPE_PACKAGE,
            key = "0|com.phonepe.app|101|null|1000",
            postTime = 1_796_050_000_000L,
            flags = 0,
            title = "Money Received",
            text = "You have received ₹1.00 from GOURAB SAHA",
        )

        assertTrue(result is AdapterResult.Accepted)
        val event = (result as AdapterResult.Accepted).event
        assertEquals(100L, event.amountPaise)
        assertEquals(PaymentEvent.CURRENCY_INR, event.currency)
        assertEquals(PaymentEventType.INCOMING.name, event.eventType)
        assertEquals("GOURAB SAHA", event.senderName)
        assertEquals(PhonePeAdapter.VERSION, event.parserVersion)
        assertTrue(validator.validate(event) is ValidationResult.Valid)
    }

    @Test
    fun `parses real PhonePe incoming capture with has sent to your bank account`() {
        val result = adapter.parseFields(
            packageName = PaymentAppRegistry.PHONEPE_PACKAGE,
            key = "0|com.phonepe.app|100|null|10257",
            postTime = 1_796_058_907_353L,
            flags = 0,
            title = "Money received",
            text = "GOURAB SAHA has sent ₹1 to your bank account Union Bank Of India-0242",
            bigText = "GOURAB SAHA has sent ₹1 to your bank account Union Bank Of India-0242",
        )

        assertTrue(result is AdapterResult.Accepted)
        val event = (result as AdapterResult.Accepted).event
        assertEquals(100L, event.amountPaise)
        assertEquals(PaymentEvent.CURRENCY_INR, event.currency)
        assertEquals(PaymentEventType.INCOMING.name, event.eventType)
        assertEquals("GOURAB SAHA", event.senderName)
        assertTrue(validator.validate(event) is ValidationResult.Valid)
    }

    @Test
    fun `parses PhonePe Indian comma format with paise`() {
        val result = adapter.parseFields(
            packageName = PaymentAppRegistry.PHONEPE_PACKAGE,
            key = "k-phonepe-lakh",
            postTime = 1_000L,
            flags = 0,
            title = "Payment Received",
            text = "Received ₹1,00,000.50 from Customer",
        )

        assertTrue(result is AdapterResult.Accepted)
        val event = (result as AdapterResult.Accepted).event
        assertEquals(10_000_050L, event.amountPaise)
        assertEquals("Customer", event.senderName)
        assertTrue(validator.validate(event) is ValidationResult.Valid)
    }

    @Test
    fun `rejects PhonePe group summary notification`() {
        val result = adapter.parseFields(
            packageName = PaymentAppRegistry.PHONEPE_PACKAGE,
            key = "0|com.phonepe.app|0|::SUMMARY::group|1000",
            postTime = 1_000L,
            flags = Notification.FLAG_GROUP_SUMMARY,
            title = null,
            text = null,
        )

        assertTrue(result is AdapterResult.Rejected)
    }

    @Test
    fun `classifies PhonePe outgoing payment and validator rejects it`() {
        val result = adapter.parseFields(
            packageName = PaymentAppRegistry.PHONEPE_PACKAGE,
            key = "k-phonepe-outgoing",
            postTime = 1_000L,
            flags = 0,
            title = "Money Sent",
            text = "Paid ₹250 to Shopkeeper",
        )

        assertTrue(result is AdapterResult.Accepted)
        val event = (result as AdapterResult.Accepted).event
        assertEquals(PaymentEventType.OUTGOING.name, event.eventType)
        assertNull(event.senderName)
        assertTrue(validator.validate(event) is ValidationResult.Invalid)
    }

    @Test
    fun `classifies PhonePe collect request, promo, and failed notifications as invalid`() {
        val request = adapter.parseFields(
            packageName = PaymentAppRegistry.PHONEPE_PACKAGE,
            key = "k-phonepe-request",
            postTime = 1_000L,
            flags = 0,
            title = "Payment Request",
            text = "Friend is requesting ₹300 on PhonePe",
        )
        assertTrue(request is AdapterResult.Accepted)
        assertEquals(PaymentEventType.PROMO.name, (request as AdapterResult.Accepted).event.eventType)
        assertTrue(validator.validate(request.event) is ValidationResult.Invalid)

        val promo = adapter.parseFields(
            packageName = PaymentAppRegistry.PHONEPE_PACKAGE,
            key = "k-phonepe-promo",
            postTime = 2_000L,
            flags = 0,
            title = "Cashback Offer",
            text = "Win up to ₹500 cashback today",
        )
        assertTrue(promo is AdapterResult.Accepted)
        assertEquals(PaymentEventType.PROMO.name, (promo as AdapterResult.Accepted).event.eventType)
        assertTrue(validator.validate(promo.event) is ValidationResult.Invalid)

        val failed = adapter.parseFields(
            packageName = PaymentAppRegistry.PHONEPE_PACKAGE,
            key = "k-phonepe-failed",
            postTime = 3_000L,
            flags = 0,
            title = "Payment Failed",
            text = "Payment of ₹400 failed",
        )
        assertTrue(failed is AdapterResult.Accepted)
        assertEquals(PaymentEventType.FAILED.name, (failed as AdapterResult.Accepted).event.eventType)
        assertTrue(validator.validate(failed.event) is ValidationResult.Invalid)
    }

    @Test
    fun `rejects PhonePe malformed notification without amount`() {
        val result = adapter.parseFields(
            packageName = PaymentAppRegistry.PHONEPE_PACKAGE,
            key = "k-phonepe-malformed",
            postTime = 1_000L,
            flags = 0,
            title = "PhonePe",
            text = "Check your UPI balance",
        )

        assertTrue(result is AdapterResult.Rejected)
    }
}
