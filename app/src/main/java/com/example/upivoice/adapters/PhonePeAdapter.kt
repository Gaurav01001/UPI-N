package com.example.upivoice.adapters

// PhonePeAdapter — Parses PhonePe notification text. Extracts amount, classifies incoming/outgoing. Knows nothing about GPay.

import android.app.Notification
import android.os.Bundle
import android.service.notification.StatusBarNotification
import com.example.upivoice.domain.AnnouncementStatus
import com.example.upivoice.domain.PaymentEvent
import com.example.upivoice.domain.PaymentEventType
import com.example.upivoice.notification.PaymentAppRegistry
import java.math.BigDecimal
import java.security.MessageDigest

class PhonePeAdapter : PaymentNotificationAdapter {

    override val supportedPackage: String = PaymentAppRegistry.PHONEPE_PACKAGE
    override val version: Int = VERSION

    override fun parse(sbn: StatusBarNotification): AdapterResult {
        val notification = sbn.notification
            ?: return AdapterResult.Rejected("Missing notification payload")
        val extras = notification.extras

        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val bigTitle = extras?.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val transactionRef = extractTransactionRef(extras)

        return parseFields(
            packageName = sbn.packageName,
            key = sbn.key,
            postTime = sbn.postTime,
            flags = notification.flags,
            title = title,
            bigTitle = bigTitle,
            text = text,
            bigText = bigText,
            subText = subText,
            transactionRef = transactionRef,
        )
    }

    internal fun parseFields(
        packageName: String,
        key: String,
        postTime: Long,
        flags: Int,
        title: String?,
        bigTitle: String? = null,
        text: String?,
        bigText: String? = null,
        subText: String? = null,
        transactionRef: String? = null,
    ): AdapterResult {
        if (packageName != supportedPackage) {
            return AdapterResult.Rejected("Unsupported package: $packageName")
        }
        if (((flags and Notification.FLAG_GROUP_SUMMARY) != 0) || key.contains(SUMMARY_KEY_MARKER, ignoreCase = true)) {
            return AdapterResult.Rejected("Group summary notification")
        }

        val combined = listOfNotNull(title, bigTitle, text, bigText, subText)
            .asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .joinToString(separator = " | ")
        if (combined.isEmpty()) {
            return AdapterResult.Rejected("Empty notification text")
        }

        val eventType = classifyEventType(combined)
        val amountPaise = extractAmountPaise(combined)
            ?: return AdapterResult.Rejected("No parseable INR amount")
        val senderName = if (eventType == PaymentEventType.INCOMING) {
            extractSenderName(text, bigText, title, bigTitle, subText)
        } else {
            null
        }

        val receivedAt = if (postTime > 0L) postTime else System.currentTimeMillis()
        val event = PaymentEvent(
            sourcePackage = supportedPackage,
            receivedAt = receivedAt,
            amountPaise = amountPaise,
            currency = PaymentEvent.CURRENCY_INR,
            eventType = eventType.name,
            notificationKeyHash = sha256Hex(key),
            transactionRefHash = transactionRef?.takeIf(String::isNotBlank)?.let(::sha256Hex),
            announcementStatus = AnnouncementStatus.QUEUED.name,
            parserVersion = version,
            senderName = senderName,
        )
        return AdapterResult.Accepted(event)
    }

    private fun extractSenderName(vararg fields: String?): String? {
        val candidates = fields
            .asSequence()
            .filterNotNull()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .toList()

        val extractors = listOf(
            SENDER_HAS_SENT_REGEX,
            SENDER_PAID_YOU_REGEX,
            SENDER_RECEIVED_AMOUNT_FROM_REGEX,
            SENDER_AMOUNT_RECEIVED_FROM_REGEX,
        )
        for (regex in extractors) {
            for (field in candidates) {
                val rawName = regex.find(field)?.groupValues?.getOrNull(1) ?: continue
                return sanitizeSenderName(rawName) ?: continue
            }
        }
        return null
    }

    private fun sanitizeSenderName(raw: String): String? {
        val cleaned = raw
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .trimEnd('.', ',', '-', '|', ':')
            .trim()
        if (cleaned.isEmpty()) return null
        if (cleaned.lowercase() in IGNORED_SENDER_NAMES) return null
        return cleaned.take(MAX_SENDER_NAME_LENGTH)
    }

    private fun classifyEventType(text: String): PaymentEventType = when {
        FAILED_REGEX.containsMatchIn(text) -> PaymentEventType.FAILED
        OUTGOING_REGEX.containsMatchIn(text) -> PaymentEventType.OUTGOING
        REFUND_REGEX.containsMatchIn(text) -> PaymentEventType.REFUND
        PROMO_OR_REQUEST_REGEX.containsMatchIn(text) -> PaymentEventType.PROMO
        INCOMING_REGEX.containsMatchIn(text) -> PaymentEventType.INCOMING
        else -> PaymentEventType.UNKNOWN
    }

    private fun extractAmountPaise(text: String): Long? {
        val match = AMOUNT_REGEX.find(text) ?: return null
        val cleaned = match.groupValues[1].replace(",", "")
        if ((cleaned.length > MAX_DIGITS_LENGTH) || !DECIMAL_REGEX.matches(cleaned)) {
            return null
        }
        return runCatching {
            BigDecimal(cleaned).movePointRight(2).longValueExact()
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun extractTransactionRef(extras: Bundle?): String? {
        if ((extras == null) || extras.isEmpty) return null
        for (extraKey in extras.keySet()) {
            val lower = extraKey.lowercase()
            if (
                lower.contains("utr") ||
                lower.contains("txn") ||
                lower.contains("transaction") ||
                lower.contains("reference")
            ) {
                val value = runCatching { extras[extraKey]?.toString() }.getOrNull()
                if (!value.isNullOrBlank()) {
                    return value
                }
            }
        }
        return null
    }

    companion object {
        const val VERSION = 2
        private const val SUMMARY_KEY_MARKER = "::SUMMARY::"
        private const val MAX_DIGITS_LENGTH = 14
        private const val MAX_SENDER_NAME_LENGTH = 60

        private val MULTI_SPACE_REGEX = Regex("\\s+")
        private val IGNORED_SENDER_NAMES = setOf(
            "you",
            "someone",
            "phonepe",
            "gpay",
            "google pay",
            "upi",
            "bank",
            "money",
            "payment",
        )

        private val SENDER_HAS_SENT_REGEX = Regex(
            "^(.+?)\\s+has\\s+sent\\s+(?:₹|\\bRs\\.?|\\bINR)\\b",
            RegexOption.IGNORE_CASE,
        )
        private val SENDER_PAID_YOU_REGEX = Regex(
            "^(.+?)\\s+(?:paid|sent)\\s+you\\b",
            RegexOption.IGNORE_CASE,
        )
        private val SENDER_RECEIVED_AMOUNT_FROM_REGEX = Regex(
            "\\breceived\\s+(?:₹|\\bRs\\.?|\\bINR)\\s*[0-9,]+(?:\\.[0-9]{1,2})?\\s+from\\s+(.+?)(?:\\s+(?:to your|in your|on PhonePe|via PhonePe|via UPI)|[.|,]|$)",
            RegexOption.IGNORE_CASE,
        )
        private val SENDER_AMOUNT_RECEIVED_FROM_REGEX = Regex(
            "(?:₹|\\bRs\\.?|\\bINR)\\s*[0-9,]+(?:\\.[0-9]{1,2})?\\s+received\\s+from\\s+(.+?)(?:\\s+(?:to your|in your|on PhonePe|via PhonePe|via UPI)|[.|,]|$)",
            RegexOption.IGNORE_CASE,
        )

        private val DECIMAL_REGEX = Regex("^\\d+(?:\\.\\d{1,2})?$")
        private val AMOUNT_REGEX =
            Regex("(?:₹|\\bRs\\.?|\\bINR)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)", RegexOption.IGNORE_CASE)

        private val FAILED_REGEX = Regex(
            "\\b(failed|declined|unsuccessful|could not|couldn't|cancelled|canceled|expired|pending|reversed)\\b",
            RegexOption.IGNORE_CASE,
        )
        private val OUTGOING_REGEX = Regex(
            "\\b(you paid|you have paid|paid to|paid\\s+(?:₹|rs\\.?|inr)|money sent|you sent|you have sent|sent to|(?<!has\\s)sent\\s+(?:₹|rs\\.?|inr)(?!.*\\bto your (?:bank )?account\\b)|payment of\\s+(?:₹|rs\\.?|inr)?\\s*[0-9,]+(?:\\.[0-9]{1,2})?\\s+to|debited)\\b",
            RegexOption.IGNORE_CASE,
        )
        private val REFUND_REGEX = Regex(
            "\\b(refund|refunded)\\b",
            RegexOption.IGNORE_CASE,
        )
        private val PROMO_OR_REQUEST_REGEX = Regex(
            "\\b(requested|requesting|collect request|payment request|scratch|cashback|reward|offer|refer|bill due|autopay|mandate|reminder|win up to)\\b",
            RegexOption.IGNORE_CASE,
        )
        private val INCOMING_REGEX = Regex(
            "\\b(money received|payment received|paid you|sent you|has sent|to your (?:bank )?account|received|credited)\\b",
            RegexOption.IGNORE_CASE,
        )

        private fun sha256Hex(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            return digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
        }
    }
}
