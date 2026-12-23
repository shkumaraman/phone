package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.PhoneTheme
import com.ska.phone.core.webrtc.ThemeMode
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private var dialNumberState by mutableStateOf<String?>(null)
    private var smsAddressState by mutableStateOf<String?>(null)
    private var smsVoipState by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeIntent(intent)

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
                    initialDialNumber = dialNumberState,
                    initialSmsAddress = smsAddressState,
                    initialSmsPreferVoip = smsVoipState
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntent(intent)
    }

    private fun consumeIntent(intent: Intent?) {
        if (intent == null) return
        val dial = extractDialNumber(intent)
        if (!dial.isNullOrBlank()) {
            dialNumberState = dial
        }
        val extraSms = intent.getStringExtra(PhoneFirebaseMessagingService.EXTRA_SMS_ADDRESS)
        val sms = extraSms?.takeIf { it.isNotBlank() } ?: extractSmsAddress(intent)
        if (!sms.isNullOrBlank()) {
            smsAddressState = sms
            smsVoipState = intent.getBooleanExtra(PhoneFirebaseMessagingService.EXTRA_SMS_CHANNEL_VOIP, false)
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
