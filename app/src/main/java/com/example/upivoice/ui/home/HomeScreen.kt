package com.example.upivoice.ui.home

// HomeScreen — Main dashboard Dad sees. Shows: service status, permission health, active payment apps, last captured notification, TTS status.

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.upivoice.R
import com.example.upivoice.data.UserSettings
import com.example.upivoice.notification.CapturedNotification
import com.example.upivoice.notification.PaymentApp
import com.example.upivoice.speech.LanguageAvailability
import com.example.upivoice.speech.SpeechLanguage
import com.example.upivoice.speech.TtsStatus
import com.example.upivoice.ui.theme.UpiVoiceTheme

@Composable
fun HomeScreen(
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasRequestedPostNotifications by rememberSaveable { mutableStateOf(value = false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasRequestedPostNotifications = true
        viewModel.refreshSystemStatus()
        if (granted) {
            viewModel.startForegroundService()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSystemStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    HomeScreenContent(
        uiState = uiState,
        hasRequestedPostNotifications = hasRequestedPostNotifications,
        onOpenSettings = onOpenSettings,
        onOpenHistory = onOpenHistory,
        onInstallTtsData = viewModel::installTtsData,
        onStartService = viewModel::startForegroundService,
        onReconnectListener = viewModel::reconnectListener,
        onOpenNotificationAccess = viewModel::openNotificationAccessSettings,
        onOpenAppInfo = viewModel::openAppInfoSettings,
        onRequestPostNotifications = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onOpenAppNotificationSettings = viewModel::openAppNotificationSettings,
        modifier = modifier,
    )
}

@Composable
fun HomeScreenContent(
    uiState: HomeUiState,
    hasRequestedPostNotifications: Boolean,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    onInstallTtsData: () -> Unit,
    onStartService: () -> Unit,
    onReconnectListener: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onRequestPostNotifications: () -> Unit,
    onOpenAppNotificationSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(modifier = modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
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
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Language: ${uiState.settings.language.displayName} · GPay ${onOff(uiState.settings.gpayEnabled)} · PhonePe ${onOff(uiState.settings.phonepeEnabled)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = onOpenSettings) {
                    Text("Settings")
                }
            }

            ServiceAndPermissionsCard(
                uiState = uiState,
                hasRequestedPostNotifications = hasRequestedPostNotifications,
                onStartService = onStartService,
                onReconnectListener = onReconnectListener,
                onOpenNotificationAccess = onOpenNotificationAccess,
                onOpenAppInfo = onOpenAppInfo,
                onRequestPostNotifications = onRequestPostNotifications,
                onOpenAppNotificationSettings = onOpenAppNotificationSettings,
            )

            LastCapturedNotificationCard(
                captured = uiState.lastCapturedNotification,
                lastPipelineStatus = uiState.lastPipelineStatus,
                isListenerConnected = uiState.isListenerConnected,
            )

            PaymentHistoryEntryCard(
                count24h = uiState.last24HoursCount,
                total24hLabel = uiState.last24HoursTotalLabel,
                onOpenHistory = onOpenHistory,
            )

            TtsStatusCard(
                ttsStatus = uiState.ttsStatus,
                onInstallTtsData = onInstallTtsData,
            )
        }
    }
}

private fun onOff(enabled: Boolean): String = if (enabled) "On" else "Off"

@Composable
private fun ServiceAndPermissionsCard(
    uiState: HomeUiState,
    hasRequestedPostNotifications: Boolean,
    onStartService: () -> Unit,
    onReconnectListener: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onRequestPostNotifications: () -> Unit,
    onOpenAppNotificationSettings: () -> Unit,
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
                text = "Service & Permissions",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            StatusRow(
                label = "Foreground Service",
                value = if (uiState.isServiceRunning) "Running" else "Stopped",
                isHealthy = uiState.isServiceRunning,
            )
            if (!uiState.isServiceRunning) {
                OutlinedButton(
                    onClick = onStartService,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Start Listening Service")
                }
            }

            val accessValue = when {
                uiState.isNotificationAccessEnabled && uiState.isListenerConnected -> "Enabled (Connected)"
                uiState.isNotificationAccessEnabled -> "Enabled (Connecting…)"
                else -> "Disabled"
            }
            StatusRow(
                label = "Notification Access",
                value = accessValue,
                isHealthy = uiState.isNotificationAccessEnabled && uiState.isListenerConnected,
            )
            if (!uiState.isNotificationAccessEnabled) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Text(
                        text = "On Android 13+ sideloads: tap Open App Info → ⋮ → Allow restricted settings, then enable Notification Access.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        OutlinedButton(
                            onClick = onOpenAppInfo,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Open App Info")
                        }
                    }
                    Button(
                        onClick = onOpenNotificationAccess,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Notification Access")
                    }
                }
            } else if (!uiState.isListenerConnected) {
                Text(
                    text = "If stuck on Connecting on Xiaomi/HyperOS/MIUI: enable Autostart & set Battery saver to No restrictions in App Info, then tap Reconnect (or toggle Notification Access off and on).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onOpenAppInfo,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Open App Info")
                    }
                    OutlinedButton(
                        onClick = onOpenNotificationAccess,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Notification Access")
                    }
                }
                Button(
                    onClick = onReconnectListener,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Reconnect Listener")
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                StatusRow(
                    label = "Show Notifications",
                    value = if (uiState.isPostNotificationsGranted) "Allowed" else "Required",
                    isHealthy = uiState.isPostNotificationsGranted,
                )
                if (!uiState.isPostNotificationsGranted) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onRequestPostNotifications,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Allow Notifications")
                        }
                        if (hasRequestedPostNotifications) {
                            OutlinedButton(
                                onClick = onOpenAppNotificationSettings,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Open Settings")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LastCapturedNotificationCard(
    captured: CapturedNotification?,
    lastPipelineStatus: String?,
    isListenerConnected: Boolean,
) {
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
                text = "Latest Payment Notification",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (captured == null) {
                Text(
                    text = if (isListenerConnected) {
                        "Listening for GPay and PhonePe notifications…"
                    } else {
                        "Enable Notification Access above to receive GPay and PhonePe notifications."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = "${captured.app.displayName} (${captured.packageName})",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Title: ${captured.title ?: "(none)"}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Text: ${captured.text ?: captured.bigText ?: "(none)"}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!lastPipelineStatus.isNullOrBlank()) {
                    Text(
                        text = "Pipeline: $lastPipelineStatus",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = "Group: ${captured.isGroup} · Extras keys: ${captured.extras.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PaymentHistoryEntryCard(
    count24h: Int,
    total24hLabel: String,
    onOpenHistory: () -> Unit,
) {
    Card(
        onClick = onOpenHistory,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Payment History",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                val countLabel = if (count24h == 1) "1 payment" else "$count24h payments"
                Text(
                    text = "Last 24h: $total24hLabel · $countLabel",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Button(onClick = onOpenHistory) {
                Text("History")
            }
        }
    }
}

@Composable
private fun StatusRow(
    label: String,
    value: String,
    isHealthy: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = if (isHealthy) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.error
            },
        )
    }
}

@Composable
private fun TtsStatusCard(
    ttsStatus: TtsStatus,
    onInstallTtsData: () -> Unit,
) {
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
            Text(
                text = "Speech Engine Status",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            when (ttsStatus) {
                is TtsStatus.Initializing -> {
                    Text(
                        text = "Initializing Google Text-to-Speech…",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                is TtsStatus.Error -> {
                    Text(
                        text = ttsStatus.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    OutlinedButton(onClick = onInstallTtsData) {
                        Text("Open TTS Settings")
                    }
                }

                is TtsStatus.Ready -> {
                    SpeechLanguage.entries.forEach { language ->
                        val availability = ttsStatus.languageAvailability[language]
                            ?: LanguageAvailability.CHECKING
                        StatusRow(
                            label = language.nativeLabel,
                            value = availabilityLabel(availability),
                            isHealthy = availability == LanguageAvailability.AVAILABLE,
                        )
                    }

                    val hasMissingData = ttsStatus.languageAvailability.values.any {
                        it == LanguageAvailability.MISSING_VOICE_DATA
                    }
                    if (hasMissingData) {
                        OutlinedButton(onClick = onInstallTtsData) {
                            Text("Download Voice Data in TTS Settings")
                        }
                    }
                }
            }
        }
    }
}

private fun availabilityLabel(availability: LanguageAvailability): String = when (availability) {
    LanguageAvailability.CHECKING -> "Checking…"
    LanguageAvailability.AVAILABLE -> "Ready"
    LanguageAvailability.MISSING_VOICE_DATA -> "Voice pack missing"
    LanguageAvailability.NOT_SUPPORTED -> "Not supported on this device"
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    UpiVoiceTheme {
        HomeScreenContent(
            uiState = HomeUiState(
                ttsStatus = TtsStatus.Ready(
                    mapOf(
                        SpeechLanguage.HINDI to LanguageAvailability.AVAILABLE,
                        SpeechLanguage.ENGLISH to LanguageAvailability.AVAILABLE,
                        SpeechLanguage.BENGALI to LanguageAvailability.MISSING_VOICE_DATA,
                    ),
                ),
                settings = UserSettings(
                    language = SpeechLanguage.HINDI,
                    gpayEnabled = true,
                    phonepeEnabled = true,
                ),
                isServiceRunning = true,
                isNotificationAccessEnabled = true,
                isListenerConnected = true,
                isPostNotificationsGranted = true,
                lastCapturedNotification = CapturedNotification(
                    app = PaymentApp.GPAY,
                    packageName = "com.google.android.apps.nbu.paisa.user",
                    key = "0|com.google.android.apps.nbu.paisa.user|1|null|1000",
                    groupKey = null,
                    isGroup = false,
                    postTime = 0L,
                    category = "msg",
                    title = "Paid you ₹250",
                    text = "Customer paid ₹250 via Google Pay",
                    bigText = null,
                    subText = null,
                    infoText = null,
                    extras = mapOf("android.title" to "Paid you ₹250"),
                ),
                lastPipelineStatus = "Announced ₹250 · GPay",
                last24HoursCount = 3,
                last24HoursTotalLabel = "₹1,250",
            ),
            hasRequestedPostNotifications = false,
            onOpenSettings = {},
            onOpenHistory = {},
            onInstallTtsData = {},
            onStartService = {},
            onReconnectListener = {},
            onOpenNotificationAccess = {},
            onOpenAppInfo = {},
            onRequestPostNotifications = {},
            onOpenAppNotificationSettings = {},
        )
    }
}
