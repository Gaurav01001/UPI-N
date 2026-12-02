package com.example.upivoice.app

// MainActivity — Single-activity Compose host with navigation between HomeScreen, ActivityScreen, and SettingsScreen.

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.upivoice.alerts.AlertPublisher
import com.example.upivoice.ui.activity.ActivityScreen
import com.example.upivoice.ui.home.HomeScreen
import com.example.upivoice.ui.settings.SettingsScreen
import com.example.upivoice.ui.theme.UpiVoiceTheme

class MainActivity : ComponentActivity() {

    private val openHistoryRequestCount = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ForegroundService.start(this)
        handleNavigationIntent(intent)
        enableEdgeToEdge()
        setContent {
            UpiVoiceTheme {
                val navController = rememberNavController()
                val historyRequests = openHistoryRequestCount.intValue

                LaunchedEffect(historyRequests) {
                    if (historyRequests > 0) {
                        navController.navigate(ROUTE_ACTIVITY) {
                            launchSingleTop = true
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_HOME,
                ) {
                    composable(ROUTE_HOME) {
                        HomeScreen(
                            onOpenSettings = {
                                navController.navigate(ROUTE_SETTINGS)
                            },
                            onOpenHistory = {
                                navController.navigate(ROUTE_ACTIVITY) {
                                    launchSingleTop = true
                                }
                            },
                        )
                    }
                    composable(ROUTE_ACTIVITY) {
                        ActivityScreen(
                            onBack = {
                                navController.popBackStack()
                            },
                        )
                    }
                    composable(ROUTE_SETTINGS) {
                        SettingsScreen(
                            onBack = {
                                navController.popBackStack()
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNavigationIntent(intent)
    }

    private fun handleNavigationIntent(intent: Intent?) {
        if (intent?.getStringExtra(AlertPublisher.EXTRA_OPEN_SCREEN) == AlertPublisher.SCREEN_ACTIVITY) {
            openHistoryRequestCount.intValue += 1
        }
    }

    companion object {
        const val ROUTE_HOME = "home"
        const val ROUTE_ACTIVITY = "activity"
        const val ROUTE_SETTINGS = "settings"
    }
}
