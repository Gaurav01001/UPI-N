package com.example.upivoice.adapters

// PaymentNotificationAdapter — Interface (contract). Every adapter takes a StatusBarNotification and returns Accepted(PaymentEvent) or Rejected(reason).

import android.service.notification.StatusBarNotification

interface PaymentNotificationAdapter {
    val supportedPackage: String
    val version: Int

    fun parse(sbn: StatusBarNotification): AdapterResult
}
