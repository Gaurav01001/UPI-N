package com.example.upivoice.data

// SettingsStore — DataStore preferences wrapper. Reads/writes: selected language, speech rate, per-app toggles, mute state, setup-complete flag.

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.upivoice.speech.SpeechLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "upi_voice_settings",
)

data class UserSettings(
    val setupComplete: Boolean = false,
    val language: SpeechLanguage = SpeechLanguage.HINDI,
    val speechRate: Float = 1.0f,
    val gpayEnabled: Boolean = true,
    val phonepeEnabled: Boolean = true,
    val muteActive: Boolean = false,
    val lastEventTime: Long = 0L,
)

class SettingsStore(context: Context) {

    private val dataStore = context.applicationContext.settingsDataStore

    val settingsFlow: Flow<UserSettings> = dataStore.data.map { prefs ->
        val languageCode = prefs[KEY_LANGUAGE]
        val language = SpeechLanguage.entries.firstOrNull { it.code == languageCode }
            ?: SpeechLanguage.HINDI
        UserSettings(
            setupComplete = prefs[KEY_SETUP_COMPLETE] ?: false,
            language = language,
            speechRate = (prefs[KEY_SPEECH_RATE] ?: DEFAULT_SPEECH_RATE)
                .coerceIn(MIN_SPEECH_RATE, MAX_SPEECH_RATE),
            gpayEnabled = prefs[KEY_GPAY_ENABLED] ?: true,
            phonepeEnabled = prefs[KEY_PHONEPE_ENABLED] ?: true,
            muteActive = prefs[KEY_MUTE_ACTIVE] ?: false,
            lastEventTime = prefs[KEY_LAST_EVENT_TIME] ?: 0L,
        )
    }

    suspend fun setLanguage(language: SpeechLanguage) {
        dataStore.edit { prefs ->
            prefs[KEY_LANGUAGE] = language.code
        }
    }

    suspend fun setSpeechRate(rate: Float) {
        dataStore.edit { prefs ->
            prefs[KEY_SPEECH_RATE] = rate.coerceIn(MIN_SPEECH_RATE, MAX_SPEECH_RATE)
        }
    }

    suspend fun setGpayEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_GPAY_ENABLED] = enabled
        }
    }

    suspend fun setPhonePeEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_PHONEPE_ENABLED] = enabled
        }
    }

    @Suppress("unused")
    suspend fun setMuteActive(muted: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_MUTE_ACTIVE] = muted
        }
    }

    suspend fun setLastEventTime(timestampMillis: Long) {
        dataStore.edit { prefs ->
            prefs[KEY_LAST_EVENT_TIME] = timestampMillis
        }
    }

    @Suppress("unused")
    suspend fun setSetupComplete(complete: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_SETUP_COMPLETE] = complete
        }
    }

    companion object {
        const val MIN_SPEECH_RATE = 0.5f
        const val MAX_SPEECH_RATE = 2.0f
        const val DEFAULT_SPEECH_RATE = 1.0f

        private val KEY_SETUP_COMPLETE = booleanPreferencesKey("setup_complete")
        private val KEY_LANGUAGE = stringPreferencesKey("language")
        private val KEY_SPEECH_RATE = floatPreferencesKey("speech_rate")
        private val KEY_GPAY_ENABLED = booleanPreferencesKey("gpay_enabled")
        private val KEY_PHONEPE_ENABLED = booleanPreferencesKey("phonepe_enabled")
        private val KEY_MUTE_ACTIVE = booleanPreferencesKey("mute_active")
        private val KEY_LAST_EVENT_TIME = longPreferencesKey("last_event_time")
    }
}
