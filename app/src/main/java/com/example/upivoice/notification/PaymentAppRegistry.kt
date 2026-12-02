package com.example.upivoice.notification

// PaymentAppRegistry — Maps supported package names to payment apps and adapters. Knows: GPay = com.google.android.apps.nbu.paisa.user, PhonePe = com.phonepe.app.

import com.example.upivoice.adapters.GooglePayAdapter
import com.example.upivoice.adapters.PaymentNotificationAdapter
import com.example.upivoice.adapters.PhonePeAdapter

enum class PaymentApp(
    val packageName: String,
    val displayName: String,
) {
    GPAY(
        packageName = PaymentAppRegistry.GPAY_PACKAGE,
        displayName = "GPay",
    ),
    PHONEPE(
        packageName = PaymentAppRegistry.PHONEPE_PACKAGE,
        displayName = "PhonePe",
    ),
}

object PaymentAppRegistry {
    const val GPAY_PACKAGE = "com.google.android.apps.nbu.paisa.user"
    const val PHONEPE_PACKAGE = "com.phonepe.app"

    val supportedAppsByPackage: Map<String, PaymentApp> =
        PaymentApp.entries.associateBy(PaymentApp::packageName)

    private val adaptersByPackage: Map<String, PaymentNotificationAdapter> by lazy {
        mapOf(
            GPAY_PACKAGE to GooglePayAdapter(),
            PHONEPE_PACKAGE to PhonePeAdapter(),
        )
    }

    fun isSupported(packageName: String?): Boolean =
        (packageName != null) && supportedAppsByPackage.containsKey(packageName)

    fun resolve(packageName: String?): PaymentApp? =
        packageName?.let(supportedAppsByPackage::get)

    fun adapterFor(packageName: String?): PaymentNotificationAdapter? =
        packageName?.let(adaptersByPackage::get)
}
