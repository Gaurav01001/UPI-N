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

class GooglePayAdapterTest {

    private val adapter = GooglePayAdapter()
    private val validator = PaymentEventValidator()

    @Test
    fun `parses real GPay incoming capture accurately`() {
        val result = adapter.parseFields(
            packageName = PaymentAppRegistry.GPAY_PACKAGE,
            key = "0|com.google.android.apps.nbu.paisa.user|0|1058417552::a:mandatory_notification:158955224:a:client_fetch:ChMzMjc2_PAYMENT_RECEIVED_158955224:-3179231855089244696|10279",
            postTime = 1_796_049_522_000L,
            flags = 0,
            title = "GOURAB SAHA paid you ₹1.00",
            bigTitle = "GOURAB SAHA paid you ₹1.00",
            text = "Payment from PhonePe",
            bigText = "Payment from PhonePe",
        )

        assertTrue(result is AdapterResult.Accepted)
        val event = (result as AdapterResult.Accepted).event
        assertEquals(100L, event.amountPaise)
        assertEquals(PaymentEvent.CURRENCY_INR, event.currency)
        assertEquals(PaymentEventType.INCOMING.name, event.eventType)
        assertEquals("GOURAB SAHA", event.senderName)
        assertEquals(GooglePayAdapter.VERSION, event.parserVersion)
        assertTrue(validator.validate(event) is ValidationResult.Valid)
    }

    @Test
    fun `parses Indian comma format with paise and received from payer name`() {
        val result = adapter.parseFields(
            packageName = PaymentAppRegistry.GPAY_PACKAGE,
            key = "k-indian-lakh",
            postTime = 1_000L,
            flags = 0,
            title = "Customer paid you ₹1,00,000.50",
            text = "Bank credit",
        )

        assertTrue(result is AdapterResult.Accepted)
        val event = (result as AdapterResult.Accepted).event
        assertEquals(10_000_050L, event.amountPaise)
        assertEquals("Customer", event.senderName)
        assertTrue(validator.validate(event) is ValidationResult.Valid)

        val receivedFrom = adapter.parseFields(
            packageName = PaymentAppRegistry.GPAY_PACKAGE,
            key = "k-received-from",
            postTime = 2_000L,
            flags = 0,
            title = "Money Received",
            text = "You received ₹500 from Amit Kumar via Google Pay",
        )
        assertTrue(receivedFrom is AdapterResult.Accepted)
        assertEquals("Amit Kumar", (receivedFrom as AdapterResult.Accepted).event.senderName)
    }

    @Test
    fun `rejects GPay group summary notification`() {
        val result = adapter.parseFields(
            packageName = PaymentAppRegistry.GPAY_PACKAGE,
            key = "0|com.google.android.apps.nbu.paisa.user|0|1058417552::SUMMARY::chime_default_group|10279",
            postTime = 1_796_049_522_000L,
            flags = Notification.FLAG_GROUP_SUMMARY,
            title = null,
            text = null,
        )

        assertTrue(result is AdapterResult.Rejected)
    }

    @Test
    fun `classifies outgoing payment and validator rejects it`() {
        val result = adapter.parseFields(
            packageName = PaymentAppRegistry.GPAY_PACKAGE,
            key = "k-outgoing",
            postTime = 1_000L,
            flags = 0,
            title = "You paid Shopkeeper ₹250",
            text = "Paid via Google Pay",
        )

        assertTrue(result is AdapterResult.Accepted)
        val event = (result as AdapterResult.Accepted).event
        assertEquals(PaymentEventType.OUTGOING.name, event.eventType)
        assertNull(event.senderName)
        assertTrue(validator.validate(event) is ValidationResult.Invalid)
    }

    @Test
    fun `classifies promo and failed notifications so validator rejects them`() {
        val promo = adapter.parseFields(
            packageName = PaymentAppRegistry.GPAY_PACKAGE,
            key = "k-promo",
            postTime = 1_000L,
            flags = 0,
            title = "Scratch card unlocked!",
            text = "Win up to ₹500 cashback on your next payment",
        )
        assertTrue(promo is AdapterResult.Accepted)
        val promoEvent = (promo as AdapterResult.Accepted).event
        assertEquals(PaymentEventType.PROMO.name, promoEvent.eventType)
        assertNull(promoEvent.senderName)
        assertTrue(validator.validate(promoEvent) is ValidationResult.Invalid)

        val failed = adapter.parseFields(
            packageName = PaymentAppRegistry.GPAY_PACKAGE,
            key = "k-failed",
            postTime = 2_000L,
            flags = 0,
            title = "Payment of ₹350 failed",
            text = "Amount could not be credited",
        )
        assertTrue(failed is AdapterResult.Accepted)
        val failedEvent = (failed as AdapterResult.Accepted).event
        assertEquals(PaymentEventType.FAILED.name, failedEvent.eventType)
        assertTrue(validator.validate(failedEvent) is ValidationResult.Invalid)
    }

    @Test
    fun `rejects malformed notification without amount`() {
        val result = adapter.parseFields(
            packageName = PaymentAppRegistry.GPAY_PACKAGE,
            key = "k-malformed",
            postTime = 1_000L,
            flags = 0,
            title = "Google Pay",
            text = "Your account is ready",
        )

        assertTrue(result is AdapterResult.Rejected)
    }
}
