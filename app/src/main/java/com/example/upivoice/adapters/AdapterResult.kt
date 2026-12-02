package com.example.upivoice.adapters

// AdapterResult — Sealed class with two cases: Accepted(PaymentEvent) or Rejected(reason: String).

import com.example.upivoice.domain.PaymentEvent

sealed class AdapterResult {
    data class Accepted(val event: PaymentEvent) : AdapterResult()
    data class Rejected(val reason: String) : AdapterResult()
}
