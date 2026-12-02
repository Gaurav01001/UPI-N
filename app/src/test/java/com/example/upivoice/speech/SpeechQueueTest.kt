package com.example.upivoice.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechQueueTest {

    private class FakeSpeechEngine : SpeechEngine {
        data class Call(
            val utteranceId: String,
            val text: String,
            val language: SpeechLanguage,
            val speechRate: Float,
            val onComplete: (Boolean) -> Unit,
        )

        val calls = mutableListOf<Call>()
        var stopCount = 0

        override fun speak(
            utteranceId: String,
            text: String,
            language: SpeechLanguage,
            speechRate: Float,
            onComplete: (Boolean) -> Unit,
        ) {
            calls.add(Call(utteranceId, text, language, speechRate, onComplete))
        }

        override fun stop() {
            stopCount++
        }

        fun completeLatest(success: Boolean = true) {
            calls.last().onComplete(success)
        }
    }

    @Test
    fun `templates format whole and fractional rupees correctly`() {
        assertEquals("250 rupaye praapt hue", SpeechTemplates.paymentPhrase(250_00L, SpeechLanguage.HINDI))
        assertEquals("Received 250.50 rupees", SpeechTemplates.paymentPhrase(250_50L, SpeechLanguage.ENGLISH))
        assertEquals("100.05 taka pawa giyeche", SpeechTemplates.paymentPhrase(100_05L, SpeechLanguage.BENGALI))
        assertEquals("yah ek pareekshan hai. 250 rupaye praapt hue", SpeechTemplates.testPhrase(SpeechLanguage.HINDI))
    }

    @Test
    fun `queue serializes utterances one at a time in FIFO order`() {
        val engine = FakeSpeechEngine()
        val queue = SpeechQueue(engine)
        val results = mutableListOf<Boolean>()

        queue.enqueuePayment(100_00L, SpeechLanguage.HINDI) { results.add(it) }
        queue.enqueuePayment(200_00L, SpeechLanguage.HINDI) { results.add(it) }
        queue.enqueuePayment(300_00L, SpeechLanguage.ENGLISH) { results.add(it) }

        assertEquals(1, engine.calls.size)
        assertEquals("100 rupaye praapt hue", engine.calls[0].text)
        assertTrue(queue.isSpeaking.value)
        assertEquals(2, queue.pendingCount.value)

        engine.completeLatest(success = true)
        assertEquals(2, engine.calls.size)
        assertEquals("200 rupaye praapt hue", engine.calls[1].text)
        assertEquals(1, queue.pendingCount.value)

        engine.completeLatest(success = false)
        assertEquals(3, engine.calls.size)
        assertEquals("Received 300 rupees", engine.calls[2].text)
        assertEquals(0, queue.pendingCount.value)

        engine.completeLatest(success = true)
        assertFalse(queue.isSpeaking.value)
        assertEquals(listOf(true, false, true), results)
    }

    @Test
    fun `queue collapses overflow beyond 10 items into a single batch summary`() {
        val engine = FakeSpeechEngine()
        val queue = SpeechQueue(engine)
        val callbackResults = mutableListOf<Boolean>()

        // First payment starts speaking immediately
        queue.enqueuePayment(100_00L, SpeechLanguage.HINDI) { callbackResults.add(it) }
        // Next 10 payments fill the pending queue up to MAX_QUEUE_SIZE (10)
        repeat(10) { index ->
            queue.enqueuePayment((index + 1) * 10_00L, SpeechLanguage.HINDI) { callbackResults.add(it) }
        }
        assertEquals(10, queue.pendingCount.value)

        // 11th pending payment triggers batch collapse (sum of 10..100 + 500 = 1050 rupees across 11 payments)
        queue.enqueuePayment(500_00L, SpeechLanguage.HINDI) { callbackResults.add(it) }
        assertEquals(1, queue.pendingCount.value)

        // Additional arrival merges into the waiting batch
        queue.enqueuePayment(50_00L, SpeechLanguage.HINDI) { callbackResults.add(it) }
        assertEquals(1, queue.pendingCount.value)

        engine.completeLatest(success = true)
        assertEquals(2, engine.calls.size)
        assertEquals("12 payments received. Total 1100 rupaye.", engine.calls[1].text)

        engine.completeLatest(success = true)
        assertFalse(queue.isSpeaking.value)
        assertEquals(0, queue.pendingCount.value)
        assertEquals(List(13) { true }, callbackResults)
    }

    @Test
    fun `clear stops active speech and notifies dropped callbacks`() {
        val engine = FakeSpeechEngine()
        val queue = SpeechQueue(engine)
        val droppedResults = mutableListOf<Boolean>()

        queue.enqueuePayment(100_00L, SpeechLanguage.HINDI)
        queue.enqueuePayment(200_00L, SpeechLanguage.HINDI) { droppedResults.add(it) }
        assertTrue(queue.isSpeaking.value)
        assertEquals(1, queue.pendingCount.value)

        queue.clear()
        assertFalse(queue.isSpeaking.value)
        assertEquals(0, queue.pendingCount.value)
        assertEquals(1, engine.stopCount)
        assertEquals(1, droppedResults.size)
        assertFalse(droppedResults.single())
    }

    @Test
    fun `test request speaks test phrase and preserves queue order`() {
        val engine = FakeSpeechEngine()
        val queue = SpeechQueue(engine)
        val results = mutableListOf<Boolean>()

        queue.enqueueTest(SpeechLanguage.ENGLISH, speechRate = 1.25f) { results.add(it) }
        queue.enqueuePayment(500_00L, SpeechLanguage.HINDI) { results.add(it) }

        assertEquals(1, engine.calls.size)
        assertEquals("This is a test. Received 250 rupees", engine.calls[0].text)
        assertEquals(SpeechLanguage.ENGLISH, engine.calls[0].language)
        assertEquals(1.25f, engine.calls[0].speechRate)
        assertEquals(1, queue.pendingCount.value)

        engine.completeLatest(success = true)
        assertEquals(2, engine.calls.size)
        assertEquals("500 rupaye praapt hue", engine.calls[1].text)

        engine.completeLatest(success = true)
        assertFalse(queue.isSpeaking.value)
        assertEquals(listOf(true, true), results)
    }
}
