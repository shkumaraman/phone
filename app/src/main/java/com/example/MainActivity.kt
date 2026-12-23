package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.PhoneTheme
import com.ska.phone.core.webrtc.ThemeMode
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val initialDial = extractDialNumber(intent)
        val initialSms = extractSmsAddress(intent)

        setContent {
            val callViewModel: CallOrchestratorViewModel = hiltViewModel()
            val prefs by callViewModel.preferences.collectAsStateWithLifecycle()
            val darkTheme = when (prefs.themeMode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }

            PhoneTheme(
                darkTheme = darkTheme,
                dynamicColor = prefs.useDynamicColor
            ) {
                PhoneAppScaffold(
                    callViewModel = callViewModel,
                    initialDialNumber = initialDial,
                    initialSmsAddress = initialSms
                )
            }
        }
    }

    private fun extractDialNumber(intent: Intent?): String? {
        val data = intent?.data ?: return null
        return if (data.scheme == "tel") data.schemeSpecificPart else null
    }

    private fun extractSmsAddress(intent: Intent?): String? {
        val data = intent?.data ?: return null
        return when (data.scheme) {
            "sms", "smsto", "mms", "mmsto" -> data.schemeSpecificPart
            else -> null
        }
    }
}
