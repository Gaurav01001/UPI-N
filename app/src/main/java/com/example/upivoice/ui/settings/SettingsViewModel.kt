package com.example.upivoice.ui.settings

// SettingsViewModel — Reads/writes preferences via SettingsStore. Exposes current settings and TTS availability as state.

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.upivoice.app.UpiVoiceApplication
import com.example.upivoice.data.UserSettings
import com.example.upivoice.speech.LanguageAvailability
import com.example.upivoice.speech.SpeechLanguage
import com.example.upivoice.speech.TtsStatus
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: UserSettings = UserSettings(),
    val ttsStatus: TtsStatus = TtsStatus.Initializing,
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as UpiVoiceApplication
    private val settingsStore = app.settingsStore
    private val speechManager = app.speechManager

    val uiState: StateFlow<SettingsUiState> = combine(
        app.currentSettings,
        speechManager.ttsStatus,
    ) { settings, ttsStatus ->
        SettingsUiState(
            settings = settings,
            ttsStatus = ttsStatus,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(settings = app.currentSettings.value),
    )

    fun selectLanguage(language: SpeechLanguage) {
        val status = speechManager.ttsStatus.value
        val target = if (
            (status is TtsStatus.Ready) &&
            (language == SpeechLanguage.BENGALI) &&
            (status.languageAvailability[SpeechLanguage.BENGALI] == LanguageAvailability.NOT_SUPPORTED)
        ) {
            SpeechLanguage.HINDI
        } else {
            language
        }
        viewModelScope.launch {
            settingsStore.setLanguage(target)
        }
    }

    fun setSpeechRate(rate: Float) {
        viewModelScope.launch {
            settingsStore.setSpeechRate(rate)
        }
    }

    fun setGpayEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setGpayEnabled(enabled)
        }
    }

    fun setPhonePeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setPhonePeEnabled(enabled)
        }
    }
}
