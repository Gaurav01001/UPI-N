package com.example.upivoice.domain

import com.example.upivoice.notification.PaymentAppRegistry
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentEventValidatorTest {

    private val validator = PaymentEventValidator()

    private fun event(
        amountPaise: Long = 25_000L,
        currency: String = PaymentEvent.CURRENCY_INR,
        eventType: String = PaymentEventType.INCOMING.name,
    ): PaymentEvent = PaymentEvent(
        sourcePackage = PaymentAppRegistry.GPAY_PACKAGE,
        receivedAt = 1_000L,
        amountPaise = amountPaise,
        currency = currency,
        eventType = eventType,
        notificationKeyHash = "hash-1",
        parserVersion = 1,
    )

    @Test
    fun `accepts valid incoming INR payment within bounds`() {
        assertTrue(validator.validate(event(amountPaise = 100L)) is ValidationResult.Valid)
        assertTrue(
            validator.validate(event(amountPaise = PaymentEventValidator.MAX_AMOUNT_PAISE))
                is ValidationResult.Valid,
        )
    }

    @Test
    fun `rejects non-incoming types`() {
        assertTrue(validator.validate(event(eventType = PaymentEventType.OUTGOING.name)) is ValidationResult.Invalid)
        assertTrue(validator.validate(event(eventType = PaymentEventType.REFUND.name)) is ValidationResult.Invalid)
        assertTrue(validator.validate(event(eventType = PaymentEventType.FAILED.name)) is ValidationResult.Invalid)
        assertTrue(validator.validate(event(eventType = PaymentEventType.PROMO.name)) is ValidationResult.Invalid)
        assertTrue(validator.validate(event(eventType = PaymentEventType.UNKNOWN.name)) is ValidationResult.Invalid)
    }

    @Test
    fun `rejects out of bounds amount and non-INR currency`() {
        assertTrue(validator.validate(event(amountPaise = 0L)) is ValidationResult.Invalid)
        assertTrue(validator.validate(event(amountPaise = -100L)) is ValidationResult.Invalid)
        assertTrue(
            validator.validate(event(amountPaise = PaymentEventValidator.MAX_AMOUNT_PAISE + 1L))
                is ValidationResult.Invalid,
        )
        assertTrue(validator.validate(event(currency = "USD")) is ValidationResult.Invalid)
    }
}
