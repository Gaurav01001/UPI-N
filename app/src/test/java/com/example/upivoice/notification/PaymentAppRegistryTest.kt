package com.example.upivoice.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentAppRegistryTest {

    @Test
    fun `isSupported accepts only consumer GPay and PhonePe packages`() {
        assertTrue(PaymentAppRegistry.isSupported("com.google.android.apps.nbu.paisa.user"))
        assertTrue(PaymentAppRegistry.isSupported("com.phonepe.app"))

        assertFalse(PaymentAppRegistry.isSupported("com.google.android.apps.nbu.paisa.merchant"))
        assertFalse(PaymentAppRegistry.isSupported("net.one97.paytm"))
        assertFalse(PaymentAppRegistry.isSupported("com.whatsapp"))
        assertFalse(PaymentAppRegistry.isSupported(""))
        assertFalse(PaymentAppRegistry.isSupported(null))
    }

    @Test
    fun `resolve maps supported packages to expected PaymentApp`() {
        assertEquals(
            PaymentApp.GPAY,
            PaymentAppRegistry.resolve("com.google.android.apps.nbu.paisa.user"),
        )
        assertEquals(
            PaymentApp.PHONEPE,
            PaymentAppRegistry.resolve("com.phonepe.app"),
        )
        assertNull(PaymentAppRegistry.resolve("com.whatsapp"))
        assertNull(PaymentAppRegistry.resolve(null))
    }
}
