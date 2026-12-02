package com.example.upivoice.speech

// SpeechManager — Owns the Google TTS engine. Initializes, checks language availability (Hindi/English/Bengali), speaks amounts, handles errors.

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SpeechLanguage(
    val code: String,
    val displayName: String,
    val nativeLabel: String,
    val locale: Locale,
) {
    HINDI(
        code = "hi",
        displayName = "Hindi",
        nativeLabel = "हिन्दी (hi-IN)",
        locale = Locale.Builder().setLanguage("hi").setRegion("IN").build(),
    ),
    ENGLISH(
        code = "en",
        displayName = "English",
        nativeLabel = "English (en-IN)",
        locale = Locale.Builder().setLanguage("en").setRegion("IN").build(),
    ),
    BENGALI(
        code = "bn",
        displayName = "Bengali",
        nativeLabel = "বাংলা (bn-IN)",
        locale = Locale.Builder().setLanguage("bn").setRegion("IN").build(),
    ),
}

enum class LanguageAvailability {
    CHECKING,
    AVAILABLE,
    MISSING_VOICE_DATA,
    NOT_SUPPORTED,
}

sealed interface TtsStatus {
    data object Initializing : TtsStatus

    data class Ready(
        val languageAvailability: Map<SpeechLanguage, LanguageAvailability>,
    ) : TtsStatus

    data class Error(val message: String) : TtsStatus
}

sealed interface SpeechFeedback {
    data object Idle : SpeechFeedback
    data class Spoken(val language: SpeechLanguage) : SpeechFeedback
    data class VoiceDataNotInstalled(val language: SpeechLanguage) : SpeechFeedback
    data class Failed(val language: SpeechLanguage, val errorCode: Int) : SpeechFeedback
}

object SpeechTemplates {
    private const val TEST_AMOUNT_PAISE = 250_00L

    fun formatAmount(amountPaise: Long): String {
        val safePaise = amountPaise.coerceAtLeast(0L)
        val rupees = safePaise / 100L
        val paise = safePaise % 100L
        return if (paise == 0L) {
            rupees.toString()
        } else {
            "$rupees.${paise.toString().padStart(2, '0')}"
        }
    }

    fun paymentPhrase(amountPaise: Long, language: SpeechLanguage): String {
        val amount = formatAmount(amountPaise)
        return when (language) {
            SpeechLanguage.HINDI -> "$amount rupaye praapt hue"
            SpeechLanguage.ENGLISH -> "Received $amount rupees"
            SpeechLanguage.BENGALI -> "$amount taka pawa giyeche"
        }
    }

    fun testPhrase(language: SpeechLanguage): String {
        val amount = formatAmount(TEST_AMOUNT_PAISE)
        return when (language) {
            SpeechLanguage.HINDI -> "yah ek pareekshan hai. $amount rupaye praapt hue"
            SpeechLanguage.ENGLISH -> "This is a test. Received $amount rupees"
            SpeechLanguage.BENGALI -> "eta ekta porikkha. $amount taka pawa giyeche"
        }
    }

    fun batchPhrase(count: Int, totalPaise: Long, language: SpeechLanguage): String {
        val total = formatAmount(totalPaise)
        return when (language) {
            SpeechLanguage.HINDI -> "$count payments received. Total $total rupaye."
            SpeechLanguage.ENGLISH -> "$count payments received. Total $total rupees."
            SpeechLanguage.BENGALI -> "$count payments received. Total $total taka."
        }
    }
}

interface SpeechEngine {
    fun speak(
        utteranceId: String,
        text: String,
        language: SpeechLanguage,
        speechRate: Float,
        onComplete: (Boolean) -> Unit,
    )

    fun stop()
}

class SpeechManager(context: Context) : SpeechEngine {

    private data class ActiveUtterance(
        val language: SpeechLanguage,
        val onComplete: (Boolean) -> Unit,
    )

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val powerManager = appContext.getSystemService(PowerManager::class.java)

    private val alarmAudioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val audioFocusRequest: AudioFocusRequest =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(alarmAudioAttributes)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { /* Transient ducking; no pause needed for short payment alerts */ }
            .build()

    private val wakeLock: PowerManager.WakeLock = powerManager.newWakeLock(
        PowerManager.PARTIAL_WAKE_LOCK,
        WAKE_LOCK_TAG,
    ).apply {
        setReferenceCounted(false)
    }

    private val lock = Any()
    private var tts: TextToSpeech? = null
    private var isInitialized = false
    private val pendingUtterances = ConcurrentHashMap<String, ActiveUtterance>()

    private val _ttsStatus = MutableStateFlow<TtsStatus>(TtsStatus.Initializing)
    val ttsStatus: StateFlow<TtsStatus> = _ttsStatus.asStateFlow()

    private val _lastFeedback = MutableStateFlow<SpeechFeedback>(SpeechFeedback.Idle)
    @Suppress("unused")
    val lastFeedback: StateFlow<SpeechFeedback> = _lastFeedback.asStateFlow()

    fun initialize() {
        synchronized(lock) {
            if (tts != null) return
            _ttsStatus.value = TtsStatus.Initializing
            tts = TextToSpeech(appContext) { status ->
                handleOnInit(status)
            }
        }
    }

    fun refreshAvailability() {
        synchronized(lock) {
            val engine = tts ?: return
            if (!isInitialized) return
            _ttsStatus.value = TtsStatus.Ready(checkAllLanguages(engine))
        }
    }

    fun resolveLanguageOrFallback(requested: SpeechLanguage): SpeechLanguage {
        val (languageAvailability) =
            (_ttsStatus.value as? TtsStatus.Ready) ?: return SpeechLanguage.HINDI
        val availability = languageAvailability[requested]
        return if (availability == LanguageAvailability.AVAILABLE) {
            requested
        } else if (
            (requested != SpeechLanguage.HINDI) &&
            (languageAvailability[SpeechLanguage.HINDI] == LanguageAvailability.AVAILABLE)
        ) {
            SpeechLanguage.HINDI
        } else {
            requested
        }
    }

    override fun speak(
        utteranceId: String,
        text: String,
        language: SpeechLanguage,
        speechRate: Float,
        onComplete: (Boolean) -> Unit,
    ) {
        val engine: TextToSpeech
        val effectiveLanguage: SpeechLanguage
        synchronized(lock) {
            val currentTts = tts
            if ((currentTts == null) || !isInitialized) {
                Log.w(TAG, "TTS not ready; cannot speak utterance")
                _lastFeedback.value = SpeechFeedback.Failed(language, TextToSpeech.ERROR)
                onComplete(false)
                return
            }
            engine = currentTts
            effectiveLanguage = resolveLanguageOrFallback(language)
            pendingUtterances[utteranceId] = ActiveUtterance(effectiveLanguage, onComplete)
            acquireSpeechResources()
        }

        val langResult = engine.setLanguage(effectiveLanguage.locale)
        if ((langResult == TextToSpeech.LANG_MISSING_DATA) || (langResult == TextToSpeech.LANG_NOT_SUPPORTED)) {
            Log.w(TAG, "Language ${effectiveLanguage.code} unavailable (result=$langResult)")
        }
        engine.setSpeechRate(speechRate.coerceIn(MIN_SPEECH_RATE, MAX_SPEECH_RATE))

        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_ALARM)
        }
        val speakResult = engine.speak(text, TextToSpeech.QUEUE_ADD, params, utteranceId)
        if (speakResult == TextToSpeech.ERROR) {
            Log.e(TAG, "TextToSpeech.speak returned ERROR")
            finishUtterance(utteranceId, success = false, errorCode = TextToSpeech.ERROR)
        }
    }

    override fun stop() {
        val utterancesToFail: List<ActiveUtterance>
        synchronized(lock) {
            tts?.stop()
            utterancesToFail = pendingUtterances.values.toList()
            pendingUtterances.clear()
            releaseSpeechResources()
        }
        utterancesToFail.forEach { it.onComplete(false) }
    }

    @Suppress("unused")
    fun shutdown() {
        stop()
        synchronized(lock) {
            tts?.shutdown()
            tts = null
            isInitialized = false
            _ttsStatus.value = TtsStatus.Initializing
        }
    }

    fun openTtsSettings(context: Context) {
        val settingsIntent = Intent("com.android.settings.TTS_SETTINGS").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(settingsIntent)
        }.onFailure {
            Log.w(TAG, "Could not open TTS settings", it)
        }
    }

    fun installTtsData(context: Context) {
        val installIntent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(installIntent)
        }.onFailure {
            Log.w(TAG, "Could not launch TTS data installer; falling back to TTS settings", it)
            openTtsSettings(context)
        }
    }

    private fun handleOnInit(status: Int) {
        synchronized(lock) {
            val engine = tts ?: return
            if (status != TextToSpeech.SUCCESS) {
                isInitialized = false
                _ttsStatus.value = TtsStatus.Error("Text-to-Speech unavailable (status $status)")
                Log.e(TAG, "TTS initialization failed with status $status")
                return
            }

            engine.setAudioAttributes(alarmAudioAttributes)
            engine.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        finishUtterance(utteranceId, success = true)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        finishUtterance(utteranceId, success = false, errorCode = TextToSpeech.ERROR)
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        Log.e(TAG, "TTS utterance errorCode=$errorCode")
                        finishUtterance(utteranceId, success = false, errorCode = errorCode)
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        finishUtterance(utteranceId, success = false, errorCode = TextToSpeech.ERROR)
                    }
                },
            )

            isInitialized = true
            val availability = checkAllLanguages(engine)
            _ttsStatus.value = TtsStatus.Ready(availability)
            Log.i(TAG, "TTS initialized; availability=$availability")
        }
    }

    private fun checkAllLanguages(engine: TextToSpeech): Map<SpeechLanguage, LanguageAvailability> =
        SpeechLanguage.entries.associateWith { language ->
            when (engine.isLanguageAvailable(language.locale)) {
                TextToSpeech.LANG_AVAILABLE,
                TextToSpeech.LANG_COUNTRY_AVAILABLE,
                TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE,
                -> LanguageAvailability.AVAILABLE

                TextToSpeech.LANG_MISSING_DATA -> LanguageAvailability.MISSING_VOICE_DATA
                else -> LanguageAvailability.NOT_SUPPORTED
            }
        }

    private fun acquireSpeechResources() {
        audioManager.requestAudioFocus(audioFocusRequest)
        if (!wakeLock.isHeld) {
            wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS)
        }
    }

    private fun releaseSpeechResources() {
        if (wakeLock.isHeld) {
            wakeLock.release()
        }
        audioManager.abandonAudioFocusRequest(audioFocusRequest)
    }

    private fun finishUtterance(
        utteranceId: String?,
        success: Boolean,
        errorCode: Int = TextToSpeech.SUCCESS,
    ) {
        val active = utteranceId?.let(pendingUtterances::remove)
        synchronized(lock) {
            if (pendingUtterances.isEmpty()) {
                releaseSpeechResources()
            }
            if (active != null) {
                if (success) {
                    _lastFeedback.value = SpeechFeedback.Spoken(active.language)
                } else if (errorCode == TextToSpeech.ERROR_NOT_INSTALLED_YET) {
                    _lastFeedback.value = SpeechFeedback.VoiceDataNotInstalled(active.language)
                    val current = _ttsStatus.value
                    if (current is TtsStatus.Ready) {
                        val updated = current.languageAvailability.toMutableMap().apply {
                            put(active.language, LanguageAvailability.MISSING_VOICE_DATA)
                        }
                        _ttsStatus.value = TtsStatus.Ready(updated)
                    }
                } else {
                    _lastFeedback.value = SpeechFeedback.Failed(active.language, errorCode)
                }
            }
        }
        active?.onComplete?.invoke(success)
    }

    companion object {
        private const val TAG = "SpeechManager"
        private const val WAKE_LOCK_TAG = "upivoice:speech"
        private const val WAKE_LOCK_TIMEOUT_MS = 30_000L
        private const val MIN_SPEECH_RATE = 0.5f
        private const val MAX_SPEECH_RATE = 2.0f
    }
}
