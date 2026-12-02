package com.example.upivoice.ui.activity

// ActivityViewModel — Observes 48h incoming payment events from Room, groups them by day with totals, and formats Google-Pay-style history items.

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.upivoice.app.UpiVoiceApplication
import com.example.upivoice.data.PaymentEventRepository
import com.example.upivoice.domain.PaymentEvent
import com.example.upivoice.domain.PaymentEventType
import com.example.upivoice.notification.PaymentApp
import com.example.upivoice.notification.PaymentAppRegistry
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

data class HistoryPaymentItem(
    val id: Long,
    val name: String,
    val isGpay: Boolean,
    val dateTimeLabel: String,
    val amountLabel: String,
)

data class HistoryDaySection(
    val date: LocalDate,
    val dayLabel: String,
    val count: Int,
    val totalAmountLabel: String,
    val items: List<HistoryPaymentItem>,
)

data class ActivityUiState(
    val sections: List<HistoryDaySection> = emptyList(),
    val isRefreshing: Boolean = false,
)

object HistoryFormatter {

    private val dayTitleFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val olderDayTitleFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private val dateTimeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH)

    fun formatIndianRupees(amountPaise: Long): String {
        val safePaise = amountPaise.coerceAtLeast(0L)
        val rupees = safePaise / 100L
        val paise = safePaise % 100L
        val formattedRupees = formatIndianGrouping(rupees)
        return if (paise == 0L) {
            "₹$formattedRupees"
        } else {
            "₹$formattedRupees.${paise.toString().padStart(2, '0')}"
        }
    }

    fun formatIndianGrouping(number: Long): String {
        val digits = number.coerceAtLeast(0L).toString()
        if (digits.length <= 3) return digits

        val lastThree = digits.takeLast(3)
        val prefix = digits.dropLast(3)
        val reversedGroups = mutableListOf<String>()
        var index = prefix.length
        while (index > 0) {
            val start = (index - 2).coerceAtLeast(0)
            reversedGroups.add(prefix.substring(start, index))
            index = start
        }
        return reversedGroups.asReversed().joinToString(",") + "," + lastThree
    }

    fun buildSections(
        events: List<PaymentEvent>,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<HistoryDaySection> {
        val cutoffMillis = nowMillis - PaymentEventRepository.FORTY_EIGHT_HOURS_MS
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()

        val sortedEvents = events
            .asSequence()
            .filter { (_, _, receivedAt, _, _, eventType) ->
                (eventType == PaymentEventType.INCOMING.name) &&
                    (receivedAt >= cutoffMillis)
            }
            .sortedByDescending(PaymentEvent::receivedAt)
            .toList()

        if (sortedEvents.isEmpty()) return emptyList()

        val groupedByDay = LinkedHashMap<LocalDate, MutableList<PaymentEvent>>()
        for (event in sortedEvents) {
            val eventDate = Instant.ofEpochMilli(event.receivedAt).atZone(zoneId).toLocalDate()
            groupedByDay.getOrPut(eventDate) { mutableListOf() }.add(event)
        }

        return groupedByDay.entries.map { (date, dayEvents) ->
            val totalPaise = dayEvents.sumOf(PaymentEvent::amountPaise)
            HistoryDaySection(
                date = date,
                dayLabel = formatDayTitle(date = date, today = today),
                count = dayEvents.size,
                totalAmountLabel = formatIndianRupees(totalPaise),
                items = dayEvents.map { (id, sourcePackage, receivedAt, amountPaise, _, _, _, _, _, _, senderName) ->
                    val app = PaymentAppRegistry.resolve(sourcePackage)
                    val zonedDateTime = Instant.ofEpochMilli(receivedAt).atZone(zoneId)
                    val payerName = senderName
                        ?.trim()
                        ?.takeIf(String::isNotEmpty)
                        ?: app?.displayName
                        ?: "UPI"
                    HistoryPaymentItem(
                        id = id,
                        name = payerName,
                        isGpay = app == PaymentApp.GPAY,
                        dateTimeLabel = dateTimeFormatter.format(zonedDateTime),
                        amountLabel = "+ ${formatIndianRupees(amountPaise)}",
                    )
                },
            )
        }
    }

    private fun formatDayTitle(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "Today · ${dayTitleFormatter.format(date)}"
        today.minusDays(1L) -> "Yesterday · ${dayTitleFormatter.format(date)}"
        else -> olderDayTitleFormatter.format(date)
    }
}

class ActivityViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = (application as UpiVoiceApplication).paymentEventRepository
    private val refreshTrigger = MutableStateFlow(System.currentTimeMillis())
    private val refreshing = MutableStateFlow(value = false)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val sectionsFlow = refreshTrigger
        .flatMapLatest { referenceMillis ->
            combine(
                repository.observeLast48Hours(referenceMillis),
                refreshTrigger,
            ) { events, latestMillis ->
                HistoryFormatter.buildSections(
                    events = events,
                    nowMillis = latestMillis,
                )
            }
        }

    val uiState: StateFlow<ActivityUiState> = combine(
        sectionsFlow,
        refreshing,
    ) { sections, isRefreshing ->
        ActivityUiState(
            sections = sections,
            isRefreshing = isRefreshing,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ActivityUiState(),
    )

    fun refresh() {
        refreshing.value = true
        refreshTrigger.value = System.currentTimeMillis()
        refreshing.value = false
    }
}
