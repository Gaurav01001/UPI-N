package com.example.upivoice.domain

// PaymentEventValidator — Quality checker. Requires INCOMING type, INR currency, and amount in ₹1..₹10,00,000 bounds.

sealed class ValidationResult {
    data class Valid(val event: PaymentEvent) : ValidationResult()
    data class Invalid(val reason: String) : ValidationResult()
}

class PaymentEventValidator {

    fun validate(event: PaymentEvent): ValidationResult = when {
        event.eventType != PaymentEventType.INCOMING.name ->
            ValidationResult.Invalid("Rejected non-incoming type: ${event.eventType}")

        event.currency != PaymentEvent.CURRENCY_INR ->
            ValidationResult.Invalid("Rejected non-INR currency: ${event.currency}")

        event.amountPaise <= 0L ->
            ValidationResult.Invalid("Rejected non-positive amount: ${event.amountPaise}")

        event.amountPaise > MAX_AMOUNT_PAISE ->
            ValidationResult.Invalid("Rejected amount above limit: ${event.amountPaise}")

        else -> ValidationResult.Valid(event)
    }

    companion object {
        const val MAX_AMOUNT_PAISE = 1_000_000L * 100L
    }
}
