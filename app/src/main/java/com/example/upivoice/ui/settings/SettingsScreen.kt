package com.example.upivoice.ui.settings

// SettingsScreen — Language picker (Hindi/English/Bengali), speech rate slider, per-app toggles, privacy explainer.

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.upivoice.data.SettingsStore
import com.example.upivoice.data.UserSettings
import com.example.upivoice.speech.LanguageAvailability
import com.example.upivoice.speech.SpeechLanguage
import com.example.upivoice.speech.TtsStatus
import com.example.upivoice.ui.theme.UpiVoiceTheme
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    SettingsScreenContent(
        uiState = uiState,
        onBack = onBack,
        onSelectLanguage = viewModel::selectLanguage,
        onSpeechRateChange = viewModel::setSpeechRate,
        onGpayToggle = viewModel::setGpayEnabled,
        onPhonePeToggle = viewModel::setPhonePeEnabled,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreenContent(
    uiState: SettingsUiState,
    onBack: () -> Unit,
    onSelectLanguage: (SpeechLanguage) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onGpayToggle: (Boolean) -> Unit,
    onPhonePeToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Announcement Language",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val readyMap = (uiState.ttsStatus as? TtsStatus.Ready)?.languageAvailability
                        SpeechLanguage.entries.forEach { language ->
                            val isUnsupported =
                                readyMap?.get(language) == LanguageAvailability.NOT_SUPPORTED
                            FilterChip(
                                selected = uiState.settings.language == language,
                                onClick = { onSelectLanguage(language) },
                                enabled = !isUnsupported,
                                label = {
                                    Text(
                                        text = if (isUnsupported) {
                                            "${language.displayName} (N/A)"
                                        } else {
                                            language.displayName
                                        },
                                    )
                                },
                            )
                        }
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Speech Speed",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = String.format(Locale.US, "%.2fx", uiState.settings.speechRate),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Slider(
                        value = uiState.settings.speechRate,
                        onValueChange = { raw ->
                            val snapped = (raw * 20f).roundToInt() / 20f
                            onSpeechRateChange(snapped)
                        },
                        valueRange = SettingsStore.MIN_SPEECH_RATE..SettingsStore.MAX_SPEECH_RATE,
                        steps = 5,
                    )
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Payment Apps",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    AppToggleRow(
                        title = "Google Pay (GPay)",
                        subtitle = "Announce incoming GPay payment notifications",
                        checked = uiState.settings.gpayEnabled,
                        onCheckedChange = onGpayToggle,
                    )
                    AppToggleRow(
                        title = "PhonePe",
                        subtitle = "Announce incoming PhonePe payment notifications",
                        checked = uiState.settings.phonepeEnabled,
                        onCheckedChange = onPhonePeToggle,
                    )
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Privacy",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "This app reads only GPay and PhonePe notifications locally on this phone. No internet permission is used, and no data leaves this device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun AppToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun SettingsScreenPreview() {
    UpiVoiceTheme {
        SettingsScreenContent(
            uiState = SettingsUiState(
                settings = UserSettings(
                    language = SpeechLanguage.HINDI,
                    speechRate = 1.0f,
                    gpayEnabled = true,
                    phonepeEnabled = true,
                ),
                ttsStatus = TtsStatus.Ready(
                    mapOf(
                        SpeechLanguage.HINDI to LanguageAvailability.AVAILABLE,
                        SpeechLanguage.ENGLISH to LanguageAvailability.AVAILABLE,
                        SpeechLanguage.BENGALI to LanguageAvailability.AVAILABLE,
                    ),
                ),
            ),
            onBack = {},
            onSelectLanguage = {},
            onSpeechRateChange = {},
            onGpayToggle = {},
            onPhonePeToggle = {},
        )
    }
}
