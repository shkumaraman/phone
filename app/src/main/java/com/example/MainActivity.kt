package com.example

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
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
    private var spaceIdState by mutableStateOf<String?>(null)
    private var isInPipMode by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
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
                    initialSmsPreferVoip = smsVoipState,
                    initialSpaceId = spaceIdState,
                    isInPipMode = isInPipMode,
                    onEnterPip = ::enterVideoPip
                )
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
    }

    private fun enterVideoPip(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(9, 16))
                .build()
            return runCatching { enterPictureInPictureMode(params) }.getOrDefault(false)
        }
        return false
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
        val extraSpaceId = intent.getStringExtra(PhoneFirebaseMessagingService.EXTRA_SPACE_ID)
        if (!extraSpaceId.isNullOrBlank()) {
            spaceIdState = extraSpaceId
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
