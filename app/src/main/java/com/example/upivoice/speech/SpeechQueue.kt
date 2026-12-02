package com.example.upivoice.speech

// SpeechQueue — Bounded FIFO queue (max 10). Announces one at a time using UtteranceProgressListener. Overflows switch to batch summary.

import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface SpeechRequest {
    val language: SpeechLanguage
    val speechRate: Float

    data class Payment(
        val amountPaise: Long,
        override val language: SpeechLanguage,
        override val speechRate: Float = 1.0f,
    ) : SpeechRequest

    data class Test(
        override val language: SpeechLanguage,
        override val speechRate: Float = 1.0f,
    ) : SpeechRequest

    data class Batch(
        val count: Int,
        val totalPaise: Long,
        override val language: SpeechLanguage,
        override val speechRate: Float = 1.0f,
    ) : SpeechRequest
}

class SpeechQueue(
    private val speechEngine: SpeechEngine,
) {
    private data class QueuedEntry(
        val request: SpeechRequest,
        val callbacks: List<(Boolean) -> Unit> = emptyList(),
    )

    private val lock = Any()
    private val queue = ArrayDeque<QueuedEntry>()
    private var activeUtteranceId: String? = null

    private val _pendingCount = MutableStateFlow(0)
    val pendingCount: StateFlow<Int> = _pendingCount.asStateFlow()

    private val _isSpeaking = MutableStateFlow(value = false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    fun enqueuePayment(
        amountPaise: Long,
        language: SpeechLanguage,
        speechRate: Float = 1.0f,
        onFinished: ((Boolean) -> Unit)? = null,
    ) {
        val nextToSpeak: Pair<String, QueuedEntry>?
        val callbacks = listOfNotNull(onFinished)
        synchronized(lock) {
            val tail = queue.lastOrNull()
            if ((tail != null) && (tail.request is SpeechRequest.Batch)) {
                queue.removeLast()
                queue.addLast(
                    QueuedEntry(
                        request = tail.request.copy(
                            count = tail.request.count + 1,
                            totalPaise = tail.request.totalPaise + amountPaise,
                            language = language,
                            speechRate = speechRate,
                        ),
                        callbacks = tail.callbacks + callbacks,
                    ),
                )
            } else if (queue.size >= MAX_QUEUE_SIZE) {
                collapsePaymentsIntoBatch(
                    extraAmountPaise = amountPaise,
                    language = language,
                    speechRate = speechRate,
                    extraCallbacks = callbacks,
                )
            } else {
                queue.addLast(
                    QueuedEntry(
                        request = SpeechRequest.Payment(
                            amountPaise = amountPaise,
                            language = language,
                            speechRate = speechRate,
                        ),
                        callbacks = callbacks,
                    ),
                )
            }
            nextToSpeak = prepareNextLocked()
        }
        nextToSpeak?.let { (id, entry) -> dispatch(id, entry) }
    }

    fun enqueueTest(
        language: SpeechLanguage,
        speechRate: Float = 1.0f,
        onFinished: ((Boolean) -> Unit)? = null,
    ) {
        val nextToSpeak: Pair<String, QueuedEntry>?
        val callbacks = listOfNotNull(onFinished)
        synchronized(lock) {
            if (queue.size < MAX_QUEUE_SIZE) {
                queue.addLast(
                    QueuedEntry(
                        request = SpeechRequest.Test(language = language, speechRate = speechRate),
                        callbacks = callbacks,
                    ),
                )
            }
            nextToSpeak = prepareNextLocked()
        }
        nextToSpeak?.let { (id, entry) -> dispatch(id, entry) }
    }

    fun clear() {
        val droppedCallbacks = mutableListOf<(Boolean) -> Unit>()
        synchronized(lock) {
            queue.forEach { (_, callbacks) -> droppedCallbacks.addAll(callbacks) }
            queue.clear()
            activeUtteranceId = null
            updateStateLocked()
        }
        speechEngine.stop()
        droppedCallbacks.forEach { it(false) }
    }

    private fun collapsePaymentsIntoBatch(
        extraAmountPaise: Long,
        language: SpeechLanguage,
        speechRate: Float,
        extraCallbacks: List<(Boolean) -> Unit>,
    ) {
        val retainedNonPayments = mutableListOf<QueuedEntry>()
        val batchCallbacks = mutableListOf<(Boolean) -> Unit>()
        var batchCount = 1
        var batchTotalPaise = extraAmountPaise

        for (entry in queue) {
            when (val req = entry.request) {
                is SpeechRequest.Payment -> {
                    batchCount += 1
                    batchTotalPaise += req.amountPaise
                    batchCallbacks.addAll(entry.callbacks)
                }
                is SpeechRequest.Batch -> {
                    batchCount += req.count
                    batchTotalPaise += req.totalPaise
                    batchCallbacks.addAll(entry.callbacks)
                }
                is SpeechRequest.Test -> retainedNonPayments.add(entry)
            }
        }
        batchCallbacks.addAll(extraCallbacks)

        queue.clear()
        retainedNonPayments.forEach { queue.addLast(it) }
        queue.addLast(
            QueuedEntry(
                request = SpeechRequest.Batch(
                    count = batchCount,
                    totalPaise = batchTotalPaise,
                    language = language,
                    speechRate = speechRate,
                ),
                callbacks = batchCallbacks,
            ),
        )
    }

    private fun prepareNextLocked(): Pair<String, QueuedEntry>? {
        if ((activeUtteranceId != null) || queue.isEmpty()) {
            updateStateLocked()
            return null
        }
        val entry = queue.removeFirst()
        val id = UUID.randomUUID().toString()
        activeUtteranceId = id
        updateStateLocked()
        return id to entry
    }

    private fun updateStateLocked() {
        _pendingCount.value = queue.size
        _isSpeaking.value = activeUtteranceId != null
    }

    private fun dispatch(
        utteranceId: String,
        entry: QueuedEntry,
    ) {
        val request = entry.request
        val text = when (request) {
            is SpeechRequest.Payment -> SpeechTemplates.paymentPhrase(request.amountPaise, request.language)
            is SpeechRequest.Test -> SpeechTemplates.testPhrase(request.language)
            is SpeechRequest.Batch -> SpeechTemplates.batchPhrase(request.count, request.totalPaise, request.language)
        }

        speechEngine.speak(
            utteranceId = utteranceId,
            text = text,
            language = request.language,
            speechRate = request.speechRate,
        ) { success ->
            entry.callbacks.forEach { it(success) }
            val next: Pair<String, QueuedEntry>?
            synchronized(lock) {
                if (activeUtteranceId == utteranceId) {
                    activeUtteranceId = null
                }
                next = prepareNextLocked()
            }
            next?.let { (nextId, nextEntry) -> dispatch(nextId, nextEntry) }
        }
    }

    companion object {
        const val MAX_QUEUE_SIZE = 10
    }
}
